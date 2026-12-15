<script setup lang="ts">
import { Plus, Refresh, Setting } from '@element-plus/icons-vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import { computed, reactive, ref, shallowRef, watch } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import http from '../api/http';
import OpsWorkspace from '../components/operations/OpsWorkspace.vue';
import OpsTable from '../components/operations/OpsTable.vue';
import OpsPagination from '../components/operations/OpsPagination.vue';
import OpsSwitchSelector from '../components/operations/OpsSwitchSelector.vue';
import OpsStatus from '../components/operations/OpsStatus.vue';
import OpsTime from '../components/operations/OpsTime.vue';
import OpsError from '../components/operations/OpsError.vue';
import OpsPortLinks from '../components/operations/OpsPortLinks.vue';
import { activeTask, displayValue, errorText, queryId, readJson, useOpsPermissions, useOpsPolling, useOpsRequest, type OpsColumn, type OpsRow } from '../utils/operations';

const route = useRoute();
const router = useRouter();
const { canConfigure, canOperate } = useOpsPermissions();
const history = useOpsRequest();
const job = useOpsRequest();
const output = useOpsRequest();
const ports = useOpsRequest();
const filterPorts = useOpsRequest();
const readiness = useOpsRequest();
const capabilities = useOpsRequest();
const configuration = useOpsRequest();
const polling = useOpsPolling();
const page = reactive({ current:1,size:20 });
const filter = reactive<{ switchId?:number; devicePortId?:number; jobStatus:string; resultStatus:string; triggerType:string; range?:[string,string] }>({
  jobStatus:'',resultStatus:'',triggerType:''
});
const appliedFilter = shallowRef({ ...filter });
const target = reactive<{ switchId?:number; devicePortId?:number; alertId?:number }>({});
const creating = ref(false);
const configuring = ref(false);
const busy = ref(false);
const formError = ref('');
const configError = ref('');
const linkError = ref('');
const riskConfirmed = ref(false);
const rawVisible = ref(false);
const configSwitchId = ref<number>();
const config = reactive({
  protocol:'SSH', vendorProfile:'', sshPort:22, username:'', password:'', hostKeyFingerprint:'',
  connectTimeoutSeconds:10, commandTimeoutSeconds:45, enabled:true, passwordConfigured:false
});
const detailId = computed(() => queryId(route.query.vctJobId));
const showDetail = computed({
  get:() => route.query.vctJobId != null,
  set:value => { if (!value) openJob(undefined); }
});
const summary = computed(() => history.data.value?.summary);
const detail = computed(() => job.data.value);
const selectedPort = computed<OpsRow | undefined>(() => ports.data.value?.records?.find((row:OpsRow) => row.id === target.devicePortId));
const unavailable = computed(() => {
  if (!target.switchId || !target.devicePortId) return '请选择目标交换机及配置端口';
  if (ports.loading.value || readiness.loading.value) return '正在核对执行条件';
  if (ports.error.value || readiness.error.value) return ports.error.value || readiness.error.value;
  if (!selectedPort.value) return '目标端口不存在或不属于该交换机';
  if (!selectedPort.value.nms_switch_port_id) return '端口未采集或未建立唯一 SNMP 绑定';
  if (selectedPort.value.physical_interface !== true || selectedPort.value.medium_type !== 'COPPER') return '端口尚未确认为物理电口';
  if (!(selectedPort.value.if_name || selectedPort.value.port_no)) return '缺少 CLI 接口名称';
  if (!selectedPort.value.vct_ready || readiness.data.value?.online_status !== 'ONLINE') {
    return readiness.data.value?.last_poll_diagnostic || '端口没有近期有效的 SNMP 观测，请先重新采集';
  }
  if (!readiness.data.value?.credentialEncryptionConfigured) return '服务端未配置 VCT 凭据加密';
  if (!readiness.data.value?.configured || !readiness.data.value?.enabled) return '交换机未启用 CLI 配置';
  if (readiness.data.value?.last_test_status === 'FAILED') {
    return readiness.data.value.last_test_message || 'CLI 连接验证失败，请复核配置';
  }
  return '';
});
const jobStates = [
  {value:'PENDING',label:'等待中'},{value:'RUNNING',label:'执行中'},{value:'COMPLETED',label:'已完成'},
  {value:'FAILED',label:'执行失败'},{value:'UNKNOWN',label:'结果未确认'},{value:'UNSUPPORTED',label:'旧任务 · 不支持'}
];
const outcomes = [
  {value:'NORMAL',label:'正常'},{value:'FAULT',label:'故障'},{value:'UNKNOWN',label:'未知'},
  {value:'UNSUPPORTED',label:'不支持'},{value:'FAILED',label:'执行失败'},{value:'IN_PROGRESS',label:'设备仍在检测'}
];
const triggers = [{value:'MANUAL',label:'手动'},{value:'ALARM_TRIGGERED',label:'告警关联'}];
const columns: OpsColumn[] = [
  {key:'requested_at',label:'提交时间',display:'time',width:167},{key:'switch_name',label:'交换机',width:130},
  {key:'port_name',label:'端口',width:110},{key:'job_status',label:'任务状态',display:'status',width:93},
  {key:'result_status',label:'检测结果',width:94},{key:'cable_length_m',label:'长度',width:80},
  {key:'fault_distance_m',label:'故障距离',width:85},{key:'trigger_type',label:'触发来源',width:91,wide:true},
  {key:'actions',label:'操作',width:90}
];
const pairRows = computed(() => {
  const pairs = readJson(detail.value?.pair_status_json);
  if (!Object.keys(pairs).length) return [];
  const keys = ['A','B','C','D', ...(pairs.overall ? ['overall'] : [])];
  return keys.map(key => {
    const pair = readJson(pairs[key]);
    const state = pair.state || pair.status;
    return {
      name: key === 'overall' ? '整体' : key, state: state === 'OPEN' ? 'OPEN_CIRCUIT' : state,
      length: state === 'NORMAL' ? pair.lengthMeters ?? pair.length_m : null,
      distance: ['OPEN','SHORT','CROSSTALK','BROKEN'].includes(state) ? pair.distance_m ?? pair.lengthMeters : null,
      error:pair.error || pair.message
    };
  });
});

