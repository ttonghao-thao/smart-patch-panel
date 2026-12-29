<script setup lang="ts">
import { isPassivePanelType } from '../utils/panelModel';
import { panelModelLabel } from '../utils/panelModel';
import { reconcileRack } from '../utils/rackUpdates';
import { Delete, Download, Edit, Plus, Refresh, Upload } from '@element-plus/icons-vue';
import { computed, onMounted, onUnmounted, ref, watch } from 'vue';
import { isNavigationFailure, NavigationFailureType, onBeforeRouteLeave, useRoute, useRouter } from 'vue-router';
import { ElMessage, ElMessageBox } from 'element-plus';
import http, { downloadBlob, listResource } from '../api/http';
import RfidSummary from '../components/rack/RfidSummary.vue';
import RackCollaboration from '../components/rack/RackCollaboration.vue';
import RackViewControls from '../components/rack/RackViewControls.vue';
import RackScopeDrawer from '../components/rack/RackScopeDrawer.vue';
import { withRackCodes, rackLabel, sourceLabel, type Domains } from '../types/rackDomains';
import { readUiPreference, writeUiPreference } from '../utils/uiPreferences';
import RackWorkbench from '../components/rack/RackWorkbench.vue';
import RackLinkPlanningPanel from '../components/rack/RackLinkPlanningPanel.vue';
import { canView } from '../utils/menuAccess';
import { useAuthStore } from '../stores/auth';
import { useRackVisualizationStore } from '../stores/rackVisualization';
import { isRackRangeAvailable, occupiedRackUnits, rackUnitRange } from '../utils/rackWorkbench';
import { readApiErrorMessage } from '../utils/apiError';
import { useBasicData } from '../composables/useBasicData';
import type { PortLink, RackDevice as SnapshotRackDevice, RackPort, RackRecord } from '../types/rackVisualization';
import type { DevicePort as WorkbenchPort, RackDevice as WorkbenchDevice, RackWorkspaceMode } from '../types/rackWorkbench';

const route = useRoute();
const router = useRouter();
let disposed = false;
let leaving = false;
// 菜单鉴权期间，快照触发的 query 同步会取消正在进行的导航。
onBeforeRouteLeave(() => { leaving = true; });
const stopNavigationWatch = router.afterEach((_to, _from, failure) => {
  if (!isNavigationFailure(failure, NavigationFailureType.cancelled)) leaving = false;
});
const auth = useAuthStore();
const canOperate = computed(() => ['SUPER_ADMIN', 'ADMIN'].includes(String(auth.user?.role || '').toUpperCase()));
const rackStore = useRackVisualizationStore();
interface PlanningPanelExpose {
  openForPorts: (switchPortId: number, panelPortId: number | null) => Promise<void>;
}
const planningPanelRef = ref<PlanningPanelExpose>();
const workspaceMode = ref<RackWorkspaceMode>('rack');
const quickFirstPortId = ref<number>();
const checkingQuickLink = ref(false);
const selectedLinkId = ref<number>();
const racks = ref<RackRecord[]>([]);
const buildings = ref<BuildingOption[]>([]);
const floors = ref<FloorOption[]>([]);
const rooms = ref<RoomOption[]>([]);
const filterBuildingId = ref<number>();
const filterFloorId = ref<number>();
const filterRoomId = ref<number>();
const filterKeyword = ref('');
const selectedRackId = ref<number>();
const preference = 'racks.scope.' + auth.user?.id;
const saved = readUiPreference(preference) as {view?:string; ids?:number[]; dtu?:number} | null;
const initial = String(route.query.view || (route.query.rackId ? 'single' : saved?.view || 'single'));
const view = ref(['multi','cascade'].includes(initial) ? initial : 'single');
const dtu = ref(Number(route.query.dtuId || (!route.query.rackId && saved?.dtu)) || undefined);
const ids = ref<number[]>(route.query.racks ? String(route.query.racks).split(',').map(Number).filter(Boolean).slice(0,8) : saved?.ids || []);
const drawer = ref<InstanceType<typeof RackScopeDrawer>>();
const workbench = ref<InstanceType<typeof RackWorkbench>>();
const collaboration = ref<InstanceType<typeof RackCollaboration>>();
const domains = ref<Domains>({controllers:[],members:[],racks:[]});
const domainError = ref(false);
const membership = computed(()=>domains.value.members.filter(m=>m.rack_id===selectedRackId.value));
const localScope = computed(()=>domains.value.racks.find(r=>r.rack_id===selectedRackId.value));
const remoteLinks = computed(()=>rackStore.snapshot?.plannedLinks.filter(l=>l.crossRack) || []);
let scopeRequest=0;
async function loadDomains() {
  const version=++scopeRequest;
  try {
    const {data}=await http.get<Domains>('/dtu-management-domains');
    if(version!==scopeRequest || !Array.isArray(data?.racks)) return;
    domains.value=reconcileRack(domains.value, withRackCodes(data));
    domainError.value=false;
    if(view.value==='multi' && !ids.value.length) chooseGroup();
  } catch { if(version===scopeRequest) domainError.value=true; }
}
function chooseGroup() {
  const selected=selectedRackId.value;
  const current=localScope.value;
  const controller=domains.value.controllers.find(c=>c.id===dtu.value);
  const related=domains.value.members.filter(m=>controller ? m.dtu_id===controller.id :
    membership.value.some(x=>x.dtu_id===m.dtu_id)).map(m=>m.rack_id);
  const building=controller?.building_id || current?.building_id;
  const candidates=controller ? related : [selected,...remoteLinks.value.flatMap(l=>[l.switchRackId,l.panelRackId]),...related];
  ids.value=[...new Set(candidates.filter((id):id is number=>!!id && domains.value.racks.some(r=>r.rack_id===id && r.building_id===building)))].slice(0,3);
}
function openScope() {
  drawer.value?.open(dtu.value || localScope.value?.default_dtu_id);
}
function exportPlans() {
  return downloadBlob('/rack/planned-links/export', 'rack-plans.xlsx');
}
function setDomain() {
  chooseGroup();
  if (view.value==='single' && dtu.value && !membership.value.some(m=>m.dtu_id===dtu.value)) selectedRackId.value=ids.value[0];
}
async function locate(id:number,port?:number,device?:number) {
  selectedRackId.value=id;
  view.value='single';
  dtu.value=undefined;
  filterBuildingId.value=filterFloorId.value=filterRoomId.value=undefined;
  filterKeyword.value='';
  await router.replace({query:{view:'single',rackId:String(id),deviceId:device?String(device):undefined,portId:port?String(port):undefined}});
  await loadRacks();
  await loadVisualization();
  if(port) rackStore.selectPort(port);
  else if(device) rackStore.selectDevice(device);
}
function canLocateController(id: number) {
  return canView(auth.user, '/devices') || domains.value.controllers.some(c => c.id === id && c.rack_id);
}
function locateController(id:number) {
  if (!canLocateController(id)) return;
  const c=domains.value.controllers.find(c=>c.id===id);
  if(c?.rack_id) void locate(c.rack_id,undefined,c.device_id);
  else void router.push({path:'/devices',query:{dtuId:id}});
}
function openPair(link:PortLink) {
  ids.value=[link.switchRackId!,link.panelRackId!];
  dtu.value=undefined;
  view.value='multi';
}
watch(view, v=>{
  quickFirstPortId.value=undefined;
  if(v==='multi' && (!ids.value.length || !ids.value.includes(selectedRackId.value!) && !dtu.value)) chooseGroup();
});
watch([view,ids,dtu],()=>{
  writeUiPreference(preference,{view:view.value,ids:ids.value,dtu:dtu.value});

});
const scopeTimer=window.setInterval(loadDomains,30000);
onUnmounted(()=>window.clearInterval(scopeTimer));
const deviceModels = ref<any[]>([]);
const availableDevices = ref<any[]>([]);
interface DtuOption {
  id: number;
  dtu_id: string;
  device_id: number;
  device_code: string;
  rack_id?: number;
  same_rack?: boolean;
}
const dtuOptions = ref<DtuOption[]>([]);
const selectedAvailableDeviceId = ref<number>();
const savingSwitch = ref(false);
const savingRack = ref(false);
const switchDialogVisible = ref(false);
const switchDialogMode = ref<'create' | 'edit'>('create');
const rackDialogVisible = ref(false);
const rackDialogMode = ref<'create' | 'edit'>('create');
const editingDeviceId = ref<number>();
const importingStaticLinks = ref(false);
const committingStaticLinks = ref(false);
const staticLinkImportDialogVisible = ref(false);
const staticLinkImportPreview = ref<ImportPreview>();
const switchForm = ref({
  deviceType: undefined as string | undefined,
  modelId: undefined as number | undefined,
  deviceId: '',
  ipAddress: '',
  snmpVersion: '',
  snmpCommunity: '',
  dtuControllerId: undefined as number | undefined,
  startU: 1,
  uHeight: 1
});
const rackForm = ref({
  buildingId: undefined as number | undefined,
  floorId: undefined as number | undefined,
  roomId: undefined as number | undefined,
  code: '',
  name: '',
  capacityU: 42,
  status: 'ACTIVE',
  remark: ''
});

