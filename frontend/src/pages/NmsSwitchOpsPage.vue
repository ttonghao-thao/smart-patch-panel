<script setup lang="ts">
import { Cpu, Refresh, Search, Tools } from '@element-plus/icons-vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import { computed, onMounted, reactive, ref } from 'vue';
import http from '../api/http';
import { useAuthStore } from '../stores/auth';

type Row = Record<string, any>;

const auth = useAuthStore();
const canOperate = computed(() => ['SUPER_ADMIN', 'ADMIN', 'OPERATOR'].includes(String(auth.user?.role || '').toUpperCase()));
const loading = ref(false);
const detailLoading = ref(false);
const switches = ref<Row[]>([]);
const ports = ref<Row[]>([]);
const macRows = ref<Row[]>([]);
const portSummary = ref({ configured: 0, collected: 0, bound: 0, unmatched: 0 });
const selectedSwitch = ref<Row>();
const query = reactive({ keyword: '' });

const upPorts = computed(() => ports.value.filter((port) => String(port.oper_status || '').toUpperCase() === 'UP').length);
const macPortCount = computed(() => new Set(macRows.value.map((row) => row.switch_port_id || row.if_name || row.port_no).filter(Boolean)).size);

function statusTag(status: string) {
  const value = String(status || '').toUpperCase();
  if (['ONLINE', 'UP', 'ACTIVE', 'NORMAL'].includes(value)) {
    return 'success';
  }
  if (['OFFLINE', 'DOWN', 'FAILED', 'ERROR'].includes(value)) {
    return 'danger';
  }
  return 'warning';
}

function portLabel(row: Row) {
  return row.port_name || row.if_name || row.port_no || `端口 ${row.port_id ?? '-'}`;
}

async function loadSwitches() {
  loading.value = true;
  try {
    const { data } = await http.get('/switches', { params: { current: 1, size: 100, keyword: query.keyword || undefined } });
    switches.value = data.records || [];
    if (!switches.value.some((row: Row) => row.id === selectedSwitch.value?.id)) {
      selectedSwitch.value = switches.value[0];
    }
    await loadSwitchDetail();
  } finally {
    loading.value = false;
  }
}

async function selectSwitch(row: Row) {
  selectedSwitch.value = row;
  await loadSwitchDetail();
}

async function loadSwitchDetail() {
  if (!selectedSwitch.value?.id) {
    ports.value = [];
    macRows.value = [];
    portSummary.value = { configured: 0, collected: 0, bound: 0, unmatched: 0 };
    return;
  }
  detailLoading.value = true;
  try {
    const [portResponse, macResponse] = await Promise.all([
      http.get(`/switches/${selectedSwitch.value.id}/ports`),
      http.get(`/switches/${selectedSwitch.value.id}/mac-table`, { params: { limit: 200 } })
    ]);
    ports.value = portResponse.data.records || [];
    macRows.value = macResponse.data.records || [];
    portSummary.value = {
      configured: Number(portResponse.data.configuredPortCount || ports.value.length),
      collected: Number(portResponse.data.collectedInterfaceCount || 0),
      bound: Number(portResponse.data.boundPortCount || 0),
      unmatched: Number(portResponse.data.unmatchedInterfaceCount || 0)
    };
  } finally {
    detailLoading.value = false;
  }
}

async function pollSwitch(row: Row) {
  const { data } = await http.post(`/switches/${row.id}/poll`);
  ElMessage.success(`SNMP 采集完成：接口 ${data.interfaces ?? data.ports}，已绑定 ${data.boundPorts ?? 0}，MAC ${data.macs}`);
  selectedSwitch.value = row;
  await loadSwitchDetail();
}

async function discoverSwitch(row: Row) {
  const { data } = await http.post(`/switches/${row.id}/discover`);
  ElMessage.success(`发现完成：${data.status}`);
  selectedSwitch.value = row;
  await loadSwitchDetail();
}

