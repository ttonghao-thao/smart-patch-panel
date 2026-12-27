<script setup lang="ts">
import MenuLink from '../components/MenuLink.vue';
import MibEvidence from '../components/MibEvidence.vue'
import AccessDevices from '../components/AccessDevices.vue';
import LinkHealth from '../components/operations/LinkHealth.vue';
import { Plus, Refresh, Search } from '@element-plus/icons-vue';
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
import { displayValue, errorText, queryId, readJson, useOpsPermissions, useOpsRequest, type OpsColumn, type OpsRow } from '../utils/operations';

const route = useRoute();
const router = useRouter();
const { canOperate } = useOpsPermissions();
const dashboard = useOpsRequest();
const events = useOpsRequest();
const event = useOpsRequest();
const terminal = useOpsRequest();
const track = useOpsRequest();
const policies = useOpsRequest();
const policyPorts = useOpsRequest();
const filterPorts = useOpsRequest();
const busy = ref(false);
const formError = ref('');
const tab = ref('events');
const filters = reactive<{ mac:string; eventType:string; status:string; switchId?:number; devicePortId?:number; range?:[string,string] }>({
  mac:'', eventType:'', status:''
});
const eventPage = reactive({ current:1, size:20 });
const terminalPage = reactive({ current:1, size:20 });
const trackPage = reactive({ current:1, size:20 });
const policyPage = reactive({ current:1, size:20 });
const policyFilters = reactive<{ deviceId?:number; role:string; status:string }>({ role:'', status:'' });
const appliedEvents = shallowRef({ ...filters });
const appliedPolicies = shallowRef({ ...policyFilters });
const ipQuery=ref('')
const terminalInput = ref('');
const terminalMac = ref('');
const editing = ref(false);
const editId = ref<number>();
const locationDetail = ref<OpsRow>();
const locationVisible = ref(false);
const form = reactive({
  deviceId: undefined as number | undefined, devicePortId: undefined as number | undefined, policyName:'',
  portRole:'NORMAL_TERMINAL', macPolicy:'STRICT_SINGLE', macLimit:1, lostGraceSeconds:180,
  important:false, baselineMbps:0, flappingWindowSeconds:300, flappingThreshold:5
});
const eventNames: Record<string,string> = {
  MAC_NEW:'新增 MAC', MAC_LOST:'基线 MAC 丢失', MAC_CHANGE:'基线变更', MAC_MOVED:'位置变化',
  MAC_DRIFT:'多端口漂移', MAC_FLAPPING:'震荡', MAC_OVER_LIMIT:'MAC 超限'
};
const roleNames: Record<string,string> = { NORMAL_TERMINAL:'普通终端', AP_BRIDGE:'AP / 桥接', UPLINK:'上联', PRINTER:'打印机', CAMERA:'摄像头', ACCESS_CONTROL:'门禁', IP_PHONE:'IP 电话', AP_TUNNEL:'AP 隧道', DOWNSTREAM:'下级交换机', VIRTUAL:'虚拟化服务器', RESERVED:'预留端口', UNKNOWN:'未知用途 · 观察' };
const policyNames: Record<string,string> = { STRICT_SINGLE:'严格单 MAC', AP_BRIDGE:'AP / 桥接', MULTI_LIMIT:'多设备数量限制' };
const eventId = computed(() => queryId(route.query.eventId));
const eventVisible = computed({
  get: () => route.query.eventId != null,
  set: value => { if (!value) openEvent(undefined); }
});
const currentEvent = computed(() => event.data.value);
const evidence = computed(() => readJson(currentEvent.value?.detail_json));
const summary = computed(() => dashboard.data.value);
const stale = computed(() => {
  const time = summary.value?.latestCollectionAt;
  return time && Date.now() - Date.parse(time) > 30 * 60 * 1000;
});

