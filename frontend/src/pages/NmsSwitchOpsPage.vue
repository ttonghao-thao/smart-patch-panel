<script setup lang="ts">
import MenuLink from '../components/MenuLink.vue';
import MibEvidence from '../components/MibEvidence.vue'
import MibCapabilities from '../components/MibCapabilities.vue'
import LinkHealth from '../components/operations/LinkHealth.vue';
import SwitchObservations from '../components/operations/SwitchObservations.vue';
import { Cpu, Refresh } from '@element-plus/icons-vue';
import { ElMessage } from 'element-plus';
import { computed, reactive, ref, watch } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import http from '../api/http';
import RackDeviceItem from '../components/rack/RackDeviceItem.vue';
import OpsWorkspace from '../components/operations/OpsWorkspace.vue';
import OpsTable from '../components/operations/OpsTable.vue';
import OpsPagination from '../components/operations/OpsPagination.vue';
import OpsSwitchSelector from '../components/operations/OpsSwitchSelector.vue';
import SwitchLinkSummary from '../components/SwitchLinkSummary.vue';
import SwitchPortPlan from '../components/SwitchPortPlan.vue';
import { adminLabels, operLabels, statusKey, linkView } from '../utils/switchPort';
import OpsStatus from '../components/operations/OpsStatus.vue';
import OpsTime from '../components/operations/OpsTime.vue';
import OpsError from '../components/operations/OpsError.vue';
import OpsPortLinks from '../components/operations/OpsPortLinks.vue';
import { displayValue, errorText, queryId, useOpsPermissions, useOpsRequest, type OpsColumn, type OpsRow } from '../utils/operations';
import type { RackDevice } from '../types/rackWorkbench';

const route = useRoute();
const router = useRouter();
const { canOperate } = useOpsPermissions();
const selection = useOpsRequest<OpsRow>();
const portRequest = useOpsRequest();
const observed = useOpsRequest();
const macRequest = useOpsRequest();
const detailHistory = useOpsRequest();
const rackId=ref<number>(),domainId=ref<number>();
const domains=ref<import('../types/rackDomains').Domains>();
http.get('/dtu-management-domains').then(({data})=>domains.value=data).catch(()=>ElMessage.warning('机柜与管理域筛选加载失败'));
const assetId = ref<number>();
const switchRow = computed(() => selection.data.value);
const switchId = computed<number | undefined>(() => switchRow.value?.id || undefined);
const ports = computed<OpsRow[]>(() => portRequest.data.value?.records || []);
const tab = ref('ports');
const portFilters = reactive({ keyword: '', type: '', oper: '', admin: '', binding: '' });
const macFilters = reactive<{ mac: string; vlan?: number; devicePortId?: number; switchPortId?: number }>({ mac: '' });
const portPage = reactive({ current: 1, size: 20 });
const observedPage = reactive({ current: 1, size: 20 });
const macPage = reactive({ current: 1, size: 20 });
const polling = ref<number>();
const panelOpen = ref(false);
const imageFailed = ref(false);
const detail = ref<OpsRow>();
const vlan = ref<{ pvid: number; observedAt?: string; fresh: boolean }>();
const detailVisible = ref(false);
const linkError = ref('');

function portView(row: OpsRow) {
  return linkView(row.admin_status, row.oper_status, row.collection_status === 'STALE');
}

