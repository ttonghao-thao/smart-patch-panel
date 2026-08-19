<script setup lang="ts">
import { Connection, Refresh, Search, Setting, Tools, View } from '@element-plus/icons-vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue';
import http from '../api/http';
import { useAuthStore } from '../stores/auth';

type Row = Record<string, any>;

const auth = useAuthStore();
const canOperate = computed(() => ['SUPER_ADMIN', 'ADMIN', 'OPERATOR'].includes(String(auth.user?.role || '').toUpperCase()));
const canConfigure = computed(() => ['SUPER_ADMIN', 'ADMIN'].includes(String(auth.user?.role || '').toUpperCase()));
const loading = ref(false);
const operating = ref(false);
const configSaving = ref(false);
const configTesting = ref(false);
const switches = ref<Row[]>([]);
const ports = ref<Row[]>([]);
const profiles = ref<Row[]>([]);
const records = ref<Row[]>([]);
const total = ref(0);
const credentialEncryptionConfigured = ref(false);
const selectedSwitchId = ref<number>();
const selectedPortId = ref<number>();
const riskConfirmed = ref(false);
const activeJob = ref<Row>();
const detail = ref<Row>();
const detailVisible = ref(false);
const configVisible = ref(false);
let jobTimer: number | undefined;

const query = reactive({
  resultStatus: '',
  current: 1,
  size: 20
});

const config = reactive({
  vendorProfile: '',
  sshPort: 22,
  username: '',
  password: '',
  hostKeyFingerprint: '',
  connectTimeoutSeconds: 10,
  commandTimeoutSeconds: 45,
  enabled: true,
  passwordConfigured: false
});

const selectedSwitch = computed(() => switches.value.find((row) => Number(row.id) === Number(selectedSwitchId.value)));
const selectedPort = computed(() => ports.value.find((row) => Number(row.id) === Number(selectedPortId.value)));
const currentPorts = computed(() => ports.value.filter((row) => Number(row.switch_id) === Number(selectedSwitchId.value)));
const completedCount = computed(() => records.value.filter((row) => row.job_status === 'COMPLETED').length);
const faultCount = computed(() => records.value.filter((row) => row.result_status === 'FAULT').length);
const runningCount = computed(() => records.value.filter((row) => ['PENDING', 'RUNNING'].includes(row.job_status)).length);

watch(selectedSwitchId, async () => {
  if (!currentPorts.value.some((row) => Number(row.id) === Number(selectedPortId.value))) {
    selectedPortId.value = currentPorts.value[0]?.id;
  }
  riskConfirmed.value = false;
  query.current = 1;
  await loadHistory();
});

function clearJobTimer() {
  if (jobTimer !== undefined) {
    window.clearTimeout(jobTimer);
    jobTimer = undefined;
  }
}

async function loadOptions() {
  const { data } = await http.get('/nms-vct/options');
  switches.value = data.switches || [];
  ports.value = data.ports || [];
  profiles.value = data.profiles || [];
  credentialEncryptionConfigured.value = Boolean(data.credentialEncryptionConfigured);
  if (!switches.value.some((row) => Number(row.id) === Number(selectedSwitchId.value))) {
    selectedSwitchId.value = switches.value[0]?.id;
  }
  await nextTick();
  if (!currentPorts.value.some((row) => Number(row.id) === Number(selectedPortId.value))) {
    selectedPortId.value = currentPorts.value[0]?.id;
  }
}

async function loadHistory() {
  loading.value = true;
  try {
    const { data } = await http.get('/nms-vct/history', {
      params: {
        switchId: selectedSwitchId.value || undefined,
        switchPortId: selectedPort.value?.switch_port_id || undefined,
        resultStatus: query.resultStatus || undefined,
        current: query.current,
        size: query.size
      }
    });
    records.value = data.records || [];
    total.value = data.total || 0;
    const unfinished = records.value.find((row) => ['PENDING', 'RUNNING'].includes(String(row.job_status)));
    if (unfinished && jobTimer === undefined && Number(unfinished.job_id) !== Number(activeJob.value?.id)) {
      activeJob.value = { id: unfinished.job_id, status: unfinished.job_status, job_no: unfinished.job_no };
      jobTimer = window.setTimeout(() => pollJob(Number(unfinished.job_id)), 1500);
    }
  } finally {
    loading.value = false;
  }
}