interface BuildingOption {
  id: number;
  code?: string;
  name: string;
}

interface FloorOption {
  id: number;
  buildingId: number;
  buildingCode?: string;
  buildingName?: string;
  floorNo?: number;
  name: string;
}

interface RoomOption {
  id: number;
  floorId: number;
  code?: string;
  name: string;
  roomType?: string;
  normalRoom?: boolean;
  wiringRoom?: boolean;
}

interface ImportPreviewRow {
  direct?: boolean;
  panelType?: string;
  rowIndex: number;
  valid: boolean;
  data: Record<string, string>;
  errors?: string[];
}

interface ImportPreview {
  importId: string;
  expiresAt: string;
  total: number;
  validCount: number;
  invalidCount: number;
  rows: ImportPreviewRow[];
}

function previewExpiry(preview?: ImportPreview) {
  return preview?.expiresAt ? new Date(preview.expiresAt).toLocaleString() : '未知';
}

interface RackDeleteImpact {
  deviceCount: number;
  portCount: number;
  plannedLinkCount: number;
  staticLinkCount: number;
  managedMappingCount: number;
  deviceAction: 'UNMOUNT';
  deviceAssetsPreserved: boolean;
}

const staticLinkColumns = [
  'A 楼栋名称',
  'B 楼层名称',
  'C 房间名称',
  'D 房间类型',
  'E 交换机ID',
  'F 交换机端口ID',
  'G 交换机端口名',
  'H 楼栋名称',
  'I 楼层名称',
  'J 房间名称',
  'K 房间类型',
  'L 配线架ID',
  'M 配线架端口',
  'N 楼栋名称',
  'O 楼层名称',
  'P 房间名称',
  'Q 房间类型',
  'R 信息点ID', 'S 交换机机柜编号', 'T 配线架机柜编号', 'U 配线架类型'
];

const snapshot = computed(() => rackStore.snapshot);
const visibleRacks = computed(() => racks.value.filter(r => !dtu.value ||
  domains.value.members.some(m => m.rack_id === r.id && m.dtu_id === dtu.value)));
const selectedRack = computed(() => racks.value.find((rack) => rack.id === selectedRackId.value));
const selectedRoom = computed(() => rooms.value.find((room) => room.id === selectedRack.value?.roomId));
const selectedDeviceModel = computed(() => deviceModels.value.find((model) => Number(model.id) === Number(switchForm.value.modelId)));
const selectedAvailableDevice = computed(() => availableDevices.value.find((device) => Number(device.id) === Number(selectedAvailableDeviceId.value)));
const deviceCatalog = useBasicData('device-types');
const deviceTypeOptions = computed(() => deviceCatalog.entries.value
  .filter((type) => deviceModels.value.some((model) => model.device_category === type.code))
  .map((type) => ({ label: panelModelLabel(type.code, 'COPPER') || type.name, value: type.code })));
const availableDeviceTypeOptions = computed(() => deviceTypeOptions.value.filter((option) =>
  availableDevices.value.some((device) => String(device.device_type || '').toUpperCase() === option.value)
));
const filteredDeviceModels = computed(() => switchForm.value.deviceType
  ? deviceModels.value.filter((model) =>
    String(model.device_category || '').toUpperCase() === switchForm.value.deviceType
    && availableDevices.value.some((device) => Number(device.model_id) === Number(model.id))
  )
  : []);
const filteredAvailableDevices = computed(() => switchForm.value.deviceType && switchForm.value.modelId
  ? availableDevices.value.filter((device) =>
    String(device.device_type || '').toUpperCase() === switchForm.value.deviceType
    && Number(device.model_id) === Number(switchForm.value.modelId)
  )
  : []);
const isSwitchDevice = computed(() => switchForm.value.deviceType === 'SWITCH');
const isPatchPanelDevice = computed(() => switchForm.value.deviceType === 'ELECTRONIC_PATCH_PANEL');
const hasDeviceIp = computed(() => Boolean(switchForm.value.deviceType && !isPatchPanelDevice.value
  && deviceCatalog.entries.value.find((type) => type.code === switchForm.value.deviceType)?.supports_ip));
const selectedTemplateUHeight = computed(() => Math.max(1, Number(selectedDeviceModel.value?.u_height || switchForm.value.uHeight || 1)));
const maxStartU = computed(() => Math.max(1, Number(selectedRack.value?.capacityU || 42) - selectedTemplateUHeight.value + 1));
const installUOptions = computed(() => Array.from({ length: maxStartU.value }, (_, index) => index + 1));
const selectedOccupiedUnits = computed(() => rackUnitRange(switchForm.value.startU, selectedTemplateUHeight.value));
const selectedOccupiedUnitsLabel = computed(() => selectedOccupiedUnits.value.map((unit) => `U${unit}`).join(' / '));
const switchDialogTitle = computed(() => (switchDialogMode.value === 'edit' ? '编辑设备' : '上架设备'));
const rackDialogTitle = computed(() => (rackDialogMode.value === 'edit' ? '编辑机柜信息' : '新增机柜'));
const filterFloors = computed(() => filterBuildingId.value
  ? floors.value.filter((floor) => floor.buildingId === filterBuildingId.value)
  : floors.value);
const filterRooms = computed(() => rooms.value.filter((room) => room.wiringRoom && (!filterFloorId.value || room.floorId === filterFloorId.value)));
const formFloors = computed(() => rackForm.value.buildingId
  ? floors.value.filter((floor) => floor.buildingId === rackForm.value.buildingId)
  : []);
const formRooms = computed(() => rackForm.value.floorId
  ? rooms.value.filter((room) => room.wiringRoom && room.floorId === rackForm.value.floorId)
  : []);
const allPorts = computed(() => (snapshot.value?.deviceDetails || []).flatMap((detail) =>
  detail.ports
));
const statusCounts = computed(() => {
  const counts = { DIRECT: 0, PASSIVE: 0, PENDING: 0 };
  for (const link of snapshot.value?.plannedLinks || []) {
    if (!link.port_b_id) counts.DIRECT++;
    else if (link.panel_type === 'PASSIVE_PATCH_PANEL' || link.verification_state === 'PASSIVE') counts.PASSIVE++;
    else if ((link.verification_state ?? 'PENDING') === 'PENDING') counts.PENDING++;
  }
  return counts;
});

async function loadRacks() {
  const { data } = await http.get<{ records: RackRecord[] }>('/racks/overview', {
    params: {
      buildingId: filterBuildingId.value,
      floorId: filterFloorId.value,
      roomId: filterRoomId.value,
      keyword: filterKeyword.value.trim() || undefined
    }
  });
  racks.value = data.records;
  if (route.query.rackId) {
    selectedRackId.value = Number(route.query.rackId);
  }
  if (selectedRackId.value && !visibleRacks.value.some((rack) => rack.id === selectedRackId.value)) {
    selectedRackId.value = undefined;
  }
  if (!selectedRackId.value && visibleRacks.value.length) {
    selectedRackId.value = visibleRacks.value[0].id;
  }
}

function numericQuery(value: unknown) {
  const raw = Array.isArray(value) ? value[0] : value;
  const number = Number(raw);
  return Number.isFinite(number) && number > 0 ? number : undefined;
}

async function loadVisualization() {
  if (disposed) return;
  if (!selectedRackId.value) {
    rackStore.snapshot = null;
    return;
  }
  const requested=selectedRackId.value;
  // The selection watcher writes the new rack to the URL while its snapshot loads.
  const target = numericQuery(route.query.rackId) === requested ? route.query : {};
  const routePortId = numericQuery(target.portId);
  const routeDeviceId = numericQuery(target.deviceId);
  await rackStore.load(requested);
  if (disposed || requested !== selectedRackId.value) return;
  const routePortExists = Boolean(routePortId && rackStore.snapshot?.deviceDetails.some((detail) =>
    detail.ports.some((port) => Number(port.id) === routePortId)
  ));
  const routeDeviceExists = Boolean(routeDeviceId && rackStore.snapshot?.devices.some((device) =>
    Number(device.id) === routeDeviceId
  ));
  if (routePortId && routePortExists) {
    rackStore.selectPort(routePortId);
  } else if (routeDeviceId && routeDeviceExists) {
    rackStore.selectDevice(routeDeviceId);
  } else if (!rackStore.selectedDeviceId && !rackStore.selectedPortId && rackStore.snapshot?.devices.length) {
    rackStore.selectDevice(rackStore.snapshot.devices[0].id);
  }
  if (selectedLinkId.value && !rackStore.snapshot?.plannedLinks.some((link) => Number(link.id) === selectedLinkId.value)) {
    selectedLinkId.value = undefined;
  }
  if (view.value === 'single') void rackStore.connect(selectedRackId.value);
}