const portTypes = computed(() => [...new Set(ports.value.map(row => row.asset_port_type).filter(Boolean))]);
const filteredPorts = computed(() => ports.value.filter(row => {
  const keyword = portFilters.keyword.trim().toLowerCase();
  return (!keyword || [row.port_name, row.port_id, row.if_name, row.if_descr].some(value => String(value ?? '').toLowerCase().includes(keyword)))
    && (!portFilters.type || row.asset_port_type === portFilters.type)
    && (!portFilters.oper || (row.collection_status === 'STALE' ? 'UNKNOWN' : statusKey(row.oper_status)) === portFilters.oper)
    && (!portFilters.admin || (row.collection_status === 'STALE' ? 'UNKNOWN' : statusKey(row.admin_status)) === portFilters.admin)
    && (!portFilters.binding || row.collection_status === portFilters.binding);
}));
const slice = (rows: OpsRow[], page: { current: number; size: number }) => rows.slice((page.current - 1) * page.size, page.current * page.size);
const metrics = computed(() => {
  const facts = portRequest.data.value;
  return [
    ['端口总数', facts?.configuredPortCount],
    ['链路已建立', facts && ports.value.filter(port => port.collection_status === 'BOUND' && port.oper_status === 'UP').length],
    ['链路未建立', facts && ports.value.filter(port => port.collection_status === 'BOUND' && port.oper_status === 'DOWN').length],
    ['其他或未知', facts && ports.value.filter(port => port.collection_status !== 'BOUND' || !['UP', 'DOWN'].includes(port.oper_status)).length],
    ['SNMP 采集接口', facts?.collectedInterfaceCount], ['已绑定', facts?.boundPortCount],
    ['未匹配接口', facts?.unmatchedInterfaceCount], ['MAC', macRequest.data.value?.summary?.mac_count]
  ];
});
const visualDevice = computed<RackDevice | undefined>(() => {
  const sw = switchRow.value;
  if (!sw?.panel_image_url || imageFailed.value || !ports.value.length ||
      ports.value.some(row => [row.x_percent, row.y_percent, row.width_percent, row.height_percent].some(value => value == null))) return;
  return {
    id: String(sw.device_id), deviceId: sw.switch_name, type: 'switch', frontImageUrl: sw.panel_image_url,
    originalWidth: sw.panel_width || 1000, originalHeight: sw.panel_height || 120, uStart: 1, uHeight: 1,
    ports: ports.value.map(row => ({
      id: String(row.id), sourceId: row.id, portId: row.port_id, portName: row.port_name, type: row.asset_port_type || '',
      status: portView(row).tone === 'success' ? 'normal' : portView(row).tone === 'info' ? 'idle' : 'unknown',
      x: 0, y: 0, width: 0, height: 0, xRatio: row.x_percent / 100, yRatio: row.y_percent / 100,
      widthRatio: row.width_percent / 100, heightRatio: row.height_percent / 100
    }))
  };
});

const portColumns: OpsColumn[] = [
  { key:'port_name', label:'配置端口', width:132 }, { key:'asset_port_type', label:'物理类型', width:90, wide:true },
  { key:'if_name', label:'SNMP 接口', width:128, wide:true }, { key:'collection_status', label:'采集 / 绑定', display:'status', width:106 },
  { key:'admin_status', label:'管理状态', width:98 }, { key:'oper_status', label:'运行状态', width:120 },
  { key:'speed_mbps', label:'报告速率', width:106 }, { key:'mac_count', label:'MAC 数', width:88 },
  { key:'last_poll_time', label:'最近采集', display:'time', width:169, wide:true }, { key:'actions', label:'操作', width:130 }
];
const macColumns: OpsColumn[] = [
  {key:'mac_address',label:'MAC 地址',width:160}, {key:'port_name',label:'配置端口',width:125},
  {key:'if_name',label:'SNMP 接口',width:120}, {key:'vlan_id',label:'VLAN',width:80},
  {key:'snapshot_time',label:'采集时间',display:'time',width:170}, {key:'source',label:'来源',width:85},
  {key:'actions',label:'操作',width:115}
];
const observedColumns: OpsColumn[] = [
  {key:'if_name',label:'SNMP 接口',width:144}, {key:'if_index',label:'ifIndex',width:90},
  {key:'unmatched_reason',label:'未匹配原因',display:'status',width:125},
  {key:'if_descr',label:'描述',width:150}, {key:'if_type',label:'ifType',width:80},
  {key:'oper_status',label:'运行状态',width:120}, {key:'last_poll_time',label:'最近采集',display:'time',width:170},
  {key:'actions',label:'操作',width:100}
];