function meters(value:unknown) {
  return value == null || value === '' || !Number.isFinite(Number(value)) ? '—' : value + ' m';
}
function loadHistory(quiet = false) {
  const {range,...filters} = appliedFilter.value;
  return history.run(signal => http.get('/nms-vct/history', {signal,params:{
    ...filters, from:range?.[0],to:range?.[1],...page
  }}).then(response => response.data), false, quiet);
}
function loadJob(quiet = false) {
  return job.run(signal => {
    if (!detailId.value) throw new Error('VCT 任务链接无效');
    return http.get('/nms-vct/jobs/' + detailId.value,{signal}).then(response => response.data);
  }, false, quiet);
}
function loadOutput() {
  if (!detailId.value || !canOperate.value) return;
  rawVisible.value = true;
  void output.run(signal => http.get('/nms-vct/jobs/' + detailId.value + '/output',{signal}).then(response => response.data));
}
async function copyOutput() {
  try {
    await navigator.clipboard.writeText(output.data.value?.output || '');
    ElMessage.success('已复制脱敏输出');
  } catch {
    ElMessage.error('无法访问剪贴板');
  }
}
function loadPorts(id:number | undefined, request:ReturnType<typeof useOpsRequest<OpsRow>>) {
  if (!id) return request.cancel(true);
  return request.run(signal => http.get('/switches/' + id + '/ports',{signal}).then(response => response.data),true);
}
function loadReadiness() {
  if (!target.switchId) return readiness.cancel(true);
  return readiness.run(signal => http.get('/nms-vct/switches/' + target.switchId + '/readiness',{signal}).then(response => response.data), true);
}
function schedule() {
  polling.stop();
  if (!activeTask(detail.value?.status) && !summary.value?.active) return;
  polling.start(async () => {
    if (detailId.value && activeTask(detail.value?.status) && !await loadJob(true)) return 'failed';
    if (!await loadHistory(true)) return 'failed';
    return activeTask(detail.value?.status) || summary.value?.active ? 'continue' : 'stop';
  });
}
async function refresh() {
  polling.stop();
  await Promise.all([loadHistory(), detailId.value ? loadJob() : Promise.resolve()]);
  schedule();
}
function applyFilters() { appliedFilter.value = { ...filter }; page.current = 1; void refresh(); }
function clearFilters() {
  Object.assign(filter,{switchId:undefined,devicePortId:undefined,jobStatus:'',resultStatus:'',triggerType:'',range:undefined});
  if (route.query.switchId || route.query.devicePortId || route.query.alertId) void router.replace({query:{vctJobId:detailId.value}});
  applyFilters();
}
function openJob(id?:number) {
  void router.replace({query:{...route.query,vctJobId:id}});
}
function startCreate(switchId?:number, devicePortId?:number, alertId?:number) {
  if (!canOperate.value) return;
  Object.assign(target,{switchId,devicePortId,alertId});
  riskConfirmed.value = false;
  formError.value = '';
  creating.value = true;
}
function selectTarget(value:number | number[] | undefined) {
  target.switchId = typeof value === 'number' ? value : undefined;
  target.devicePortId = undefined;
  target.alertId = undefined;
  formError.value = '';
}
async function submit() {
  if (!riskConfirmed.value || unavailable.value || !selectedPort.value || busy.value) return;
  const { devicePortId, alertId } = target;
  const switchPortId = selectedPort.value.nms_switch_port_id;
  busy.value = true;
  formError.value = '';
  try {
    const {data} = await http.post(alertId ? '/nms-vct/from-alert/' + alertId : '/nms-vct/manual', null, {params:{
      ...(alertId ? {switchPortId} : {devicePortId}), impactConfirmed:true
    }});
    creating.value = false;
    riskConfirmed.value = false;
    ElMessage.success('检测任务已创建');
    openJob(data.id || data.job_id);
    void refresh();
  } catch (error) { formError.value = errorText(error); }
  finally { busy.value = false; }
}