async function reload() {
  loading.value = true;
  try {
    await loadOptions();
    await loadHistory();
  } finally {
    loading.value = false;
  }
}

async function runManualTest() {
  if (!selectedSwitchId.value || !selectedPortId.value) {
    ElMessage.warning('请先选择交换机和电口');
    return;
  }
  if (!selectedPort.value?.vct_ready) {
    ElMessage.warning(selectedPort.value?.unavailable_reason || '该端口尚未满足 VCT 执行条件');
    return;
  }
  if (!selectedSwitch.value?.cli_configured || !selectedSwitch.value?.cli_enabled) {
    ElMessage.warning('请先由管理员完成并启用 CLI/SSH 配置');
    return;
  }
  if (!riskConfirmed.value) {
    ElMessage.warning('请先确认 VCT 可能造成端口短暂中断');
    return;
  }
  await ElMessageBox.confirm(
    `即将通过 SSH 在 ${selectedSwitch.value.switch_name || selectedSwitch.value.switch_code} 的 ${portLabel(selectedPort.value || {})} 执行真实 VCT。检测可能使端口短暂掉线，是否继续？`,
    '确认执行 VCT',
    { type: 'warning', confirmButtonText: '执行检测', cancelButtonText: '取消' }
  );
  operating.value = true;
  try {
    const { data } = await http.post('/nms-vct/manual', null, {
      params: { devicePortId: selectedPortId.value, impactConfirmed: true }
    });
    activeJob.value = data;
    ElMessage.success(`任务 ${data.job_no} 已创建，正在等待 SSH 执行`);
    await pollJob(Number(data.id));
  } finally {
    operating.value = false;
  }
}

async function pollJob(jobId: number) {
  clearJobTimer();
  const { data } = await http.get(`/nms-vct/jobs/${jobId}`);
  activeJob.value = data;
  if (['PENDING', 'RUNNING'].includes(String(data.status))) {
    jobTimer = window.setTimeout(() => pollJob(jobId), 1500);
    return;
  }
  await loadHistory();
  await showDetail(jobId);
  if (data.status === 'COMPLETED') {
    ElMessage.success(`VCT 执行完成：${resultLabel(data.result_status)}`);
  } else {
    ElMessage.error(data.error_message || data.message || 'VCT 执行失败');
  }
}

async function showDetail(jobId: number) {
  const { data } = await http.get(`/nms-vct/jobs/${jobId}`);
  detail.value = data;
  detailVisible.value = true;
}

async function openConfig() {
  if (!selectedSwitchId.value) return;
  const { data } = await http.get(`/nms-vct/switches/${selectedSwitchId.value}/cli-config`);
  Object.assign(config, {
    vendorProfile: data.vendor_profile || '',
    sshPort: Number(data.ssh_port || 22),
    username: data.username || '',
    password: '',
    hostKeyFingerprint: data.host_key_fingerprint || '',
    connectTimeoutSeconds: Number(data.connect_timeout_seconds || 10),
    commandTimeoutSeconds: Number(data.command_timeout_seconds || 45),
    enabled: data.enabled !== false,
    passwordConfigured: Boolean(data.password_configured)
  });
  configVisible.value = true;
}

async function probeFingerprint() {
  if (!selectedSwitchId.value) return;
  const { data } = await http.post(`/nms-vct/switches/${selectedSwitchId.value}/probe-host-key`, {
    sshPort: config.sshPort,
    connectTimeoutSeconds: config.connectTimeoutSeconds
  });
  await ElMessageBox.confirm(
    `服务端探测到主机指纹：${data.hostKeyFingerprint}。请通过交换机控制台或现场资料独立核对；确认无误后才写入配置。`,
    '核对 SSH 主机指纹',
    { type: 'warning', confirmButtonText: '已核对，使用此指纹', cancelButtonText: '暂不使用' }
  );
  config.hostKeyFingerprint = data.hostKeyFingerprint;
}