async function loadSwitch(clear = false) {
  const routeSwitch = queryId(route.query.switchId);
  const routeAsset = queryId(route.query.deviceId);
  const row = await selection.run(async signal => {
    if (route.query.switchId != null && !routeSwitch || route.query.deviceId != null && !routeAsset) throw new Error('交换机链接中的标识无效');
    if (routeSwitch) return (await http.get('/switches/' + routeSwitch, { signal })).data;
    if (routeAsset) return (await http.get('/switches/assets/' + routeAsset, { signal })).data;
    return (await http.get('/switches/assets', { signal, params: { current: 1, size: 1 } })).data.records[0] || null;
  }, clear);
  if (!row) return;
  assetId.value = row.device_id || undefined;
  await Promise.all([loadPorts(clear), loadMac(clear), loadObserved(clear)]);
  await locate();
}

function loadPorts(clear = false) {
  const target = switchRow.value;
  if (!target) return Promise.resolve();
  const endpoint = target.id ? '/switches/' + target.id : '/switches/assets/' + target.device_id;
  return portRequest.run(signal => http.get(endpoint + '/ports', { signal }).then(response => response.data), clear);
}

function loadObserved(clear = false) {
  if (!switchId.value) return Promise.resolve();
  return observed.run(signal => http.get('/switches/' + switchId.value + '/observed-ports', {
    signal, params: { unmatchedOnly: true }
  }).then(response => response.data), clear);
}

function loadMac(clear = false) {
  if (!switchId.value) return Promise.resolve();
  return macRequest.run(signal => http.get('/switches/' + switchId.value + '/mac-snapshot', {
    signal, params: { ...macFilters, mac: macFilters.mac || undefined, ...macPage }
  }).then(response => response.data), clear);
}

function choose(value: number | number[] | undefined) {
  assetId.value = typeof value === 'number' ? value : undefined;
  void router.replace({ query: { deviceId: assetId.value } });
}

async function locate() {
  if (!switchRow.value) return;
  const devicePortId = queryId(route.query.devicePortId);
  const switchPortId = queryId(route.query.switchPortId);
  if (!devicePortId && !switchPortId) return;
  const row = devicePortId
    ? ports.value.find(port => port.id === devicePortId)
    : ports.value.find(port => port.nms_switch_port_id === switchPortId) ||
      observed.data.value?.records?.find((port: OpsRow) => port.id === switchPortId);
  if (!row) {
    linkError.value = '链接中的端口已不存在，或不属于当前交换机';
    return;
  }
  showPort(row, !row.device_port_id);
}

function showPort(row: OpsRow, unmatched = false) {
  vlan.value = undefined;
  detail.value = unmatched ? { ...row, device_port_id: undefined, nms_switch_port_id: row.id, collection_status: row.unmatched_reason } : row;
  detailVisible.value = true;
  detailHistory.cancel(true);
  if (detail.value.device_port_id && switchId.value) {
    void detailHistory.run(signal => http.get('/nms-vct/history', { signal, params: {
      switchId: switchId.value, devicePortId: detail.value?.device_port_id, current: 1, size: 5
    } }).then(response => response.data), true);
  }
}

function resetPort() {
  Object.assign(portFilters, { keyword: '', type: '', oper: '', admin: '', binding: '' });
  portPage.current = 1;
}
function resetMac() {
  Object.assign(macFilters, { mac: '', vlan: undefined, devicePortId: undefined, switchPortId: undefined });
  macPage.current = 1;
}
function showMac(row: OpsRow) {
  detailVisible.value = false;
  tab.value = 'mac';
  resetMac();
  macFilters.switchPortId = row.nms_switch_port_id || undefined;
  macFilters.devicePortId = macFilters.switchPortId ? undefined : row.device_port_id || undefined;
}

async function collect() {
  const id = switchId.value;
  if (!id || polling.value) return;
  polling.value = id;
  try {
    const { data } = await http.post('/switches/' + id + '/poll', null, { timeout: 120_000 });
    if (data.diagnostic) ElMessage.warning(data.diagnostic);
    else ElMessage.success('采集完成 · 接口 ' + data.interfaces + ' · 已绑定 ' + data.boundPorts + ' · MAC 记录 ' + data.macs);
  } catch (error) {
    ElMessage.error(errorText(error));
  } finally {
    polling.value = undefined;
    if (switchId.value === id) void loadSwitch();
  }
}