const eventColumns: OpsColumn[] = [
  {key:'event_time',label:'事件时间',display:'time',width:169},{key:'event_type',label:'事件类型',width:115},
  {key:'mac_address',label:'MAC 地址',width:152},{key:'switch_name',label:'交换机',width:130},
  {key:'port_name',label:'端口',width:112},{key:'info_point_code',label:'信息点',width:108},
  {key:'status',label:'状态',display:'status',width:89},{key:'actions',label:'操作',width:90}
];
const terminalColumns: OpsColumn[] = [
  {key:'switch_mgmt_ip',label:'管理 IP',width:135},{key:'endpoint_ips',label:'终端 IP（观测）',width:190},
  {key:'network_scope',label:'网络域',width:116},{key:'vlan_candidates',label:'候选 VLAN',width:110},
  {key:'fdb_status',label:'FDB 状态码',width:108},

  {key:'switch_name',label:'交换机',width:154},{key:'port_name',label:'配置端口',width:118},
  {key:'if_name',label:'SNMP 接口',width:126},{key:'vlan_id',label:'VLAN',width:75},
  {key:'snapshot_time',label:'最近观测',display:'time',width:169},{key:'current_observation',label:'观测时效',width:114},
  {key:'actions',label:'操作',width:100}
];
const policyColumns: OpsColumn[] = [
  {key:'switch_name',label:'交换机',width:126},{key:'port_name',label:'配置端口',width:110},
  {key:'port_role',label:'角色',width:92},{key:'mac_policy',label:'策略',width:112},{key:'mac_limit',label:'MAC 上限',width:87},
  {key:'lost_grace_seconds',label:'丢失宽限',width:90},{key:'flapping_window_seconds',label:'震荡窗口 / 阈值',width:127},
  {key:'status',label:'状态',display:'status',width:80},{key:'actions',label:'操作',width:114}
];