async function openConfig() {
  if (!target.switchId || !canConfigure.value) return;
  const id = target.switchId;
  configSwitchId.value = id;
  configError.value = '';
  const data = await configuration.run(signal => http.get('/nms-vct/switches/' + id + '/cli-config',{signal}).then(response => response.data),true);
  if (!data || id !== target.switchId) { configError.value = configuration.error.value; return; }
  Object.assign(config,{
    protocol:data.protocol || 'SSH',vendorProfile:data.vendor_profile || '',sshPort:data.ssh_port ?? 22,username:data.username || '',password:'',
    hostKeyFingerprint:data.host_key_fingerprint || '',connectTimeoutSeconds:data.connect_timeout_seconds ?? 10,
    commandTimeoutSeconds:data.command_timeout_seconds ?? 45,enabled:data.enabled !== false,passwordConfigured:!!data.password_configured
  });
  configuring.value = true;
}
function changeProtocol() {
  config.sshPort = config.protocol === 'SSH' ? 22 : 23;
  config.hostKeyFingerprint = '';
  config.password = '';
  config.passwordConfigured = false;
}
async function probeFingerprint() {
  const id = configSwitchId.value;
  if (!id) return;
  busy.value = true;
  configError.value = '';
  try {
    const {data} = await http.post('/nms-vct/switches/' + id + '/probe-host-key',
      {sshPort:config.sshPort,connectTimeoutSeconds:config.connectTimeoutSeconds}, {timeout:65000});
    try {
      await ElMessageBox.confirm('从现场资料或交换机控制台独立核对以下指纹：' + data.hostKeyFingerprint,
        '核对 SSH 主机指纹',{type:'warning',confirmButtonText:'已独立核对',cancelButtonText:'取消'});
    } catch { return; }
    if (config.protocol === 'SSH' && configuring.value && id === configSwitchId.value) config.hostKeyFingerprint = data.hostKeyFingerprint;
  } catch (error) { configError.value = errorText(error); }
  finally { busy.value = false; }
}
async function saveConfig() {
  const id = configSwitchId.value;
  if (!id) return;
  busy.value = true;
  configError.value = '';
  try {
    await http.put('/nms-vct/switches/' + id + '/cli-config',{...config,password:config.password || undefined});
    config.password = '';
    configuring.value = false;
    riskConfirmed.value = false;
    formError.value = '';
    ElMessage.success('CLI 配置已保存');
    void loadReadiness();
  } catch (error) { configError.value = errorText(error); }
  finally { busy.value = false; }
}
async function testConnection() {
  if (!target.switchId) return;
  busy.value = true;
  formError.value = '';
  try {
    await http.post('/nms-vct/switches/' + target.switchId + '/test-connection',null,{timeout:250000});
    ElMessage.success('CLI 只读连接测试通过');
  } catch (error) { formError.value = errorText(error); }
  finally { busy.value = false; riskConfirmed.value = false; void loadReadiness(); }
}
watch(() => route.query.vctJobId, async value => {
  polling.stop();
  job.cancel(true);
  output.cancel(true);
  rawVisible.value = false;
  if (value != null) await loadJob();
  schedule();
}, {immediate:true});
watch(() => [route.query.switchId, route.query.devicePortId, route.query.alertId], () => {
  const switchId = queryId(route.query.switchId);
  const devicePortId = queryId(route.query.devicePortId);
  const alertId = queryId(route.query.alertId);
  const hasContext = !!(route.query.switchId || route.query.devicePortId || route.query.alertId);
  linkError.value = hasContext && (!switchId || route.query.devicePortId && !devicePortId || route.query.alertId && !alertId)
    ? '检测链接中的设备、端口或告警标识无效' : '';
  if (switchId && !linkError.value) {
    Object.assign(filter,{switchId,devicePortId});
    if (!detailId.value) startCreate(switchId,devicePortId,alertId);
  }
  applyFilters();
}, {immediate:true});
watch(page, () => void refresh());
watch(() => filter.switchId, id => void loadPorts(id, filterPorts), {immediate:true});
watch(() => target.switchId, id => { void loadPorts(id,ports); void loadReadiness(); }, {immediate:true});
watch(() => target.devicePortId, () => { riskConfirmed.value = false; });
watch(configuring, open => { if (!open) config.password = ''; });
void capabilities.run(signal => http.get('/nms-vct/capabilities',{signal}).then(response => response.data));
</script>