const optionsLoading = ref(false);
let optionsVersion = 0;
async function showDeviceDialog() {
  const rackId = selectedRackId.value;
  const version = ++optionsVersion;
  optionsLoading.value = true;
  switchDialogVisible.value = true;
  try {
    const [models, available, controllers] = await Promise.all([
      listResource<any>('/phase2/device-models', 1, 200),
      switchDialogMode.value === 'create' ? http.get('/devices/available-for-rack') : undefined,
      http.get<{ records: DtuOption[] }>('/devices/dtu-options-for-rack', { params: { rackId } })
    ]);
    if (disposed || version !== optionsVersion) return;
    if (selectedRackId.value !== rackId) {
      switchDialogVisible.value = false;
      return;
    }
    deviceModels.value = models.records.filter(model => model.panel_medium !== 'FIBER');
    availableDevices.value = available?.data.records || [];
    dtuOptions.value = controllers.data.records || [];
  } catch (error) {
    if (!disposed && version === optionsVersion && switchDialogVisible.value) {
      switchDialogVisible.value = false;
      ElMessage.error(readError(error));
    }
  } finally {
    if (version === optionsVersion) optionsLoading.value = false;
  }
}

async function loadLocationOptions() {
  const [buildingData, floorResponse, roomResponse] = await Promise.all([
    listResource<BuildingOption>('/buildings/options', 1, 500),
    http.get<{ records: FloorOption[] }>('/floors/options'),
    http.get<{ records: RoomOption[] }>('/rooms/options')
  ]);
  buildings.value = buildingData.records || [];
  floors.value = floorResponse.data.records || [];
  rooms.value = roomResponse.data.records || [];
  const routeRoomId = numericQuery(route.query.roomId);
  if (routeRoomId) {
    const room = rooms.value.find((item) => item.id === routeRoomId);
    const floor = floors.value.find((item) => item.id === room?.floorId);
    filterRoomId.value = routeRoomId;
    filterFloorId.value = room?.floorId;
    filterBuildingId.value = floor?.buildingId;
  }
}

async function refreshAll() {
  void collaboration.value?.load();
  await Promise.all([loadDomains(), loadLocationOptions()]);
  const previousRack = selectedRackId.value;
  await loadRacks();
  if (view.value==='multi' && !ids.value.length) chooseGroup();
  if (route.query.scope) drawer.value?.open(dtu.value);
  if (previousRack === selectedRackId.value) await loadVisualization();
}

function handleFilterBuildingChange() {
  filterFloorId.value = undefined;
  filterRoomId.value = undefined;
}

function handleFilterFloorChange() {
  filterRoomId.value = undefined;
}

function handleFormBuildingChange() {
  rackForm.value.floorId = undefined;
  rackForm.value.roomId = undefined;
}

function handleFormFloorChange() {
  rackForm.value.roomId = undefined;
}

function roomLabel(room?: RoomOption) {
  if (!room) {
    return '未绑定房间';
  }
  return [room.code, room.name].filter(Boolean).join(' / ');
}

function openCreateRackDialog() {
  if (!canOperate.value) {
    return;
  }
  const routeRoomId = filterRoomId.value;
  const room = rooms.value.find((item) => item.id === routeRoomId);
  const floor = floors.value.find((item) => item.id === room?.floorId);
  rackDialogMode.value = 'create';
  rackForm.value = {
    buildingId: floor?.buildingId || filterBuildingId.value,
    floorId: room?.floorId || filterFloorId.value,
    roomId: room?.id,
    code: '',
    name: '',
    capacityU: 42,
    status: 'ACTIVE',
    remark: ''
  };
  rackDialogVisible.value = true;
}

function openRackDialog() {
  if (!canOperate.value) {
    return;
  }
  const rack = selectedRack.value;
  if (!rack) {
    ElMessage.warning('请先选择机柜');
    return;
  }
  rackDialogMode.value = 'edit';
  const room = rooms.value.find((item) => item.id === rack.roomId);
  const floor = floors.value.find((item) => item.id === room?.floorId);
  rackForm.value = {
    buildingId: floor?.buildingId,
    floorId: room?.floorId,
    roomId: rack.roomId ?? undefined,
    code: rack.code || '',
    name: rack.name || '',
    capacityU: Number(rack.capacityU || 42),
    status: rack.status || 'ACTIVE',
    remark: rack.remark || ''
  };
  rackDialogVisible.value = true;
}

async function saveRack() {
  const rack = selectedRack.value;
  if (savingRack.value || (rackDialogMode.value === 'edit' && !rack)) {
    return;
  }
  if (!rackForm.value.roomId || !rackForm.value.code.trim() || !rackForm.value.name.trim()) {
    ElMessage.warning('请选择配线间并填写机柜编码、机柜名称');
    return;
  }
  savingRack.value = true;
  try {
    const payload = {
      roomId: rackForm.value.roomId,
      code: rackForm.value.code.trim(),
      name: rackForm.value.name.trim(),
      capacityU: rackForm.value.capacityU,
      status: rackForm.value.status,
      remark: rackForm.value.remark
    };
    const { data } = rackDialogMode.value === 'edit' && rack
      ? await http.put<RackRecord>(`/racks/${rack.id}`, { ...rack, ...payload })
      : await http.post<RackRecord>('/racks', payload);
    rackDialogVisible.value = false;
    ElMessage.success(rackDialogMode.value === 'edit' ? '机柜信息已保存' : '机柜已新增');
    await loadRacks();
    selectedRackId.value = data.id;
    await loadVisualization();
  } catch (error) {
    ElMessage.error(readError(error));
  } finally {
    savingRack.value = false;
  }
}

async function deleteRack() {
  const rack = selectedRack.value;
  if (savingRack.value || !rack) {
    ElMessage.warning('请先选择机柜');
    return;
  }
  let impact: RackDeleteImpact;
  try {
    const response = await http.get<RackDeleteImpact>(`/racks/${rack.id}/delete-impact`);
    impact = response.data;
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, '机柜删除影响加载失败'));
    return;
  }
  try {
    await ElMessageBox.confirm(
      `删除机柜「${rack.name} · ${rack.code}」将把 ${impact.deviceCount} 台设备从机柜卸载，并停用 ${impact.plannedLinkCount} 条规划链路（其中静态链路 ${impact.staticLinkCount} 条）。设备资产及 ${impact.portCount} 个端口会保留，可重新上架。${impact.managedMappingCount ? `另有 ${impact.managedMappingCount} 条链路保存 DTU 映射，本操作不会向 DTU 下发清除，设备侧映射将保留。` : ''}确认继续？`,
      '删除机柜',
      { type: 'warning', confirmButtonText: '确认删除', cancelButtonText: '取消' }
    );
  } catch {
    return;
  }
  savingRack.value = true;
  try {
    await http.delete(`/racks/${rack.id}`);
    ElMessage.success('机柜已删除');
    selectedRackId.value = undefined;
    await loadRacks();
    await loadVisualization();
  } catch (error) {
    ElMessage.error(readError(error));
  } finally {
    savingRack.value = false;
  }
}

watch(selectedRackId, async (rackId, previous) => {
  quickFirstPortId.value = undefined;
  if (!rackId) {
    rackStore.disconnect();
    rackStore.loadVersion++;
    rackStore.snapshot = null;
    rackStore.loading = false;
  } else if (rackId !== previous) {
    rackStore.selectPort();
    rackStore.selectDevice();
    selectedLinkId.value = undefined;
    await loadVisualization();
  }
});

watch(
  () => [selectedRackId.value, rackStore.selectedDeviceId, rackStore.selectedPortId, view.value, ids.value.join(','), dtu.value] as const,
  ([rackId, deviceId, portId]) => {
    if (leaving || disposed) return;
    const query = { ...route.query } as Record<string, string | undefined>;
    query.view = view.value;
    query.racks = view.value === 'multi' ? ids.value.join(',') : undefined;
    query.dtuId = dtu.value ? String(dtu.value) : undefined;
    query.rackId = rackId ? String(rackId) : undefined;
    query.deviceId = deviceId ? String(deviceId) : undefined;
    query.portId = portId ? String(portId) : undefined;
    void router.replace({ query });
  }
);

watch(() => route.query.roomId, async (roomId, previous) => {
  if (roomId === previous) {
    return;
  }
  await loadLocationOptions();
  selectedRackId.value = undefined;
  await loadRacks();
  await loadVisualization();
});

function onRackKeydown(event: KeyboardEvent) {
  if (event.key !== 'Escape' || !quickFirstPortId.value) return;
  quickFirstPortId.value = undefined;
  rackStore.selectPort();
}

watch(view, mode => {
  if (mode === 'single' && selectedRackId.value) void rackStore.connect(selectedRackId.value, true);
  else rackStore.disconnect();
});
const calibration = window.setInterval(() => {
  const id = selectedRackId.value;
  if (!id || view.value !== 'single' || rackStore.loading) return;
  if (!rackStore.snapshot || rackStore.disconnected || rackStore.stale) void rackStore.load(id);
  else if (Date.now() - rackStore.lastRefresh >= 30000) rackStore.queueUpdate(id);
}, 15000);

onMounted(() => {
  window.addEventListener('keydown', onRackKeydown);
  void refreshAll();
});
onUnmounted(() => {
  disposed = true;
  stopNavigationWatch();
  rackStore.loadVersion++;
  rackStore.loading = false;
  window.clearInterval(calibration);
  window.removeEventListener('keydown', onRackKeydown);
  rackStore.disconnect();
});