async function runVct(row: Row) {
  if (!row.vct_ready || !row.nms_switch_port_id) {
    ElMessage.warning('该端口尚未采集、未唯一绑定或未确认是电口');
    return;
  }
  await ElMessageBox.confirm(
    `即将对 ${portLabel(row)} 执行真实 VCT，检测可能使该端口短暂掉线。是否继续？`,
    '确认执行 VCT',
    { type: 'warning', confirmButtonText: '创建检测任务', cancelButtonText: '取消' }
  );
  const { data } = await http.post(`/switch-ports/${row.nms_switch_port_id}/vct-test`, null, { params: { impactConfirmed: true } });
  ElMessage.success(`VCT 任务已创建：${data.job_no || data.id}，请前往 VCT 检测页查看结果`);
}

onMounted(loadSwitches);
</script>

<template>
  <section class="page-block switch-ops" v-loading="loading">
    <div class="page-toolbar switch-ops-toolbar">
      <div>
        <p class="switch-ops-hint">选择交换机后，同时查看该设备的端口状态和 MAC 地址表。</p>
      </div>
      <div class="toolbar-actions">
        <el-input v-model="query.keyword" class="switch-search" placeholder="搜索编码 / 名称 / IP" clearable @keyup.enter="loadSwitches">
          <template #prefix>
            <el-icon><Search /></el-icon>
          </template>
        </el-input>
        <el-button type="primary" :icon="Refresh" @click="loadSwitches">刷新</el-button>
      </div>
    </div>

    <div class="switch-ops-layout">
      <aside class="switch-list-panel">
        <div class="panel-heading">
          <div>
            <span class="panel-eyebrow">设备清单</span>
            <div class="switch-section-title">交换机</div>
          </div>
          <el-tag type="info" effect="plain">{{ switches.length }} 台</el-tag>
        </div>
        <div class="switch-list" role="list" aria-label="交换机列表">
          <div
            v-for="row in switches"
            :key="row.id"
            class="switch-list__item"
            :class="{ 'is-selected': selectedSwitch?.id === row.id }"
            role="listitem"
            tabindex="0"
            @click="selectSwitch(row)"
            @keydown.enter="selectSwitch(row)"
          >
            <div class="switch-list__topline">
              <strong>{{ row.switch_name || row.switch_code }}</strong>
              <el-tag size="small" :type="statusTag(row.online_status)">{{ row.online_status || 'UNKNOWN' }}</el-tag>
            </div>
            <div class="switch-list__meta">{{ row.switch_code }} · {{ row.mgmt_ip }}</div>
            <div class="switch-list__footer">
              <span>最后采集 {{ row.last_poll_time || '暂无' }}</span>
              <div v-if="canOperate" class="switch-list__actions">
                <el-button text size="small" :icon="Search" @click.stop="discoverSwitch(row)">发现</el-button>
                <el-button text size="small" type="primary" :icon="Cpu" @click.stop="pollSwitch(row)">采集</el-button>
              </div>
            </div>
          </div>
          <el-empty v-if="!switches.length" description="暂无交换机" />
        </div>
      </aside>

      <section class="switch-detail-panel" v-loading="detailLoading">
        <template v-if="selectedSwitch">
          <header class="switch-detail-header">
            <div>
              <span class="panel-eyebrow">当前交换机</span>
              <div class="switch-detail-title">
                <div class="switch-section-title switch-section-title--large">{{ selectedSwitch.switch_name || selectedSwitch.switch_code }}</div>
                <el-tag :type="statusTag(selectedSwitch.online_status)">{{ selectedSwitch.online_status || 'UNKNOWN' }}</el-tag>
              </div>
              <p>{{ selectedSwitch.switch_code }} · {{ selectedSwitch.mgmt_ip }} · SNMP {{ selectedSwitch.snmp_version || '-' }}</p>
            </div>
            <div class="switch-detail-actions" v-if="canOperate">
              <el-button :icon="Search" @click="discoverSwitch(selectedSwitch)">重新发现</el-button>
              <el-button type="primary" :icon="Cpu" @click="pollSwitch(selectedSwitch)">立即采集</el-button>
            </div>
          </header>

          <div class="switch-summary-grid">
            <article class="switch-summary-card">
              <span>配置端口</span>
              <strong>{{ portSummary.configured }}</strong>
            </article>
            <article class="switch-summary-card is-success">
              <span>运行中端口</span>
              <strong>{{ upPorts }}</strong>
            </article>
            <article class="switch-summary-card">
              <span>已采集 / 已绑定</span>
              <strong>{{ portSummary.collected }} / {{ portSummary.bound }}</strong>
            </article>
            <article class="switch-summary-card">
              <span>MAC 记录 / 活跃端口</span>
              <strong>{{ macRows.length }} / {{ macPortCount }}</strong>
            </article>
          </div>

          <div class="switch-data-grid">
            <section class="switch-table-card">
              <div class="table-card-heading">
                <div>
                  <span class="panel-eyebrow">实时采集</span>
                  <div class="table-card-title">端口状态</div>
                </div>
                <span class="table-card-count">配置 {{ portSummary.configured }} · 未匹配接口 {{ portSummary.unmatched }}</span>
              </div>
              <el-table :data="ports" border stripe table-layout="fixed" max-height="560">
                <el-table-column prop="if_index" label="ifIndex" width="82" />
                <el-table-column label="端口" min-width="120">
                  <template #default="{ row }">{{ portLabel(row) }}</template>
                </el-table-column>
                <el-table-column label="采集接口" min-width="130">
                  <template #default="{ row }">{{ row.if_name || row.if_descr || '未采集' }}</template>
                </el-table-column>
                <el-table-column prop="if_descr" label="描述" min-width="150" show-overflow-tooltip />
                <el-table-column prop="admin_status" label="管理" width="82">
                  <template #default="{ row }">
                    <el-tag size="small" :type="statusTag(row.admin_status)">{{ row.admin_status || 'UNKNOWN' }}</el-tag>
                  </template>
                </el-table-column>
                <el-table-column prop="oper_status" label="运行" width="82">
                  <template #default="{ row }">
                    <el-tag size="small" :type="statusTag(row.oper_status)">{{ row.oper_status || 'UNKNOWN' }}</el-tag>
                  </template>
                </el-table-column>
                <el-table-column prop="speed_mbps" label="速率" width="82">
                  <template #default="{ row }">{{ row.speed_mbps ? `${row.speed_mbps}M` : '-' }}</template>
                </el-table-column>
                <el-table-column prop="mac_count" label="MAC" width="72" />
                <el-table-column v-if="canOperate" label="检测" width="78" fixed="right">
                  <template #default="{ row }">
                    <el-tooltip :content="row.vct_ready ? '执行真实 VCT' : '未采集、未唯一绑定或不是已确认电口'">
                      <span><el-button text size="small" :icon="Tools" :disabled="!row.vct_ready" @click="runVct(row)">VCT</el-button></span>
                    </el-tooltip>
                  </template>
                </el-table-column>
              </el-table>
              <el-empty v-if="!ports.length" :image-size="64" description="暂无端口状态数据" />
            </section>

            <section class="switch-table-card">
              <div class="table-card-heading">
                <div>
                  <span class="panel-eyebrow">SNMP 快照</span>
                  <div class="table-card-title">MAC 地址表</div>
                </div>
                <span class="table-card-count">{{ macRows.length }} 条记录</span>
              </div>
              <el-table :data="macRows" border stripe table-layout="fixed" max-height="560">
                <el-table-column prop="snapshot_time" label="采集时间" min-width="145" show-overflow-tooltip />
                <el-table-column label="端口" min-width="110">
                  <template #default="{ row }">{{ row.if_name || row.port_no || '-' }}</template>
                </el-table-column>
                <el-table-column prop="mac_address" label="MAC 地址" min-width="150" />
                <el-table-column prop="vlan_id" label="VLAN" width="72" />
                <el-table-column prop="source" label="来源" width="78" />
              </el-table>
              <el-empty v-if="!macRows.length" :image-size="64" description="暂无 MAC 地址记录" />
            </section>
          </div>
        </template>
        <el-empty v-else description="请先选择交换机" />
      </section>
    </div>
  </section>