async function saveConfig() {
  if (!selectedSwitchId.value) return;
  if (!config.vendorProfile || !config.username.trim() || !config.hostKeyFingerprint.trim()) {
    ElMessage.warning('厂商适配器、SSH 用户名和主机指纹不能为空');
    return;
  }
  if (!config.passwordConfigured && !config.password) {
    ElMessage.warning('首次配置必须填写 SSH 密码');
    return;
  }
  configSaving.value = true;
  try {
    await http.put(`/nms-vct/switches/${selectedSwitchId.value}/cli-config`, {
      vendorProfile: config.vendorProfile,
      sshPort: config.sshPort,
      username: config.username.trim(),
      password: config.password || undefined,
      hostKeyFingerprint: config.hostKeyFingerprint.trim(),
      connectTimeoutSeconds: config.connectTimeoutSeconds,
      commandTimeoutSeconds: config.commandTimeoutSeconds,
      enabled: config.enabled
    });
    ElMessage.success('CLI/SSH 配置已加密保存');
    configVisible.value = false;
    await loadOptions();
  } finally {
    configSaving.value = false;
  }
}

async function testConnection() {
  if (!selectedSwitchId.value) return;
  configTesting.value = true;
  try {
    const { data } = await http.post(`/nms-vct/switches/${selectedSwitchId.value}/test-connection`);
    ElMessage.success(data.message || 'SSH 连接测试成功');
    await loadOptions();
  } finally {
    configTesting.value = false;
  }
}

function portLabel(row: Row) {
  return row.port_name || row.if_name || row.port_no || (row.if_index ? `ifIndex ${row.if_index}` : '-');
}

function statusType(status: string) {
  const value = String(status || '').toUpperCase();
  if (['NORMAL', 'COMPLETED', 'SUCCESS', 'ONLINE', 'UP'].includes(value)) return 'success';
  if (['FAULT', 'FAILED', 'OPEN', 'SHORT', 'BROKEN', 'CROSSTALK'].includes(value)) return 'danger';
  if (['PENDING', 'RUNNING', 'IN_PROGRESS'].includes(value)) return 'warning';
  return 'info';
}

function resultLabel(status: string) {
  const labels: Record<string, string> = {
    NORMAL: '正常', FAULT: '故障', FAILED: '失败', SUCCESS: '成功', UNSUPPORTED: '不支持',
    UNKNOWN: '未知', PENDING: '等待中', RUNNING: '执行中', COMPLETED: '已完成',
    OPEN: '开路', SHORT: '短路', BROKEN: '断线', CROSSTALK: '串扰', NOT_TESTED: '未测试'
  };
  return labels[String(status || '').toUpperCase()] || status || '-';
}

function pairRows(row: Row | undefined) {
  const raw = row?.pair_status_json || row?.raw_result?.pairs || {};
  const value = typeof raw === 'string' ? JSON.parse(raw || '{}') : raw;
  return ['pairA', 'pairB', 'pairC', 'pairD', 'overall']
    .filter((key) => value?.[key])
    .map((key) => ({ name: key === 'overall' ? '整体' : `线对 ${key.slice(-1)}`, ...value[key] }));
}

function rawOutput(row: Row | undefined) {
  const raw = row?.raw_result;
  if (!raw) return '';
  if (typeof raw === 'string') {
    try { return JSON.parse(raw).rawOutput || raw; } catch { return raw; }
  }
  return raw.rawOutput || '';
}

onMounted(reload);
onBeforeUnmount(clearJobTimer);
</script>