function onRackClick() {
  quickFirstPortId.value = undefined;
  rackStore.selectPort();
  rackStore.selectDevice();
}

async function planDirect() {
  const id = quickFirstPortId.value;
  if (!id || !selectedRackId.value || checkingQuickLink.value) return;
  checkingQuickLink.value = true;
  try {
    await http.post(`/racks/${selectedRackId.value}/planned-links/precheck`, { portAId: id, portBId: null });
    if (id !== quickFirstPortId.value) return;
    quickFirstPortId.value = undefined;
    await planningPanelRef.value?.openForPorts(id, null);
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, '所选端口不能直连'));
  } finally {
    checkingQuickLink.value = false;
  }
}

async function onPortClick(port: RackPort | WorkbenchPort) {
  const portId = Number(port.id);
  if (!Number.isFinite(portId)) {
    return;
  }
  rackStore.selectPort(portId);
  const rackId = selectedRackId.value;
  const plan = snapshot.value?.plannedLinks.find(link => link.port_a_id === portId || link.port_b_id === portId);
  selectedLinkId.value = plan?.id;
  if (!canOperate.value || rackStore.stale || !snapshot.value || !rackId || checkingQuickLink.value) return;
  const context = portContext(portId);
  if (!context || !['SWITCH', 'PANEL'].includes(context.kind)) {
    if (quickFirstPortId.value) ElMessage.warning('链路规划只支持交换机端口和配线架端口');
    return;
  }
  const occupied = snapshot.value.plannedLinks.some((link) =>
    Number(link.port_a_id) === portId || Number(link.port_b_id) === portId
  );
  const inactive = ['DISABLED', 'INACTIVE'].includes(String(context.port.status || '').toUpperCase());
  if (occupied || inactive) {
    if (quickFirstPortId.value) ElMessage.warning(occupied ? '该端口已被活动规划链路占用' : '该端口已停用');
    return;
  }
  if (!quickFirstPortId.value) {
    quickFirstPortId.value = portId;
    return;
  }
  if (quickFirstPortId.value === portId) {
    quickFirstPortId.value = undefined;
    rackStore.selectPort();
    ElMessage.info('已取消第一个端口');
    return;
  }
  const firstPortId = quickFirstPortId.value;
  const first = portContext(firstPortId);
  if (!first || first.kind === context.kind) {
    ElMessage.warning('链路两端必须分别为交换机端口和配线架端口');
    return;
  }
  const switchPortId = first.kind === 'SWITCH' ? first.port.id : context.port.id;
  const panelPortId = first.kind === 'PANEL' ? first.port.id : context.port.id;
  checkingQuickLink.value = true;
  try {
    await http.post(`/racks/${rackId}/planned-links/precheck`, {
      portAId: switchPortId,
      portBId: panelPortId
    });
    if (rackId !== selectedRackId.value || firstPortId !== quickFirstPortId.value) return;
    quickFirstPortId.value = undefined;
    await planningPanelRef.value?.openForPorts(switchPortId, panelPortId);
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, '所选端口不能创建规划'));
  } finally {
    checkingQuickLink.value = false;
  }
}

function portContext(portId: number) {
  if (!snapshot.value) return undefined;
  for (const detail of snapshot.value.deviceDetails) {
    const port = detail.ports.find((item) => Number(item.id) === portId);
    if (!port) continue;
    const type = String(detail.device.deviceType || '').toUpperCase();
    const kind = type.includes('SWITCH') ? 'SWITCH' : (type === 'ELECTRONIC_PATCH_PANEL' || isPassivePanelType(type) ? 'PANEL' : 'OTHER');
    return { detail, port, kind } as const;
  }
  return undefined;
}

function changeWorkspaceMode(mode: RackWorkspaceMode) {
  workspaceMode.value = mode;
  quickFirstPortId.value = undefined;
  rackStore.selectPort();
  selectedLinkId.value = undefined;
}

function locateLedgerLink(link: PortLink) {
  selectLink(link);
  const port = allPorts.value.find(p => p.id === link.port_a_id || p.id === link.port_b_id);
  if (port) {
    rackStore.selectPort(port.id);
    void workbench.value?.locatePort(port.id);
  }
}

function selectLink(link: PortLink) {
  selectedLinkId.value = Number(link.id);
}

async function movePlannedEndpoint(payload: { link: PortLink; movingEnd: 'SWITCH' | 'PANEL'; targetPortId: number }) {
  if (!selectedRackId.value || payload.link.source !== 'MANUAL') return;
  const currentPort = payload.movingEnd === 'SWITCH'
    ? `${payload.link.switch_device_id || '-'} / ${payload.link.switch_port_name || payload.link.switch_port_id || '-'}`
    : `${payload.link.panel_device_id || '-'} / ${payload.link.panel_port_name || payload.link.panel_port_id || '-'}`;
  try {
    await ElMessageBox.confirm(
      `确认将${payload.movingEnd === 'SWITCH' ? '交换机端' : '配线架端'}从 ${currentPort} 移动到目标端口？已选择的信息点保持不变，静态链路不会修改。`,
      '移动规划链路端点',
      { type: 'warning', confirmButtonText: '确认移动', cancelButtonText: '取消' }
    );
  } catch {
    return;
  }
  try {
    await http.patch(`/racks/${selectedRackId.value}/planned-links/${payload.link.id}/endpoint`, {
      movingEnd: payload.movingEnd,
      targetPortId: payload.targetPortId,
      expectedVersion: Number(payload.link.version || 0)
    });
    ElMessage.success('规划链路端点已移动');
    await loadVisualization();
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, '移动规划链路端点失败'));
    await loadVisualization();
  }
}

function onDeviceClick(device: SnapshotRackDevice | WorkbenchDevice) {
  quickFirstPortId.value = undefined;
  const deviceId = Number('sourceId' in device && device.sourceId ? device.sourceId : device.id);
  rackStore.selectPort();
  rackStore.selectDevice(deviceId);
}

function onDeviceEdit(device: SnapshotRackDevice | WorkbenchDevice) {
  quickFirstPortId.value = undefined;
  const deviceId = Number('sourceId' in device && device.sourceId ? device.sourceId : device.id);
  rackStore.selectPort();
  rackStore.selectDevice(deviceId);
  openEditDeviceDialog(deviceId);
}

function openSwitchDialog(unit: number) {
  if (!canOperate.value) {
    return;
  }
  if (!selectedRackId.value) {
    ElMessage.warning('请先选择机柜');
    return;
  }
  const capacity = Math.max(1, Number(selectedRack.value?.capacityU || 42));
  switchDialogMode.value = 'create';
  editingDeviceId.value = undefined;
  selectedAvailableDeviceId.value = undefined;
  switchForm.value = {
    deviceType: undefined,
    modelId: undefined,
    deviceId: '',
    ipAddress: '',
    snmpVersion: '',
    snmpCommunity: '',
    dtuControllerId: undefined,
    startU: Math.min(unit, capacity),
    uHeight: 1
  };
  void showDeviceDialog();
}

function onAvailableDeviceChange() {
  const device = selectedAvailableDevice.value;
  if (!device) return;
  switchForm.value = {
    deviceType: switchForm.value.deviceType,
    modelId: switchForm.value.modelId,
    deviceId: device.device_id,
    ipAddress: device.ip_address || '',
    snmpVersion: device.snmp_version || '',
    snmpCommunity: device.snmp_community || '',
    dtuControllerId: isPatchPanelDevice.value
      ? Number(device.dtu_controller_id || 0)
        || undefined
      : undefined,
    startU: switchForm.value.startU,
    uHeight: Number(device.model_u_height || device.u_height || 1)
  };
}

function onDeviceTypeChange() {
  switchForm.value.modelId = undefined;
  selectedAvailableDeviceId.value = undefined;
  switchForm.value.deviceId = '';
  switchForm.value.ipAddress = '';
  switchForm.value.uHeight = 1;
  switchForm.value.snmpVersion = '';
  switchForm.value.snmpCommunity = '';
  switchForm.value.dtuControllerId = undefined;
}

function onModelChange() {
  switchForm.value.deviceType = String(selectedDeviceModel.value?.device_category || switchForm.value.deviceType || '').toUpperCase();
  selectedAvailableDeviceId.value = undefined;
  switchForm.value.deviceId = '';
  switchForm.value.ipAddress = '';
  switchForm.value.snmpVersion = '';
  switchForm.value.snmpCommunity = '';
  switchForm.value.dtuControllerId = undefined;
  switchForm.value.uHeight = Number(selectedDeviceModel.value?.u_height || switchForm.value.uHeight || 1);
  switchForm.value.startU = Math.min(switchForm.value.startU, maxStartU.value);
}

