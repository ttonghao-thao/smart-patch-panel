<script setup lang="ts">
import { isPassivePanelType } from '../../utils/panelModel';
import { useAuthStore } from '../../stores/auth';
import { displayTime } from '../../utils/operations';
import { readUiPreference, writeUiPreference } from '../../utils/uiPreferences';
import { rackLabel } from '../../types/rackDomains';
import { useBasicData } from '../../composables/useBasicData'
import TypeIcon from "../../icons/TypeIcon.vue"
import LinkHealth from '../operations/LinkHealth.vue';
import RackLinkDetail from './RackLinkDetail.vue';
import { ArrowRightBold, Connection, ArrowDown } from '@element-plus/icons-vue';
import { computed, nextTick, onUnmounted, ref, watch } from 'vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import http from '../../api/http';
import { readApiErrorMessage } from '../../utils/apiError';
import RfidStatus from './RfidStatus.vue';
import type { DeviceDetail, PortLink, RackPort, RackVisualizationSnapshot } from '../../types/rackVisualization';

interface FloorOption {
  id: number;
  buildingId: number;
  name: string;
}

interface RoomOption {
  id: number;
  floorId: number;
  name: string;
  code?: string;
}

interface InfoPointOption {
  id: number;
  infoPointId: string;
  ipAddress?: string;
  macAddress?: string;
  hostName?: string;
  department?: string;
  contactName?: string;
  phone?: string;
  pointType?: string;
  serviceType?: string;
  buildingName?: string;
  floorName?: string;
  roomName?: string;
  roomType?: string;
}

const props = defineProps<{
  rackId: number;
  snapshot: RackVisualizationSnapshot;
  domains?: import('../../types/rackDomains').Domains;
  floors: FloorOption[];
  rooms: RoomOption[];
  canOperate: boolean;
  selectedLinkId?: number;
  explicitSelection?: boolean;
}>();

const emit = defineEmits<{
  refresh: [];
  linkSelect: [link: PortLink];
}>();

interface MappingCommandStatus {
  commandId: number;
  commandNo?: string;
  status: 'pending' | 'running' | 'success' | 'failed' | 'timeout' | string;
  resultMessage?: string;
  errorCode?: number;
  errorMessage?: string;
  terminal?: boolean;
}

interface MappingSyncPreview {
  queryPublishedAt?: string;
  rackId: number;
  dtuId: number;
  dtuCode?: string;
  status: string;
  message?: string;
  linkId?: number;
  missing?: string[];
  total?: number;
  queryId: number;
  reviewId: string;
  outsideCurrentRackPortCount: number;
  ports: Array<{
    id: number;
    changed: boolean;
    blocked: boolean;
    mqtt_msg_id: string;
    panel_id: string;
    port_no: number;
    rack_id?: number;
    rack_name?: string;
    expected_jumper_uid?: string | null;
    observed_uid?: string | null;
    physical_payload_timestamp: number;
  }>;
}

const switchDevicePk = ref<number>();
const switchPortPk = ref<number>();
const linkMode = ref<'DIRECT' | 'ELECTRONIC'>('ELECTRONIC');
const viaPanel = ref(false);
// Only a path without a panel port uses portBId=null.
const direct = computed(() => linkMode.value === 'DIRECT' && !viaPanel.value);
const panelLabel = computed(() => linkMode.value === 'DIRECT' ? '普通配线架' : '电子配线架');

function setPath(panel?: DeviceDetail) {
  linkMode.value = panel?.device.deviceType === 'ELECTRONIC_PATCH_PANEL' ? 'ELECTRONIC' : 'DIRECT';
  viaPanel.value = !!panel && linkMode.value === 'DIRECT';
}

function changeMode() {
  viaPanel.value = false;
  clearPanelSelection();
}

function clearPanelSelection() {
  panelDevicePk.value = undefined;
  panelPortPk.value = undefined;
  planningError.value = '';
}
const panelDevicePk = ref<number>();
const panelPortPk = ref<number>();
const planningVisible = ref(false);
const endpointVisible = ref(false);
const moving = ref(false);
const prefKey = `rack-ledger.${useAuthStore().user?.id}.${props.explicitSelection ? 'multi' : 'single'}`;
const pref = readUiPreference(prefKey) as { collapsed?: boolean; height?: number } | undefined;
const collapsed = ref(pref?.collapsed ?? window.innerWidth < 900);
const ledger = ref<HTMLElement>();
const preferredHeight = ref(typeof pref?.height === 'number' && Number.isFinite(pref.height)
  ? Math.max(90, pref.height) : 180);
const available = ref(180);
const ledgerHeight = computed(() => Math.min(available.value, preferredHeight.value));
const crossOnly = ref(false);
const diagnosticId = ref<number>();
watch([collapsed, preferredHeight], ([hidden, height]) => writeUiPreference(prefKey, { collapsed:hidden, height }));
let resizing: { y: number; height: number } | undefined;

watch(ledger, (body, _, cleanup) => {
  const page = body?.closest('.rack-workbench');
  if (!body || !page) return;
  const observer = new ResizeObserver(() => {
    const pane = page.querySelector<HTMLElement>('.rack-left-panel, .multi .viewport');
    if (!pane?.clientHeight || page.querySelector('.is-fullscreen')) return;
    // Measure from the pane to the page bottom even when an old preference overflows the grid.
    const section = body.closest('.rack-ledger');
    if (!section) return;
    const chrome = section.getBoundingClientRect().height - body.offsetHeight;
    const gap = parseFloat(getComputedStyle(page).rowGap) || 0;
    const free = page.getBoundingClientRect().bottom - pane.getBoundingClientRect().top - chrome - gap;
    // Reserve the bottom border of the canvas and the grip when reopening.
    available.value = Math.max(90, Math.floor(free - 301 - (collapsed.value ? 10 : 0)));
  });
  for (const el of page.querySelectorAll('.workbench-grid, .rack-state-strip, .multi .tools, .ledger-bar')) observer.observe(el);
  cleanup(() => observer.disconnect());
});

function resizeLedger(height: number) {
  preferredHeight.value = Math.max(90, Math.min(available.value, height));
}
function startResize(event: PointerEvent) {
  if (collapsed.value || event.button !== 0) return;
  (event.currentTarget as HTMLElement).setPointerCapture(event.pointerId);
  resizing = { y: event.clientY, height: ledgerHeight.value };
}
watch(() => props.selectedLinkId, async id => {
  if (!id) return;
  collapsed.value = false;
  if (!filteredLinks.value.some(link => link.id === id)) {
    crossOnly.value = false;
    linkKeyword.value = linkStateFilter.value = linkSourceFilter.value = '';
  }
  await nextTick();
  const row = ledger.value?.querySelector<HTMLElement>('.link-ledger-row--selected');
  const scroll = row?.closest('.el-scrollbar__wrap');
  if (row && scroll) scroll.scrollTop += row.getBoundingClientRect().top - scroll.getBoundingClientRect().top;
});

let infoRequest = 0;
let mounted = true;
function writable() {
  return mounted && props.canOperate;
}
watch(() => props.canOperate, allowed => {
  if (!allowed) endpointVisible.value = planningVisible.value = false;
});
watch(planningVisible, visible => {
  if (!visible) ++infoRequest;
});
onUnmounted(() => { mounted = false; ++infoRequest; });
const verifyingLinkId = ref<number>();
const editingLink = ref<PortLink>();
const planningFloorId = ref<number>();
const planningRoomId = ref<number>();
const selectedInfoPointPk = ref<number>();
const infoPoints = ref<InfoPointOption[]>([]);
const loadingInfoPoints = ref(false);
const saving = ref(false);
const mappingSyncingLinkId = ref<number>();
const mappingSyncingDtuId = ref<number>();
const mappingCommand = ref<MappingCommandStatus>();
const linkKeyword = ref('');
const linkStateFilter = ref('');
const linkSourceFilter = ref('');
const infoPointKeyword = ref('');
let mappingPollTimer: ReturnType<typeof window.setTimeout> | undefined;