<template>
  <section class="page-block vct-page" v-loading="loading">
    <el-alert
      type="warning"
      :closable="false"
      show-icon
      title="VCT 是真实交换机操作，检测期间目标电口可能短暂掉线；请避开业务高峰，并先核对 SSH 主机指纹。"
    />

    <div class="vct-workbench">
      <section class="selection-card">
        <div class="card-heading">
          <div>
            <span class="eyebrow">检测目标</span>
            <strong>交换机与电口</strong>
          </div>
          <el-button :icon="Refresh" @click="reload">刷新</el-button>
        </div>
        <el-form label-position="top">
          <el-form-item label="交换机">
            <el-select v-model="selectedSwitchId" class="full" filterable placeholder="选择交换机">
              <el-option
                v-for="row in switches"
                :key="row.id"
                :value="row.id"
                :label="`${row.switch_name || row.switch_code} · ${row.mgmt_ip}`"
              />
            </el-select>
          </el-form-item>
          <el-form-item label="交换机端口">
            <el-select v-model="selectedPortId" class="full" filterable placeholder="选择配置端口">
              <el-option
                v-for="row in currentPorts"
                :key="row.id"
                :value="row.id"
                :label="`${portLabel(row)} · ${row.vct_ready ? `${row.if_name || '已绑定'} · 可检测` : row.unavailable_reason}`"
              />
            </el-select>
          </el-form-item>
        </el-form>
        <div v-if="selectedPort" class="port-summary">
          <span>ifIndex {{ selectedPort.if_index ?? '-' }}</span>
          <el-tag size="small" :type="statusType(selectedPort.oper_status)">{{ selectedPort.oper_status || 'UNKNOWN' }}</el-tag>
          <span>{{ selectedPort.speed_mbps ? `${selectedPort.speed_mbps} Mbps` : '速率未知' }}</span>
          <el-tag size="small" :type="selectedPort.vct_ready ? 'success' : 'info'">
            {{ selectedPort.vct_ready ? '可检测' : selectedPort.unavailable_reason }}
          </el-tag>
        </div>
      </section>

      <section class="execution-card">
        <div class="card-heading">
          <div>
            <span class="eyebrow">CLI / SSH</span>
            <strong>执行条件</strong>
          </div>
          <el-tag :type="selectedSwitch?.cli_configured && selectedSwitch?.cli_enabled ? 'success' : 'warning'">
            {{ selectedSwitch?.cli_configured ? (selectedSwitch?.cli_enabled ? '已启用' : '已停用') : '未配置' }}
          </el-tag>
        </div>

        <div class="condition-list">
          <div><span>厂商适配器</span><strong>{{ selectedSwitch?.vendor_profile || '-' }}</strong></div>
          <div><span>连接验证</span><el-tag size="small" :type="statusType(selectedSwitch?.last_test_status)">{{ resultLabel(selectedSwitch?.last_test_status) }}</el-tag></div>
          <div><span>凭据加密密钥</span><el-tag size="small" :type="credentialEncryptionConfigured ? 'success' : 'danger'">{{ credentialEncryptionConfigured ? '已配置' : '未配置' }}</el-tag></div>
        </div>

        <el-checkbox v-model="riskConfirmed">我已确认检测窗口，接受目标端口可能短暂中断</el-checkbox>
        <div class="execution-actions">
          <el-button v-if="canConfigure" :icon="Setting" @click="openConfig">CLI 配置</el-button>
          <el-button v-if="canConfigure && selectedSwitch?.cli_configured" :icon="Connection" :loading="configTesting" @click="testConnection">测试连接</el-button>
          <el-button v-if="canOperate" type="primary" :icon="Tools" :loading="operating" :disabled="!selectedPort?.vct_ready" @click="runManualTest">执行 VCT</el-button>
        </div>
        <el-progress
          v-if="activeJob && ['PENDING', 'RUNNING'].includes(activeJob.status)"
          :percentage="activeJob.status === 'RUNNING' ? 70 : 25"
          :indeterminate="activeJob.status === 'RUNNING'"
          :duration="2"
        />
      </section>
    </div>

    <div class="summary-grid">
      <article><span>当前记录</span><strong>{{ records.length }}</strong></article>
      <article class="is-success"><span>执行完成</span><strong>{{ completedCount }}</strong></article>
      <article class="is-danger"><span>检测故障</span><strong>{{ faultCount }}</strong></article>
      <article class="is-warning"><span>进行中</span><strong>{{ runningCount }}</strong></article>
    </div>

    <section class="history-card">
      <div class="history-toolbar">
        <div>
          <span class="eyebrow">持久化证据</span>
          <strong>VCT 任务与检测历史</strong>
        </div>
        <div class="toolbar-actions">
          <el-select v-model="query.resultStatus" clearable placeholder="全部结果" @change="loadHistory">
            <el-option label="正常" value="NORMAL" />
            <el-option label="故障" value="FAULT" />
            <el-option label="失败" value="FAILED" />
            <el-option label="不支持" value="UNSUPPORTED" />
          </el-select>
          <el-button :icon="Search" @click="loadHistory">查询</el-button>
        </div>
      </div>

      <el-table :data="records" border stripe table-layout="fixed">
        <el-table-column prop="requested_at" label="请求时间" min-width="165" show-overflow-tooltip />
        <el-table-column prop="job_no" label="任务号" min-width="195" show-overflow-tooltip />
        <el-table-column prop="switch_name" label="交换机" min-width="135" show-overflow-tooltip />
        <el-table-column label="端口" min-width="125"><template #default="{ row }">{{ portLabel(row) }}</template></el-table-column>
        <el-table-column prop="trigger_type" label="触发来源" width="120" />
        <el-table-column prop="job_status" label="任务状态" width="105">
          <template #default="{ row }"><el-tag :type="statusType(row.job_status)">{{ resultLabel(row.job_status) }}</el-tag></template>
        </el-table-column>
        <el-table-column prop="result_status" label="检测结果" width="105">
          <template #default="{ row }"><el-tag :type="statusType(row.result_status)">{{ resultLabel(row.result_status) }}</el-tag></template>
        </el-table-column>
        <el-table-column prop="cable_length_m" label="线缆长度(m)" width="115" />
        <el-table-column prop="fault_distance_m" label="故障距离(m)" width="115" />
        <el-table-column prop="requested_by" label="操作人" width="105" />
        <el-table-column label="详情" width="76" fixed="right">
          <template #default="{ row }"><el-button text type="primary" :icon="View" @click="showDetail(row.job_id)">查看</el-button></template>
        </el-table-column>
      </el-table>
      <el-empty v-if="!records.length" :image-size="70" description="暂无 VCT 任务记录" />
      <div class="pagination-row">
        <el-pagination
          v-model:current-page="query.current"
          v-model:page-size="query.size"
          :page-sizes="[20, 50, 100]"
          layout="total, sizes, prev, pager, next"
          :total="total"
          @current-change="loadHistory"
          @size-change="loadHistory"
        />
      </div>
    </section>

    <el-dialog v-model="configVisible" title="VCT CLI / SSH 配置" width="620px" destroy-on-close>
      <el-alert v-if="!credentialEncryptionConfigured" type="error" :closable="false" title="后端未配置 APP_NMS_VCT_CREDENTIAL_KEY，不能保存 SSH 密码。" />
      <el-form label-position="top" class="config-form">
        <div class="form-grid">
          <el-form-item label="厂商适配器" required>
            <el-select v-model="config.vendorProfile" class="full"><el-option v-for="profile in profiles" :key="profile.value" :label="profile.label" :value="profile.value" /></el-select>
          </el-form-item>
          <el-form-item label="SSH 端口" required><el-input-number v-model="config.sshPort" :min="1" :max="65535" /></el-form-item>
          <el-form-item label="SSH 用户名" required><el-input v-model="config.username" autocomplete="off" /></el-form-item>
          <el-form-item :label="config.passwordConfigured ? 'SSH 密码（留空保持原密码）' : 'SSH 密码'" required>
            <el-input v-model="config.password" type="password" show-password autocomplete="new-password" />
          </el-form-item>
          <el-form-item label="连接超时（秒）"><el-input-number v-model="config.connectTimeoutSeconds" :min="3" :max="60" /></el-form-item>
          <el-form-item label="命令超时（秒）"><el-input-number v-model="config.commandTimeoutSeconds" :min="10" :max="180" /></el-form-item>
        </div>
        <el-form-item label="SSH 主机指纹" required>
          <div class="fingerprint-row">
            <el-input v-model="config.hostKeyFingerprint" placeholder="先探测，再通过交换机控制台独立核对" />
            <el-button @click="probeFingerprint">探测指纹</el-button>
          </div>
        </el-form-item>
        <el-form-item><el-switch v-model="config.enabled" active-text="启用该交换机的 VCT CLI 执行" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="configVisible = false">取消</el-button>
        <el-button type="primary" :loading="configSaving" :disabled="!credentialEncryptionConfigured" @click="saveConfig">加密保存</el-button>
      </template>
    </el-dialog>

    <el-drawer v-model="detailVisible" title="VCT 检测详情" size="620px">
      <template v-if="detail">
        <el-descriptions :column="2" border>
          <el-descriptions-item label="任务号" :span="2">{{ detail.job_no }}</el-descriptions-item>
          <el-descriptions-item label="交换机">{{ detail.switch_name || detail.switch_code }}</el-descriptions-item>
          <el-descriptions-item label="端口">{{ portLabel(detail) }}</el-descriptions-item>
          <el-descriptions-item label="任务状态"><el-tag :type="statusType(detail.status)">{{ resultLabel(detail.status) }}</el-tag></el-descriptions-item>
          <el-descriptions-item label="检测结果"><el-tag :type="statusType(detail.result_status)">{{ resultLabel(detail.result_status) }}</el-tag></el-descriptions-item>
          <el-descriptions-item label="命令适配器">{{ detail.command_profile || '-' }}</el-descriptions-item>
          <el-descriptions-item label="执行方式">{{ detail.execution_mode || '-' }}</el-descriptions-item>
          <el-descriptions-item label="说明" :span="2">{{ detail.error_message || detail.message || '-' }}</el-descriptions-item>
        </el-descriptions>

        <div class="pair-grid">
          <article v-for="pair in pairRows(detail)" :key="pair.name" :class="`pair-${statusType(pair.state)}`">
            <span>{{ pair.name }}</span>
            <strong>{{ resultLabel(pair.state) }}</strong>
            <small>{{ pair.lengthMeters == null ? '距离未知' : `${pair.lengthMeters} m` }}</small>
          </article>
        </div>

        <section v-if="rawOutput(detail)" class="raw-output">
          <div class="raw-heading">交换机原始回显（已截断并排除凭据）</div>
          <pre>{{ rawOutput(detail) }}</pre>
        </section>
      </template>
    </el-drawer>
  </section>