function openEditDeviceDialog(deviceId?: number | string) {
  const normalizedDeviceId = deviceId === undefined ? undefined : Number(deviceId);
  const device = normalizedDeviceId !== undefined && Number.isFinite(normalizedDeviceId)
    ? rackStore.snapshot?.devices.find((item) => Number(item.id) === normalizedDeviceId)
    : rackStore.selectedDevice;
  if (!device) {
    ElMessage.warning('请先点击选择一个设备');
    return;
  }
  switchDialogMode.value = 'edit';
  editingDeviceId.value = device.id;
  switchForm.value = {
    deviceType: String(device.deviceType || '').toUpperCase(),
    modelId: device.modelId ?? undefined,
    deviceId: device.deviceId || '',
    ipAddress: device.ipAddress || '',
    snmpVersion: device.snmpVersion || '',
    snmpCommunity: device.snmpCommunity || '',
    dtuControllerId: Number(device.dtuControllerId || 0) || undefined,
    startU: Number(device.startU || 1),
    uHeight: Number(device.uHeight || 1)
  };
  void showDeviceDialog();
}

async function saveSwitch() {
  if (savingSwitch.value || optionsLoading.value) {
    return;
  }
  if (!selectedRackId.value) {
    return;
  }
  const availableDevice = selectedAvailableDevice.value;
  if (switchDialogMode.value === 'create') {
    if (!availableDevice) {
      ElMessage.warning('请选择需要上架的设备');
      return;
    }
    if (String(availableDevice.device_type || '').toUpperCase() !== switchForm.value.deviceType
      || Number(availableDevice.model_id) !== Number(switchForm.value.modelId)) {
      ElMessage.warning('请选择与设备类型和设备型号一致的设备');
      return;
    }
  }
  const deviceId = switchForm.value.deviceId.trim();
  if (!deviceId) {
    ElMessage.warning('请填写设备ID');
    return;
  }
  if (deviceId.length > 32) {
    ElMessage.warning('设备ID最多 32 个字符');
    return;
  }
  if (!switchForm.value.deviceType || !switchForm.value.modelId) {
    ElMessage.warning('请选择设备类型和设备型号');
    return;
  }
  if (isSwitchDevice.value && switchForm.value.snmpVersion && !['v1', 'v2c'].includes(switchForm.value.snmpVersion)) {
    ElMessage.warning('当前采集器仅支持 SNMP v1 或 v2c，请到设备管理中修正旧配置');
    return;
  }
  if (isPatchPanelDevice.value && !switchForm.value.dtuControllerId) {
    ElMessage.warning('未获取配线架注册归属，请核对 DTU 注册信息');
    return;
  }
  if (!validateSwitchPlacement()) {
    return;
  }
  savingSwitch.value = true;
  try {
    const model = selectedDeviceModel.value;
    const payload = {
      rackId: selectedRackId.value,
      deviceId,
      deviceType: model?.device_category,
      vendor: model?.brand_name,
      model: model?.model_code,
      modelId: switchForm.value.modelId,
      ipAddress: hasDeviceIp.value ? switchForm.value.ipAddress.trim() || null : null,
      snmpVersion: isSwitchDevice.value ? switchForm.value.snmpVersion || null : null,
      snmpCommunity: isSwitchDevice.value ? switchForm.value.snmpCommunity.trim() || null : null,
      dtuControllerId: isPatchPanelDevice.value ? switchForm.value.dtuControllerId : null,
      startU: switchForm.value.startU,
      uHeight: selectedTemplateUHeight.value,
      status: 'ACTIVE'
    };
    const targetId = switchDialogMode.value === 'edit' ? editingDeviceId.value : selectedAvailableDeviceId.value;
    const { data } = canView(auth.user, '/devices')
      ? await http.put<SnapshotRackDevice>(`/devices/${targetId}`, payload)
      : await http.put<SnapshotRackDevice>(`/devices/${targetId}/rack-placement`, {
          rackId: payload.rackId, startU: payload.startU, dtuControllerId: payload.dtuControllerId
        });
    switchDialogVisible.value = false;
    rackStore.selectDevice(data.id);
    ElMessage.success(switchDialogMode.value === 'edit' ? '设备安装位置已保存' : '设备已上架');
    await loadVisualization();
    rackStore.selectDevice(data.id);
  } catch (error) {
    ElMessage.error(readError(error));
  } finally {
    savingSwitch.value = false;
  }
}

function validateSwitchPlacement() {
  const rack = selectedRack.value;
  const currentSnapshot = rackStore.snapshot;
  if (!rack || !currentSnapshot) {
    return true;
  }
  const uHeight = selectedTemplateUHeight.value;
  switchForm.value.uHeight = uHeight;
  const devices = currentSnapshot.devices.map((device) => ({
    id: String(device.id),
    uStart: Number(device.startU || 1),
    uHeight: Number(device.uHeight || 1)
  }));
  const excludedDeviceId = switchDialogMode.value === 'edit' && editingDeviceId.value
    ? String(editingDeviceId.value)
    : undefined;
  const available = isRackRangeAvailable(
    Number(rack.capacityU || 42),
    devices,
    Number(switchForm.value.startU || 1),
    uHeight,
    excludedDeviceId
  );
  if (!available) {
    const requestedUnits = rackUnitRange(switchForm.value.startU, uHeight);
    const capacity = Number(rack.capacityU || 42);
    const overflowUnits = requestedUnits.filter((unit) => unit > capacity);
    const conflictingUnits = occupiedRackUnits(
      devices,
      switchForm.value.startU,
      uHeight,
      excludedDeviceId
    );
    if (overflowUnits.length) {
      ElMessage.warning(`安装失败：设备将占用 ${requestedUnits.map((unit) => `U${unit}`).join(' / ')}，超出机柜最大 U${capacity}`);
    } else {
      ElMessage.warning(`安装失败：${conflictingUnits.map((unit) => `U${unit}`).join(' / ')} 已被其他设备占用`);
    }
  }
  return available;
}

async function deleteSelectedDevice() {
  const device = rackStore.selectedDevice;
  if (!device) {
    ElMessage.warning('请先点击选择一个设备');
    return;
  }
  try {
    await ElMessageBox.confirm(
      `确认将设备「${device.deviceId}」从当前机柜移除？设备资产、端口和 DTU 关系会保留，但该设备在本机柜的规划链路会被清理。`,
      '从机柜移除设备',
      { type: 'warning', confirmButtonText: '确认移除', cancelButtonText: '取消' }
    );
  } catch {
    return;
  }
  savingSwitch.value = true;
  try {
    await http.put(`/devices/${device.id}/rack-placement`, { rackId: null, startU: null });
    rackStore.selectDevice();
    rackStore.selectPort();
    ElMessage.success('设备已从机柜移除，设备资产仍保留');
    await loadRacks();
    await loadVisualization();
  } catch (error) {
    ElMessage.error(readError(error));
  } finally {
    savingSwitch.value = false;
  }
}

async function importStaticLinks(options: any) {
  if (!isXlsxFile(options.file)) {
    const error = new Error('只允许上传 xlsx 文件');
    options.onError?.(error);
    ElMessage.error(error.message);
    return;
  }
  importingStaticLinks.value = true;
  try {
    const formData = new FormData();
    formData.append('file', options.file);
    const { data } = await http.post<ImportPreview>('/rack/static-links/import/validate', formData, {
      headers: { 'Content-Type': 'multipart/form-data' }
    });
    options.onSuccess?.(data);
    staticLinkImportPreview.value = data;
    staticLinkImportDialogVisible.value = true;
    if (data.invalidCount > 0) {
      ElMessage.warning(`预校验完成：${data.validCount} 条可导入，${data.invalidCount} 条存在错误`);
    } else {
      ElMessage.success(`预校验通过：${data.validCount} 条可导入`);
    }
  } catch (error) {
    options.onError?.(error);
    ElMessage.error(readError(error));
  } finally {
    importingStaticLinks.value = false;
  }
}

const relocation = ref<{id:number; code:string; rackId?:number; startU:number; owner?:number|null}>();
function openMove() {
  const device = rackStore.selectedDevice;
  if (device) relocation.value = {id:device.id, code:device.deviceId, startU:device.startU || 1, owner:device.controllingDtuId};
}
async function moveDevice() {
  const move = relocation.value;
  if (!move?.rackId || savingSwitch.value) return;
  savingSwitch.value = true;
  try {
    await http.put(`/devices/${move.id}/rack-placement`, {
      rackId:move.rackId, startU:move.startU, dtuControllerId:move.owner
    });
    relocation.value=undefined;
    ElMessage.success('设备位置已更新，请核验实际接线');
    await loadDomains();
    await locate(move.rackId, undefined, move.id);
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, '设备移柜失败'));
  } finally { savingSwitch.value=false; }
}

async function downloadStaticLinkTemplate() {
  await downloadBlob('/rack/static-links/import/template', 'static-links-template.xlsx');
}