const extra = ref<DeviceDetail[]>([]);
const switchRack = ref<number>();
const panelRack = ref<number>();
const availableRacks = computed(()=>props.domains?.racks.filter(r=>r.building_id===props.snapshot.rack.buildingId) || []);
const allDetails = computed(()=>[...new Map([...extra.value,...props.snapshot.deviceDetails].map(d=>[d.device.id,d])).values()]);
const pendingRacks = new Map<number, symbol>();
async function loadRemote(rack?:number) {
  if(!rack || props.snapshot.deviceDetails.some(d=>d.device.rackId===rack)) return;
  const version = Symbol();
  pendingRacks.set(rack, version);
  try {
    const {data}=await http.get<RackVisualizationSnapshot[]>('/racks/snapshots',{params:{rackIds:rack}});
    if(version===pendingRacks.get(rack)) extra.value=[...extra.value.filter(d=>d.device.rackId!==rack),...data[0].deviceDetails];
  } catch(error) { ElMessage.error(readApiErrorMessage(error,'机柜端口读取失败')); }
}
watch(()=>props.snapshot.rack.buildingId,()=>{ extra.value=[]; pendingRacks.clear(); });
function changeRack(side:string,id:number) {
  if(side==='switch') { switchDevicePk.value=undefined; switchPortPk.value=undefined; }
  else { panelDevicePk.value=undefined; panelPortPk.value=undefined; }
  void loadRemote(id);
}
const switchDevices = computed(()=>allDetails.value.filter(d=>isSwitch(d) && (!switchRack.value || switchRack.value===d.device.rackId)));
const allPanels = computed(() => allDetails.value.filter(isPanel));
const panelDevices = computed(() => allPanels.value.filter(d =>
  (!panelRack.value || panelRack.value === d.device.rackId)
  && (viaPanel.value ? isPassivePanelType(d.device.deviceType) : d.device.deviceType === 'ELECTRONIC_PATCH_PANEL')
));
function eligible(p:RackPort) {
  return (!p.port_purpose || p.port_purpose==='BUSINESS') && p.port_type==='RJ45'
    && !p.planned_link_id && !['INACTIVE','DISABLED'].includes(String(p.status));
}
const routeDeviceId = ref<number>();
watch([switchDevicePk, direct], () => { routeDeviceId.value = undefined; }, { flush: 'sync' });
const selectedSwitch = computed(() => switchDevices.value.find((detail) => detail.device.id === switchDevicePk.value));
const routeDevices = computed(() => allDetails.value.filter(({ device }) =>
  device.routeEligible && device.rackId === selectedSwitch.value?.device.rackId));
const selectedRoute = computed(() => routeDevices.value.find(({ device }) => device.id === routeDeviceId.value));
const selectedPanel = computed(() => panelDevices.value.find((detail) => detail.device.id === panelDevicePk.value));
const switchPorts = computed(() => selectedSwitch.value?.ports || []);
const panelPorts = computed(() => selectedPanel.value?.ports || []);
const panelPortHint = computed(() => {
  if (!selectedPanel.value || panelPorts.value.some(eligible)) return '';
  if (!panelPorts.value.length) return '该设备尚未配置端口，请核对设备型号。';
  if (panelPorts.value.some(p => p.port_type === 'RJ45' && p.port_purpose === 'UNKNOWN')) {
    return 'RJ45 端口用途待核对，请在设备型号管理中确认业务端口。';
  }
  return '没有可用的 RJ45 业务端口，请检查端口用途、占用和启用状态。';
});
const selectedSwitchPort = computed(() => switchPorts.value.find((port) => port.id === switchPortPk.value));
const selectedPanelPort = computed(() => panelPorts.value.find((port) => port.id === panelPortPk.value));
const buildingId = computed(() => Number(props.snapshot.rack.buildingId || 0));
const planningFloors = computed(() => props.floors.filter((floor) => floor.buildingId === buildingId.value));
const planningRooms = computed(() => props.rooms.filter((room) => room.floorId === planningFloorId.value));
const selectedInfoPoint = computed(() => infoPoints.value.find((infoPoint) => infoPoint.id === selectedInfoPointPk.value));
const fixedBuildingName = computed(() => props.snapshot.rack.buildingName || selectedInfoPoint.value?.buildingName || '-');
const selectedInfoPointLocation = computed(() => [
  selectedInfoPoint.value?.buildingName,
  selectedInfoPoint.value?.floorName,
  selectedInfoPoint.value?.roomName
].filter(Boolean).join(' / '));
const canSelectInfoPoint = computed(() => Boolean(direct.value ? selectedSwitchPort.value : selectedPanelPort.value));
const canConfirm = computed(() => Boolean(props.canOperate && !loadingInfoPoints.value && selectedSwitchPort.value && (direct.value ? selectedInfoPoint.value : selectedPanelPort.value) && !saving.value));
const samples = computed(() => new Map(props.snapshot.portStatuses.map(p => [p.portId, p])));
function sampleFor(link: PortLink) {
  if (!link.port_b_id) return;
  const port = samples.value.get(link.port_b_id);
  if (port?.plannedLinkId && port.plannedLinkId !== link.id) return;
  return port?.rfid ?? link.rfid;
}
function switchObservation(link: PortLink) {
  const pair = [link.switch_admin_status || '—', link.switch_oper_status || '—'].join('/');
  const time = displayTime(link.switch_observed_at);
  switch (link.switch_diagnostic_status) {
    case 'OBSERVED': return { label: pair, hint: `SNMP 管理状态/操作状态（运行） · ${pair} · ${time}` };
    case 'UNBOUND': return { label: '未绑定', hint: '未绑定 SNMP 接口' };
    case 'OFFLINE': return { label: '离线', hint: `交换机离线，上次记录 ${pair} · ${time}` };
    case 'STALE': return { label: '已过期', hint: `SNMP 观测已过期，上次记录 ${pair} · ${time}` };
    default: return { label: '—', hint: '暂无可确认的 SNMP 观测' };
  }
}

function ledgerState(link: PortLink) {
  return sampleFor(link)?.displayStatus ?? link.verification_state;
}
const filteredLinks = computed(() => {
  const keyword = linkKeyword.value.trim().toLowerCase();
  return props.snapshot.plannedLinks.filter((link) => {
    if (crossOnly.value && !link.crossRack) return false;
    if (linkStateFilter.value === 'PENDING') {
      if (link.verification_state !== 'PENDING') return false;
    } else if (linkStateFilter.value && ledgerState(link) !== linkStateFilter.value) return false;
    if (linkSourceFilter.value && link.source !== linkSourceFilter.value) return false;
    if (!keyword) return true;
    return [
      link.switch_device_id,
      link.switch_port_id,
      link.switch_port_name,
      link.route_device_code,
      link.panel_device_id,
      link.panel_port_id,
      link.panel_port_name,
      link.info_point_code,
      link.dtu_code,
      link.link_label
    ].some((value) => String(value || '').toLowerCase().includes(keyword));
  });
});
const selectedLink = computed(() => props.snapshot.plannedLinks.find(link => link.id === props.selectedLinkId));
const panelSample = computed(() => selectedLink.value && sampleFor(selectedLink.value));
watch(selectedLink, link => {
  if (link?.id !== diagnosticId.value) diagnosticId.value = undefined;
});
function rowClass({ row }: { row: PortLink }) {
  return row.id === props.selectedLinkId ? 'link-ledger-row--selected' : '';
}
type MappingTarget = Pick<PortLink, 'rack_id' | 'dtu_id' | 'dtu_code'>;
const dtuGroups = computed(() => {
  const groups = new Map<number, MappingTarget>();
  for (const { device } of props.snapshot.deviceDetails) {
    if (device.deviceType === 'ELECTRONIC_PATCH_PANEL' && device.controllingDtuId && device.rackId)
      groups.set(device.controllingDtuId, { dtu_id:device.controllingDtuId, dtu_code:device.dtuCode, rack_id:device.rackId });
  }
  props.snapshot.plannedLinks.forEach((link) => {
    if (link.dtu_id && !groups.has(Number(link.dtu_id))) groups.set(Number(link.dtu_id), link);
  });
  return [...groups.values()];
});

watch(switchDevicePk, () => {
  if (!selectedSwitch.value?.ports.some((port) => port.id === switchPortPk.value)) {
    switchPortPk.value = undefined;
  }
});
watch(panelDevicePk, () => {
  if (!selectedPanel.value?.ports.some((port) => port.id === panelPortPk.value)) {
    panelPortPk.value = undefined;
  }
});
watch(planningFloorId, () => {
  planningRoomId.value = undefined;
  void loadInfoPoints();
});
watch(planningRoomId, () => { void loadInfoPoints(); });

function isSwitch(detail: DeviceDetail) {
  return String(detail.device.deviceType || '').toUpperCase().includes('SWITCH');
}

function isPanel(detail: DeviceDetail) {
  const type = String(detail.device.deviceType || '').toUpperCase();
  return type === 'ELECTRONIC_PATCH_PANEL' || isPassivePanelType(type);
}

function portLabel(port: RackPort) {
  return `端口ID ${port.port_id} · ${port.port_name}`;
}

function uPosition(detail: DeviceDetail | undefined) {
  if (!detail) return '-';
  const start = Number(detail.device.startU || 1);
  const height = Math.max(1, Number(detail.device.uHeight || 1));
  return Array.from({ length: height }, (_, index) => `U${start + index}`).join(' / ');
}

const pointCatalog = useBasicData('info-point-types')
function infoPointTypeLabel(value?: string) {
  if (value && pointCatalog.byCode.value.has(value)) return pointCatalog.label(value)
  const normalized = String(value || '').trim().toUpperCase();
  if (['VOICE', 'PHONE', '语音'].includes(normalized)) return '语音';
  if (['DATA', 'NETWORK', '数据'].includes(normalized)) return '数据';
  if (['ACCESS_CONTROL', 'ACCESSCONTROL', '门禁'].includes(normalized)) return '门禁';
  if (['SURVEILLANCE', '监控'].includes(normalized)) return '监控';
  if (normalized === 'AP') return 'AP';
  if (['PRINTER', '打印机'].includes(normalized)) return '打印机';
  if (['OTHER', '其他'].includes(normalized)) return '其他';
  return value || '-';
}

function infoPointRowClass({ row }: { row: InfoPointOption }) {
  return row.id === selectedInfoPointPk.value ? 'planning-info-point-row--selected' : '';
}