</template>

<style scoped>
.switch-ops {
  display: grid;
  gap: 18px;
}

.switch-ops-toolbar {
  align-items: flex-end;
  margin-bottom: 0;
}

.switch-ops-hint {
  margin: 0;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}

.switch-search {
  width: min(300px, 42vw);
}

.switch-ops-layout {
  display: grid;
  grid-template-columns: minmax(235px, 280px) minmax(0, 1fr);
  gap: 18px;
  min-width: 0;
}

.switch-list-panel,
.switch-detail-panel,
.switch-table-card {
  min-width: 0;
  border: 1px solid #e3e8f0;
  border-radius: 10px;
  background: #fbfcfe;
}

.switch-list-panel {
  align-self: start;
  padding: 14px;
}

.panel-heading,
.switch-detail-header,
.table-card-heading,
.switch-list__topline,
.switch-list__footer,
.switch-detail-title {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}

.switch-section-title,
.table-card-title {
  margin: 2px 0 0;
  color: #172033;
}

.switch-section-title {
  font-size: 17px;
  font-weight: 700;
}

.panel-eyebrow {
  color: #8a97aa;
  font-size: 11px;
  letter-spacing: 0.08em;
  text-transform: uppercase;
}

.switch-list {
  display: grid;
  gap: 8px;
  max-height: 650px;
  margin-top: 14px;
  overflow-y: auto;
}