async function copyMac(value: string) {
  try {
    await navigator.clipboard.writeText(value);
    ElMessage.success('已复制 MAC 地址');
  } catch {
    ElMessage.error('无法访问剪贴板');
  }
}
watch(() => [route.query.switchId, route.query.deviceId], () => {
  linkError.value = '';
  imageFailed.value = false;
  panelOpen.value = false;
  detailVisible.value = false;
  portRequest.cancel(true);
  observed.cancel(true);
  macRequest.cancel(true);
  tab.value = 'ports';
  resetPort();
  resetMac();
  observedPage.current = 1;
  void loadSwitch(true);
}, { immediate: true });
watch(() => [route.query.devicePortId, route.query.switchPortId], () => { if (!selection.loading.value) void locate(); });
watch(portFilters, () => { portPage.current = 1; });
watch(macFilters, () => { macPage.current = 1; void loadMac(); });
watch(macPage, () => void loadMac());
</script>

<template>
  <OpsWorkspace title="交换机运维" description="查看配置端口、SNMP 观测和最近一次成功采集的 MAC 快照。">
    <template #actions>
      <el-select v-model="rackId" clearable filterable placeholder="全部物理机柜" style="width:155px">
        <el-option v-for="r in domains?.racks" :key="r.rack_id" :label="r.path" :value="r.rack_id" />
      </el-select>
      <el-select v-model="domainId" clearable filterable placeholder="全部默认域" style="width:150px">
        <el-option v-for="c in domains?.controllers" :key="c.id" :label="c.code+' · '+c.customer_id" :value="c.id" />
      </el-select>
      <OpsSwitchSelector :rack-id="rackId" :domain-id="domainId" asset :model-value="assetId" @update:model-value="choose" />
      <el-button :icon="Refresh" :loading="selection.loading.value" @click="loadSwitch()">刷新视图</el-button>
      <MibCapabilities v-if="switchId" :key="switchId" :switch-id="switchId" />
      <el-button v-if="canOperate" type="primary" :icon="Cpu" :disabled="!switchRow?.snmp_ready || !switchId"
        :loading="polling === switchId && !!switchId" @click="collect">立即采集</el-button>
    </template>
    <SwitchObservations :switch-id="switchId" />
    <OpsError :error="selection.error.value" @retry="loadSwitch()" />
    <el-alert v-if="linkError" :title="linkError" type="warning" :closable="false" />
    <section v-if="switchRow" class="ops-panel">
      <div class="ops-actions">
        <strong>{{ switchRow.switch_name }}</strong><OpsStatus :value="switchRow.online_status" />
        <span>{{ switchRow.switch_code }} · {{ displayValue(switchRow.mgmt_ip) }} · {{ [switchRow.vendor, switchRow.model].filter(Boolean).join(' ') }}</span>
        <span class="ops-muted">SNMP {{ switchRow.snmp_ready ? displayValue(switchRow.snmp_version) : '未配置' }}</span>
        <span>默认域 {{ switchRow.domain_label || '未关联' }}</span>
        <MenuLink keep-text v-if="switchRow.rack_id" :to="{ path:'/racks', query:{ rackId:switchRow.rack_id, deviceId:switchRow.device_id } }">{{ switchRow.rack_name }}</MenuLink>
      </div>
      <dl class="ops-detail">
        <div><dt>最近成功采集</dt><dd><OpsTime :value="switchRow.last_successful_poll_at" /></dd></div>
        <div><dt>最近采集尝试</dt><dd><OpsTime :value="switchRow.last_poll_time" /></dd></div>
        <div><dt>数据状态</dt><dd>{{ switchRow.collection_status === 'FAILED' || switchRow.online_status === 'OFFLINE'
          ? '最近采集失败，保留历史数据' : switchRow.collection_status === 'PARTIAL' ? '采集结果不完整' : switchRow.last_successful_poll_at ? '已采集' : '未采集' }}</dd></div>
      </dl>
      <el-alert v-if="switchRow.last_poll_diagnostic" :title="switchRow.last_poll_diagnostic" type="warning" :closable="false" />
      <dl class="ops-metrics"><div v-for="[label,value] in metrics" :key="label"><dt>{{ label }}</dt><dd>{{ displayValue(value) }}</dd></div></dl>
      <el-button link type="primary" class="ops-panel-toggle" @click="panelOpen = !panelOpen">{{ panelOpen ? '收起端口面板' : '展开端口面板' }}</el-button>
      <div v-if="panelOpen">
        <div v-if="visualDevice" class="switch-physical-panel" @error.capture="imageFailed = true">
          <RackDeviceItem :device="visualDevice" :width="720" :height="125" :selected-port-id="String(detail?.id || '')"
            @port-click="port => { const row = ports.find(item => item.id === port.sourceId); if (row) showPort(row); }" />
        </div>
        <template v-else>
          <p class="ops-muted">逻辑端口 · 按配置顺序显示</p>
          <div class="ops-actions">
            <el-button v-for="port in ports" :key="port.id" size="small" :plain="detail?.id !== port.id"
              :type="portView(port).tone === 'success' ? 'success' : 'info'"
              @click="showPort(port)">{{ port.port_name }}</el-button>
          </div>
        </template>
      </div>
    </section>
    <el-empty v-else-if="!selection.loading.value && !selection.error.value" description="暂无已登记交换机" />
    <section v-if="switchRow" class="ops-panel">
      <el-tabs v-model="tab">
        <el-tab-pane label="端口状态" name="ports" />
        <el-tab-pane label="MAC 地址表" name="mac" />
        <el-tab-pane label="未匹配接口" name="unmatched" />
      </el-tabs>
      <template v-if="tab === 'ports'">
        <div class="ops-filters">
          <el-input v-model="portFilters.keyword" placeholder="端口名称 / 接口" clearable aria-label="端口关键词" />
          <el-select v-model="portFilters.type" placeholder="物理类型" clearable><el-option v-for="type in portTypes" :key="type" :value="type" :label="type" /></el-select>
          <el-select v-model="portFilters.oper" placeholder="运行状态" clearable><el-option v-for="(label,value) in operLabels" :key="value" :value="value" :label="label" /></el-select>
          <el-select v-model="portFilters.admin" placeholder="管理状态" clearable><el-option v-for="(label,value) in adminLabels" :key="value" :value="value" :label="label" /></el-select>
          <el-select v-model="portFilters.binding" placeholder="采集 / 绑定" clearable><el-option label="已绑定" value="BOUND" /><el-option label="未采集" value="UNCOLLECTED" /><el-option label="历史" value="STALE" /></el-select>
          <el-button @click="resetPort">清空筛选</el-button>
        </div>
        <OpsError :error="portRequest.error.value" @retry="loadPorts()" />
        <OpsTable fit-viewport name="switch-ports" :rows="slice(filteredPorts, portPage)" :columns="portColumns" :loading="portRequest.loading.value">
          <template #oper_status="{row}"><span :class="'link-' + portView(row).tone">{{ portView(row).link }}</span></template>
          <template #admin_status="{row}">{{ portView(row).management }}</template>
          <template #speed_mbps="{row}">{{ row.speed_mbps == null ? '—' : row.speed_mbps + ' Mbps' }}</template>
          <template #mac_count="{row}"><el-button v-if="row.mac_count != null" link type="primary" @click="showMac(row)">{{ row.mac_count }}</el-button><span v-else>—</span></template>
          <template #actions="{row}">
            <el-button link type="primary" @click="showPort(row)">详情</el-button>
            <MenuLink v-if="row.vct_ready && canOperate" class="ops-port-vct" :to="{ path:'/nms/vct', query:{ switchId, devicePortId:row.id } }">VCT</MenuLink>
          </template>
          <OpsPagination v-model:current="portPage.current" v-model:size="portPage.size" :total="filteredPorts.length" />
        </OpsTable>
      </template>
      <template v-else-if="tab === 'mac'">
        <div class="ops-filters">
          <el-input v-model.lazy="macFilters.mac" placeholder="MAC 地址" clearable />
          <el-input-number v-model="macFilters.vlan" placeholder="VLAN" :min="0" :max="4095" controls-position="right" aria-label="VLAN" />
          <el-select v-model="macFilters.devicePortId" placeholder="配置端口" clearable filterable @change="macFilters.switchPortId = undefined">
            <el-option v-for="port in ports" :key="port.id" :value="port.id" :label="port.port_name" />
          </el-select>
          <el-button @click="resetMac">清空筛选</el-button>
          <span class="ops-muted">{{ switchRow.online_status === 'OFFLINE' ? '历史快照' : '最近成功快照' }} <OpsTime :value="macRequest.data.value?.snapshotAt" /></span>
          <span v-if="macFilters.switchPortId" class="ops-muted">观测接口 #{{ macFilters.switchPortId }}</span>
        </div>
        <OpsError :error="macRequest.error.value" @retry="loadMac()" />
        <OpsTable fit-viewport name="switch-mac" :rows="macRequest.data.value?.records || []" :columns="macColumns"
          :loading="macRequest.loading.value" :empty="macRequest.error.value ? '查询失败' : macRequest.data.value?.collected ? '快照中没有符合条件的 MAC' : '未成功采集'">
          <template #mac_address="{row}"><el-button link @click="copyMac(row.mac_address)" title="复制 MAC">{{ row.mac_address }}</el-button></template>
          <template #actions="{row}"><MenuLink :to="{ path:'/nms/mac-monitor', query:{ mac:row.mac_address } }">终端轨迹</MenuLink></template>
          <OpsPagination v-model:current="macPage.current" v-model:size="macPage.size" :total="macRequest.data.value?.total || 0" />
        </OpsTable>
      </template>
      <template v-else>
        <OpsError :error="observed.error.value" @retry="loadObserved()" />
        <OpsTable fit-viewport name="switch-unmatched" :rows="slice(observed.data.value?.records || [], observedPage)"
          :columns="observedColumns" :loading="observed.loading.value" empty="暂无未匹配的观测接口">
          <template #oper_status="{row}"><span :class="'link-' + portView(row).tone">{{ portView(row).link }}</span></template>
          <template #actions="{row}"><el-button link type="primary" @click="showPort(row, true)">详情</el-button></template>
          <OpsPagination v-model:current="observedPage.current" v-model:size="observedPage.size" :total="observed.data.value?.records?.length || 0" />
        </OpsTable>
      </template>
    </section>
    <el-drawer v-model="detailVisible" destroy-on-close class="ops-drawer" size="min(620px, 100vw)"
      :title="[switchRow?.switch_name, detail?.port_name || detail?.if_name || '端口详情'].filter(Boolean).join(' / ')">
      <div v-if="detail" :key="detail.id" class="switch-inspector">
        <div class="ops-muted">{{ [switchRow?.mgmt_ip, detail.if_name].filter(Boolean).join(' · ') }}</div>
        <el-alert v-if="!detail.device_port_id || detail.collection_status === 'STALE'" :title="!detail.device_port_id ? '未匹配配置端口' : '绑定已失效，请重新采集核对'" type="warning" :closable="false" />
        <p>最近成功 <OpsTime :value="switchRow?.last_successful_poll_at" /></p>
        <el-alert v-if="switchRow?.last_poll_diagnostic" :title="switchRow.last_poll_diagnostic" type="warning" :closable="false" />
        <SwitchLinkSummary :view="portView(detail)" :time="detail.last_poll_time" />
        <section>
          <dl class="ops-detail">
            <div><dt>接口介质</dt><dd>{{ [detail.asset_port_type, detail.medium_type === 'COPPER' ? '铜缆' : detail.medium_type].filter(Boolean).join(' · ') || '未获取' }}</dd></div>
            <div><dt>设备报告速率</dt><dd>{{ detail.speed_mbps == null ? '未获取' : detail.speed_mbps + ' Mbps' }}</dd></div>
            <div><dt>学习到的 MAC</dt><dd>{{ detail.mac_count == null ? '未获取' : detail.mac_count + ' 条' }}</dd></div>
            <div v-if="vlan">
              <dt>默认 VLAN · {{ vlan.fresh ? 'MIB 观测' : '历史或覆盖不完整' }}</dt>
              <dd>{{ vlan.pvid }} · <OpsTime :value="vlan.observedAt" /></dd>
            </div>
            <div v-if="detail.last_mac"><dt>最近学习地址</dt><dd>{{ detail.last_mac }}</dd></div>
          </dl>
        </section>
        <SwitchPortPlan v-if="detail.device_port_id" :port-id="detail.device_port_id" />
        <details>
          <summary>接口绑定与 SNMP 原值</summary>
          <dl class="ops-detail">
            <div><dt>采集与绑定</dt><dd><OpsStatus :value="detail.collection_status" /> {{ detail.binding_method === 'PHYSICAL_PORT_NUMBER_UNIQUE' ? '按物理端口号唯一匹配' : detail.binding_method }}</dd></div>
            <div><dt>ifIndex / ifType</dt><dd>{{ displayValue(detail.if_index) }} / {{ displayValue(detail.if_type) }}</dd></div>
            <div><dt>管理 / 运行</dt><dd>{{ displayValue(detail.admin_status) }} / {{ displayValue(detail.oper_status) }}</dd></div>
            <div v-if="detail.asset_port_status"><dt>台账状态</dt><dd>{{ detail.asset_port_status }}</dd></div>
            <div v-if="detail.if_descr && detail.if_descr !== detail.if_name"><dt>描述</dt><dd>{{ detail.if_descr }}</dd></div>
          </dl>
        </details>
        <template v-if="detail.device_port_id">
          <details><summary>VLAN 与 MIB 观测</summary>
            <MibEvidence compact :device-port-id="detail.device_port_id" @vlan="vlan = $event" />
          </details>
          <details><summary>台账关联与链路诊断</summary>
            <OpsPortLinks :switch-id="switchId" :device-port-id="detail.device_port_id" />
            <SwitchObservations :device-port-id="detail.device_port_id" />
            <LinkHealth :filter="{devicePortId:Number(detail.device_port_id)}" />
          </details>
        </template>
        <details>
          <summary>最近检测</summary>
          <template v-if="detailHistory.data.value?.records?.length">
            <div v-for="test in detailHistory.data.value.records" :key="test.job_id" class="ops-evidence">
              <MenuLink keep-text :to="{ path:'/nms/vct', query:{ vctJobId:test.job_id } }">{{ test.job_no }}</MenuLink>
              <OpsStatus :value="test.result_status || test.job_status" /><OpsTime :value="test.requested_at" />
            </div>
          </template>
          <p v-else class="ops-muted">{{ detailHistory.error.value || '暂无可确认的检测记录' }}</p>
        </details>
      </div>
      <template #footer>
        <template v-if="detail">
          <el-button v-if="detail.nms_switch_port_id" type="primary" plain @click="showMac(detail)">查看此端口的 MAC</el-button>
          <MenuLink v-if="detail.vct_ready && canOperate" class="ops-port-vct" :to="{path:'/nms/vct',query:{switchId,devicePortId:detail.id}}">前往 VCT 检测</MenuLink>
        </template>
      </template>
    </el-drawer>
  </OpsWorkspace>
</template>

<style scoped>
.switch-inspector { display: grid; grid-template-columns: minmax(0, 1fr); gap: 12px; overflow-wrap: anywhere; }
.switch-inspector > section, .switch-inspector > details { padding: 14px; border: 1px solid var(--el-border-color-lighter); border-radius: 8px; }
.switch-inspector h3 { margin: 0 0 10px; font-size: 16px; }
.switch-inspector summary { cursor: pointer; color: var(--el-color-primary); }
.switch-inspector :deep(.mib-evidence) { max-height: none; overflow: visible; }
.link-success { color: #147553; }
.link-info { color: #59677a; }
.link-warning { color: #915709; }

.ops-panel-toggle { margin-top: 8px; }
.switch-physical-panel { position: relative; width: min(720px, 100%); height: 125px; margin-top: 8px; overflow: hidden; }
.ops-port-vct { margin-left: 8px; }
</style>