function ledgerPath(link: PortLink) {
  const path = [`${link.switch_device_id} / ${link.switch_port_name}`];
  if (link.route_device_code) path.push(`${link.route_device_code} · U${link.route_start_u}`);
  if (link.port_b_id != null) path.push(`${link.panel_device_id} / ${link.panel_port_name}`);
  path.push(link.info_point_code || '未绑定信息点');
  return (link.crossRack ? `跨柜 · ${rackLabel(props.domains,link.switchRackId,link.switchRackName)} → ${rackLabel(props.domains,link.panelRackId,link.panelRackName)} ｜ ` : '') + path.join(' → ');
}

const checkingEndpoints = ref(false);
const planningError = ref('');
watch([() => props.rackId, direct, switchPortPk, panelPortPk, routeDeviceId], () => { planningError.value = ''; });

async function checkAndOpenPlanning() {
  const rackId = selectedSwitch.value?.device.rackId || props.rackId;
  const portAId = selectedSwitchPort.value?.id;
  const portBId = direct.value ? null : selectedPanelPort.value?.id;
  if (!portAId || portBId === undefined || checkingEndpoints.value) return;
  const route = routeDeviceId.value;
  const unchanged = () => route === routeDeviceId.value && rackId === (selectedSwitch.value?.device.rackId || props.rackId) && portAId === selectedSwitchPort.value?.id
    && portBId === (direct.value ? null : selectedPanelPort.value?.id);
  checkingEndpoints.value = true;
  planningError.value = '';
  try {
    await http.post(`/racks/${rackId}/planned-links/precheck`, { portAId, portBId, routeDeviceId: route });
    if (unchanged()) openPlanning();
  } catch (error) {
    if (unchanged()) planningError.value = readApiErrorMessage(error, '端口预检失败，请刷新后重试');
  } finally {
    checkingEndpoints.value = false;
  }
}

function openPlanning() {
  if (!writable()) return;
  planningError.value = '';
  if (!selectedSwitchPort.value || (!direct.value && !selectedPanelPort.value)) {
    ElMessage.warning('请先选择交换机端口和配线架端口');
    return;
  }
  editingLink.value = undefined;
  planningFloorId.value = undefined;
  planningRoomId.value = undefined;
  selectedInfoPointPk.value = undefined;
  infoPoints.value = [];
  endpointVisible.value = false;
  planningVisible.value = true;
  void loadInfoPoints();
}

function selectEndpointPorts(switchPortId: number, panelPortId: number | null) {
  switchRack.value=panelRack.value=undefined;
  const switchDetail = switchDevices.value.find((detail) => detail.ports.some((port) => port.id === switchPortId));
  const panelDetail = allPanels.value.find((detail) => detail.ports.some((port) => port.id === panelPortId));
  if (!switchDetail || (panelPortId != null && !panelDetail)) return false;
  switchRack.value=switchDetail.device.rackId || undefined;
  panelRack.value=panelDetail?.device.rackId || undefined;
  routeDeviceId.value = undefined;
  setPath(panelDetail);
  switchDevicePk.value = switchDetail.device.id;
  panelDevicePk.value = panelDetail?.device.id;
  switchPortPk.value = switchPortId;
  panelPortPk.value = panelPortId ?? undefined;
  return true;
}

async function openForPorts(switchPortId: number, panelPortId: number | null) {
  if (!selectEndpointPorts(switchPortId, panelPortId)) {
    ElMessage.error('所选端口不在当前机柜快照中，请刷新后重试');
    return;
  }
  openPlanning();
}

async function moveEnd(link: PortLink, end: 'SWITCH' | 'PANEL') {
  const target = end === 'SWITCH' ? selectedSwitchPort.value : selectedPanelPort.value;
  const device = end === 'SWITCH' ? selectedSwitch.value : selectedPanel.value;
  if (!target || !device || !eligible(target) || saving.value) return;
  const path = props.domains?.racks.find(r => r.rack_id === device.device.rackId)?.path;
  try {
    await ElMessageBox.confirm(
      `将规划 #${link.id} 的${end === 'SWITCH' ? '交换机' : '配线架'}端移至 ${path || ''} / ${device.device.deviceId} / ${target.port_name}？仅修改规划，须重新核验实际接线。`,
      '移动规划端点', { type: 'warning' });
  } catch { return; }
  if (!writable()) return;
  saving.value = true;
  try {
    await http.patch(`/racks/${link.rack_id}/planned-links/${link.id}/endpoint`, {
      movingEnd: end, targetPortId: target.id, expectedVersion: link.version
    });
    switchPortPk.value = panelPortPk.value = undefined;
    endpointVisible.value = false;
    ElMessage.success('规划端点已移动，请核验实际接线');
    emit('refresh');
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error,'端点移动失败，请刷新后重试'));
  } finally { saving.value = false; }
}

async function openInfoPointEditor(link: PortLink) {
  await loadRemote(link.switchRackId);
  await loadRemote(link.panelRackId || undefined);
  if (!writable()) return;
  if (!selectEndpointPorts(Number(link.port_a_id), link.port_b_id)) {
    ElMessage.error('规划链路端点无法定位，请刷新后重试');
    return;
  }
  editingLink.value = link;
  routeDeviceId.value = link.route_device_id ?? undefined;
  planningFloorId.value = undefined;
  planningRoomId.value = undefined;
  selectedInfoPointPk.value = link.info_point_id ?? undefined;
  infoPoints.value = [];
  endpointVisible.value = false;
  planningVisible.value = true;
  await loadInfoPoints(false);
}

async function loadInfoPoints(resetSelection = true) {
  const request = ++infoRequest;
  loadingInfoPoints.value = false;
  if (resetSelection) selectedInfoPointPk.value = undefined;
  infoPoints.value = [];
  if (!canSelectInfoPoint.value) return;
  loadingInfoPoints.value = true;
  try {
    const { data } = await http.get<InfoPointOption[]>(`/racks/${selectedSwitch.value?.device.rackId || props.rackId}/available-info-points`, {
      params: {
        ...(direct.value ? { switchPortId: selectedSwitchPort.value?.id } : { panelPortId: selectedPanelPort.value?.id }),
        floorId: planningFloorId.value,
        roomId: planningRoomId.value,
        keyword: infoPointKeyword.value.trim() || undefined,
        excludeLinkId: editingLink.value?.id
      }
    });
    if (request === infoRequest) infoPoints.value = data;
  } catch (error) {
    if (request === infoRequest) ElMessage.error(readApiErrorMessage(error, '可用信息点加载失败'));
  } finally {
    if (request === infoRequest) loadingInfoPoints.value = false;
  }
}

async function createPlannedLink() {
  if (!canConfirm.value || !selectedSwitchPort.value) return;
  if (!writable()) return;
  saving.value = true;
  try {
    if (editingLink.value) {
      await http.put(`/racks/${editingLink.value?.rack_id || props.rackId}/planned-links/${editingLink.value.id}/info-point`, {
        routeDeviceId: direct.value ? routeDeviceId.value ?? null : undefined,
        infoPointId: selectedInfoPointPk.value, expectedVersion: editingLink.value.version
      });
    } else {
      await http.post(`/racks/${selectedSwitch.value?.device.rackId || props.rackId}/planned-links`, {
        routeDeviceId: direct.value ? routeDeviceId.value : undefined,
        portAId: selectedSwitchPort.value.id,
        portBId: direct.value ? null : selectedPanelPort.value?.id,
        infoPointId: selectedInfoPointPk.value,
        label: direct.value ? `直连 ${selectedSwitch.value?.device.deviceId}:${selectedSwitchPort.value.port_id}` : `${selectedSwitch.value?.device.deviceId}:${selectedSwitchPort.value.port_id}-${selectedPanel.value?.device.deviceId}:${selectedPanelPort.value?.port_id}`
      });
    }
    planningVisible.value = false;
    ElMessage.success(editingLink.value ? '规划链路已更新' : '规划链路已创建');
    emit('refresh');
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, '创建规划失败'));
  } finally {
    saving.value = false;
  }
}

function clearInfoPointSelection() {
  selectedInfoPointPk.value = undefined;
}

async function confirmWiring(link: PortLink) {
  try {
    await ElMessageBox.confirm(ledgerPath(link), '已现场核对普通跳线与固定布线？', { confirmButtonText: '确认接线', cancelButtonText: '取消' });
    if (!writable()) return;
    await http.post(`/racks/${link.rack_id}/planned-links/${link.id}/confirm-wiring`, { expectedVersion: link.version });
    ElMessage.success('已记录现场确认');
    emit('refresh');
  } catch (error) {
    if (error !== 'cancel' && error !== 'close') ElMessage.error(readApiErrorMessage(error, '接线确认失败'));
  }
}

async function reverifyLink(link: PortLink) {
  verifyingLinkId.value = Number(link.id);
  try {
    await http.post(`/racks/${link.rack_id}/planned-links/${link.id}/verify`);
    ElMessage.success('已发送配线架状态查询，正在等待目标端口的 RFID 读数');
    emit('refresh');
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, '重新核验失败'));
  } finally {
    verifyingLinkId.value = undefined;
  }
}

function stopMappingPolling() {
  if (mappingPollTimer) {
    window.clearTimeout(mappingPollTimer);
    mappingPollTimer = undefined;
  }
}