async function commitStaticLinkImport() {
  const preview = staticLinkImportPreview.value;
  if (!preview || committingStaticLinks.value) {
    return;
  }
  if (preview.validCount === 0) {
    ElMessage.warning('没有可导入的数据，请修正错误后重新上传');
    return;
  }
  committingStaticLinks.value = true;
  try {
    const { data } = await http.post('/rack/static-links/import/commit', {
      importId: preview.importId,
      onlyValid: true
    });
    staticLinkImportDialogVisible.value = false;
    const message = `静态链路导入完成：成功 ${data.imported || 0} 条，提交失败 ${data.failed || 0} 条，跳过预检错误 ${preview.invalidCount || 0} 条`;
    if (data.failed) {
      const failures: ImportPreviewRow[] = data.failures || [];
      const reasons = failures.slice(0, 5).map(row => `第 ${row.rowIndex} 行：${row.errors?.join('、')}`);
      void ElMessageBox.confirm(reasons.join('。') || '请重新上传校验', message, {
        type: 'warning', confirmButtonText: '下载失败明细', cancelButtonText: '关闭'
      }).then(() => downloadImportErrors({ ...preview, rows: failures }, 'static-link-commit-errors.csv')).catch(() => {});
    } else {
      ElMessage.success(message);
    }
    if (selectedRackId.value) {
      await rackStore.load(selectedRackId.value);
    }
  } catch (error) {
    if ((error as { response?: { status?: number } }).response?.status === 400) {
      staticLinkImportPreview.value = undefined;
      staticLinkImportDialogVisible.value = false;
    }
    ElMessage.error(readError(error));
  } finally {
    committingStaticLinks.value = false;
  }
}

function staticLinkRowClass({ row }: { row: ImportPreviewRow }) {
  return row.valid ? '' : 'import-invalid-row';
}

function downloadStaticLinkImportErrors() {
  downloadImportErrors(staticLinkImportPreview.value, 'static-link-import-errors.csv');
}

function downloadImportErrors(preview: ImportPreview | undefined, filename: string) {
  const invalidRows = preview?.rows.filter((row) => !row.valid) || [];
  if (!invalidRows.length) {
    ElMessage.info('当前没有错误明细');
    return;
  }
  const header = ['行号', '错误原因', ...staticLinkColumns];
  const lines = [
    header.map(csvCell).join(','),
    ...invalidRows.map((row) => [
      row.rowIndex,
      (row.errors || []).join('; '),
      ...staticLinkColumns.map((column) => row.data[column] || '')
    ].map(csvCell).join(','))
  ];
  const blob = new Blob([`\uFEFF${lines.join('\n')}`], { type: 'text/csv;charset=utf-8' });
  const url = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = filename;
  link.click();
  URL.revokeObjectURL(url);
}

