<script setup lang="ts">
import { rackLabel } from '../../types/rackDomains';
import { useBasicData } from '../../composables/useBasicData'
import TypeIcon from "../../icons/TypeIcon.vue"
import LinkHealth from '../operations/LinkHealth.vue';
import { ArrowRightBold, Connection, Delete, EditPen } from '@element-plus/icons-vue';
import { computed, onUnmounted, ref, watch } from 'vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import http from '../../api/http';
import { readApiErrorMessage } from '../../utils/apiError';
import { formatDateTime } from '../../utils/opsMonitor';
import { portStateMeta, verificationReasonText } from '../../utils/portOverview';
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
  rackId: number;
  dtuId: number;
  dtuCode?: string;
  onlineStatus?: string;
  panelCount: number;
  mappingCount: number;
  expectedMappingCount: number;
  clearMappingCount: number;
  outsideCurrentRackPortCount: number;
  rackPortCounts?: Record<string,number>;
  hasOutsideCurrentRackPorts: boolean;
  panels: Array<{
    panelId: string;
    rackId?: number;
    mappingCount: number;
    expectedMappingCount: number;
    clearMappingCount: number;
  }>;
}

const switchDevicePk = ref<number>();
const switchPortPk = ref<number>();
const direct = ref(false);
const panelDevicePk = ref<number>();
const panelPortPk = ref<number>();
const planningVisible = ref(false);
let infoRequest = 0;
let mounted = true;
function writable() {
  return mounted && props.canOperate;
}
watch(() => props.canOperate, allowed => {
  if (!allowed) planningVisible.value = false;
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
let mappingPollTimer: ReturnType<typeof window.setInterval> | undefined;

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
const panelDevices = computed(()=>allDetails.value.filter(d=>isPanel(d) && (!panelRack.value || panelRack.value===d.device.rackId)));
function eligible(p:RackPort) {
  return (!p.port_purpose || p.port_purpose==='BUSINESS') && p.port_type==='RJ45'
    && !p.planned_link_id && !['INACTIVE','DISABLED'].includes(String(p.status));
}
const selectedSwitch = computed(() => switchDevices.value.find((detail) => detail.device.id === switchDevicePk.value));
const selectedPanel = computed(() => panelDevices.value.find((detail) => detail.device.id === panelDevicePk.value));
const switchPorts = computed(() => selectedSwitch.value?.ports || []);
const panelPorts = computed(() => selectedPanel.value?.ports || []);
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
const filteredLinks = computed(() => {
  const keyword = linkKeyword.value.trim().toLowerCase();
  return props.snapshot.plannedLinks.filter((link) => {
    if (linkStateFilter.value && link.verification_state !== linkStateFilter.value) return false;
    if (linkSourceFilter.value && link.source !== linkSourceFilter.value) return false;
    if (!keyword) return true;
    return [
      link.switch_device_id,
      link.switch_port_id,
      link.switch_port_name,
      link.panel_device_id,
      link.panel_port_id,
      link.panel_port_name,
      link.info_point_code,
      link.dtu_code,
      link.link_label
    ].some((value) => String(value || '').toLowerCase().includes(keyword));
  });
});
const selectedLink = computed(() =>
  props.explicitSelection
    ? props.snapshot.plannedLinks.find(link => Number(link.id) === Number(props.selectedLinkId))
    : filteredLinks.value.find(link => Number(link.id) === Number(props.selectedLinkId)) || filteredLinks.value[0]
);
const dtuGroups = computed(() => {
  const groups = new Map<number, PortLink>();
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
  return type.includes('PATCH') || type.includes('PANEL');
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

function linkUPosition(startU?: number, uHeight?: number) {
  const start = Number(startU || 1);
  const height = Math.max(1, Number(uHeight || 1));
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
  if (link.port_b_id != null) path.push(`${link.panel_device_id} / ${link.panel_port_name}`);
  path.push(link.info_point_code || '未绑定信息点');
  return (link.crossRack ? `跨柜 · ${rackLabel(props.domains,link.switchRackId,link.switchRackName)} → ${rackLabel(props.domains,link.panelRackId,link.panelRackName)} ｜ ` : '') + path.join(' → ');
}

const checkingEndpoints = ref(false);
const planningError = ref('');
watch([() => props.rackId, direct, switchPortPk, panelPortPk], () => { planningError.value = ''; });

async function checkAndOpenPlanning() {
  const rackId = selectedSwitch.value?.device.rackId || props.rackId;
  const portAId = selectedSwitchPort.value?.id;
  const portBId = direct.value ? null : selectedPanelPort.value?.id;
  if (!portAId || portBId === undefined || checkingEndpoints.value) return;
  const unchanged = () => rackId === (selectedSwitch.value?.device.rackId || props.rackId) && portAId === selectedSwitchPort.value?.id
    && portBId === (direct.value ? null : selectedPanelPort.value?.id);
  checkingEndpoints.value = true;
  planningError.value = '';
  try {
    await http.post(`/racks/${rackId}/planned-links/precheck`, { portAId, portBId });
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
  planningVisible.value = true;
  void loadInfoPoints();
}

function selectEndpointPorts(switchPortId: number, panelPortId: number | null) {
  switchRack.value=panelRack.value=undefined;
  const switchDetail = switchDevices.value.find((detail) => detail.ports.some((port) => port.id === switchPortId));
  const panelDetail = panelDevices.value.find((detail) => detail.ports.some((port) => port.id === panelPortId));
  if (!switchDetail || (panelPortId != null && !panelDetail)) return false;
  switchRack.value=switchDetail.device.rackId || undefined;
  panelRack.value=panelDetail?.device.rackId || undefined;
  direct.value = panelPortId == null;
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
  planningFloorId.value = undefined;
  planningRoomId.value = undefined;
  selectedInfoPointPk.value = link.info_point_id ?? undefined;
  infoPoints.value = [];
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
        infoPointId: selectedInfoPointPk.value, expectedVersion: editingLink.value.version
      });
    } else {
      await http.post(`/racks/${selectedSwitch.value?.device.rackId || props.rackId}/planned-links`, {
        portAId: selectedSwitchPort.value.id,
        portBId: direct.value ? null : selectedPanelPort.value?.id,
        infoPointId: selectedInfoPointPk.value,
        label: direct.value ? `直连 ${selectedSwitch.value?.device.deviceId}:${selectedSwitchPort.value.port_id}` : `${selectedSwitch.value?.device.deviceId}:${selectedSwitchPort.value.port_id}-${selectedPanel.value?.device.deviceId}:${selectedPanelPort.value?.port_id}`
      });
    }
    planningVisible.value = false;
    ElMessage.success(editingLink.value ? '规划链路信息点已更新' : '规划链路已创建');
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
    window.clearInterval(mappingPollTimer);
    mappingPollTimer = undefined;
  }
}

async function pollMappingCommand(commandId: number, rackId: number) {
  try {
    const { data } = await http.get<MappingCommandStatus>(`/racks/${rackId}/mapping-sync/commands/${commandId}`);
    mappingCommand.value = data;
    if (!data.terminal) return;
    stopMappingPolling();
    mappingSyncingLinkId.value = undefined;
    mappingSyncingDtuId.value = undefined;
    if (data.status === 'success') {
      ElMessage.success(`映射同步已确认：${data.resultMessage || data.commandNo || commandId}`);
    } else {
      ElMessage.error(data.errorMessage || data.resultMessage || `映射同步${data.status}`);
    }
    emit('refresh');
  } catch (error) {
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
  mappingPollTimer = window.setInterval(() => void pollMappingCommand(commandId, rackId), 2000);
}

async function syncPlannedLinkMapping(link: PortLink, mode: 'CURRENT' | 'CLEAR') {
  if (!link.dtu_id) {
    ElMessage.warning('该规划链路尚未绑定真实 DTU，不能同步期望映射');
    return;
  }
  if (mode === 'CURRENT' && !link.mapping_actual_jumper_uid) {
    ElMessage.warning('当前端口没有新鲜 RFID UID，不能把空值设为期望映射；如需解除约束请使用“清除期望映射”');
    return;
  }
  try {
    await ElMessageBox.confirm(
      mode === 'CURRENT'
        ? `确认将端口 ${link.panel_device_id} / ${link.panel_port_id} 当前 RFID UID ${link.mapping_actual_jumper_uid} 设为期望值并下发？`
        : `确认清除端口 ${link.panel_device_id} / ${link.panel_port_id} 的期望映射？`,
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
    ElMessage.info(`映射命令已发布，正在等待 7.11 response（命令 ${data.commandId}）`);
    startMappingPolling(data.commandId, link.rack_id);
  } catch (error) {
    mappingSyncingLinkId.value = undefined;
    ElMessage.error(readApiErrorMessage(error, '映射同步失败'));
  }
}

async function syncAllMappings(link: PortLink) {
  if (!link.dtu_id) {
    ElMessage.warning('该规划链路尚未绑定真实 DTU，不能执行全量同步');
    return;
  }
  let preview: MappingSyncPreview;
  try {
    const response = await http.get<MappingSyncPreview>(
      `/racks/${link.rack_id}/mapping-sync/dtus/${link.dtu_id}/all/preview`
    );
    preview = response.data;
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, 'DTU 映射影响预检失败'));
    return;
  }
  const panelLabels = preview.panels.slice(0, 5).map((panel) => `${panel.panelId}（${panel.mappingCount} 端口）`);
  if (preview.panels.length > 5) panelLabels.push(`等 ${preview.panelCount} 台配线架`);
  const breakdown=Object.entries(preview.rackPortCounts || {}).map(([id,count])=>
    (props.domains?.racks.find(r=>r.rack_id===Number(id))?.path || id)+' '+count+' 端口').join('、');
  const outsideWarning = preview.hasOutsideCurrentRackPorts
    ? `其中 ${preview.outsideCurrentRackPortCount} 个端口不在当前机柜，仍会一并下发。`
    : '';
  const offlineWarning = String(preview.onlineStatus || '').toUpperCase() === 'ONLINE'
    ? ''
    : `当前 DTU 状态为 ${preview.onlineStatus || 'UNKNOWN'}，发布不代表设备已经执行。`;
  try {
    await ElMessageBox.confirm(
      `DTU ${preview.dtuCode || link.dtu_code || link.dtu_id} 涉及 ${preview.panelCount} 台配线架、${preview.mappingCount} 个端口：${preview.expectedMappingCount} 个下发期望 UID，${preview.clearMappingCount} 个空 UID 将清除约束。配线架：${panelLabels.join('、')}。${breakdown}。${outsideWarning}${offlineWarning}确认同步该 DTU 全部端口映射？`,
      '同步该 DTU 全部端口映射',
      { type: 'warning', confirmButtonText: '确认全量下发', cancelButtonText: '取消' }
    );
  } catch {
    return;
  }
  if (!writable()) return;
  mappingSyncingDtuId.value = Number(link.dtu_id);
  try {
    const { data } = await http.post<{ commandId: number; mappingCount: number }>(
      `/racks/${link.rack_id}/mapping-sync/dtus/${link.dtu_id}/all`
    );
    ElMessage.info(`已发布 ${data.mappingCount} 条映射，正在等待 7.11 response（命令 ${data.commandId}）`);
    startMappingPolling(data.commandId, link.rack_id);
  } catch (error) {
    mappingSyncingDtuId.value = undefined;
    ElMessage.error(readApiErrorMessage(error, '全量映射同步失败'));
  }
}

const switchDiagnosticLabel = {
  UNBOUND: 'SNMP 端口未绑定',
  OFFLINE: '交换机离线',
  STALE: 'SNMP 观测已过期',
  OBSERVED: '已采集绑定端口状态'
};

function mappingStatusLabel(status?: string) {
  return ({ PENDING: '待发布', PUBLISHED: '已发布待确认', APPLIED: 'DTU 已确认', FAILED: '下发失败' } as Record<string, string>)[String(status || '').toUpperCase()] || '未配置';
}

function mappingStatusType(status?: string) {
  return ({ PENDING: 'warning', PUBLISHED: 'info', APPLIED: 'success', FAILED: 'danger' } as Record<string, string>)[String(status || '').toUpperCase()] || 'info';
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
  throw new Error('等待 DTU 7.11 response 超时，规划链路未移除');
}

onUnmounted(stopMappingPolling);

function startEndpoint(portId?: number) {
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
    direct.value = false;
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
        `该链路仍保存期望或已应用 RFID 映射。建议先向 DTU ${link.dtu_code || link.dtu_id || '-'} 下发清除，收到 7.11 成功响应后再移除规划；也可仅移除规划并保留设备侧映射。`,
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
    <section v-if="canOperate" class="planning-section endpoint-planning-section">
      <div class="planning-heading">
        <h4>新建链路</h4>
        <el-tag :type="selectedSwitchPort && (direct || selectedPanelPort) ? 'success' : 'info'">
          {{ selectedSwitchPort && (direct || selectedPanelPort) ? '已选择端口' : '请选择端口' }}
        </el-tag>
      </div>

      <el-radio-group v-model="direct" size="small">
        <el-radio-button :value="false">经配线架</el-radio-button>
        <el-radio-button :value="true">直连信息点</el-radio-button>
      </el-radio-group>
      <p v-if="direct" class="planning-mode-help">请选择用途已确认为业务的 RJ45 铜缆交换机端口和同楼栋信息点。无端口理线架无需登记，不支持 RFID、配线架亮灯或 UID 映射。</p>
      <p v-else class="planning-mode-help">可直接在机柜立面依次点击交换机端口、配线架端口；下面的下拉框用于精确查找或无图形端口时兜底。</p>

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

      <div v-if="!direct" class="endpoint-block">
        <strong><span class="step-index">2</span>配线架端口</strong>
        <div class="endpoint-fields">
          <el-select v-if="availableRacks.length" v-model="panelRack" filterable placeholder="配线架机柜" @change="changeRack('panel',$event)">
            <el-option v-for="r in availableRacks" :key="r.rack_id" :label="r.path" :value="r.rack_id" />
          </el-select>
          <el-select v-model="panelDevicePk" filterable placeholder="配线架">
            <el-option v-for="detail in panelDevices" :key="detail.device.id" :label="detail.device.deviceId" :value="detail.device.id" />
          </el-select>
          <el-select v-model="panelPortPk" filterable placeholder="端口" :disabled="!panelDevicePk">
            <el-option v-for="port in panelPorts.filter(eligible)" :key="port.id" :label="portLabel(port)" :value="port.id" />
          </el-select>
        </div>
        <div v-if="selectedPanelPort" class="endpoint-confirm">
          <span>设备ID：<b>{{ selectedPanel?.device.deviceId }}</b></span>
          <span>U位：<b>{{ uPosition(selectedPanel) }}</b></span>
          <span>端口名称：<b>{{ selectedPanelPort.port_name }}</b></span>
        </div>
      </div>

      <div v-if="canOperate" class="rack-link-actions endpoint-create-action">
        <el-alert v-if="planningError" type="error" :title="planningError" :closable="false" />
        <el-button type="primary" :icon="Connection" :disabled="!selectedSwitchPort || (!direct && !selectedPanelPort)" @click="checkAndOpenPlanning" :loading="checkingEndpoints">继续选择信息点</el-button>
      </div>
    </section>

    <section class="planning-section">
      <div class="planning-heading">
        <h4>链路台账</h4>
        <el-tag type="info">{{ snapshot.plannedLinks.length }} 条</el-tag>
      </div>
      <div class="link-ledger-filters">
        <el-input v-model="linkKeyword" clearable placeholder="搜索设备、端口、信息点或 DTU" />
        <el-select v-model="linkStateFilter" clearable placeholder="全部核验状态">
          <el-option label="待核验" value="PENDING" />
          <el-option label="直连信息点" value="DIRECT" />
          <el-option label="配线架 UID 匹配" value="CORRECT" />
          <el-option label="异常" value="ERROR" />
          <el-option label="未知" value="UNKNOWN" />
        </el-select>
        <el-select v-model="linkSourceFilter" clearable placeholder="全部来源">
          <el-option label="手动创建" value="MANUAL" />
          <el-option label="静态导入" value="STATIC" />
        </el-select>
      </div>

      <div v-if="filteredLinks.length" class="link-ledger-list">
        <button
          v-for="link in filteredLinks"
          :key="link.id"
          type="button"
          class="link-ledger-row"
          :class="{ 'link-ledger-row--selected': Number(selectedLink?.id) === Number(link.id) }"
          @click="chooseLink(link)"
        >
          <span class="link-ledger-path" :title="ledgerPath(link)">
            {{ ledgerPath(link) }}
          </span>
          <el-tag size="small" :type="portStateMeta(link.verification_state).type">{{ portStateMeta(link.verification_state).label }}</el-tag>
        </button>
      </div>
      <el-empty v-else :description="snapshot.plannedLinks.length ? '没有符合筛选条件的链路' : '暂无规划链路'" :image-size="54" />

      <article v-if="selectedLink" class="selected-link-detail">
        <LinkHealth :filter="{linkId:Number(selectedLink.id)}" />
        <div class="selected-link-heading">
          <strong>链路 #{{ selectedLink.id }}</strong>
          <div class="selected-link-tags">
            <el-tag size="small" :type="selectedLink.source === 'STATIC' ? 'warning' : 'success'">{{ selectedLink.source === 'STATIC' ? '静态导入' : '手动创建' }}</el-tag>
            <el-tag size="small" v-if="selectedLink.port_b_id" :type="selectedLink.mapping_version ? mappingStatusType(selectedLink.mapping_sync_status) : 'info'">{{ selectedLink.mapping_version ? mappingStatusLabel(selectedLink.mapping_sync_status) : '未配置' }}</el-tag>
          </div>
        </div>
        <dl>
          <dt>交换机</dt>
          <dd>{{ selectedLink.switch_device_id }} · 端口ID {{ selectedLink.switch_port_id }} · {{ selectedLink.switch_port_name }} · {{ linkUPosition(selectedLink.switch_start_u ?? undefined, selectedLink.switch_u_height ?? undefined) }}</dd>
          <dt>接入方式</dt>
          <dd v-if="!selectedLink.port_b_id">直连信息点 · RFID 与 DTU 映射不适用</dd>
          <dd v-else>{{ selectedLink.panel_device_id }} · 端口ID {{ selectedLink.panel_port_id }} · {{ selectedLink.panel_port_name }} · {{ linkUPosition(selectedLink.panel_start_u ?? undefined, selectedLink.panel_u_height ?? undefined) }}</dd>
          <dt>信息点</dt>
          <dd>{{ selectedLink.info_point_code || '-' }} · {{ [selectedLink.info_point_building_name, selectedLink.info_point_floor_name, selectedLink.info_point_room_name].filter(Boolean).join(' / ') || '-' }}</dd>
          <template v-if="selectedLink.port_b_id">
          <dt>配线架 RFID 核验</dt>
          <dd>{{ verificationReasonText(selectedLink.verification_reason_code) }}（{{ selectedLink.verification_reason_code || 'AWAITING_EVIDENCE' }}）</dd>
          <dt>RFID 映射</dt>
          <dd class="mapping-status-cell">
            <span>实测：{{ selectedLink.mapping_actual_jumper_uid || '—' }}</span>
            <span>平台期望：{{ selectedLink.mapping_expected_jumper_uid || '未设置' }}</span>
            <span>观测时间：{{ formatDateTime(selectedLink.panel_observed_at) }}</span>
            <span v-if="selectedLink.raw_dtu_status === 'ILLEGAL' || selectedLink.alarm_active">设备上报：{{ selectedLink.active_alarm_type || selectedLink.raw_dtu_status }}</span>
          </dd>
          <dt>DTU 映射下发</dt>
          <dd class="mapping-status-cell">
            <span v-if="selectedLink.mapping_version">请求版本：v{{ selectedLink.mapping_version }}</span>
            <span v-if="selectedLink.applied_mapping_version">最近确认：v{{ selectedLink.applied_mapping_version }} · {{ selectedLink.mapping_applied_jumper_uid || '已清除约束' }}</span>
            <span v-else>尚无设备确认记录</span>
            <span v-if="selectedLink.mapping_sync_status === 'FAILED'">失败原因：{{ selectedLink.mapping_last_error_message || '未记录' }}{{ selectedLink.mapping_last_error_code != null ? '（' + selectedLink.mapping_last_error_code + '）' : '' }}</span>
          </dd>
          </template>
          <dt>交换机 SNMP 诊断</dt>
          <dd class="mapping-status-cell">
            <span>{{ switchDiagnosticLabel[selectedLink.switch_diagnostic_status || 'UNBOUND'] }}</span>
            <span v-if="selectedLink.switch_observed_at">最近采样：管理 {{ selectedLink.switch_admin_status }} · 链路 {{ selectedLink.switch_oper_status }} · {{ formatDateTime(selectedLink.switch_observed_at) }}</span>
            <span v-if="selectedLink.switch_changed_at">最近观测变化：管理 {{ selectedLink.previous_admin_status }} → {{ selectedLink.changed_admin_status }}，链路 {{ selectedLink.previous_oper_status }} → {{ selectedLink.changed_oper_status }} · {{ formatDateTime(selectedLink.switch_changed_at) }}</span>
          </dd>
        </dl>
        <span v-if="mappingCommand?.commandId" class="mapping-command-hint">最近命令 {{ mappingCommand.commandNo || mappingCommand.commandId }}：{{ mappingCommand.status }}</span>
        <div v-if="canOperate && selectedLink.source === 'MANUAL'">
          <small>在上方选择空闲端口，可移动此链路的对应端点。</small>
          <el-button size="small" :disabled="!selectedSwitchPort || !eligible(selectedSwitchPort) || saving" @click="moveEnd(selectedLink, 'SWITCH')">移动交换机端</el-button>
          <el-button v-if="selectedLink.port_b_id && !direct" size="small" :disabled="!selectedPanelPort || !eligible(selectedPanelPort) || saving" @click="moveEnd(selectedLink, 'PANEL')">移动配线架端</el-button>
        </div>
        <div v-if="canOperate" class="planned-link-actions">
          <el-button v-if="selectedLink.port_b_id" text type="primary" :loading="verifyingLinkId === Number(selectedLink.id)" @click="reverifyLink(selectedLink)">重新核验</el-button>
          <el-button v-if="selectedLink.dtu_id" text type="primary" :loading="mappingSyncingLinkId === Number(selectedLink.id)" @click="syncPlannedLinkMapping(selectedLink, 'CURRENT')">采用当前 UID</el-button>
          <el-button v-if="selectedLink.dtu_id" text type="warning" :loading="mappingSyncingLinkId === Number(selectedLink.id)" @click="syncPlannedLinkMapping(selectedLink, 'CLEAR')">清除期望映射</el-button>
          <el-button v-if="selectedLink.source === 'MANUAL'" text type="primary" :icon="EditPen" @click="openInfoPointEditor(selectedLink)">{{ selectedLink.info_point_id ? '变更信息点' : '补充信息点' }}</el-button>
          <el-button text type="danger" :icon="Delete" :loading="mappingSyncingLinkId === Number(selectedLink.id)" @click="removeLink(selectedLink)">移除</el-button>
        </div>
      </article>

      <div v-if="canOperate && dtuGroups.length" class="dtu-sync-groups">
        <div class="dtu-sync-copy">
          <span class="dtu-sync-title">DTU 期望映射下发</span>
          <small>将数据库中该 DTU 全部配线架端口的期望 UID 下发到设备；空 UID 将清除对应约束</small>
        </div>
        <div class="dtu-sync-actions">
          <el-button v-for="link in dtuGroups" :key="link.dtu_id" size="small" :loading="mappingSyncingDtuId === Number(link.dtu_id)" @click="syncAllMappings(link)">同步 {{ link.dtu_code || `DTU ${link.dtu_id}` }} 全部端口映射</el-button>
        </div>
      </div>
    </section>

    <el-dialog
      v-model="planningVisible"
      :title="editingLink ? '编辑规划信息点' : '创建规划'"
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
        · RFID 目标 {{ selectedPanel.device.dtuCode || '未确认' }} / {{ selectedPanel.device.deviceId }} / {{ selectedPanelPort?.port_id }}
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

      <div class="planning-path-overview" :class="{ direct }">
        <article class="planning-path-node">
          <span class="planning-path-node-title">交换机</span>
          <strong>{{ selectedSwitch?.device.deviceId }}</strong>
          <span>端口ID {{ selectedSwitchPort?.port_id }} · {{ selectedSwitchPort?.port_name }} · {{ uPosition(selectedSwitch) }}</span>
        </article>
        <el-icon v-if="!direct" class="planning-path-arrow"><ArrowRightBold /></el-icon>
        <article v-if="!direct" class="planning-path-node">
          <span class="planning-path-node-title">配线架</span>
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
        empty-text="当前筛选条件下没有可用信息点，仍可直接创建端口链路"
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
              {{ editingLink ? '保存信息点' : (direct ? '创建直连' : selectedInfoPoint ? '创建完整规划' : '创建端口链路') }}
            </el-button>
          </div>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.rack-link-planning-panel,
.planning-section,
.planned-link-list {
  display: grid;
  min-width: 0;
  gap: 12px;
}

.rack-link-planning-panel {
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
.planned-link-actions,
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
.planned-link-actions,
.planning-info-heading-actions { display: flex; align-items: center; gap: 8px; }

.endpoint-create-action { justify-content: flex-end; }

.link-ledger-filters {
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

.link-ledger-list {
  display: grid;
  max-height: 248px;
  overflow-x: hidden;
  overflow-y: auto;
  border: 1px solid #e2e8f0;
  border-radius: 8px;
}

.link-ledger-row {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto;
  gap: 8px;
  align-items: center;
  width: 100%;
  padding: 9px 10px;
  border: 0;
  border-bottom: 1px solid #eef2f7;
  color: #334155;
  background: #fff;
  text-align: left;
  cursor: pointer;
}

.link-ledger-row:last-child { border-bottom: 0; }
.link-ledger-row:hover { background: #f8fafc; }
.link-ledger-row--selected { background: #eff6ff; box-shadow: inset 3px 0 #409eff; }

.link-ledger-path {
  overflow: hidden;
  font-size: 12px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.selected-link-detail {
  padding: 12px;
  border: 1px solid #e2e8f0;
  border-radius: 8px;
  background: #fff;
}

.selected-link-heading {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  gap: 8px;
  align-items: center;
}

.selected-link-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.selected-link-detail dl {
  display: grid;
  grid-template-columns: 58px minmax(0, 1fr);
  gap: 7px 10px;
  margin: 8px 0 0;
  font-size: 12px;
}

.selected-link-detail dt { color: #64748b; }
.selected-link-detail dd { margin: 0; color: #334155; overflow-wrap: anywhere; }

.planned-link-actions {
  flex-wrap: wrap;
  gap: 4px;
  margin-top: 10px;
  white-space: nowrap;
}

:deep(.planned-link-actions .el-button + .el-button) { margin-left: 0; }
:deep(.planned-link-actions .el-button) { padding-right: 4px; padding-left: 4px; font-size: 12px; }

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

.mapping-status-cell {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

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

.planning-path-overview.direct { grid-template-columns: minmax(0, 1fr) 52px minmax(0, 1fr); }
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