function loadDashboard() {
  return dashboard.run(signal => http.get('/nms-mac/dashboard', {signal}).then(response => response.data));
}
function loadEvents() {
  const { range, ...values } = appliedEvents.value;
  return events.run(signal => http.get('/nms-mac/timeline', { signal, params:{
    ...values, from:range?.[0], to:range?.[1], ...eventPage
  } }).then(response => response.data));
}
function loadEvent() {
  return event.run(signal => {
    if (!eventId.value) throw new Error('事件链接中的标识无效');
    return http.get('/nms-mac/events/' + eventId.value, {signal}).then(response => response.data);
  }, true);
}
function loadTerminal() {
  if (!terminalMac.value) return Promise.resolve();
  return terminal.run(signal => http.get('/nms-mac/terminal', {
    signal, params:{mac:terminalMac.value,...terminalPage}
  }).then(response => response.data));
}
function loadTrack() {
  if (!terminalMac.value) return Promise.resolve();
  return track.run(signal => http.get('/nms-mac/timeline', {
    signal, params:{mac:terminalMac.value,...trackPage}
  }).then(response => response.data));
}
function loadPolicies() {
  return policies.run(signal => http.get('/nms-mac/policies', {signal,params:{...appliedPolicies.value,...policyPage}}).then(response => response.data));
}
function getPorts(asset:boolean, id:number | undefined, request:ReturnType<typeof useOpsRequest<OpsRow>>) {
  if (!id) return request.cancel(true);
  const path = asset ? '/switches/assets/' : '/switches/';
  void request.run(signal => http.get(path + id + '/ports', {signal}).then(response => response.data), true);
}
function refresh() {
  void loadDashboard();
  if (tab.value === 'events') void loadEvents();
  if (tab.value === 'terminal') { void loadTerminal(); void loadTrack(); }
  if (tab.value === 'policies') void loadPolicies();
}
function applyEvents() {
  appliedEvents.value = { ...filters };
  eventPage.current = 1;
  void loadEvents();
}
function applyPolicies() {
  appliedPolicies.value = { ...policyFilters };
  policyPage.current = 1;
  void loadPolicies();
}
function clearPolicies() {
  Object.assign(policyFilters, { deviceId: undefined, role: '', status: '' });
  applyPolicies();
}
function clearEvents() {
  Object.assign(filters, {mac:'',eventType:'',status:'',switchId:undefined,devicePortId:undefined,range:undefined});
  applyEvents();
}
function openEvent(id?:number) {
  void router.replace({query:{...route.query,eventId:id}});
}
function openTerminal(mac:string) {
  if(mac.includes('::') || mac.split(':').length>6 || /^([0-9]{1,3}\.){3}[0-9]{1,3}$/.test(mac.trim())) {
    ipQuery.value=mac.trim()
    return
  }
  ipQuery.value=''
  const normalized = mac.trim().replace(/[:.\-]/g, '').toUpperCase();
  if (!/^[0-9A-F]{12}$/.test(normalized)) { ElMessage.warning('请输入完整的 MAC 地址'); return; }
  tab.value = 'terminal';
  terminalInput.value = mac;
  void router.replace({query:{mac}});
  if (terminalMac.value === mac) { terminalPage.current = 1; trackPage.current = 1; void loadTerminal(); void loadTrack(); }
}
function editPolicy(row?:OpsRow) {
  editId.value = row?.id;
  formError.value = '';
  Object.assign(form,{
    deviceId:row?.device_id, devicePortId:row?.device_port_id, policyName:row?.policy_name || '',
    portRole:row?.port_role || 'NORMAL_TERMINAL', macPolicy:row?.mac_policy || 'STRICT_SINGLE',
    macLimit:row?.mac_limit ?? 1, lostGraceSeconds:row?.lost_grace_seconds ?? 180,
    important:!!row?.important, baselineMbps:row?.baseline_mbps ?? 0, flappingWindowSeconds:row?.flapping_window_seconds ?? 300, flappingThreshold:row?.flapping_threshold ?? 5
  });
  editing.value = true;
}
async function analyze() {
  busy.value = true;
  try {
    const {data} = await http.post('/nms-mac/analyze', null, {timeout:120_000});
    ElMessage.success('分析完成 · 新增事件 ' + data.events + ' 条');
    refresh();
  } catch (error) {
    ElMessage.error(errorText(error));
  } finally { busy.value = false; }
}
async function closeEvent() {
  const id = eventId.value;
  if (!id) return;
  try {
    await ElMessageBox.confirm('关闭后将保留事件证据及操作人。设备状态仍以最新采集为准。', '关闭 MAC 事件', {type:'warning'});
  } catch { return; }
  busy.value = true;
  try {
    await http.post('/nms-mac/events/' + id + '/close');
    ElMessage.success('事件已关闭');
    if (id === eventId.value) void loadEvent();
    refresh();
  } catch (error) { ElMessage.error(errorText(error)); }
  finally { busy.value = false; }
}
async function savePolicy() {
  busy.value = true;
  formError.value = '';
  try {
    await http.post('/nms-mac/policies', form);
    editing.value = false;
    ElMessage.success('端口策略已保存');
    void loadPolicies();
  } catch (error) { formError.value = errorText(error); }
  finally { busy.value = false; }
}
async function setPolicyStatus(row:OpsRow) {
  busy.value = true;
  try {
    await http.post('/nms-mac/policies/' + row.id + '/status', { status:row.status === 'ACTIVE' ? 'INACTIVE' : 'ACTIVE' });
    void loadPolicies();
  } catch (error) { ElMessage.error(errorText(error)); }
  finally { busy.value = false; }
}
function selectPolicyDevice(value:number | number[] | undefined) {
  form.deviceId = typeof value === 'number' ? value : undefined;
  form.devicePortId = undefined;
}
function showLocation(row:OpsRow) {
  locationDetail.value = row;
  locationVisible.value = true;
}
watch(() => route.query.eventId, value => { if (value != null) void loadEvent(); else event.cancel(true); }, {immediate:true});
watch(() => route.query.mac, value => {
  if (typeof value !== 'string' || !value) return;
  tab.value = 'terminal';
  ipQuery.value=''
  terminalMac.value = value;
  terminalInput.value = value;
  terminalPage.current = 1;
  trackPage.current = 1;
  terminal.cancel(true);
  track.cancel(true);
  void loadTerminal();
  void loadTrack();
}, {immediate:true});
watch(eventPage, loadEvents);
watch(terminalPage, loadTerminal);
watch(trackPage, loadTrack);
watch(policyPage, loadPolicies);
watch(() => filters.switchId, id => getPorts(false,id,filterPorts));
watch(() => form.deviceId, id => getPorts(true,id,policyPorts));
watch(tab, value => {
  if (value === 'policies') void loadPolicies();
  if (value === 'events') void loadEvents();
});
void loadDashboard();
if (tab.value === 'events') void loadEvents();
</script>