async function pollMappingCommand(commandId: number, rackId: number) {
  try {
    const { data } = await http.get<MappingCommandStatus>(`/racks/${rackId}/mapping-sync/commands/${commandId}`);
    mappingCommand.value = data;
    if (!mounted) return;
    if (!data.terminal) {
      mappingPollTimer = window.setTimeout(() => void pollMappingCommand(commandId, rackId), 2000);
      return;
    }
    stopMappingPolling();
    mappingSyncingLinkId.value = undefined;
    mappingSyncingDtuId.value = undefined;
    if (data.status === 'success') {
      ElMessage.success(`映射同步已确认：${data.resultMessage || data.commandNo || commandId}`);
    } else {
      ElMessage.error(data.errorMessage || data.resultMessage || `映射同步${data.status}`);
    }
    const target = recheck.value;
    recheck.value = undefined;
    if (target && writable()) {
      void syncAllMappings({ rack_id:target.rackId, dtu_id:target.dtuId }, target.linkId, true);
    }
    emit('refresh');
  } catch (error) {
    recheck.value = undefined;
    stopMappingPolling();
    mappingSyncingLinkId.value = undefined;
    mappingSyncingDtuId.value = undefined;
    ElMessage.error(readApiErrorMessage(error, '映射同步结果查询失败'));
  }
}

function startMappingPolling(commandId: number, rackId: number) {
  stopMappingPolling();
  mappingCommand.value = undefined;
  void pollMappingCommand(commandId, rackId);
}

async function syncPlannedLinkMapping(link: PortLink, mode: 'CURRENT' | 'CLEAR') {
  if (!link.dtu_id) {
    ElMessage.warning('该规划链路尚未绑定真实 DTU，不能同步期望映射');
    return;
  }
  if (mode === 'CURRENT') return syncAllMappings(link, link.id);
  try {
    await ElMessageBox.confirm(
      `确认清除端口 ${link.panel_device_id} / ${link.panel_port_id} 的期望映射？`,
      '同步期望映射',
      { type: 'warning', confirmButtonText: '确认下发', cancelButtonText: '取消' }
    );
  } catch {
    return;
  }
  if (!writable()) return;
  mappingSyncingLinkId.value = Number(link.id);
  try {
    const { data } = await http.post<{ commandId: number }>(
      `/racks/${link.rack_id}/planned-links/${link.id}/mapping-sync`,
      { mode }
    );
    ElMessage.info(`映射命令已发布，正在等待 3.8 response（命令 ${data.commandId}）`);
    startMappingPolling(data.commandId, link.rack_id);
  } catch (error) {
    mappingSyncingLinkId.value = undefined;
    ElMessage.error(readApiErrorMessage(error, '映射同步失败'));
  }
}

const review = ref<MappingSyncPreview>();
const panels = computed(() => [...new Set(review.value?.ports.map(p => p.panel_id))]);
const chosen = ref<string[]>([]);
const showUnchanged = ref(false);
const selectedRows = computed(() => review.value?.ports.filter(p => review.value?.linkId || chosen.value.includes(p.panel_id)) || []);
watch([review, chosen], () => {
  approvals.value = [];
  confirmedClear.value = false;
}, { deep: true });
watch(review, () => { chosen.value = []; });
const confirmedClear = ref(false);
const approvals = ref<number[]>([]);
const progress = ref('');
const changes = computed(() => selectedRows.value.filter(p => p.changed));
const ready = computed(() => selectedRows.value.length > 0 && changes.value.every(p => !p.blocked && approvals.value.includes(p.id))
  && (!clearCount.value || confirmedClear.value));
const recheck = ref<MappingSyncPreview>();
const reading = ref(false);
const sending = ref(false);
const mappingBusy = computed(() => reading.value || sending.value || !!mappingSyncingDtuId.value || !!mappingSyncingLinkId.value);
const clearCount = computed(() => selectedRows.value.filter(p => !p.observed_uid).length);
let readVersion = 0;

function closeReview() {
  showUnchanged.value = false;
  ++readVersion;
  reading.value = false;
  review.value = undefined;
  progress.value = '';
  approvals.value = [];
  confirmedClear.value = false;
}
watch([() => props.rackId, () => props.canOperate], closeReview);
onUnmounted(closeReview);

async function syncAllMappings(link: MappingTarget, linkId?: number, verifyOnly = false) {
  if (!link.dtu_id || !writable() || reading.value || sending.value || mappingSyncingDtuId.value) return;
  closeReview();
  const version = readVersion;
  const base = `/racks/${link.rack_id}/mapping-sync/dtus/${link.dtu_id}`;
  reading.value = true;
  progress.value = verifyOnly ? "正在复核执行后的物理状态" : "正在主动查询 DTU，等待全部目标面板回包";
  try {
    const { data: query } = await http.post<{ queryId: number }>(`${base}/live-preview`, null, { params:{ linkId } });
    while (version === readVersion) {
      const { data } = await http.get<MappingSyncPreview>(`${base}/live-preview/${query.queryId}`);
      if (version !== readVersion || !writable()) return;
      if (data.status === 'success' && data.reviewId && data.ports?.length) {
        if (verifyOnly) {
          const differences = data.ports.filter(p => p.changed).length;
          const text = `物理复核 #${query.queryId}，${differences} 个端口与平台期望不符。未独立读回设备期望配置。`;
          if (differences) ElMessage.warning(text);
          else ElMessage.info(text);
          emit('refresh');
        } else review.value = data;
        return;
      }
      if (!['running', 'pending'].includes(data.status)) {
        ElMessage.error([data.message || '未取得完整的配线架采样', ...(data.missing || [])].join(' · '));
        return;
      }
      if (data.total && data.missing) progress.value = `已收到 ${data.total - data.missing.length}/${data.total}，等待 ${data.missing.join('、')}，按各面板最新上报核对`;
      await new Promise(resolve => window.setTimeout(resolve, 2000));
    }

  } catch (error) {
    if (version === readVersion) ElMessage.error(readApiErrorMessage(error, 'DTU 采集失败，未下发映射'));
  } finally {
    if (version === readVersion) reading.value = false;
  }
}

async function confirmMappings() {
  const preview = review.value;
  if (!preview || !writable() || sending.value || !ready.value) return;
  const panelIds = preview.linkId ? undefined : [...chosen.value];
  if (panelIds) {
    const scope = "DTU " + preview.dtuCode + " 将全量下发 " + preview.ports.length + " 个端口。采用配线架 " +
      panelIds.join("、") + " 的实测状态，变更 " + changes.value.length + " 项，空端口 " + clearCount.value +
      " 个。其余 " + (panels.value.length - panelIds.length) + " 个配线架保留已确认期望值。";
    try {
      await ElMessageBox.confirm(scope, '再次确认下发范围', { confirmButtonText: '确认下发', type: 'warning' });
    } catch { return; }
    if (review.value !== preview || !writable() || !ready.value || sending.value ||
        JSON.stringify(panelIds) !== JSON.stringify(chosen.value)) return;
  }
  sending.value = true;
  try {
    const { data } = await http.post<{ commandId: number; mappingCount: number }>(
      `/racks/${preview.rackId}/mapping-sync/dtus/${preview.dtuId}/live-preview/confirm`,
      { queryId: preview.queryId, reviewId: preview.reviewId, panelIds, approvedIds: approvals.value, confirmClear: confirmedClear.value }
    );
    ElMessage.info(`已发布 ${data.mappingCount} 条映射，正在等待 3.8 response（命令 ${data.commandId}）`);
    if (mounted) {
      recheck.value = preview;
      mappingSyncingDtuId.value = preview.dtuId;
      startMappingPolling(data.commandId, preview.rackId);
    }
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, '下发结果未确认，请核对命令记录'));
  } finally {
    closeReview();
    sending.value = false;
  }
}

function mappingStatusLabel(status?: string) {
  return ({ PENDING: '待发布', PUBLISHED: '已发布待确认', APPLIED: 'DTU 已确认', FAILED: '下发失败' } as Record<string, string>)[String(status || '').toUpperCase()] || '未配置';
}

function hasManagedMapping(link: PortLink) {
  return Boolean(
    link.mapping_expected_jumper_uid
    || link.mapping_pending_jumper_uid
    || link.mapping_applied_jumper_uid
  );
}

function chooseLink(link: PortLink) {
  emit('linkSelect', link);
}

async function publishMappingCommand(link: PortLink, mode: 'CURRENT' | 'CLEAR') {
  const { data } = await http.post<{ commandId: number }>(
    `/racks/${link.rack_id}/planned-links/${link.id}/mapping-sync`,
    { mode }
  );
  return data.commandId;
}

async function waitForMappingCommand(commandId: number, rackId: number) {
  for (let attempt = 0; attempt < 33; attempt += 1) {
    const { data } = await http.get<MappingCommandStatus>(`/racks/${rackId}/mapping-sync/commands/${commandId}`);
    mappingCommand.value = data;
    if (data.terminal) {
      if (String(data.status).toLowerCase() !== 'success') {
        throw new Error(data.errorMessage || data.resultMessage || `映射清除${data.status}`);
      }
      return data;
    }
    await new Promise((resolve) => window.setTimeout(resolve, 2000));
  }
  throw new Error('等待 DTU 3.8 response 超时，规划链路未移除');
}