function csvCell(value: unknown) {
  const raw = String(value ?? '');
  const text = /^\s*[=+@-]/.test(raw) ? "'" + raw : raw;
  return /[",\n\r]/.test(text) ? `"${text.replace(/"/g, '""')}"` : text;
}

function isXlsxFile(file: File) {
  return file.name.toLowerCase().endsWith('.xlsx');
}

function readError(error: unknown) {
  return readApiErrorMessage(error, '操作失败，请稍后重试');
}
</script>

<template>
  <section class="rack-workbench" data-workbench-page>
    <div class="rack-context-toolbar ui-surface">
      <div class="rack-context-title">
        <strong v-if="view!=='single'">{{ view==='multi' ? '多机柜协同' : 'RS-485 级联' }}</strong>
        <strong v-else>{{ selectedRack ? `${selectedRack.name} · ${selectedRack.code}` : '机柜工作台' }}</strong>
        <span v-if="view==='single' && selectedRack">{{ selectedRack.buildingName }} / {{ selectedRack.floorName }} / {{ selectedRack.roomCode || '' }} {{ selectedRack.roomName }}</span>
        <span v-else-if="view==='single'">请从左侧选择机柜</span>
      </div>
      <div class="rack-toolbar-actions ui-action-row">
        <el-button v-if="canOperate" :icon="Download" @click="downloadStaticLinkTemplate">静态链路模板</el-button>
        <el-upload v-if="canOperate" :show-file-list="false" accept=".xlsx" :http-request="importStaticLinks">
          <el-button :icon="Upload" :loading="importingStaticLinks">静态链路导入</el-button>
        </el-upload>
        <el-button v-if="canOperate && view==='single'" :icon="Edit" :disabled="!selectedRack" @click="openRackDialog">编辑机柜</el-button>
        <el-button v-if="canOperate && view==='single'" type="danger" plain :icon="Delete" :loading="savingRack" :disabled="!selectedRack" @click="deleteRack">删除机柜</el-button>
        <el-button :icon="Refresh" @click="refreshAll">刷新</el-button>
        <el-button v-if="canOperate" type="primary" :icon="Plus" @click="openCreateRackDialog">新增机柜</el-button>
      </div>
    </div>

    <div v-if="domainError || rackStore.stale" class="rack-warning" role="alert">读取失败，数据可能已过期</div>
    <div v-else-if="view==='single' && rackStore.disconnected" class="rack-warning" role="alert">实时连接中断，正在重连</div>
    <el-dialog v-if="relocation" :model-value="true" title="移动已上架设备" width="480px" append-to-body @close="relocation=undefined">
      <p>{{ relocation.code }} · 保留设备、端口及规划，移动后须重新核验实际接线。</p>
      <el-select v-model="relocation.rackId" filterable placeholder="目标机柜">
        <el-option v-for="r in domains.racks.filter(r=>r.rack_id!==selectedRackId && r.building_id===localScope?.building_id)"
          :key="r.rack_id" :value="r.rack_id" :label="r.path" />
      </el-select>
      <p>起始 U　<el-input-number v-model="relocation.startU" :min="1" :max="60" /></p>
      <template #footer>
        <el-button @click="relocation=undefined">取消</el-button>
        <el-button type="primary" :loading="savingSwitch" :disabled="!relocation.rackId" @click="moveDevice">确认移柜</el-button>
      </template>
    </el-dialog>
    <RackScopeDrawer ref="drawer" :domains="domains" :can-operate="canOperate && !domainError" @refresh="refreshAll" @locate="locate" />
    <RackCollaboration v-if="view!=='single'" ref="collaboration" :view="view" :domains="domains" :ids="ids"
      :dtu="dtu" :floors="floors" :rooms="rooms" :can-operate="canOperate && !domainError"
      @change="ids=$event" @scope="drawer?.open($event)" @locate="locate">
      <template #views>
        <RackViewControls v-model:view="view" v-model:dtu="dtu" :controllers="domains.controllers" @change="setDomain" />
        <el-button v-if="view==='cascade'" size="small" @click="openScope">管理范围{{ canOperate?'配置':'' }}</el-button>
      </template>
      <template #more>
        <el-dropdown-item v-if="canOperate" @click="exportPlans">导出规划</el-dropdown-item>
        <el-dropdown-item v-if="view!=='cascade'" @click="openScope">管理范围{{ canOperate?'配置':'' }}</el-dropdown-item>
      </template>
    </RackCollaboration>
    <RackWorkbench v-else ref="workbench"
      :loading="rackStore.loading"
      :snapshot="snapshot || undefined"
      :room-name="roomLabel(selectedRoom)"
      :selected-device-id="rackStore.selectedDeviceId ? String(rackStore.selectedDeviceId) : undefined"
      :selected-port-id="rackStore.selectedPortId ? String(rackStore.selectedPortId) : undefined"
      :selected-link-id="selectedLinkId"
      :workspace-mode="workspaceMode"
      :planning-first-port-id="quickFirstPortId"
      :can-operate="canOperate && !rackStore.stale"
      @workspace-mode-change="changeWorkspaceMode"
      @rack-click="onRackClick"
      @device-click="onDeviceClick"
      @device-edit="onDeviceEdit"
      @port-click="onPortClick"
      @link-select="selectLink"
      @link-endpoint-move="movePlannedEndpoint"
      @unit-click="openSwitchDialog"
    >
      <template #views>
        <RackViewControls v-model:view="view" v-model:dtu="dtu" :controllers="domains.controllers" @change="setDomain" />
      </template>
      <template #more>
        <el-dropdown-item v-if="canOperate" @click="exportPlans">导出规划</el-dropdown-item>
        <el-dropdown-item @click="openScope">管理范围{{ canOperate?'配置':'' }}</el-dropdown-item>
      </template>
      <template #controllers>
        <div v-if="membership.length" class="rack-controllers">
          <el-button v-for="m in membership" :key="m.dtu_id" :disabled="!canLocateController(m.dtu_id)" link type="primary"
            @click="locateController(m.dtu_id)">定位 {{ m.code }} · {{ sourceLabel(m) }}</el-button>
        </div>
      </template>
      <template #navigation>
        <div class="rack-navigator">
          <div class="rack-navigator-heading">
            <div><strong>机柜导航</strong><span>{{ visibleRacks.length }} 个结果</span></div>
            <el-button text type="primary" @click="loadRacks">查询</el-button>
          </div>
          <div class="rack-navigator-filters">
            <el-select v-model="filterBuildingId" clearable filterable placeholder="归属楼栋" @change="handleFilterBuildingChange">
              <el-option v-for="building in buildings" :key="building.id" :label="building.name" :value="building.id" />
            </el-select>
            <el-select v-model="filterFloorId" clearable filterable placeholder="归属楼层" @change="handleFilterFloorChange">
              <el-option v-for="floor in filterFloors" :key="floor.id" :label="`${floor.buildingName || ''} / ${floor.name}`" :value="floor.id" />
            </el-select>
            <el-select v-model="filterRoomId" clearable filterable placeholder="归属配线间">
              <el-option v-for="room in filterRooms" :key="room.id" :label="roomLabel(room)" :value="room.id" />
            </el-select>
            <el-input v-model="filterKeyword" clearable placeholder="机柜编号/名称" @keyup.enter="loadRacks" />
          </div>
          <div class="rack-navigator-list">
            <button
              v-for="rack in visibleRacks"
              :key="rack.id"
              class="rack-navigator-item"
              :class="{ 'is-active': rack.id === selectedRackId }"
              :aria-pressed="rack.id === selectedRackId"
              @click="selectedRackId = rack.id"
            >
              <div class="rack-card-heading">
                <strong>{{ rack.code }}</strong>
                <el-tag v-if="rack.errorLinkCount" size="small" type="danger">{{ rack.errorLinkCount }} 错误</el-tag>
                <el-tag v-else-if="rack.unknownLinkCount" size="small" type="warning">{{ rack.unknownLinkCount }} 未知</el-tag>
                <el-tag v-else-if="rack.pendingLinkCount" size="small" type="info">{{ rack.pendingLinkCount }} 待核验</el-tag>
                <el-tag v-else size="small" type="success">正常</el-tag>
              </div>
              <span>{{ rack.name }} · {{ rack.capacityU }}U</span>
              <small>{{ rack.buildingName }} / {{ rack.floorName }} / {{ rack.roomCode || '' }} {{ rack.roomName }}</small>
              <div class="rack-card-metrics">
                <span>设备 {{ rack.deviceCount || 0 }}</span>
                <span>占用 {{ rack.occupiedU || 0 }}U</span>
                <span>链路 {{ rack.plannedLinkCount || 0 }}</span>
              </div>
              <el-progress :percentage="Math.min(100, Math.round(Number(rack.occupiedU || 0) / Math.max(1, Number(rack.capacityU || 1)) * 100))" :show-text="false" />
            </button>
            <el-empty v-if="!visibleRacks.length" description="当前条件下没有机柜" :image-size="56" />
          </div>
        </div>
      </template>
      <template #status>
        <div v-if="remoteLinks.length" class="remote-strip">
          <span v-for="l in remoteLinks" :key="l.id">
            <el-button link type="primary" @click="openPair(l)">跨柜 #{{ l.id }} · {{ rackLabel(domains,l.switchRackId,l.switchRackName) }}/{{ l.switch_device_id }}/{{ l.switch_port_name }} → {{ rackLabel(domains,l.panelRackId,l.panelRackName) }}/{{ l.panel_device_id }}/{{ l.panel_port_name }}</el-button>
            <el-button link @click="l.switchRackId===selectedRackId ? locate(l.panelRackId!,l.port_b_id!) : locate(l.switchRackId!,l.port_a_id)">定位远端</el-button>
          </span>
        </div>
        <div v-if="snapshot" class="rack-state-strip">
          <span v-if="localScope && !snapshot.devices.some(d=>d.deviceType === 'ELECTRONIC_PATCH_PANEL' || isPassivePanelType(d.deviceType))">无配线架 / 直连管理</span>
          <RfidSummary v-if="allPorts.some(port => port.rfid)" :ports="allPorts" />
          <span v-if="statusCounts.PASSIVE">普通架规划 {{ statusCounts.PASSIVE }}</span>
          <span>直连 {{ statusCounts.DIRECT }}</span>
          <span v-if="statusCounts.PENDING">链路核验中 {{ statusCounts.PENDING }}</span>
          <template v-for="m in membership" :key="m.dtu_id">
            <small v-if="rackStore.heartbeats[m.dtu_id]">{{ m.code }} · {{ rackStore.heartbeats[m.dtu_id].onlineStatus }} · 心跳 {{ rackStore.heartbeats[m.dtu_id].heartbeatTime }}</small>
          </template>
          <span title="未选线路弱化，颜色表示规划状态或电子配线架 RFID 核验状态">规划链路 {{ snapshot.plannedLinks.length }}</span>
        </div>
      </template>
      <template #empty>
        <div class="rack-empty-workspace">
          <el-empty :description="filterRoomId ? '该配线间暂无机柜' : '请选择机柜'">
            <el-button v-if="canOperate" type="primary" :icon="Plus" @click="openCreateRackDialog">新增机柜</el-button>
          </el-empty>
        </div>
      </template>
      <template v-if="canOperate" #device-actions>
        <div v-if="rackStore.selectedDevice" class="section-actions">
          <el-button size="small" :disabled="rackStore.stale || domainError" @click="openMove">移柜</el-button>
          <el-button size="small" :icon="Edit" @click="openEditDeviceDialog()">编辑</el-button>
          <el-button size="small" type="danger" plain :icon="Delete" :loading="savingSwitch" @click="deleteSelectedDevice">从机柜移除</el-button>
        </div>
      </template>

      <template v-if="quickFirstPortId" #link-actions>
        <el-button v-if="portContext(quickFirstPortId)?.kind === 'SWITCH'" :loading="checkingQuickLink" @click="planDirect">直连信息点</el-button>
        <p role="status">请选择另一类空闲端口创建链路，Esc 取消</p>
      </template>

      <template #planned-links>
        <RackLinkPlanningPanel
          ref="planningPanelRef" :domains="domains"
          v-if="selectedRackId && snapshot"
          :rack-id="selectedRackId"
          :snapshot="snapshot"
          :floors="floors"
          :rooms="rooms"
          :can-operate="canOperate && !rackStore.stale"
          :selected-link-id="selectedLinkId"
          @link-select="locateLedgerLink"
          @refresh="loadVisualization"
        />
      </template>
    </RackWorkbench>
  </section>

  <el-dialog v-model="switchDialogVisible" :title="switchDialogTitle" width="min(720px, calc(100vw - 32px))">
    <el-skeleton v-if="optionsLoading" animated :rows="5" />
    <el-form v-else label-width="120px" class="crud-form">
      <el-form-item label="设备类型" required>
        <el-select v-if="switchDialogMode === 'create'" v-model="switchForm.deviceType" class="full-input" placeholder="请选择设备类型" @change="onDeviceTypeChange">
          <el-option v-for="option in availableDeviceTypeOptions" :key="option.value" :label="option.label" :value="option.value" />
        </el-select>
        <el-input v-else :model-value="deviceTypeOptions.find(option => option.value === switchForm.deviceType)?.label || '-'" disabled />
      </el-form-item>
      <el-form-item label="设备型号" required>
        <el-select v-if="switchDialogMode === 'create'" v-model="switchForm.modelId" class="full-input" filterable placeholder="请先选择设备类型" :disabled="!switchForm.deviceType" @change="onModelChange">
          <el-option v-for="model in filteredDeviceModels" :key="model.id" :label="model.model_code" :value="Number(model.id)" />
        </el-select>
        <el-input v-else :model-value="selectedDeviceModel?.model_code || '-'" disabled />
      </el-form-item>
      <el-form-item v-if="isPatchPanelDevice" label="控制 DTU" required>
        <el-select
          v-model="switchForm.dtuControllerId"
          class="full-input"
          filterable
          placeholder="按配线架注册信息确定"
          disabled
        >
          <el-option
            v-for="dtu in dtuOptions"
            :key="dtu.id"
            :label="`${dtu.dtu_id}${dtu.same_rack ? ' · 当前机柜' : dtu.rack_id ? ' · '+rackLabel(domains,dtu.rack_id) : ''}`"
            :value="Number(dtu.id)"
          />
        </el-select>
        <span v-if="!dtuOptions.length" class="form-help">系统暂无可用的真实 DTU 设备</span>
      </el-form-item>
      <el-form-item v-if="switchDialogMode === 'create'" label="选择设备" required>
        <el-select v-model="selectedAvailableDeviceId" class="full-input" filterable placeholder="请先选择设备类型和设备型号" :disabled="!switchForm.modelId" @change="onAvailableDeviceChange">
          <el-option v-for="device in filteredAvailableDevices" :key="device.id" :label="device.device_id" :value="Number(device.id)" />
        </el-select>
      </el-form-item>
      <el-form-item label="设备ID" required>
        <el-input v-model="switchForm.deviceId" disabled />
      </el-form-item>
      <el-form-item label="高度 U">
        <el-tag type="info">{{ selectedTemplateUHeight }}U</el-tag>
      </el-form-item>
      <el-form-item label="安装 U 位">
        <div class="rack-install-units">
          <el-select v-model="switchForm.startU" class="full-input" placeholder="请选择开始 U 位">
            <el-option v-for="unit in installUOptions" :key="unit" :label="`U${unit}`" :value="unit" />
          </el-select>
          <el-tag effect="plain">占用 {{ selectedOccupiedUnitsLabel }}</el-tag>
        </div>
      </el-form-item>
    </el-form>
    <div v-if="!optionsLoading && selectedDeviceModel?.panel_image_url" class="switch-image-preview">
      <img :src="selectedDeviceModel.panel_image_url" alt="" />
    </div>
    <template #footer>
      <el-button @click="switchDialogVisible = false">取消</el-button>
      <el-button type="primary" :icon="Plus" :loading="savingSwitch" :disabled="savingSwitch || optionsLoading" @click="saveSwitch">保存</el-button>
    </template>
  </el-dialog>

  <el-dialog v-model="rackDialogVisible" :title="rackDialogTitle" width="min(620px, calc(100vw - 32px))">
    <el-form label-width="110px" class="crud-form">
      <el-form-item label="归属楼栋" required>
        <el-select v-model="rackForm.buildingId" filterable class="full-input" @change="handleFormBuildingChange">
          <el-option v-for="building in buildings" :key="building.id" :label="building.name" :value="building.id" />
        </el-select>
      </el-form-item>
      <el-form-item label="归属楼层" required>
        <el-select v-model="rackForm.floorId" filterable class="full-input" @change="handleFormFloorChange">
          <el-option v-for="floor in formFloors" :key="floor.id" :label="floor.name" :value="floor.id" />
        </el-select>
      </el-form-item>
      <el-form-item label="归属房间" required>
        <el-select v-model="rackForm.roomId" filterable class="full-input" placeholder="仅可选择配线间">
          <el-option v-for="room in formRooms" :key="room.id" :label="roomLabel(room)" :value="room.id" />
        </el-select>
      </el-form-item>
      <el-form-item label="机柜编码" required>
        <el-input v-model="rackForm.code" placeholder="例如 RACK-001" />
      </el-form-item>
      <el-form-item label="机柜名称" required>
        <el-input v-model="rackForm.name" placeholder="例如 核心机柜" />
      </el-form-item>
      <el-form-item label="容量U">
        <div class="rack-capacity-field">
          <el-input-number v-model="rackForm.capacityU" :min="1" :max="60" />
          <el-button-group>
            <el-button v-for="capacity in [22, 37, 42]" :key="capacity" size="small" @click="rackForm.capacityU = capacity">{{ capacity }}U</el-button>
          </el-button-group>
        </div>
      </el-form-item>
      <el-form-item label="状态">
        <el-select v-model="rackForm.status" class="full-input">
          <el-option label="启用" value="ACTIVE" />
          <el-option label="停用" value="INACTIVE" />
          <el-option label="异常" value="ABNORMAL" />
        </el-select>
      </el-form-item>
      <el-form-item label="备注">
        <el-input v-model="rackForm.remark" type="textarea" :rows="3" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="rackDialogVisible = false">取消</el-button>
      <el-button type="primary" :loading="savingRack" :disabled="savingRack" @click="saveRack">保存</el-button>
    </template>
  </el-dialog>

  <el-dialog v-model="staticLinkImportDialogVisible" title="静态链路信息导入预览" width="min(1280px, calc(100vw - 32px))">
    <el-alert :title="`预览有效至 ${previewExpiry(staticLinkImportPreview)}，过期、服务重启或请求切换到其他实例后需重新上传校验。已提交的数据不受影响。`" type="info" show-icon :closable="false" class="import-alert" />
    <div v-if="staticLinkImportPreview" class="import-dialog-summary">
      <el-tag type="info">总数 {{ staticLinkImportPreview.total }}</el-tag>
      <el-tag type="success">可导入 {{ staticLinkImportPreview.validCount }}</el-tag>
      <el-tag :type="staticLinkImportPreview.invalidCount ? 'danger' : 'success'">错误 {{ staticLinkImportPreview.invalidCount }}</el-tag>
      <el-button size="small" :icon="Download" :disabled="!staticLinkImportPreview.invalidCount" @click="downloadStaticLinkImportErrors">
        下载错误明细
      </el-button>
    </div>
    <el-alert
      v-if="staticLinkImportPreview?.invalidCount"
      title="交换机和配线架必须位于配线间。直连时 H–M、T、U 留空。经配线架时填全 A–R，跨柜加填 S、T。U 可选，按台账区分普通架和电子架，普通架导入后需人工确认接线。"
      type="warning"
      show-icon
      :closable="false"
      class="import-alert"
    />
    <el-table
      v-if="staticLinkImportPreview"
      :data="[...staticLinkImportPreview.rows].sort((a, b) => Number(a.valid) - Number(b.valid))"
      border
      stripe
      height="520"
      class="import-preview-table"
      :row-class-name="staticLinkRowClass"
    >
      <el-table-column prop="rowIndex" label="行号" align="center" width="72" fixed />
      <el-table-column label="状态" align="center" width="86" fixed>
        <template #default="{ row }">
          <el-tag :type="row.valid ? 'success' : 'danger'" size="small">{{ row.valid ? '通过' : '错误' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="接入方式" width="110">
        <template #default="{ row }">{{ row.valid ? (row.direct ? '直连信息点' : isPassivePanelType(row.panelType) ? '普通配线架' : row.panelType === 'ELECTRONIC_PATCH_PANEL' ? '电子配线架' : '经配线架') : '—' }}</template>
      </el-table-column>
      <el-table-column label="错误原因" min-width="260" fixed>
        <template #default="{ row }">{{ (row.errors || []).join('；') || '-' }}</template>
      </el-table-column>
      <el-table-column
        v-for="column in staticLinkColumns"
        :key="column"
        :label="column === 'M 配线架端口' ? 'M 配线架端口（端口ID）' : column"
        min-width="130"
      >
        <template #default="{ row }">{{ row.data[column] || '-' }}</template>
      </el-table-column>
    </el-table>
    <template #footer>
      <el-button :disabled="committingStaticLinks" @click="staticLinkImportDialogVisible = false">取消</el-button>
      <el-button
        type="primary"
        :loading="committingStaticLinks"
        :disabled="!staticLinkImportPreview?.validCount || committingStaticLinks"
        @click="commitStaticLinkImport"
      >
        只导入校验通过的数据
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.rack-install-units {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  width: 100%;
}

.rack-install-units .full-input { flex: 1; min-width: 180px; }

.rack-context-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: var(--spp-gap);
  padding: 9px 12px;
}

.rack-context-title {
  display: grid;
  min-width: 0;
  gap: 2px;
}

.rack-context-title strong {
  color: var(--spp-text);
  font-size: var(--spp-heading-size);
}

.rack-context-title span {
  overflow: hidden;
  color: var(--spp-text-muted);
  font-size: var(--spp-caption-size);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.rack-toolbar-actions {
  margin-inline-start: auto;
}

.rack-navigator {
  min-width: 0;
}

.rack-navigator-heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 8px 10px;
  border-bottom: 1px solid var(--spp-border-subtle);
}

.rack-navigator-heading > div {
  display: grid;
  gap: 2px;
}

.rack-navigator-heading span {
  color: var(--spp-text-muted);
  font-size: var(--spp-caption-size);
}

.rack-navigator-filters {
  display: grid;
  gap: 8px;
  padding: 10px;
  background: var(--spp-surface-muted);
  border-bottom: 1px solid var(--spp-border-subtle);
}

.rack-navigator-list {
  display: grid;
  align-content: start;
  gap: 8px;
  padding: 10px;
}

.rack-navigator-item {
  display: grid;
  gap: 4px;
  width: 100%;
  padding: 8px;
  border: 1px solid var(--spp-border);
  border-radius: var(--spp-radius);
  background: var(--spp-surface);
  color: inherit;
  text-align: left;
  cursor: pointer;
}

.rack-navigator-item small {
  overflow: hidden;
  color: var(--spp-text-muted);
  font-size: 11px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.rack-navigator-item:hover {
  background: var(--spp-surface-muted);
}

.rack-navigator-item.is-active {
  border-color: var(--spp-accent);
  background: var(--spp-accent-soft);
}

.rack-card-heading,
.rack-card-metrics,
.rack-capacity-field {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
}

.rack-card-metrics {
  flex-wrap: wrap;
  color: var(--spp-text-muted);
  font-size: 11px;
}

.rack-capacity-field {
  flex-wrap: wrap;
  justify-content: flex-start;
}

.rack-state-strip {
  flex: none;
  flex-wrap: nowrap;
  overflow-x: auto;
  white-space: nowrap;
  gap: 12px;
  padding: 7px 10px;
  border-top: 0;
  font-size: var(--spp-caption-size);
}

.rack-empty-workspace {
  display: grid;
  flex: 1;
  place-items: center;
}

.import-dialog-summary {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 12px;
}

.import-alert {
  margin-bottom: 12px;
}

.import-preview-table :deep(.import-invalid-row) {
  --el-table-tr-bg-color: #fff1f2;
}

.import-preview-table :deep(.import-invalid-row td) {
  color: #991b1b;
}
</style>

<style scoped>
.rack-warning { color: var(--el-color-danger); font-size: 13px; }
.rack-controllers { display: grid; justify-items: start; gap: 6px; margin-bottom: 8px; }
.rack-controllers .el-button { white-space: normal; overflow-wrap: anywhere; margin: 0; text-align: left; }
.remote-strip{padding:6px 10px;gap:10px;font-size:12px;max-height:76px;overflow:auto;flex-shrink:0}
.remote-strip{white-space:nowrap;border-bottom:1px solid var(--el-border-color-light)}
.remote-strip span{margin-right:18px}
</style>