<template>
  <OpsWorkspace title="VCT 检测" description="查看线缆诊断历史。检测真实电口时，业务连接可能短暂中断。">
    <template #actions>
      <el-button :icon="Refresh" :loading="history.loading.value" @click="refresh">刷新</el-button>
      <el-button v-if="canOperate" type="primary" :icon="Plus" @click="startCreate()">新建检测</el-button>
    </template>
    <el-alert v-if="linkError" type="warning" :title="linkError" :closable="false" />
    <section class="ops-panel">
      <dl class="ops-metrics">
        <div v-for="[label,key] in [['范围内任务','total'],['进行中','active'],['失败 / 未确认','failed'],['检测正常','normal'],['检测故障','fault']]" :key="key">
          <dt>{{ label }}</dt><dd>{{ displayValue(summary?.[key]) }}</dd>
        </div>
      </dl>
    </section>
    <section class="ops-panel">
      <div class="ops-filters">
        <OpsSwitchSelector v-model="filter.switchId" @change="filter.devicePortId=undefined" />
        <el-select v-model="filter.devicePortId" filterable clearable placeholder="配置端口" :disabled="!filter.switchId">
          <el-option v-for="port in filterPorts.data.value?.records || []" :key="port.id" :value="port.id" :label="port.port_name" />
        </el-select>
        <el-select v-model="filter.jobStatus" clearable placeholder="任务状态"><el-option v-for="state in jobStates" :key="state.value" v-bind="state" /></el-select>
        <el-select v-model="filter.resultStatus" clearable placeholder="检测结果"><el-option v-for="result in outcomes" :key="result.value" v-bind="result" /></el-select>
        <el-select v-model="filter.triggerType" clearable placeholder="触发来源"><el-option v-for="trigger in triggers" :key="trigger.value" v-bind="trigger" /></el-select>
        <el-date-picker v-model="filter.range" type="daterange" value-format="YYYY-MM-DD" start-placeholder="提交起日" end-placeholder="提交止日" />
        <el-button type="primary" plain @click="applyFilters">查询</el-button><el-button @click="clearFilters">清空筛选</el-button>
      </div>
      <OpsError :error="history.error.value || filterPorts.error.value" @retry="refresh" />
      <OpsTable fit-viewport name="vct-history" :rows="history.data.value?.records || []" :columns="columns" :loading="history.loading.value">
        <template #port_name="{row}">{{ displayValue(row.port_name || row.if_name || row.port_no) }}</template>
        <template #result_status="{row}"><OpsStatus v-if="row.result_status" :value="row.result_status" /><span v-else>—</span></template>
        <template #cable_length_m="{row}">{{ meters(row.cable_length_m) }}</template>
        <template #fault_distance_m="{row}">{{ meters(row.fault_distance_m) }}</template>
        <template #trigger_type="{row}">{{ triggers.find(item => item.value === row.trigger_type)?.label || row.trigger_type }}</template>
        <template #actions="{row}"><el-button link type="primary" @click="openJob(row.job_id)">详情</el-button></template>
        <OpsPagination v-model:current="page.current" v-model:size="page.size" :total="history.data.value?.total || 0" />
      </OpsTable>
    </section>
    <el-drawer v-model="creating" class="ops-drawer" title="新建 VCT 检测" size="min(640px, 100vw)">
      <el-form label-position="top">
        <el-form-item label="目标交换机"><OpsSwitchSelector :model-value="target.switchId" :disabled="busy" @update:model-value="selectTarget" /></el-form-item>
        <el-form-item label="目标配置端口">
          <el-select v-model="target.devicePortId" filterable clearable :disabled="!target.switchId || busy"
            :loading="ports.loading.value" placeholder="请选择端口">
            <el-option v-for="port in ports.data.value?.records || []" :key="port.id" :value="port.id"
              :label="port.port_name + (port.vct_ready ? '' : ' · 不可检测')" />
          </el-select>
        </el-form-item>
      </el-form>
      <h3>执行条件</h3>
      <p v-if="readiness.data.value?.protocol === 'TELNET'">当前使用 Telnet 明文连接</p>
      <p>{{ unavailable || '目标为已绑定电口，已启用 CLI 配置。' }}</p>
      <p v-if="target.alertId">关联告警 #{{ target.alertId }}。服务端会验证告警与目标端口的关系。</p>
      <div v-if="canConfigure && target.switchId" class="ops-actions">
        <el-button :icon="Setting" :loading="configuration.loading.value" :disabled="busy" @click="openConfig">CLI 配置</el-button>
        <el-button :disabled="!readiness.data.value?.enabled" :loading="busy" @click="testConnection">测试 CLI 连接</el-button>
      </div>
      <OpsError v-if="configError && !configuring" :error="configError" @retry="openConfig" />
      <el-alert v-if="formError && formError !== unavailable" type="error" :title="formError" :closable="false" />
      <el-checkbox v-model="riskConfirmed" :disabled="!!unavailable || busy">
        我确认对 {{ selectedPort?.port_name || '所选端口' }} 执行检测，连接可能短暂中断
      </el-checkbox>
      <template #footer><el-button :disabled="busy" @click="creating=false">取消</el-button>
        <el-button type="primary" :disabled="!!unavailable || !riskConfirmed" :loading="busy" @click="submit">提交检测</el-button></template>
    </el-drawer>
    <el-drawer v-model="configuring" append-to-body class="ops-drawer" title="CLI 配置" size="min(620px, 100vw)">
      <el-form label-position="top">
        <el-form-item label="连接方式">
          <el-radio-group v-model="config.protocol" @change="changeProtocol">
            <el-radio-button value="SSH">SSH</el-radio-button>
            <el-radio-button value="TELNET">Telnet</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-alert v-if="config.protocol === 'TELNET'" type="warning" :closable="false" title="Telnet 明文传输账号、密码和命令，无法校验主机身份。仅限隔离管理网，切换协议须重新输入密码。" />
        <el-form-item label="厂商适配器"><el-select v-model="config.vendorProfile">
          <el-option v-for="profile in capabilities.data.value?.profiles || []" :key="profile.value" v-bind="profile" />
        </el-select></el-form-item>
        <div class="ops-filters">
          <el-form-item label="连接端口"><el-input-number v-model="config.sshPort" :min="1" :max="65535" /></el-form-item>
          <el-form-item label="连接超时（秒）"><el-input-number v-model="config.connectTimeoutSeconds" :min="3" :max="60" /></el-form-item>
          <el-form-item label="命令超时（秒）"><el-input-number v-model="config.commandTimeoutSeconds" :min="10" :max="180" /></el-form-item>
        </div>
        <el-form-item label="用户名"><el-input v-model="config.username" autocomplete="off" /></el-form-item>
        <el-form-item label="密码"><el-input v-model="config.password" type="password" autocomplete="new-password"
          :placeholder="config.passwordConfigured ? '留空保留已保存密码' : '首次配置需要填写'" /></el-form-item>
        <el-form-item v-if="config.protocol === 'SSH'" label="SSH 主机指纹"><el-input v-model="config.hostKeyFingerprint" placeholder="SHA256:…" />
          <el-button :disabled="busy" @click="probeFingerprint">探测并核对指纹</el-button></el-form-item>
        <el-form-item label="启用 CLI"><el-switch v-model="config.enabled" /></el-form-item>
      </el-form>
      <el-alert v-if="configError" type="error" :title="configError" :closable="false" />
      <template #footer>
        <el-button @click="configuring=false">取消</el-button>
        <el-button type="primary" :loading="busy" :disabled="!capabilities.data.value?.credentialEncryptionConfigured" @click="saveConfig">保存配置</el-button>
      </template>
    </el-drawer>
    <el-drawer v-model="showDetail" class="ops-drawer" :title="detail?.job_no || '检测任务详情'" size="min(780px,100vw)">
      <OpsError :error="job.error.value" @retry="refresh" />
      <template v-if="detail">
        <div class="ops-actions"><OpsStatus :value="detail.status" /><span>{{ detail.error_message || detail.message }}</span></div>
        <el-progress v-if="activeTask(detail.status)" :percentage="100" :indeterminate="true" :show-text="false" :duration="2" />
        <dl class="ops-detail">
          <div><dt>目标交换机 / 端口</dt><dd>{{ displayValue(detail.switch_name) }} / {{ displayValue(detail.port_name || detail.if_name) }}</dd></div>
          <div><dt>独立检测结果</dt><dd><OpsStatus v-if="detail.result_status" :value="detail.result_status" /><span v-else>—</span></dd></div>
          <div><dt>提交时间 / 操作人</dt><dd><OpsTime :value="detail.requested_at" /> · {{ displayValue(detail.requested_by) }}</dd></div>
          <div><dt>开始 / 结束</dt><dd><OpsTime :value="detail.started_at" /> / <OpsTime :value="detail.finished_at" /></dd></div>
          <div><dt>估计线缆长度</dt><dd>{{ meters(detail.cable_length_m) }}</dd></div>
          <div><dt>故障距离</dt><dd>{{ meters(detail.fault_distance_m) }}</dd></div>
        </dl>
        <h3>线对结果</h3>
        <el-table :data="pairRows" empty-text="设备未返回可显示的线对结果">
          <el-table-column label="线对" prop="name" width="75" />
          <el-table-column label="状态" min-width="100"><template #default="{row}"><OpsStatus v-if="row.state" :value="row.state" /><span v-else>—</span></template></el-table-column>
          <el-table-column label="长度" min-width="95"><template #default="{row}">{{ meters(row.length) }}</template></el-table-column>
          <el-table-column label="故障距离" min-width="100"><template #default="{row}">{{ meters(row.distance) }}</template></el-table-column>
          <el-table-column label="说明" min-width="120"><template #default="{row}">{{ displayValue(row.error) }}</template></el-table-column>
        </el-table>
        <h3>业务关联</h3>
        <OpsPortLinks :switch-id="detail.switch_id || undefined" :device-port-id="detail.device_port_id || undefined" />
        <div class="ops-evidence">
          <router-link v-if="detail.switch_id" :to="{path:'/nms/switch-ops',query:{switchId:detail.switch_id,devicePortId:detail.device_port_id || undefined}}">查看交换机</router-link>
          <router-link v-if="detail.trigger_alert_id" :to="{path:'/phase2/alerts',query:{alertId:detail.trigger_alert_id}}">关联告警</router-link>
          <router-link v-if="detail.trigger_work_order_id" :to="{path:'/phase3/work-orders',query:{workOrderId:detail.trigger_work_order_id}}">关联工单</router-link>
          <el-button v-if="canOperate && detail.device_port_id && !activeTask(detail.status)" link type="primary"
            @click="startCreate(detail.switch_id,detail.device_port_id,detail.trigger_alert_id || undefined)">人工重测</el-button>
          <el-button v-if="canOperate && !activeTask(detail.status)" link type="primary" @click="loadOutput">查看脱敏输出</el-button>
        </div>
        <OpsError :error="output.error.value" @retry="loadOutput" />
        <el-button v-if="rawVisible && output.data.value?.output" link type="primary" @click="copyOutput">复制脱敏输出</el-button>
        <pre v-if="rawVisible" class="ops-wrap">{{ output.data.value?.output || (output.loading.value ? '正在读取…' : '暂无可展示的输出') }}</pre>
      </template>
    </el-drawer>
  </OpsWorkspace>
</template>