.switch-list__item {
  padding: 12px;
  border: 1px solid #e2e8f1;
  border-radius: 8px;
  background: #ffffff;
  cursor: pointer;
  transition: border-color 0.2s, box-shadow 0.2s, transform 0.2s;
}

.switch-list__item:hover,
.switch-list__item:focus-visible,
.switch-list__item.is-selected {
  border-color: #79a6f8;
  box-shadow: 0 5px 14px rgba(47, 111, 237, 0.12);
  outline: none;
  transform: translateY(-1px);
}

.switch-list__topline {
  align-items: flex-start;
}

.switch-list__topline strong {
  overflow: hidden;
  color: #172033;
  font-size: 14px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.switch-list__meta,
.switch-list__footer {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}

.switch-list__meta {
  margin-top: 7px;
}

.switch-list__footer {
  align-items: flex-end;
  margin-top: 10px;
}

.switch-list__actions {
  display: flex;
  flex: 0 0 auto;
  gap: 2px;
}

.switch-detail-panel {
  padding: 18px;
  background: #ffffff;
}

.switch-detail-header {
  align-items: flex-start;
  padding-bottom: 16px;
  border-bottom: 1px solid #edf0f5;
}

.switch-detail-title {
  justify-content: flex-start;
  margin-top: 2px;
}

.switch-section-title--large {
  font-size: 20px;
}

.switch-detail-header p {
  margin: 6px 0 0;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}

.switch-detail-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.switch-summary-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 10px;
  margin: 16px 0;
}

.switch-summary-card {
  padding: 12px 14px;
  border: 1px solid #e6ebf2;
  border-radius: 8px;
  background: #f8faff;
}

.switch-summary-card span,
.switch-summary-card strong {
  display: block;
}

.switch-summary-card span {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}

.switch-summary-card strong {
  margin-top: 5px;
  color: #172033;
  font-size: 22px;
}

.switch-summary-card.is-success strong {
  color: var(--el-color-success);
}

.switch-data-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 14px;
}

.switch-table-card {
  overflow: hidden;
}

.table-card-heading {
  align-items: flex-end;
  padding: 14px 14px 11px;
}

.table-card-title {
  font-size: 16px;
  font-weight: 700;
}

.table-card-count {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}

.switch-table-card :deep(.el-table) {
  border-left: 0;
  border-right: 0;
}

@media (max-width: 1250px) {
  .switch-ops-layout,
  .switch-data-grid {
    grid-template-columns: 1fr;
  }

  .switch-list {
    max-height: 260px;
  }
}

@media (max-width: 720px) {
  .switch-ops-toolbar {
    align-items: stretch;
    flex-direction: column;
  }

  .toolbar-actions,
  .switch-search {
    width: 100%;
  }

  .switch-summary-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .switch-detail-header {
    flex-direction: column;
  }
}
</style>
