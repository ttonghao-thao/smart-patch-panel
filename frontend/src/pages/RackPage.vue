<script setup lang="ts">
import { Connection, Delete, Download, Edit, Plus, Refresh, Upload } from '@element-plus/icons-vue';
import { computed, onMounted, onUnmounted, ref, watch } from 'vue';
import { useRoute } from 'vue-router';
import { ElMessage, ElMessageBox } from 'element-plus';
import http, { downloadBlob, listResource } from '../api/http';
import RackWorkbench from '../components/rack/RackWorkbench.vue';
import { useAuthStore } from '../stores/auth';
import { useRackVisualizationStore } from '../stores/rackVisualization';
import { isRackRangeAvailable } from '../utils/rackWorkbench';
import { readApiErrorMessage } from '../utils/apiError';
import type { RackDevice as SnapshotRackDevice, RackPort, RackRecord } from '../types/rackVisualization';
import type { DevicePort as WorkbenchPort, RackDevice as WorkbenchDevice } from '../types/rackWorkbench';

const route = useRoute();
const auth = useAuthStore();
const canOperate = computed(() => ['SUPER_ADMIN', 'ADMIN'].includes(String(auth.user?.role || '').toUpperCase()));
const rackStore = useRackVisualizationStore();
const racks = ref<RackRecord[]>([]);
const buildings = ref<BuildingOption[]>([]);
const floors = ref<FloorOption[]>([]);
const rooms = ref<RoomOption[]>([]);
const filterBuildingId = ref<number>();
const filterFloorId = ref<number>();
const filterRoomId = ref<number>();
const filterKeyword = ref('');
const selectedRackId = ref<number>();
const deviceModels = ref<any[]>([]);
const savingSwitch = ref(false);
const savingRack = ref(false);
const switchDialogVisible = ref(false);
const switchDialogMode = ref<'create' | 'edit'>('create');
const rackDialogVisible = ref(false);
const rackDialogMode = ref<'create' | 'edit'>('create');
const editingDeviceId = ref<number>();
const plannedPortA = ref<number>();
const plannedPortB = ref<number>();
const plannedLinkType = ref<'DTU_SWITCH' | 'SWITCH_PATCH'>('SWITCH_PATCH');
const linkSaving = ref(false);
const mockSaving = ref(false);
const importingStaticLinks = ref(false);
const committingStaticLinks = ref(false);
const staticLinkImportDialogVisible = ref(false);
const staticLinkDuplicateStrategy = ref<'overwrite' | 'skip' | 'error'>('overwrite');
const staticLinkImportPreview = ref<ImportPreview>();
const switchForm = ref({
  name: '',
  deviceType: undefined as string | undefined,
  modelId: undefined as number | undefined,
  assetNo: '',
  ipAddress: '',
  snmpVersion: 'v2c',
  snmpCommunity: 'public',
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
  rowIndex: number;
  valid: boolean;
  data: Record<string, string>;
  errors?: string[];
}

interface ImportPreview {
  importId: string;
  total: number;
  validCount: number;
  invalidCount: number;
  rows: ImportPreviewRow[];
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
  'R 信息点ID'
];

const snapshot = computed(() => rackStore.snapshot);
const selectedRack = computed(() => racks.value.find((rack) => rack.id === selectedRackId.value));
const selectedRoom = computed(() => rooms.value.find((room) => room.id === selectedRack.value?.roomId));
const selectedDeviceModel = computed(() => deviceModels.value.find((model) => Number(model.id) === Number(switchForm.value.modelId)));
const deviceTypeOptions = computed(() => [
  { label: '交换机', value: 'SWITCH' },
  { label: '配线架', value: 'ELECTRONIC_PATCH_PANEL' },
  { label: 'DTU设备', value: 'DTU' }
].filter((option) => deviceModels.value.some((model) => String(model.device_category || '').toUpperCase() === option.value)));
const filteredDeviceModels = computed(() => switchForm.value.deviceType
  ? deviceModels.value.filter((model) => String(model.device_category || '').toUpperCase() === switchForm.value.deviceType)
  : []);
const isSwitchDevice = computed(() => switchForm.value.deviceType === 'SWITCH');
const hasDeviceIp = computed(() => Boolean(switchForm.value.deviceType && switchForm.value.deviceType !== 'ELECTRONIC_PATCH_PANEL'));
const selectedTemplateUHeight = computed(() => Math.max(1, Number(selectedDeviceModel.value?.u_height || switchForm.value.uHeight || 1)));
const maxStartU = computed(() => Math.max(1, Number(selectedRack.value?.capacityU || 42) - selectedTemplateUHeight.value + 1));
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
  detail.ports.map((port) => ({
    ...port,
    deviceName: detail.device.name
  }))
));
const statusCounts = computed(() => {
  const counts = { IDLE: 0, CORRECT: 0, ERROR: 0, UNKNOWN: 0 };
  allPorts.value.forEach((port) => {
    counts[port.link_state || 'IDLE'] += 1;
  });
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
  if (selectedRackId.value && !racks.value.some((rack) => rack.id === selectedRackId.value)) {
    selectedRackId.value = undefined;
  }
  if (!selectedRackId.value && racks.value.length) {
    selectedRackId.value = racks.value[0].id;
  }
}

function numericQuery(value: unknown) {
  const raw = Array.isArray(value) ? value[0] : value;
  const number = Number(raw);
  return Number.isFinite(number) && number > 0 ? number : undefined;
}

async function loadVisualization() {
  if (!selectedRackId.value) {
    rackStore.snapshot = null;
    return;
  }
  await rackStore.load(selectedRackId.value);
  if (!rackStore.selectedDeviceId && !rackStore.selectedPortId && rackStore.snapshot?.devices.length) {
    rackStore.selectDevice(rackStore.snapshot.devices[0].id);
  }
  rackStore.connect(selectedRackId.value);
}

async function loadDeviceModels() {
  const data = await listResource<any>('/phase2/device-models', 1, 200);
  deviceModels.value = data.records.filter((model) => ['SWITCH', 'ELECTRONIC_PATCH_PANEL', 'DTU'].includes(String(model.device_category || '').toUpperCase()));
}

async function loadLocationOptions() {
  const [buildingData, floorResponse, roomResponse] = await Promise.all([
    listResource<BuildingOption>('/buildings', 1, 500),
    http.get<{ records: FloorOption[] }>('/floors/options'),
    http.get<{ records: RoomOption[] }>('/rooms', { params: { current: 1, size: 500 } })
  ]);
  buildings.value = buildingData.records || [];
  floors.value = floorResponse.data.records || [];
  rooms.value = (roomResponse.data.records || []).filter((room) => room.wiringRoom);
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
  await Promise.all([loadLocationOptions(), loadDeviceModels()]);
  await loadRacks();
  await loadVisualization();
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

function roomTypeLabel(room?: RoomOption) {
  if (!room) {
    return '-';
  }
  if (room.normalRoom && room.wiringRoom) {
    return '普通房间 · 配线间';
  }
  if (room.wiringRoom) {
    return '配线间';
  }
  if (room.normalRoom) {
    return '普通房间';
  }
  return room.roomType || '-';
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
    roomId: rack.roomId,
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
  try {
    await ElMessageBox.confirm(
      `删除机柜「${rack.code} · ${rack.name}」会同步删除机柜内设备、端口、规划链路和实际链路，确认继续？`,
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
  if (rackId && rackId !== previous) {
    rackStore.selectPort();
    plannedPortA.value = undefined;
    plannedPortB.value = undefined;
    await loadVisualization();
  }
});

watch(() => route.query.roomId, async (roomId, previous) => {
  if (roomId === previous) {
    return;
  }
  await loadLocationOptions();
  selectedRackId.value = undefined;
  await loadRacks();
  await loadVisualization();
});

onMounted(refreshAll);
onUnmounted(() => rackStore.disconnect());

function onRackClick() {
  rackStore.selectPort();
  rackStore.selectDevice();
}

function onPortClick(port: RackPort | WorkbenchPort) {
  const portId = Number(port.id);
  if (!Number.isFinite(portId)) {
    return;
  }
  rackStore.selectPort(portId);
  if (!plannedPortA.value) {
    plannedPortA.value = portId;
  } else if (plannedPortA.value !== portId && !plannedPortB.value) {
    plannedPortB.value = portId;
  }
}

function onDeviceClick(device: SnapshotRackDevice | WorkbenchDevice) {
  const deviceId = Number('sourceId' in device && device.sourceId ? device.sourceId : device.id);
  rackStore.selectPort();
  rackStore.selectDevice(deviceId);
}

function onDeviceEdit(device: SnapshotRackDevice | WorkbenchDevice) {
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
  switchForm.value = {
    name: '',
    deviceType: undefined,
    modelId: undefined,
    assetNo: '',
    ipAddress: '',
    snmpVersion: 'v2c',
    snmpCommunity: 'public',
    startU: Math.min(unit, capacity),
    uHeight: 1
  };
  switchDialogVisible.value = true;
}

function onDeviceTypeChange() {
  switchForm.value.modelId = undefined;
  switchForm.value.uHeight = 1;
  if (!hasDeviceIp.value) {
    switchForm.value.ipAddress = '';
  }
  if (!isSwitchDevice.value) {
    switchForm.value.snmpVersion = 'v2c';
    switchForm.value.snmpCommunity = '';
  }
}

function onModelChange() {
  switchForm.value.deviceType = String(selectedDeviceModel.value?.device_category || switchForm.value.deviceType || '').toUpperCase();
  switchForm.value.uHeight = Number(selectedDeviceModel.value?.u_height || switchForm.value.uHeight || 1);
  switchForm.value.startU = Math.min(switchForm.value.startU, maxStartU.value);
}

function openEditDeviceDialog(deviceId?: number) {
  const device = deviceId
    ? rackStore.snapshot?.devices.find((item) => item.id === deviceId)
    : rackStore.selectedDevice;
  if (!device) {
    ElMessage.warning('请先点击选择一个设备');
    return;
  }
  switchDialogMode.value = 'edit';
  editingDeviceId.value = device.id;
  switchForm.value = {
    name: device.name || '',
    deviceType: String(device.deviceType || '').toUpperCase(),
    modelId: device.modelId,
    assetNo: device.assetNo || '',
    ipAddress: device.ipAddress || '',
    snmpVersion: device.snmpVersion || 'v2c',
    snmpCommunity: device.snmpCommunity || 'public',
    startU: Number(device.startU || 1),
    uHeight: Number(device.uHeight || 1)
  };
  switchDialogVisible.value = true;
}

async function saveSwitch() {
  if (savingSwitch.value) {
    return;
  }
  if (!selectedRackId.value) {
    return;
  }
  const deviceName = switchForm.value.name.trim();
  const deviceCode = switchForm.value.assetNo.trim();
  if (!deviceName || !deviceCode) {
    ElMessage.warning('请填写设备名称和设备编号');
    return;
  }
  if (deviceName.length > 32 || deviceCode.length > 32) {
    ElMessage.warning('设备名称和设备编号最多 32 个字符');
    return;
  }
  if (!switchForm.value.deviceType || !switchForm.value.modelId) {
    ElMessage.warning('请选择设备类型和设备型号');
    return;
  }
  if (isSwitchDevice.value && (!switchForm.value.snmpVersion || !switchForm.value.snmpCommunity.trim())) {
    ElMessage.warning('交换机必须选择 SNMP 版本并填写 SNMP 团体字');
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
      name: deviceName,
      deviceAlias: null,
      deviceType: model?.device_category,
      vendor: model?.brand_name,
      model: model?.model_code,
      modelId: switchForm.value.modelId,
      assetNo: deviceCode,
      ipAddress: hasDeviceIp.value ? switchForm.value.ipAddress.trim() || null : null,
      snmpVersion: isSwitchDevice.value ? switchForm.value.snmpVersion : null,
      snmpCommunity: isSwitchDevice.value ? switchForm.value.snmpCommunity.trim() : null,
      startU: switchForm.value.startU,
      uHeight: selectedTemplateUHeight.value,
      status: 'ACTIVE'
    };
    const { data } = switchDialogMode.value === 'edit' && editingDeviceId.value
      ? await http.put<SnapshotRackDevice>(`/devices/${editingDeviceId.value}`, payload)
      : await http.post<SnapshotRackDevice>('/devices', payload);
    switchDialogVisible.value = false;
    rackStore.selectDevice(data.id);
    ElMessage.success(switchDialogMode.value === 'edit' ? '设备信息已保存' : '设备已上架，模板端口已同步生成');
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
    ElMessage.warning('所选连续 U 位不足或已被其他设备占用');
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
      `删除设备「${device.name}」会同步删除该设备端口、规划链路和实际链路，确认继续？`,
      '删除设备',
      { type: 'warning', confirmButtonText: '确认删除', cancelButtonText: '取消' }
    );
  } catch {
    return;
  }
  savingSwitch.value = true;
  try {
    await http.delete(`/devices/${device.id}`);
    rackStore.selectDevice();
    rackStore.selectPort();
    plannedPortA.value = undefined;
    plannedPortB.value = undefined;
    ElMessage.success('设备已删除');
    await loadVisualization();
  } catch (error) {
    ElMessage.error(readError(error));
  } finally {
    savingSwitch.value = false;
  }
}

async function createPlannedLink() {
  if (!selectedRackId.value || !plannedPortA.value || !plannedPortB.value) {
    ElMessage.warning('请选择规划链路的两个端口');
    return;
  }
  linkSaving.value = true;
  try {
    await http.post(`/racks/${selectedRackId.value}/planned-links`, {
      portAId: plannedPortA.value,
      portBId: plannedPortB.value,
      label: `${plannedLinkType.value}-${plannedPortA.value}-${plannedPortB.value}`,
      linkType: plannedLinkType.value
    });
    ElMessage.success('规划链路已创建');
    await rackStore.load(selectedRackId.value);
  } catch (error) {
    ElMessage.error(readError(error));
  } finally {
    linkSaving.value = false;
  }
}

async function removePlannedLink(linkId: number) {
  if (!selectedRackId.value) {
    return;
  }
  try {
    await http.delete(`/racks/${selectedRackId.value}/planned-links/${linkId}`);
    ElMessage.success('规划链路已移除');
    await rackStore.load(selectedRackId.value);
  } catch (error) {
    ElMessage.error(readError(error));
  }
}

async function mockLink(action: 'CONNECT' | 'DISCONNECT') {
  if (!selectedRackId.value || !plannedPortA.value || !plannedPortB.value) {
    ElMessage.warning('请选择模拟事件的两个端口');
    return;
  }
  mockSaving.value = true;
  try {
    await http.post(`/racks/${selectedRackId.value}/demo/events`, {
      action,
      portAId: plannedPortA.value,
      portBId: plannedPortB.value,
      detectedBy: 'MOCK',
      confidence: 1,
      adapterOnline: true
    });
    ElMessage.success(action === 'CONNECT' ? '模拟连接事件已上报' : '模拟断开事件已上报');
    await rackStore.load(selectedRackId.value);
  } catch (error) {
    ElMessage.error(readError(error));
  } finally {
    mockSaving.value = false;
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
      onlyValid: true,
      duplicateStrategy: staticLinkDuplicateStrategy.value
    });
    staticLinkImportDialogVisible.value = false;
    ElMessage.success(`静态链路导入完成：成功 ${data.imported || 0} 条，失败 ${data.failed || 0} 条`);
    if (selectedRackId.value) {
      await rackStore.load(selectedRackId.value);
    }
  } catch (error) {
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
  const text = String(value ?? '');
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
  <section class="page-block rack-workbench">
    <div class="page-toolbar">
      <div aria-hidden="true"></div>
      <div class="toolbar-actions rack-toolbar-actions">
        <el-select v-model="selectedRackId" placeholder="选择机柜" class="rack-select">
          <el-option v-for="rack in racks" :key="rack.id" :label="`${rack.code} · ${rack.name}`" :value="rack.id" />
        </el-select>
        <el-button v-if="canOperate" type="primary" :icon="Plus" @click="openCreateRackDialog">新增机柜</el-button>
        <el-button :icon="Download" @click="downloadStaticLinkTemplate">静态链路模板</el-button>
        <el-upload v-if="canOperate" :show-file-list="false" accept=".xlsx" :http-request="importStaticLinks">
          <el-button :icon="Upload" :loading="importingStaticLinks">静态链路导入</el-button>
        </el-upload>
        <el-button v-if="canOperate" :icon="Edit" :disabled="!selectedRack" @click="openRackDialog">编辑机柜</el-button>
        <el-button v-if="canOperate" type="danger" plain :icon="Delete" :loading="savingRack" :disabled="!selectedRack" @click="deleteRack">删除机柜</el-button>
        <el-button :icon="Refresh" @click="refreshAll">刷新</el-button>
      </div>
    </div>

    <div class="rack-filter-bar">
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
      <el-button type="primary" @click="loadRacks">查询</el-button>
    </div>

    <div class="rack-mini-list">
      <button
        v-for="rack in racks"
        :key="rack.id"
        class="rack-mini-card"
        :class="{ 'is-active': rack.id === selectedRackId }"
        @click="selectedRackId = rack.id"
      >
        <div class="rack-card-heading">
          <strong>{{ rack.code }}</strong>
          <el-tag size="small" effect="plain">{{ rack.capacityU }}U</el-tag>
        </div>
        <span>{{ rack.name }}</span>
        <small>{{ rack.buildingName }} / {{ rack.floorName }} / {{ rack.roomCode || '' }} {{ rack.roomName }}</small>
        <div class="rack-card-metrics">
          <span>设备 {{ rack.deviceCount || 0 }} 台</span>
          <span>已占 {{ rack.occupiedU || 0 }}U</span>
        </div>
        <el-progress :percentage="Math.min(100, Math.round(Number(rack.occupiedU || 0) / Math.max(1, Number(rack.capacityU || 1)) * 100))" :show-text="false" />
      </button>
    </div>

    <div v-if="snapshot" class="rack-state-strip">
      <span><i class="port-dot idle"></i>空闲 {{ statusCounts.IDLE }}</span>
      <span><i class="port-dot correct"></i>正确 {{ statusCounts.CORRECT }}</span>
      <span><i class="port-dot error"></i>错误 {{ statusCounts.ERROR }}</span>
      <span><i class="port-dot unknown"></i>未知 {{ statusCounts.UNKNOWN }}</span>
      <span>规划链路 {{ snapshot.plannedLinks.length }}</span>
      <span>实际链路 {{ snapshot.actualLinks.length }}</span>
    </div>

    <RackWorkbench
      v-if="snapshot"
      v-loading="rackStore.loading"
      :snapshot="snapshot"
      :room-name="roomLabel(selectedRoom)"
      :selected-device-id="rackStore.selectedDeviceId ? String(rackStore.selectedDeviceId) : undefined"
      :selected-port-id="rackStore.selectedPortId ? String(rackStore.selectedPortId) : undefined"
      @rack-click="onRackClick"
      @device-click="onDeviceClick"
      @device-edit="onDeviceEdit"
      @port-click="onPortClick"
      @unit-click="openSwitchDialog"
    >
      <template v-if="canOperate" #device-actions>
        <div v-if="rackStore.selectedDevice" class="section-actions">
          <el-button size="small" :icon="Edit" @click="openEditDeviceDialog">编辑</el-button>
          <el-button size="small" type="danger" plain :icon="Delete" :loading="savingSwitch" @click="deleteSelectedDevice">删除</el-button>
        </div>
      </template>

      <template v-if="canOperate" #link-actions>
        <h4>链路操作</h4>
        <el-select v-model="plannedLinkType" class="full-input">
          <el-option label="DTU ↔ 交换机 RJ45" value="DTU_SWITCH" />
          <el-option label="交换机 ↔ 电子配线架 RJ45" value="SWITCH_PATCH" />
        </el-select>
        <el-select v-model="plannedPortA" filterable placeholder="端口 A" class="full-input">
          <el-option v-for="port in allPorts" :key="port.id" :label="`${port.deviceName} · ${port.name}`" :value="port.id" />
        </el-select>
        <el-select v-model="plannedPortB" filterable placeholder="端口 B" class="full-input">
          <el-option v-for="port in allPorts" :key="port.id" :label="`${port.deviceName} · ${port.name}`" :value="port.id" />
        </el-select>
        <div class="rack-link-actions">
          <el-button type="primary" :icon="Connection" :loading="linkSaving" @click="createPlannedLink">创建规划</el-button>
          <el-button type="success" :loading="mockSaving" @click="mockLink('CONNECT')">模拟连接</el-button>
          <el-button :loading="mockSaving" @click="mockLink('DISCONNECT')">模拟断开</el-button>
        </div>
      </template>

      <template #planned-links>
        <template v-if="snapshot?.plannedLinks.length">
          <h4>规划链路</h4>
          <div v-for="link in snapshot.plannedLinks" :key="link.id" class="rack-link-row">
            <span>{{ link.device_a_name }} {{ link.port_a_name }} → {{ link.device_b_name }} {{ link.port_b_name }}</span>
            <el-button v-if="canOperate" text type="danger" @click="removePlannedLink(link.id)">移除</el-button>
          </div>
        </template>
      </template>
    </RackWorkbench>
    <div v-else class="rack-empty-workspace" v-loading="rackStore.loading">
      <el-empty :description="filterRoomId ? '该配线间暂无机柜' : '请选择机柜'">
        <el-button v-if="canOperate" type="primary" :icon="Plus" @click="openCreateRackDialog">新增机柜</el-button>
      </el-empty>
    </div>
  </section>

  <el-dialog v-model="switchDialogVisible" :title="switchDialogTitle" width="min(720px, calc(100vw - 32px))">
    <el-form label-width="120px" class="crud-form">
      <el-form-item label="设备名称" required>
        <el-input v-model="switchForm.name" maxlength="32" show-word-limit placeholder="例如 核心交换机" />
      </el-form-item>
      <el-form-item label="设备编号" required>
        <el-input v-model="switchForm.assetNo" maxlength="32" show-word-limit placeholder="例如 SW-001" />
      </el-form-item>
      <el-form-item label="设备类型" required>
        <el-select v-model="switchForm.deviceType" class="full-input" placeholder="请选择设备类型" @change="onDeviceTypeChange">
          <el-option v-for="option in deviceTypeOptions" :key="option.value" :label="option.label" :value="option.value" />
        </el-select>
      </el-form-item>
      <el-form-item label="设备型号" required>
        <el-select v-model="switchForm.modelId" filterable class="full-input" placeholder="请先选择设备类型" :disabled="!switchForm.deviceType" @change="onModelChange">
          <el-option v-for="model in filteredDeviceModels" :key="model.id" :label="model.model_code" :value="model.id" />
        </el-select>
      </el-form-item>
      <el-form-item v-if="hasDeviceIp" label="设备 IP">
        <el-input v-model="switchForm.ipAddress" placeholder="例如 192.168.1.10" />
      </el-form-item>
      <el-form-item v-if="isSwitchDevice" label="SNMP 版本" required>
        <el-select v-model="switchForm.snmpVersion" class="full-input">
          <el-option label="v1" value="v1" />
          <el-option label="v2c" value="v2c" />
          <el-option label="v3" value="v3" />
        </el-select>
      </el-form-item>
      <el-form-item v-if="isSwitchDevice" label="SNMP 团体字" required>
        <el-input v-model="switchForm.snmpCommunity" maxlength="128" />
      </el-form-item>
      <el-form-item label="高度 U">
        <div class="template-u-height-readonly">
          <el-tag type="info">{{ selectedTemplateUHeight }}U</el-tag>
          <span>高度来自设备模板，只能在设备模板页面修改</span>
        </div>
      </el-form-item>
      <el-form-item label="安装 U 位">
        <el-input-number v-model="switchForm.startU" :min="1" :max="maxStartU" />
      </el-form-item>
    </el-form>
    <div v-if="selectedDeviceModel?.panel_image_url" class="switch-image-preview">
      <img :src="selectedDeviceModel.panel_image_url" alt="" />
    </div>
    <template #footer>
      <el-button @click="switchDialogVisible = false">取消</el-button>
      <el-button type="primary" :icon="Plus" :loading="savingSwitch" :disabled="savingSwitch" @click="saveSwitch">保存</el-button>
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
    <div v-if="staticLinkImportPreview" class="import-dialog-summary">
      <el-tag type="info">总数 {{ staticLinkImportPreview.total }}</el-tag>
      <el-tag type="success">可导入 {{ staticLinkImportPreview.validCount }}</el-tag>
      <el-tag :type="staticLinkImportPreview.invalidCount ? 'danger' : 'success'">错误 {{ staticLinkImportPreview.invalidCount }}</el-tag>
      <el-select v-model="staticLinkDuplicateStrategy" size="small" style="width: 180px">
        <el-option label="重复时覆盖" value="overwrite" />
        <el-option label="重复时跳过" value="skip" />
        <el-option label="重复时报错" value="error" />
      </el-select>
      <el-button size="small" :icon="Download" :disabled="!staticLinkImportPreview.invalidCount" @click="downloadStaticLinkImportErrors">
        下载错误明细
      </el-button>
    </div>
    <el-alert
      v-if="staticLinkImportPreview?.invalidCount"
      title="交换机和配线架必须位于配线间；错误行不会被导入。"
      type="warning"
      show-icon
      :closable="false"
      class="import-alert"
    />
    <el-table
      v-if="staticLinkImportPreview"
      :data="staticLinkImportPreview.rows"
      border
      stripe
      height="520"
      class="import-preview-table"
      :row-class-name="staticLinkRowClass"
    >
      <el-table-column prop="rowIndex" label="行号" width="72" fixed />
      <el-table-column label="状态" width="86" fixed>
        <template #default="{ row }">
          <el-tag :type="row.valid ? 'success' : 'danger'" size="small">{{ row.valid ? '通过' : '错误' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="错误原因" min-width="260" fixed>
        <template #default="{ row }">{{ (row.errors || []).join('；') || '-' }}</template>
      </el-table-column>
      <el-table-column v-for="column in staticLinkColumns" :key="column" :label="column" min-width="130">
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
.template-u-height-readonly {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  min-height: 32px;
  color: #64748b;
  font-size: 13px;
}

.rack-filter-bar {
  display: grid;
  grid-template-columns: repeat(3, minmax(150px, 1fr)) minmax(180px, 1.2fr) auto;
  gap: 10px;
  margin-bottom: 16px;
  padding: 14px;
  border: 1px solid #e2e8f0;
  border-radius: 10px;
  background: #f8fafc;
}

.rack-card-heading,
.rack-card-metrics,
.rack-capacity-field {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}

.rack-card-metrics {
  color: #64748b;
  font-size: 12px;
}

.rack-capacity-field {
  flex-wrap: wrap;
  justify-content: flex-start;
}

@media (max-width: 1100px) {
  .rack-filter-bar {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 680px) {
  .rack-filter-bar {
    grid-template-columns: minmax(0, 1fr);
  }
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