onUnmounted(stopMappingPolling);

function startEndpoint(portId?: number) {
  routeDeviceId.value = undefined;
  switchRack.value = panelRack.value = undefined;
  switchDevicePk.value = panelDevicePk.value = undefined;
  switchPortPk.value = panelPortPk.value = undefined;
  if (!portId) return;
  const item = allDetails.value.find(d => d.ports.some(p => p.id === portId && eligible(p)));
  if (!item) return;
  if (isSwitch(item)) {
    switchRack.value = item.device.rackId || undefined;
    switchDevicePk.value = item.device.id;
    switchPortPk.value = portId;
  } else if (isPanel(item)) {
    setPath(item);
    panelRack.value = item.device.rackId || undefined;
    panelDevicePk.value = item.device.id;
    panelPortPk.value = portId;
  }
}

defineExpose({ openForPorts, startEndpoint });


async function removeLink(link: PortLink) {
  let clearMappingFirst = false;
  try {
    if (hasManagedMapping(link)) {
      await ElMessageBox.confirm(
        `该链路仍保存期望或已应用 RFID 映射。建议先向 DTU ${link.dtu_code || link.dtu_id || '-'} 下发清除，收到 3.8 成功响应后再移除规划；也可仅移除规划并保留设备侧映射。`,
        '映射仍受管理',
        {
          type: 'warning',
          distinguishCancelAndClose: true,
          confirmButtonText: '先清除映射再移除',
          cancelButtonText: '仅移除规划'
        }
      );
      clearMappingFirst = true;
    } else {
      await ElMessageBox.confirm(
        `确认移除 ${ledgerPath(link)} 的规划链路？`,
        '移除规划链路',
        { type: 'warning', confirmButtonText: '确认移除', cancelButtonText: '取消' }
      );
    }
  } catch (action) {
    if (hasManagedMapping(link) && action === 'cancel') {
      clearMappingFirst = false;
    } else {
      return;
    }
  }
  if (!writable()) return;
  mappingSyncingLinkId.value = Number(link.id);
  try {
    if (clearMappingFirst) {
      const commandId = await publishMappingCommand(link, 'CLEAR');
      ElMessage.info(`清除命令 ${commandId} 已发布；确认成功前不会移除规划链路`);
      await waitForMappingCommand(commandId, link.rack_id);
    }
    if (!writable()) {
      ElMessage.warning('操作环境已变化，规划未移除，请刷新核对映射状态');
      return;
    }
    await http.delete(`/racks/${link.rack_id}/planned-links/${link.id}`, { params: { expectedVersion: link.version } });
    ElMessage.success(clearMappingFirst ? 'DTU 已确认清除映射，规划链路已移除' : '规划链路已移除');
    emit('refresh');
  } catch (error) {
    const localMessage = error instanceof Error && !(error as { response?: unknown }).response ? error.message : undefined;
    ElMessage.error(localMessage || readApiErrorMessage(error, '移除规划链路失败'));
  } finally {
    mappingSyncingLinkId.value = undefined;
  }
}
</script>