</template>

<style scoped>
.vct-page { display: grid; gap: 18px; }
.vct-workbench { display: grid; grid-template-columns: minmax(0, 1.1fr) minmax(360px, .9fr); gap: 16px; }
.selection-card, .execution-card, .history-card { border: 1px solid var(--el-border-color-light); border-radius: 12px; padding: 18px; background: var(--el-bg-color); }
.card-heading, .history-toolbar { display: flex; justify-content: space-between; align-items: center; gap: 16px; margin-bottom: 16px; }
.card-heading > div, .history-toolbar > div:first-child { display: grid; gap: 4px; }
.eyebrow { color: var(--el-text-color-secondary); font-size: 12px; text-transform: uppercase; letter-spacing: .08em; }
.full { width: 100%; }
.port-summary { display: flex; align-items: center; gap: 12px; padding: 10px 12px; border-radius: 8px; background: var(--el-fill-color-light); color: var(--el-text-color-regular); }
.condition-list { display: grid; gap: 10px; margin-bottom: 14px; }
.condition-list > div { display: flex; justify-content: space-between; align-items: center; min-height: 30px; border-bottom: 1px dashed var(--el-border-color-lighter); }
.execution-actions { display: flex; justify-content: flex-end; flex-wrap: wrap; gap: 10px; margin: 16px 0; }
.summary-grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 12px; }
.summary-grid article { display: grid; gap: 4px; padding: 14px 16px; border: 1px solid var(--el-border-color-light); border-radius: 10px; border-left: 4px solid var(--el-color-info); }
.summary-grid article.is-success { border-left-color: var(--el-color-success); }
.summary-grid article.is-danger { border-left-color: var(--el-color-danger); }
.summary-grid article.is-warning { border-left-color: var(--el-color-warning); }
.summary-grid span { color: var(--el-text-color-secondary); font-size: 13px; }
.summary-grid strong { font-size: 24px; }
.toolbar-actions, .fingerprint-row { display: flex; align-items: center; gap: 10px; }
.fingerprint-row { width: 100%; }
.pagination-row { display: flex; justify-content: flex-end; margin-top: 16px; }
.form-grid { display: grid; grid-template-columns: 1fr 1fr; gap: 0 16px; }
.pair-grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 10px; margin-top: 18px; }
.pair-grid article { display: grid; gap: 5px; padding: 14px; border: 1px solid var(--el-border-color-light); border-radius: 9px; border-top: 3px solid var(--el-color-info); }
.pair-grid .pair-success { border-top-color: var(--el-color-success); }
.pair-grid .pair-danger { border-top-color: var(--el-color-danger); }
.pair-grid small { color: var(--el-text-color-secondary); }
.raw-output { margin-top: 18px; }
.raw-heading { margin-bottom: 8px; font-weight: 600; }
.raw-output pre { max-height: 360px; overflow: auto; margin: 0; padding: 14px; border-radius: 8px; background: #111827; color: #d1fae5; font: 12px/1.55 ui-monospace, SFMono-Regular, Menlo, monospace; white-space: pre-wrap; word-break: break-word; }
@media (max-width: 1100px) {
  .vct-workbench { grid-template-columns: 1fr; }
  .summary-grid { grid-template-columns: repeat(2, 1fr); }
}
@media (max-width: 680px) {
  .summary-grid, .form-grid, .pair-grid { grid-template-columns: 1fr; }
  .history-toolbar, .toolbar-actions, .fingerprint-row { align-items: stretch; flex-direction: column; }
}
</style>