<template>
  <OpsWorkspace title="MAC 监控" description="查看异常事件、MAC 观测轨迹和配置端口策略。">
    <template #actions>
      <AccessDevices history-only />
      <el-button :icon="Refresh" :loading="dashboard.loading.value" @click="refresh">刷新数据</el-button>
      <el-button v-if="canOperate" type="primary" :icon="Search" :loading="busy" @click="analyze">立即分析</el-button>
    </template>
    <section class="ops-panel">
      <OpsError :error="dashboard.error.value" @retry="loadDashboard" />
      <dl class="ops-metrics">
        <div v-for="[label,key] in [['近 30 分钟活跃 MAC','activeMacs'],['待处理事件','openEvents'],['漂移 / 震荡','driftEvents'],['超限','overLimitEvents'],['监控交换机','monitoredSwitches'],['基线端口','baselinePorts']]" :key="key">
          <dt>{{ label }}</dt><dd>{{ displayValue(summary?.[key]) }}</dd>
        </div>
      </dl>
      <div class="ops-evidence ops-muted">
        <span>近 30 分钟有成功采集的监控交换机 {{ displayValue(summary?.onlineSwitches) }} / {{ displayValue(summary?.monitoredSwitches) }}</span>
        <span>最近成功采集 <OpsTime :value="summary?.latestCollectionAt" /></span>
        <span>最近分析 <OpsTime :value="summary?.latestAnalysisAt" /></span>
        <OpsStatus v-if="stale" value="STALE" />
      </div>
    </section>
    <section class="ops-panel">
      <el-tabs v-model="tab">
        <el-tab-pane name="events" label="异常事件" /><el-tab-pane name="terminal" label="终端查询" /><el-tab-pane name="policies" label="端口策略" />
      </el-tabs>
      <template v-if="tab === 'events'">
        <div class="ops-filters">
          <OpsSwitchSelector v-model="filters.switchId" @change="filters.devicePortId = undefined" />
          <el-select v-model="filters.devicePortId" placeholder="配置端口" filterable clearable :disabled="!filters.switchId">
            <el-option v-for="port in filterPorts.data.value?.records || []" :key="port.id" :value="port.id" :label="port.port_name" />
          </el-select>
          <el-input v-model="filters.mac" clearable placeholder="MAC 地址" @keyup.enter="applyEvents" />
          <el-select v-model="filters.eventType" placeholder="事件类型" clearable><el-option v-for="(label,key) in eventNames" :key="key" :label="label" :value="key" /></el-select>
          <el-select v-model="filters.status" placeholder="事件状态" clearable>
            <el-option label="待处理" value="OPEN" /><el-option label="已关闭" value="CLOSED" /><el-option label="已恢复" value="RECOVERED" />
          </el-select>
          <el-date-picker v-model="filters.range" type="daterange" value-format="YYYY-MM-DD" start-placeholder="事件起日" end-placeholder="事件止日" />
          <el-button type="primary" plain @click="applyEvents">查询</el-button><el-button @click="clearEvents">清空筛选</el-button>
        </div>
        <OpsError :error="events.error.value || filterPorts.error.value" @retry="applyEvents" />
        <OpsTable fit-viewport name="mac-events" :rows="events.data.value?.records || []" :columns="eventColumns" :loading="events.loading.value">
          <template #event_type="{row}">{{ eventNames[row.event_type] || row.event_type }}</template>
          <template #switch_name="{row}">{{ row.switch_name || '历史关联缺失' }}</template>
          <template #port_name="{row}">{{ row.port_name || row.if_name || '历史关联缺失' }}</template>
          <template #info_point_code="{row}">{{ row.info_point_code || '无关联记录' }}</template>
          <template #actions="{row}"><el-button link type="primary" @click="openEvent(row.id)">详情</el-button></template>
          <OpsPagination v-model:current="eventPage.current" v-model:size="eventPage.size" :total="events.data.value?.total || 0" />
        </OpsTable>
      </template>
      <template v-else-if="tab === 'terminal'">
        <div class="ops-filters">
          <el-input v-model="terminalInput" clearable placeholder="完整 MAC / IPv4 / IPv6" @keyup.enter="openTerminal(terminalInput)" />
          <el-button type="primary" plain @click="openTerminal(terminalInput)">查询轨迹</el-button>
        </div>
        <MibEvidence v-if="ipQuery" :ip="ipQuery" />
        <template v-else-if="terminalMac">
          <h3>观测位置 · {{ terminalMac }}</h3>
          <p class="ops-muted">按交换机、接口和 VLAN 保留各位置最近观测。多位置和未绑定记录保留各自证据。</p>
          <OpsError :error="terminal.error.value" @retry="loadTerminal" />
          <OpsTable name="mac-terminal" :rows="terminal.data.value?.records || []" :columns="terminalColumns" :loading="terminal.loading.value">
            <template #endpoint_ips="{row}">{{ row.endpoint_ips || '未获取' }}{{ row.ip_conflict?' · 存在冲突':'' }}</template>
            <template #current_observation="{row}"><OpsStatus :value="row.current_observation ? 'ACTIVE' : 'STALE'" /></template>
            <template #actions="{row}"><el-button link type="primary" @click="showLocation(row)">位置详情</el-button></template>
            <OpsPagination v-model:current="terminalPage.current" v-model:size="terminalPage.size" :total="terminal.data.value?.total || 0" />
          </OpsTable>
          <h3>事件轨迹</h3>
          <OpsError :error="track.error.value" @retry="loadTrack" />
          <OpsTable name="mac-track" :rows="track.data.value?.records || []" :columns="eventColumns" :loading="track.loading.value">
            <template #event_type="{row}">{{ eventNames[row.event_type] || row.event_type }}</template>
            <template #actions="{row}"><el-button link type="primary" @click="openEvent(row.id)">详情</el-button></template>
            <OpsPagination v-model:current="trackPage.current" v-model:size="trackPage.size" :total="track.data.value?.total || 0" />
          </OpsTable>
        </template>
      </template>
      <template v-else>
        <div class="ops-filters">
          <OpsSwitchSelector v-model="policyFilters.deviceId" asset />
          <el-select v-model="policyFilters.role" placeholder="端口角色" clearable><el-option v-for="(label,key) in roleNames" :key="key" :label="label" :value="key" /></el-select>
          <el-select v-model="policyFilters.status" placeholder="策略状态" clearable><el-option label="启用" value="ACTIVE" /><el-option label="停用" value="INACTIVE" /></el-select>
          <el-button type="primary" plain @click="applyPolicies()">查询</el-button>
          <el-button @click="clearPolicies()">清空筛选</el-button>
          <el-button v-if="canOperate" type="primary" :icon="Plus" @click="editPolicy()">新建策略</el-button>
        </div>
        <OpsError :error="policies.error.value" @retry="loadPolicies" />
        <OpsTable fit-viewport name="mac-policies" :rows="policies.data.value?.records || []" :columns="policyColumns" :loading="policies.loading.value">
          <template #port_role="{row}">{{ roleNames[row.port_role] || row.port_role }}</template>
          <template #mac_policy="{row}">{{ policyNames[row.mac_policy] || row.mac_policy }}</template>
          <template #lost_grace_seconds="{row}">{{ row.lost_grace_seconds }} s</template>
          <template #flapping_window_seconds="{row}">{{ row.flapping_window_seconds }} s / {{ row.flapping_threshold }} 次</template>
          <template #actions="{row}">
            <template v-if="canOperate && row.device_port_id">
              <el-button v-if="row.status === 'ACTIVE'" link type="primary" @click="editPolicy(row)">编辑</el-button>
              <el-button link :disabled="busy" @click="setPolicyStatus(row)">{{ row.status === 'ACTIVE' ? '停用' : '启用' }}</el-button>
            </template>
            <span v-else>—</span>
          </template>
          <OpsPagination v-model:current="policyPage.current" v-model:size="policyPage.size" :total="policies.data.value?.total || 0" />
        </OpsTable>
      </template>
    </section>
    <el-drawer v-model="eventVisible" class="ops-drawer" :title="'MAC 事件' + (eventId ? ' #' + eventId : '')" size="min(650px, 100vw)">
      <OpsError :error="event.error.value" @retry="loadEvent" />
      <template v-if="currentEvent">
        <div class="ops-actions"><strong>{{ eventNames[currentEvent.event_type] || currentEvent.event_type }}</strong><OpsStatus :value="currentEvent.status" /></div>
        <p>{{ currentEvent.message }}</p>
        <dl class="ops-detail">
          <div><dt>发生时间</dt><dd><OpsTime :value="currentEvent.event_time" /></dd></div>
          <div><dt>交换机 / 端口</dt><dd>{{ displayValue(currentEvent.switch_name) }} / {{ displayValue(currentEvent.port_name || currentEvent.if_name) }}</dd></div>
          <div><dt>信息点</dt><dd>{{ currentEvent.info_point_code || '无关联记录' }}</dd></div>
          <div><dt>观测 MAC</dt><dd>{{ displayValue(currentEvent.mac_address) }}</dd></div>
          <div><dt>预期 MAC</dt><dd>{{ displayValue(currentEvent.expected_mac) }}</dd></div>
          <div><dt>来源快照</dt><dd>{{ displayValue(evidence.snapshot_id) }} · <OpsTime :value="evidence.observed_at" /></dd></div>
          <div v-if="currentEvent.closed_at"><dt>处理时间 / 操作人</dt><dd><OpsTime :value="currentEvent.closed_at" /> · {{ displayValue(evidence.closed_by) }}</dd></div>
        </dl>
        <div class="ops-evidence">
          <MenuLink v-if="currentEvent.switch_id" :to="{path:'/nms/switch-ops',query:{switchId:currentEvent.switch_id,devicePortId:currentEvent.device_port_id || undefined}}">查看交换机</MenuLink>
          <MenuLink v-if="canOperate && currentEvent.switch_id && currentEvent.device_port_id" :to="{path:'/nms/vct',query:{switchId:currentEvent.switch_id,devicePortId:currentEvent.device_port_id,alertId:currentEvent.alert_id || undefined}}">VCT 诊断</MenuLink>
          <MenuLink v-if="currentEvent.alert_id" :to="{path:'/phase2/alerts',query:{alertId:currentEvent.alert_id}}">关联告警</MenuLink>
          <MenuLink keep-text v-if="currentEvent.info_point_id" :to="{path:'/info-points',query:{infoPointId:currentEvent.info_point_id,roomId:currentEvent.room_id || undefined}}">{{ currentEvent.info_point_code }}</MenuLink>
          <el-button link type="primary" @click="openTerminal(currentEvent.mac_address)">终端轨迹</el-button>
        </div>
        <LinkHealth v-if="currentEvent.id" :filter="{macEventId:Number(currentEvent.id)}" />
        <template v-if="currentEvent.switch_id || currentEvent.device_port_id"><h3>当前台账关联</h3><OpsPortLinks :switch-id="currentEvent.switch_id || undefined" :device-port-id="currentEvent.device_port_id || undefined" /></template>
        <details v-if="Object.keys(evidence).length"><summary>事件证据</summary><pre class="ops-wrap">{{ JSON.stringify(evidence,null,2) }}</pre></details>
        <el-button v-if="canOperate && currentEvent.status === 'OPEN'" :loading="busy" @click="closeEvent">关闭事件</el-button>
      </template>
    </el-drawer>
    <el-drawer v-model="locationVisible" class="ops-drawer" :title="'观测位置 · ' + terminalMac" size="min(620px, 100vw)">
      <template v-if="locationDetail">
        <p>终端 IP {{ locationDetail.endpoint_ips || '未获取' }} · 管理 IP {{ locationDetail.switch_mgmt_ip }}</p>
        <MenuLink :to="{path:'/nms/topology',query:{q:locationDetail.mac_address}}">查看网络拓扑</MenuLink>
        <p v-for="n in JSON.parse(locationDetail.evidence||'[]')" :key="n.id">{{ n.ip }} · {{ n.source }} #{{ n.id }} / ifIndex {{ n.ifIndex }} · <OpsTime :value="n.observedAt" /></p>
        <p>{{ locationDetail.switch_name }} · {{ displayValue(locationDetail.port_name || locationDetail.if_name) }} · <OpsTime :value="locationDetail.snapshot_time" /></p>
        <div class="ops-evidence">
          <MenuLink :to="{path:'/nms/switch-ops',query:{switchId:locationDetail.switch_id,devicePortId:locationDetail.device_port_id || undefined}}">查看交换机</MenuLink>
          <MenuLink v-if="locationDetail.scan_job_id" :to="{path:'/phase2/snmp-scan',query:{scanJobId:locationDetail.scan_job_id}}">来源扫描任务</MenuLink>
        </div>
        <OpsPortLinks :switch-id="locationDetail.switch_id || undefined" :device-port-id="locationDetail.device_port_id || undefined" />
      </template>
    </el-drawer>
    <el-drawer v-model="editing" class="ops-drawer" :title="editId ? '编辑端口策略' : '新建端口策略'" size="min(620px, 100vw)">
      <el-form label-position="top">
        <el-form-item label="交换机"><OpsSwitchSelector asset :disabled="!!editId" :model-value="form.deviceId" @update:model-value="selectPolicyDevice" /></el-form-item>
        <el-form-item label="稳定配置端口">
          <el-select v-model="form.devicePortId" filterable :disabled="!form.deviceId || !!editId">
            <el-option v-for="port in policyPorts.data.value?.records || []" :key="port.id" :value="port.id" :label="port.port_name" />
          </el-select>
          <OpsError :error="policyPorts.error.value" @retry="getPorts(true,form.deviceId,policyPorts)" />
        </el-form-item>
        <el-form-item label="策略名称"><el-input v-model="form.policyName" maxlength="128" placeholder="端口 MAC 监控策略" /></el-form-item>
        <div class="ops-filters">
          <el-form-item label="端口角色"><el-select v-model="form.portRole"><el-option v-for="(label,key) in roleNames" :key="key" :value="key" :label="label" /></el-select></el-form-item>
          <el-form-item label="MAC 策略"><el-select v-model="form.macPolicy"><el-option v-for="(label,key) in policyNames" :key="key" :value="key" :label="label" /></el-select></el-form-item>
          <el-form-item label="重要端口"><el-switch v-model="form.important" /></el-form-item>
          <el-form-item label="速率基线 Mbps（0 关闭）"><el-input-number v-model="form.baselineMbps" :min="0" /></el-form-item>
          <el-form-item label="MAC 上限"><el-input-number v-model="form.macLimit" :min="1" :max="4096" /></el-form-item>
        </div>
        <details :open="!!editId">
          <summary>高级参数</summary>
          <div class="ops-filters">
            <el-form-item label="丢失宽限（秒）"><el-input-number v-model="form.lostGraceSeconds" :min="30" :max="86400" /></el-form-item>
            <el-form-item label="震荡窗口（秒）"><el-input-number v-model="form.flappingWindowSeconds" :min="60" :max="86400" /></el-form-item>
            <el-form-item label="震荡阈值（次）"><el-input-number v-model="form.flappingThreshold" :min="2" :max="4096" /></el-form-item>
          </div>
        </details>
      </el-form>
      <el-alert v-if="formError" :title="formError" type="error" :closable="false" />
      <template #footer><el-button @click="editing=false">取消</el-button><el-button type="primary" :disabled="!form.devicePortId" :loading="busy" @click="savePolicy">保存策略</el-button></template>
    </el-drawer>
  </OpsWorkspace>
</template>