<template>
  <div class="rack-link-planning-panel">
    <el-dialog v-if="canOperate" v-model="endpointVisible" append-to-body width="min(720px, 94vw)"
      :title="moving ? '移动规划端点' : '新建链路'">
    <section class="planning-section endpoint-planning-section">
      <div class="planning-heading">
        <h4>选择端口</h4>
        <el-tag :type="selectedSwitchPort && (direct || selectedPanelPort) ? 'success' : 'info'">
          {{ selectedSwitchPort && (direct || selectedPanelPort) ? '已选择端口' : '请选择端口' }}
        </el-tag>
      </div>

      <el-radio-group v-model="linkMode" aria-label="链路场景" size="small" @change="changeMode">
        <el-radio-button value="DIRECT">直连信息点</el-radio-button>
        <el-radio-button value="ELECTRONIC">电子配线架</el-radio-button>
      </el-radio-group>
      <template v-if="linkMode === 'DIRECT'">
        <el-checkbox v-model="viaPanel" @change="clearPanelSelection">经过普通配线架端口</el-checkbox>
        <p class="planning-mode-help">{{ viaPanel ? '从其他设备中选择配线架及端口，接线后需人工确认。' : '可登记同柜理线架等无端口设备，仅记录走线，可供多条链路共用。' }}</p>
      </template>
      <p v-else class="planning-mode-help">交换机 → RFID 跳线 → 电子配线架 → 网线 → 信息点。可通过 RFID 核验配线架端。</p>

      <div class="endpoint-block">
        <strong><span class="step-index">1</span>交换机端口</strong>
        <div class="endpoint-fields">
          <el-select v-if="availableRacks.length" v-model="switchRack" filterable placeholder="交换机机柜" @change="changeRack('switch',$event)">
            <el-option v-for="r in availableRacks" :key="r.rack_id" :label="r.path" :value="r.rack_id" />
          </el-select>
          <el-select v-model="switchDevicePk" filterable placeholder="交换机">
            <el-option v-for="detail in switchDevices" :key="detail.device.id" :label="detail.device.deviceId" :value="detail.device.id" />
          </el-select>
          <el-select v-model="switchPortPk" filterable placeholder="端口" :disabled="!switchDevicePk">
            <el-option v-for="port in switchPorts.filter(eligible)" :key="port.id" :label="portLabel(port)" :value="port.id" />
          </el-select>
        </div>
        <div v-if="selectedSwitchPort" class="endpoint-confirm">
          <span>设备ID：<b>{{ selectedSwitch?.device.deviceId }}</b></span>
          <span>U位：<b>{{ uPosition(selectedSwitch) }}</b></span>
          <span>端口名称：<b>{{ selectedSwitchPort.port_name }}</b></span>
        </div>
      </div>

      <div v-if="direct && !moving" class="endpoint-confirm">
        <span>途经设备</span>
        <el-select v-model="routeDeviceId" clearable filterable aria-label="途经设备" placeholder="理线架等无端口设备（可选）"
            :disabled="!selectedSwitch" no-data-text="该机柜没有可选的无端口设备">
            <el-option v-for="item in routeDevices" :key="item.device.id" :value="item.device.id"
              :label="[item.device.deviceId, item.device.model, uPosition(item)].filter(Boolean).join(' · ')" />
          </el-select>
      </div>
      <div v-if="!direct" class="endpoint-block">
        <strong><span class="step-index">2</span>{{ panelLabel }}端口</strong>
        <div class="endpoint-fields">
          <el-select v-if="availableRacks.length" v-model="panelRack" filterable placeholder="配线架机柜" @change="changeRack('panel',$event)">
            <el-option v-for="r in availableRacks" :key="r.rack_id" :label="r.path" :value="r.rack_id" />
          </el-select>
          <el-select v-model="panelDevicePk" filterable :placeholder="panelLabel">
            <el-option v-for="detail in panelDevices" :key="detail.device.id" :label="detail.device.deviceId" :value="detail.device.id" />
          </el-select>
          <el-select v-model="panelPortPk" filterable placeholder="端口" no-data-text="没有可选的 RJ45 业务端口" :disabled="!panelDevicePk">
            <el-option v-for="port in panelPorts.filter(eligible)" :key="port.id" :label="portLabel(port)" :value="port.id" />
          </el-select>
        </div>
        <p v-if="!panelDevices.length" class="planning-mode-help">未找到{{ panelLabel }}，请切换机柜或在设备管理{{ viaPanel ? '的「其他设备」' : '' }}中核对上架位置。</p>
        <p v-else-if="panelPortHint" class="planning-mode-help">{{ panelPortHint }}</p>
        <div v-if="selectedPanelPort" class="endpoint-confirm">
          <span>设备ID：<b>{{ selectedPanel?.device.deviceId }}</b></span>
          <span>U位：<b>{{ uPosition(selectedPanel) }}</b></span>
          <span>端口名称：<b>{{ selectedPanelPort.port_name }}</b></span>
        </div>
      </div>

      <div v-if="canOperate && !moving" class="rack-link-actions endpoint-create-action">
        <el-alert v-if="planningError" type="error" :title="planningError" :closable="false" />
        <el-button type="primary" :icon="Connection" :disabled="!selectedSwitchPort || (!direct && !selectedPanelPort)" @click="checkAndOpenPlanning" :loading="checkingEndpoints">继续选择信息点</el-button>
      </div>
        <div v-if="moving && selectedLink && selectedLink.source === 'MANUAL'">
          <small>在上方选择空闲端口，可移动此链路的对应端点。</small>
          <el-button size="small" :disabled="!selectedSwitchPort || !eligible(selectedSwitchPort) || saving" @click="moveEnd(selectedLink, 'SWITCH')">移动交换机端</el-button>
          <el-button v-if="selectedLink.port_b_id && !direct" size="small" :disabled="!selectedPanelPort || !eligible(selectedPanelPort) || saving" @click="moveEnd(selectedLink, 'PANEL')">移动配线架端</el-button>
        </div>
    </section>
    </el-dialog>

    <div v-if="!collapsed" class="ledger-grip" role="separator" tabindex="0" aria-label="调整链路台账高度"
      aria-orientation="horizontal" :aria-valuenow="ledgerHeight" @pointerdown="startResize"
      @pointermove="resizing && resizeLedger(resizing.height + resizing.y - $event.clientY)"
      @lostpointercapture="resizing = undefined" @keydown.up.prevent="resizeLedger(ledgerHeight + 24)"
      @keydown.down.prevent="resizeLedger(ledgerHeight - 24)" />
    <div class="ledger-bar">
      <h4>链路台账</h4>
      <el-tag type="info" size="small">{{ filteredLinks.length }} / {{ snapshot.plannedLinks.length }} 条</el-tag>
      <div class="link-ledger-filters">
        <el-input v-model="linkKeyword" clearable placeholder="搜索设备、端口、信息点或 DTU" />
        <el-select v-model="linkStateFilter" clearable placeholder="全部核验状态">
          <el-option label="核验中" value="PENDING" />
          <el-option label="直连信息点" value="DIRECT" />
          <el-option label="普通配线架" value="PASSIVE" />
          <el-option label="正确连接" value="CORRECT" />
          <el-option label="非法插入" value="ILLEGAL_CONNECT" />
          <el-option label="非法拔出" value="ILLEGAL_DISCONNECT" />
          <el-option label="空闲" value="IDLE" />
          <el-option label="未知" value="UNKNOWN" />
        </el-select>
        <el-select v-model="linkSourceFilter" clearable placeholder="全部来源">
          <el-option label="手动创建" value="MANUAL" />
          <el-option label="静态导入" value="STATIC" />
        </el-select>
      </div>

      <el-checkbox v-if="explicitSelection" v-model="crossOnly" size="small">仅跨柜</el-checkbox>
      <el-button v-if="canOperate" type="primary" size="small" :icon="Connection" @click="moving=false; routeDeviceId=undefined; endpointVisible=true">新建链路</el-button>
      <el-dropdown v-if="canOperate && dtuGroups.length" @command="syncAllMappings($event)" trigger="click">
        <el-button size="small" :loading="reading || !!mappingSyncingDtuId" :disabled="sending || !!mappingSyncingLinkId">DTU 期望映射下发 ▾</el-button>
        <template #dropdown>
          <el-dropdown-menu>
            <el-dropdown-item v-for="target in dtuGroups" :key="target.dtu_id" :command="target">
              采集 {{ target.dtu_code || 'DTU ' + target.dtu_id }} 全部端口 RFID
            </el-dropdown-item>
          </el-dropdown-menu>
        </template>
      </el-dropdown>
      <el-button link :aria-expanded="!collapsed" @click="collapsed=!collapsed">{{ collapsed ? '展开台账' : '收起台账' }}</el-button>
    </div>
    <section v-show="!collapsed" ref="ledger" class="planning-section ledger-body" :style="{height:ledgerHeight+'px'}">
      <el-table :data="filteredLinks" row-key="id" size="small" height="100%"
        :row-class-name="rowClass" @row-click="chooseLink" :empty-text="snapshot.plannedLinks.length ? '没有符合筛选条件的链路' : '暂无规划链路'">
        <el-table-column v-if="explicitSelection" label="起点机柜" min-width="115" show-overflow-tooltip>
          <template #default="{row}">{{ rackLabel(domains,row.switchRackId,row.switchRackName) }}</template>
        </el-table-column>
        <el-table-column label="交换机 / 端口" min-width="145" show-overflow-tooltip>
          <template #default="{row}">{{ [row.switch_device_id, row.switch_port_name].filter(Boolean).join(' / ') || '—' }}</template>
        </el-table-column>
        <el-table-column label="管理 / 操作" width="126">
          <template #default="{row}">
            <span class="switch-observation" :title="switchObservation(row).hint">{{ switchObservation(row).label }}</span>
          </template>
        </el-table-column>
        <el-table-column v-if="explicitSelection" label="终点机柜" min-width="115" show-overflow-tooltip>
          <template #default="{row}">{{ row.port_b_id ? rackLabel(domains,row.panelRackId,row.panelRackName) : '直连' }}</template>
        </el-table-column>
        <el-table-column label="途经设备 / 配线架端口" min-width="145" show-overflow-tooltip>
          <template #default="{row}">{{ row.port_b_id ? [row.panel_device_id, row.panel_port_name].filter(Boolean).join(' / ') || '—' : row.route_device_code ? `经 ${row.route_device_code} · U${row.route_start_u}` : '直连' }}</template>
        </el-table-column>
        <el-table-column label="信息点" min-width="108" show-overflow-tooltip>
          <template #default="{row}">{{ row.info_point_code || '未绑定' }}</template>
        </el-table-column>
        <el-table-column label="核验状态" width="140">
          <template #default="{row}">
            <span v-if="row.verification_state === 'PASSIVE'">{{ row.wiring_confirmed_at ? '已人工确认' : row.info_point_id ? '待人工确认' : '待绑定信息点' }}</span>
            <RfidStatus v-else :state="ledgerState(row)" />
            <small v-if="row.verification_state === 'PENDING' && sampleFor(row)"> 核验中</small>
          </template>
        </el-table-column>
        <el-table-column label="映射状态" min-width="115" show-overflow-tooltip>
          <template #default="{row}">{{ !row.port_b_id || row.verification_state === 'PASSIVE' ? 'RFID 不适用' : row.mapping_version ? mappingStatusLabel(row.mapping_sync_status) : '未配置' }}</template>
        </el-table-column>
        <el-table-column label="操作" align="center" width="116" fixed="right">
          <template #default="{row}">
            <el-button link type="primary" @click.stop="chooseLink(row)">定位</el-button>
            <el-button link type="primary" @click.stop="chooseLink(row); diagnosticId=row.id">详情</el-button>
          </template>
        </el-table-column>
      </el-table>
    </section>
    <el-drawer append-to-body destroy-on-close title="链路详情与诊断" header-class="rack-diagnosis-header" size="min(720px, 94vw)"
      :model-value="!!diagnosticId && diagnosticId === selectedLink?.id" @close="diagnosticId=undefined">
      <LinkHealth v-if="selectedLink && diagnosticId === selectedLink.id" :key="selectedLink.id"
        :filter="{linkId:Number(selectedLink.id)}" v-slot="{ result, failure, refresh }">
        <RackLinkDetail :key="selectedLink.id" :link="selectedLink" :sample="panelSample" :rack="snapshot.rack" :domains="domains"
          :result="result" :failure="failure" :mapping-label="mappingStatusLabel(selectedLink.mapping_sync_status)"
          @refresh="refresh" />
      </LinkHealth>
      <template #footer>
        <div v-if="selectedLink" class="link-footer">
          <el-button link type="primary" @click="chooseLink(selectedLink); diagnosticId=undefined">定位机柜</el-button>
          <template v-if="canOperate">
            <el-dropdown trigger="click" :disabled="mappingBusy">
              <el-button text>更多操作 <el-icon><ArrowDown /></el-icon></el-button>
              <template #dropdown>
                <el-dropdown-menu v-if="selectedLink && canOperate">
                  <template v-if="selectedLink.source === 'MANUAL'">
                    <el-dropdown-item @click="moving=true; endpointVisible=true">移动端点</el-dropdown-item>
                    <el-dropdown-item @click="openInfoPointEditor(selectedLink)">{{ !selectedLink.port_b_id ? '编辑直连走线与信息点' : selectedLink.info_point_id ? '变更信息点' : '补充信息点' }}</el-dropdown-item>
                  </template>
                  <el-dropdown-item v-if="selectedLink.port_b_id && selectedLink.dtu_id" :divided="selectedLink.source === 'MANUAL'"
                    @click="syncPlannedLinkMapping(selectedLink, 'CLEAR')"><el-text type="warning">清除期望映射</el-text></el-dropdown-item>
                  <el-dropdown-item @click="removeLink(selectedLink)"><el-text type="danger">移除规划链路</el-text></el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
            <el-button v-if="selectedLink.port_b_id && selectedLink.dtu_id" type="primary" plain :disabled="mappingBusy"
              :loading="reading" @click="syncPlannedLinkMapping(selectedLink, 'CURRENT')">采用当前 UID</el-button>
            <el-button v-if="selectedLink.verification_state === 'PASSIVE' && selectedLink.info_point_id && !selectedLink.wiring_confirmed_at"
              type="primary" @click="confirmWiring(selectedLink)">现场确认接线</el-button>
            <el-button v-if="selectedLink.port_b_id && selectedLink.verification_state !== 'PASSIVE'" type="primary" :loading="verifyingLinkId === Number(selectedLink.id)"
              @click="reverifyLink(selectedLink)">重新核验</el-button>
          </template>
        </div>
        <div v-if="mappingCommand?.commandId" class="mapping-command-hint">本工作台最近命令 {{ mappingCommand.commandNo || mappingCommand.commandId }} · {{ mappingCommand.status }}</div>
      </template>
    </el-drawer>

    <el-dialog :model-value="reading || !!review" append-to-body width="min(1020px, 94vw)"
      :title="review?.linkId ? '采用当前 UID · 单端口' : '同步该 DTU 全部端口映射'" :close-on-click-modal="false" :show-close="!sending"
      :close-on-press-escape="!sending" @close="closeReview">
      <el-alert v-if="reading" :title="progress" :closable="false" />
      <template v-if="review">
        <p>DTU {{ review.dtuCode }} · 查询 #{{ review.queryId }} · {{ displayTime(review.queryPublishedAt) }} · 按查询后 {{ panels.length }} 个在线面板最新上报核对，共 {{ review.ports.length }} 个端口，涉及其他机柜或未上架 {{ review.outsideCurrentRackPortCount }} 个。</p>
        <template v-if="!review.linkId">
          <el-checkbox :model-value="chosen.length === panels.length" :indeterminate="!!chosen.length && chosen.length < panels.length"
            @change="chosen = $event ? [...panels] : []">全选配线架（已选 {{ chosen.length }}/{{ panels.length }}）</el-checkbox>
          <el-checkbox-group v-model="chosen">
            <el-checkbox v-for="id in panels" :key="id" :value="id">{{ id }}</el-checkbox>
          </el-checkbox-group>
          <p>整台 DTU 全量下发，仅选中配线架采用实测状态。未选配线架保留已确认期望值，无法确认时禁止下发。</p>
        </template>
        <p>选中范围内保持 {{ selectedRows.length - changes.length }} 项，变更 {{ changes.length }} 项，已批准 {{ approvals.length }} 项，空端口 {{ clearCount }} 个。请逐项确认，未全部批准不会下发。</p>
        <el-checkbox v-if="selectedRows.length > changes.length" v-model="showUnchanged">显示一致项（{{ selectedRows.length - changes.length }}）</el-checkbox>
        <el-table :data="showUnchanged ? selectedRows : selectedRows.filter(row => row.changed || row.blocked)" empty-text="无差异项" max-height="400" size="small" border>
          <el-table-column label="采用" width="104" fixed>
            <template #default="{row}">
              <span v-if="row.blocked">未规划，禁止</span>
              <el-checkbox-group v-else-if="row.changed" v-model="approvals">
                <el-checkbox :value="row.id">批准</el-checkbox>
              </el-checkbox-group>
              <span v-else>已核对一致</span>
            </template>
          </el-table-column>
          <el-table-column label="所在机柜" min-width="108"><template #default="{row}">{{ rackLabel(domains, row.rack_id, row.rack_name) || '未上架' }}</template></el-table-column>
          <el-table-column prop="panel_id" label="配线架" min-width="142" />
          <el-table-column prop="port_no" label="端口" width="58" />
          <el-table-column prop="raw_dtu_status" label="物理状态" width="128" />
          <el-table-column prop="mqtt_msg_id" label="上报 msg_id" min-width="130" show-overflow-tooltip />
          <el-table-column label="硬件采样时间" min-width="148"><template #default="{row}">{{ new Date(row.physical_payload_timestamp).toLocaleString() }}</template></el-table-column>
          <el-table-column label="原期望 UID" min-width="152"><template #default="{row}">{{ row.expected_jumper_uid || '未设置' }}</template></el-table-column>
          <el-table-column label="实测 → 新期望 UID" min-width="156"><template #default="{row}">{{ row.observed_uid || '空端口' }}</template></el-table-column>
          <el-table-column label="操作" align="center" width="80"><template #default="{row}">
            <el-tag :type="!row.observed_uid ? 'danger' : row.expected_jumper_uid === row.observed_uid ? 'info' : 'warning'">
              {{ !row.changed ? '保持' : row.observed_uid ? '更新' : '清除' }}
            </el-tag>
          </template></el-table-column>
        </el-table>
        <el-checkbox v-if="clearCount" v-model="confirmedClear">确认清除 {{ clearCount }} 个空端口的设备期望约束（含原本为空的端口）</el-checkbox>
      </template>
      <template #footer>
        <el-button :disabled="sending" @click="closeReview">取消</el-button>
        <el-button v-if="review" type="primary" :loading="sending" :disabled="!ready" @click="confirmMappings">{{ review.linkId ? '确认单端下发' : '确认全量下发' }}</el-button>
      </template>
    </el-dialog>

    <el-dialog
      v-model="planningVisible"
      :title="editingLink ? (direct ? '编辑直连走线与信息点' : '编辑规划信息点') : '创建规划'"
      width="min(1180px, calc(100vw - 32px))"
      class="planning-dialog"
      append-to-body
    >
      <div class="planning-building-context">
        <el-tag type="primary" effect="light">固定楼栋：{{ fixedBuildingName }}</el-tag>
      </div>

      <p v-if="!direct && selectedPanel">
        {{ selectedSwitch?.device.rackId!==selectedPanel.device.rackId?'跨柜规划':'柜内规划' }}
        · {{ rackLabel(domains, selectedSwitch?.device.rackId) }} → {{ rackLabel(domains, selectedPanel?.device.rackId) }}
        <span v-if="viaPanel"> · 普通配线架，规划后需人工确认接线</span>
        <span v-else> · RFID 目标 {{ selectedPanel.device.dtuCode || '未确认' }} / {{ selectedPanel.device.deviceId }} / {{ selectedPanelPort?.port_id }}</span>
        <strong v-if="selectedPanel.device.controllingDtuId && selectedPanel.device.controllingDtuId!==domains?.racks.find(r=>r.rack_id===selectedSwitch?.device.rackId)?.default_dtu_id"> · 两端管理域不同或待指定</strong>
        · 规划不代表实际接线
      </p>
      <div class="planning-filter-row">
        <label class="planning-filter-label">楼层</label>
        <el-select v-model="planningFloorId" clearable filterable placeholder="全部楼层">
          <el-option v-for="floor in planningFloors" :key="floor.id" :label="floor.name" :value="floor.id" />
        </el-select>
        <label class="planning-filter-label">房间</label>
        <el-select v-model="planningRoomId" clearable filterable placeholder="全部房间" :disabled="!planningFloorId">
          <el-option v-for="room in planningRooms" :key="room.id" :label="`${room.code ? `${room.code} ` : ''}${room.name}`" :value="room.id" />
        </el-select>
        <el-input v-model="infoPointKeyword" clearable placeholder="信息点、IP、MAC、主机或部门" @keyup.enter="loadInfoPoints()">
          <template #append><el-button @click="loadInfoPoints()">搜索</el-button></template>
        </el-input>
        <span class="planning-filter-help">仅显示机柜所在楼栋内未占用的信息点</span>
      </div>

      <div class="planning-path-overview">
        <article class="planning-path-node">
          <span class="planning-path-node-title">交换机</span>
          <strong>{{ selectedSwitch?.device.deviceId }}</strong>
          <span>端口ID {{ selectedSwitchPort?.port_id }} · {{ selectedSwitchPort?.port_name }} · {{ uPosition(selectedSwitch) }}</span>
        </article>
        <el-icon class="planning-path-arrow"><ArrowRightBold /></el-icon>
        <article v-if="direct" class="planning-path-node">
          <span class="planning-path-node-title">途经设备</span>
          <el-select v-model="routeDeviceId" clearable filterable aria-label="途经设备" placeholder="理线架等无端口设备（可选）"
            :disabled="!selectedSwitch" no-data-text="该机柜没有可选的无端口设备">
            <el-option v-for="item in routeDevices" :key="item.device.id" :value="item.device.id"
              :label="[item.device.deviceId, item.device.model, uPosition(item)].filter(Boolean).join(' · ')" />
          </el-select>
          <span>{{ selectedRoute ? '仅记录走线，不占用端口' : '未选择途经设备' }}</span>
        </article>
        <article v-else class="planning-path-node">
          <span class="planning-path-node-title">{{ panelLabel }}</span>
          <strong>{{ selectedPanel?.device.deviceId }}</strong>
          <span>端口ID {{ selectedPanelPort?.port_id }} · {{ selectedPanelPort?.port_name }} · {{ uPosition(selectedPanel) }}</span>
        </article>
        <el-icon class="planning-path-arrow"><ArrowRightBold /></el-icon>
        <article class="planning-path-node planning-path-node--info-point">
          <span class="planning-path-node-title">信息点</span>
          <strong>{{ selectedInfoPoint?.infoPointId || '暂未选择' }}</strong>
          <span>{{ selectedInfoPointLocation || (direct ? '直连必须选择信息点' : '信息点可在创建后补充') }}</span>
        </article>
      </div>

      <div class="planning-info-heading">
        <h4>{{ direct ? '选择信息点（必选）' : '选择信息点（可选）' }}</h4>
        <div class="planning-info-heading-actions">
          <el-button v-if="!direct && selectedInfoPointPk" text type="primary" @click="clearInfoPointSelection">暂不选择信息点</el-button>
          <span>共 {{ infoPoints.length }} 条可用</span>
        </div>
      </div>

      <el-table
        class="planning-info-table"
        v-loading="loadingInfoPoints"
        :data="infoPoints"
        :row-class-name="infoPointRowClass"
        border
        stripe
        highlight-current-row
        height="360"
        :empty-text="direct ? '没有可用信息点，请调整筛选条件或先登记信息点' : '当前筛选条件下没有可用信息点，仍可直接创建端口链路'"
        @current-change="selectedInfoPointPk = $event?.id"
      >
        <el-table-column width="56" align="center" fixed="left">
          <template #default="{ row }"><el-radio v-model="selectedInfoPointPk" :value="row.id"><span /></el-radio></template>
        </el-table-column>
        <el-table-column prop="infoPointId" label="信息点ID" min-width="130" />
        <el-table-column prop="ipAddress" label="信息点IP" min-width="130" />
        <el-table-column prop="macAddress" label="信息点MAC" min-width="170" />
        <el-table-column prop="hostName" label="主机名称" min-width="130" />
        <el-table-column prop="department" label="部门" min-width="110" />
        <el-table-column prop="contactName" label="联系人" min-width="100" />
        <el-table-column prop="phone" label="电话" min-width="140" />
        <el-table-column label="类型" min-width="90">
          <template #default="{ row }"><TypeIcon point :code="row.serviceType" /> {{ infoPointTypeLabel(row.serviceType || row.pointType) }}</template>
        </el-table-column>
      </el-table>

      <template #footer>
        <div class="planning-dialog-footer">
          <span class="planning-selection-summary">
            {{ selectedInfoPoint ? `已选择：信息点 ${selectedInfoPoint.infoPointId}` : direct ? '请选择直连信息点' : '未选择信息点，将仅创建交换机端口与配线架端口规划' }}
          </span>
          <div class="planning-dialog-actions">
            <el-button @click="planningVisible = false">取消</el-button>
            <el-button type="primary" :icon="Connection" :loading="saving" :disabled="!canConfirm" @click="createPlannedLink">
              {{ editingLink ? (direct ? '保存直连' : '保存信息点') : (direct ? '创建直连' : selectedInfoPoint ? '创建完整规划' : '创建端口链路') }}
            </el-button>
          </div>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.ledger-bar {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.ledger-bar h4 { margin: 0; }
.ledger-bar .el-tag { margin-right: auto; }
.ledger-grip {
  height: 10px;
  cursor: ns-resize;
  touch-action: none;
  background: linear-gradient(#b8c5d8, #b8c5d8) center / 54px 4px no-repeat;
}
.ledger-grip:hover { background-color: var(--el-color-primary-light-9); }
.planning-section.ledger-body { display: block; overflow: hidden; }
.ledger-bar { min-height: 36px; gap: 6px; }
.ledger-bar .el-button { margin-left: 0; }
.ledger-body :deep(.link-ledger-row--selected) { --el-table-tr-bg-color: var(--el-color-primary-light-9); }
.switch-observation { display: block; overflow-wrap: anywhere; cursor: help; }
.ledger-body :deep(tbody tr) { cursor: pointer; }

.rack-link-planning-panel,
.planning-section,
.planned-link-list {
  display: grid;
  min-width: 0;
  gap: 12px;
}

.rack-link-planning-panel {
  gap: 0;
  container: rack-planning / inline-size;
}

.planning-section + .planning-section {
  padding-top: 16px;
  border-top: 1px solid #e5eaf1;
}

.endpoint-planning-section {
  padding: 12px;
  border: 1px solid #bfdbfe;
  border-radius: 8px;
  background: #f8fbff;
}

.planning-mode-help {
  margin: 0;
  color: #64748b;
  font-size: 12px;
  line-height: 1.6;
}

.step-index {
  display: inline-grid;
  width: 20px;
  height: 20px;
  margin-right: 6px;
  place-items: center;
  border-radius: 50%;
  color: #fff;
  background: #409eff;
  font-size: 12px;
}

.planning-heading,
.planned-link-title,
.planning-info-heading-actions,
.endpoint-fields,
.endpoint-confirm,
.rack-link-actions {
  display: flex;
  align-items: center;
  gap: 10px;
}

.planning-heading,
.planned-link-title {
  justify-content: space-between;
}

.endpoint-block {
  display: grid;
  gap: 8px;
  padding: 12px;
  border: 1px solid #e2e8f0;
  border-radius: 8px;
  background: #f8fafc;
}

.endpoint-fields { flex-wrap: wrap; }
.endpoint-fields > * { flex: 1 1 125px; min-width: 0; }
.endpoint-fields > :first-child:nth-last-child(3) { flex-basis: 100%; }
.endpoint-confirm { flex-wrap: wrap; color: #64748b; font-size: 12px; }
.endpoint-confirm b { color: #334155; }
.rack-link-actions { flex-wrap: wrap; }
.planning-info-heading-actions { display: flex; align-items: center; gap: 8px; }

.endpoint-create-action { justify-content: flex-end; }

.link-ledger-filters {
  flex: 1 1 380px;
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
}

.link-ledger-filters > .el-input {
  grid-column: 1 / -1;
}

@container rack-planning (min-width: 480px) {
  .link-ledger-filters {
    grid-template-columns: minmax(152px, 1fr) 124px 112px;
  }

  .link-ledger-filters > .el-input {
    grid-column: auto;
  }
}

.link-ledger-filters > * {
  width: 100%;
  min-width: 0;
}

.dtu-sync-groups {
  display: grid;
  gap: 8px;
  padding-top: 10px;
  border-top: 1px dashed #d8e0ea;
}

.dtu-sync-copy { display: grid; min-width: 0; gap: 3px; }
.dtu-sync-title { color: #334155; font-size: 13px; font-weight: 600; }
.dtu-sync-copy small { color: #64748b; font-size: 12px; line-height: 1.5; overflow-wrap: anywhere; }
.dtu-sync-actions { display: flex; flex-wrap: wrap; min-width: 0; gap: 8px; }
.dtu-sync-actions .el-button { max-width: 100%; }
.dtu-sync-actions .el-button + .el-button { margin-left: 0; }
.dtu-sync-actions :deep(.el-button span) { overflow: hidden; text-overflow: ellipsis; }

:global(.el-drawer__header.rack-diagnosis-header) { margin-bottom: 0; }
.link-footer {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  border-top: 1px solid var(--el-border-color-light);
  padding-top: 14px;
}
.link-footer > :first-child { margin-right: auto; }
.link-footer .el-button + .el-button { margin-left: 0; }

.mapping-command-hint {
  color: #64748b;
  font-size: 11px;
}

.planning-building-context {
  margin-bottom: 14px;
}

.planning-filter-row {
  display: grid;
  grid-template-columns: auto minmax(150px, 220px) auto minmax(150px, 220px) minmax(240px, 1fr) auto;
  align-items: center;
  gap: 12px;
  margin-bottom: 18px;
}

.planning-filter-label {
  color: #303133;
  white-space: nowrap;
}

.planning-filter-label span {
  margin-right: 4px;
  color: #f56c6c;
}

.planning-filter-help {
  color: #909399;
  font-size: 13px;
  line-height: 1.5;
}


.planning-path-overview {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 52px minmax(0, 1fr) 52px minmax(0, 1fr);
  align-items: center;
  gap: 18px;
  margin-bottom: 26px;
  padding: 22px 52px;
  border: 1px solid #bfdbfe;
  border-radius: 8px;
  background: #eff6ff;
}

.planning-path-node {
  display: grid;
  min-width: 0;
  min-height: 126px;
  align-content: center;
  gap: 12px;
  padding: 18px;
  border: 1px solid #bfdbfe;
  border-radius: 8px;
  background: #fff;
  box-shadow: 0 1px 3px rgb(64 158 255 / 8%);
}

.planning-path-node-title {
  color: #409eff;
  font-weight: 600;
}

.planning-path-node strong {
  color: #111827;
  font-size: 20px;
  font-weight: 600;
  overflow-wrap: anywhere;
}

.planning-path-node > span:last-child {
  color: #606266;
  font-size: 13px;
  line-height: 1.5;
  overflow-wrap: anywhere;
}

.planning-path-arrow {
  justify-self: center;
  color: #409eff;
  font-size: 36px;
}

.planning-info-heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12px;
}

.planning-info-heading h4 {
  margin: 0;
  color: #303133;
  font-size: 16px;
}

.planning-info-heading span {
  color: #606266;
  font-size: 14px;
}

.planning-dialog-footer {
  display: flex;
  width: 100%;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
}

.planning-selection-summary {
  color: #606266;
  font-size: 14px;
}

.planning-selection-summary b {
  margin-left: 4px;
  color: #409eff;
  font-size: 16px;
}

.planning-dialog-actions {
  display: flex;
  gap: 10px;
}

:deep(.planning-info-table .planning-info-point-row--selected > td.el-table__cell) {
  background: #ecf5ff !important;
}

:deep(.planning-dialog .el-dialog__body) {
  padding: 18px 28px 24px;
}

:deep(.planning-dialog .el-dialog__footer) {
  padding: 18px 28px;
  border-top: 1px solid #ebeef5;
}

@media (max-width: 900px) {
  .endpoint-fields { align-items: stretch; flex-direction: column; }
  .endpoint-fields > * { flex: none; }
  .planning-filter-row { grid-template-columns: auto minmax(0, 1fr); }
  .planning-filter-help { grid-column: 1 / -1; }
  .planning-path-overview {
    grid-template-columns: 1fr;
    gap: 12px;
    padding: 18px;
  }
  .planning-path-arrow { transform: rotate(90deg); }
  .planning-dialog-footer { align-items: flex-start; flex-direction: column; }
  .planning-dialog-actions { align-self: flex-end; }
}
</style>
