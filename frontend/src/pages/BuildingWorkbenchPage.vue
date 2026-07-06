<script setup lang="ts">
import {
  Delete,
  Edit,
  FolderOpened,
  House,
  Location,
  OfficeBuilding,
  Picture,
  Plus,
  Refresh,
  Search,
  SetUp,
  UploadFilled
} from '@element-plus/icons-vue';
import type { UploadRequestOptions } from 'element-plus';
import { ElMessage, ElMessageBox } from 'element-plus';
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue';
import { useRouter } from 'vue-router';
import http, { listResource } from '../api/http';

interface Building {
  id: number;
  code?: string;
  name: string;
  floorCount: number;
  address?: string;
  remark?: string;
}

interface Floor {
  id: number;
  buildingId: number;
  name: string;
  floorNo: number;
  remark?: string;
}

interface Room {
  id: number;
  floorId: number;
  code?: string;
  name: string;
  roomType?: string;
  normalRoom?: boolean;
  wiringRoom?: boolean;
  remark?: string;
}

interface MapAsset {
  id: number;
  floorId: number;
  fileName: string;
  fileUrl: string;
  contentType?: string;
}

type MarkerType = 'INFO_POINT' | 'NORMAL_ROOM' | 'WIRING_ROOM';
type TreeNodeType = 'building' | 'floor' | 'room';

interface FloorMarker {
  id: number;
  floorId: number;
  markerType: MarkerType;
  label?: string;
  xPercent: number;
  yPercent: number;
  targetType?: string;
  targetId?: number;
  targetCode?: string;
  targetName?: string;
  targetNormalRoom?: boolean;
  targetWiringRoom?: boolean;
}

interface ResourceTreeNode {
  key: string;
  id: number;
  type: TreeNodeType;
  label: string;
  building?: Building;
  floor?: Floor;
  room?: Room;
  children?: ResourceTreeNode[];
}

interface InfoPointDetail {
  id?: number;
  code?: string;
  name?: string;
  location?: string;
  department?: string;
  personName?: string;
  macAddress?: string;
  ipAddress?: string;
  phone?: string;
  importanceLevel?: string;
  serviceType?: string;
  status?: string;
}

interface InfoPointSummary {
  count: number;
  names: string[];
  records: InfoPointDetail[];
}

interface InfoPointTopology {
  switchName?: string;
  switchPort?: string;
  patchPanelName?: string;
  patchPanelPort?: string;
  infoPointName?: string;
  relationStatus?: string;
  staticLinkCode?: string;
  staticLinkName?: string;
  relationCode?: string;
  hasTopology?: boolean;
  hasSwitch?: boolean;
  hasPatchPanel?: boolean;
  hasInfoPoint?: boolean;
  switchToPatchOk?: boolean;
  patchToInfoPointOk?: boolean;
}

interface InfoPointOperationDetail {
  point: InfoPointDetail;
  topology: InfoPointTopology;
}

interface DtuLocationOption {
  id: number;
  code: string;
  name: string;
  rackId?: number;
  uPosition?: number;
  displayLocation?: string;
}

interface RackLocationOption {
  id: number;
  code: string;
  name: string;
  capacityU: number;
}

const router = useRouter();
const buildings = ref<Building[]>([]);
const floors = ref<Floor[]>([]);
const rooms = ref<Room[]>([]);
const maps = ref<MapAsset[]>([]);
const markers = ref<FloorMarker[]>([]);
const infoPointDetail = ref<InfoPointDetail>();
const infoPointSummary = ref<InfoPointSummary>({ count: 0, names: [], records: [] });
const infoPointOperationDetail = ref<InfoPointOperationDetail>();
const selectedDialogInfoPointId = ref<number>();
const selectedBuildingId = ref<number>();
const selectedFloorId = ref<number>();
const selectedMapId = ref<number>();
const selectedMarkerId = ref<number>();
const selectedMarkerRoomId = ref<number>();
const activeMarkerType = ref<MarkerType>('INFO_POINT');
const loading = ref(false);
const uploading = ref(false);
const replacingPlan = ref(false);
const deletingPlan = ref(false);
const actionSaving = ref(false);
const markerSaving = ref(false);
const buildingDialogVisible = ref(false);
const floorDialogVisible = ref(false);
const roomDialogVisible = ref(false);
const infoPointDialogVisible = ref(false);
const floorDialogMode = ref<'create' | 'edit'>('create');
const roomDialogMode = ref<'create' | 'edit'>('create');
const editingFloorId = ref<number>();
const editingRoomId = ref<number>();
const planStage = ref<HTMLElement>();
const searchFloorOptions = ref<Floor[]>([]);
const searchFloorLoading = ref(false);
const infoPointDetailLoading = ref(false);
const infoPointTopologyLoading = ref(false);
const infoPointDialogSaving = ref(false);
const dtuLocationLoading = ref(false);
const dtuLocationSaving = ref(false);
const dtuLocationOptions = ref<DtuLocationOption[]>([]);
const dtuLocationRacks = ref<RackLocationOption[]>([]);

const searchForm = reactive<{
  buildingId?: number;
  floorId?: number;
  roomType: string;
}>({
  buildingId: undefined,
  floorId: undefined,
  roomType: ''
});

const activeFilters = reactive<{
  buildingId?: number;
  floorId?: number;
  roomType: string;
}>({
  buildingId: undefined,
  floorId: undefined,
  roomType: ''
});

const contextMenu = reactive<{
  visible: boolean;
  x: number;
  y: number;
  node?: ResourceTreeNode;
}>({
  visible: false,
  x: 0,
  y: 0
});

const buildingForm = reactive({
  name: '',
  floorCount: 1,
  address: '',
  remark: ''
});

const floorForm = reactive<{
  name: string;
  floorNo?: number;
  remark: string;
}>({
  name: '',
  floorNo: 1,
  remark: ''
});

const roomForm = reactive({
  code: '',
  name: '',
  normalRoom: true,
  wiringRoom: false,
  remark: ''
});

const dtuLocationForm = reactive<{
  dtuId?: number;
  rackId?: number;
  uPosition: number;
}>({
  dtuId: undefined,
  rackId: undefined,
  uPosition: 1
});

const infoPointDialogForm = reactive({
  code: '',
  roomName: '',
  macAddress: '',
  ipAddress: '',
  department: '',
  importanceLevel: 'NORMAL',
  name: '',
  personName: '',
  phone: '',
  serviceType: 'DATA'
});

const treeProps = {
  label: 'label',
  children: 'children'
};

const selectedBuilding = computed(() => buildings.value.find((item) => item.id === selectedBuildingId.value));
const selectedFloor = computed(() => floors.value.find((item) => item.id === selectedFloorId.value));
const selectedMap = computed(() => maps.value.find((item) => item.id === selectedMapId.value));
const selectedMarker = computed(() => markers.value.find((item) => item.id === selectedMarkerId.value));
const selectedMarkerRoom = computed(() => rooms.value.find((item) => item.id === selectedMarkerRoomId.value));
const currentLocationText = computed(() => {
  const buildingName = selectedBuilding.value?.name || '未选择楼栋';
  const floorName = selectedFloor.value ? `${selectedFloor.value.name} / ${selectedFloor.value.floorNo}F` : '未选择楼层';
  const roomName = selectedMarkerRoom.value ? ` / ${selectedMarkerRoom.value.code || '未编号'} ${selectedMarkerRoom.value.name}` : '';
  return `${buildingName} / ${floorName}${roomName}`;
});
const effectiveMarkerType = computed<MarkerType>(() => selectedMarker.value?.markerType || activeMarkerType.value);
const detailRoom = computed(() => {
  const markerRoomId = selectedMarker.value?.targetId;
  if (markerRoomId) {
    return rooms.value.find((room) => room.id === markerRoomId) || selectedMarkerRoom.value;
  }
  return selectedMarkerRoom.value;
});
const markerDetailTypeText = computed(() => {
  const room = detailRoom.value;
  const type = effectiveMarkerType.value;
  if (!room) {
    return type === 'INFO_POINT' ? '信息点 · 普通房间内的信息点' : markerTypes.find((item) => item.type === type)?.label || '-';
  }
  if (type === 'INFO_POINT') {
    return '信息点';
  }
  if (room.normalRoom && room.wiringRoom) {
    return '普通房间 · 配线间';
  }
  return type === 'WIRING_ROOM' ? '配线间' : '普通房间';
});
const markerDetailRoomText = computed(() => (detailRoom.value ? roomOptionLabel(detailRoom.value) : '未选择'));
const shouldShowInfoPointDetail = computed(() => Boolean(detailRoom.value));
const infoPointDialogTitle = computed(() => `信息点详情 · ${detailRoom.value ? roomOptionLabel(detailRoom.value) : ''}`);
const activeDialogInfoPoint = computed(() => infoPointOperationDetail.value?.point || infoPointSummary.value.records.find((item) => item.id === selectedDialogInfoPointId.value) || infoPointSummary.value.records[0]);
const activeInfoPointTopology = computed(() => infoPointOperationDetail.value?.topology || {});
const hasTopologySwitch = computed(() => Boolean(activeInfoPointTopology.value.hasSwitch ?? (activeInfoPointTopology.value.switchName || activeInfoPointTopology.value.switchPort)));
const hasTopologyPatchPanel = computed(() => Boolean(activeInfoPointTopology.value.hasPatchPanel ?? (activeInfoPointTopology.value.patchPanelName || activeInfoPointTopology.value.patchPanelPort)));
const hasTopologyInfoPoint = computed(() => Boolean(activeInfoPointTopology.value.hasInfoPoint ?? (activeInfoPointTopology.value.infoPointName || activeDialogInfoPoint.value?.name || activeDialogInfoPoint.value?.code)));
const switchToPatchOk = computed(() => Boolean(activeInfoPointTopology.value.switchToPatchOk ?? (hasTopologySwitch.value && hasTopologyPatchPanel.value)));
const patchToInfoPointOk = computed(() => Boolean(activeInfoPointTopology.value.patchToInfoPointOk ?? (hasTopologyPatchPanel.value && hasTopologyInfoPoint.value)));
const floorDialogTitle = computed(() => (floorDialogMode.value === 'edit' ? '修改楼层名称' : '创建楼层'));
const roomDialogTitle = computed(() => (roomDialogMode.value === 'edit' ? '修改房间' : '创建房间'));
const canManageDtuLocation = computed(() => Boolean(detailRoom.value?.wiringRoom));
const selectedDtuLocationOption = computed(() => dtuLocationOptions.value.find((item) => item.id === dtuLocationForm.dtuId));
const selectedDtuLocationRack = computed(() => dtuLocationRacks.value.find((item) => item.id === dtuLocationForm.rackId));
const canUsePlanImage = computed(() => {
  const asset = selectedMap.value;
  if (!asset) {
    return false;
  }
  const type = asset.contentType || '';
  return type.startsWith('image/') || /\.(png|jpe?g|webp|gif)$/i.test(asset.fileName);
});

const markerTypes: Array<{ type: MarkerType; label: string; icon: string; hint: string }> = [
  { type: 'INFO_POINT', label: '信息点', icon: '点', hint: '普通房间内的信息点' },
  { type: 'NORMAL_ROOM', label: '普通房间', icon: '房', hint: '普通房间边界或区域标记' },
  { type: 'WIRING_ROOM', label: '配线间', icon: '配', hint: '配线间位置，双击进入机柜管理' }
];

const filteredBuildings = computed(() => {
  if (activeFilters.buildingId) {
    return buildings.value.filter((item) => item.id === activeFilters.buildingId);
  }
  return buildings.value;
});

const filteredFloors = computed(() => {
  if (activeFilters.floorId) {
    return floors.value.filter((item) => item.id === activeFilters.floorId);
  }
  return floors.value;
});

const filteredRooms = computed(() => {
  const roomType = activeFilters.roomType;
  return rooms.value.filter((room) => {
    if (roomType === 'NORMAL') {
      return Boolean(room.normalRoom);
    }
    if (roomType === 'WIRING') {
      return Boolean(room.wiringRoom);
    }
    if (roomType === 'BOTH') {
      return Boolean(room.normalRoom && room.wiringRoom);
    }
    return true;
  });
});

const resourceTreeData = computed<ResourceTreeNode[]>(() =>
  filteredBuildings.value.map((building) => ({
    key: `building-${building.id}`,
    id: building.id,
    type: 'building',
    label: building.name,
    building,
    children: building.id === selectedBuildingId.value
      ? filteredFloors.value.map((floor) => ({
        key: `floor-${floor.id}`,
        id: floor.id,
        type: 'floor',
        label: floor.name,
        floor,
        children: floor.id === selectedFloorId.value
          ? filteredRooms.value.map((room) => ({
            key: `room-${room.id}`,
            id: room.id,
            type: 'room',
            label: roomTreeLabel(room),
            room
          }))
          : []
      }))
      : []
  }))
);

async function loadBuildings(preferredId?: number) {
  const data = await listResource<Building>('/buildings', 1, 500);
  buildings.value = data.records.map(normalizeBuilding);
  if (searchForm.buildingId && !buildings.value.some((item) => item.id === searchForm.buildingId)) {
    searchForm.buildingId = undefined;
    searchForm.floorId = undefined;
    searchFloorOptions.value = [];
  }
  if (preferredId && buildings.value.some((item) => item.id === preferredId)) {
    selectedBuildingId.value = preferredId;
  } else if (!selectedBuildingId.value && buildings.value.length) {
    selectedBuildingId.value = buildings.value[0].id;
  } else if (selectedBuildingId.value && !buildings.value.some((item) => item.id === selectedBuildingId.value)) {
    selectedBuildingId.value = buildings.value[0]?.id;
  }
}

async function loadFloors(preferredId?: number) {
  if (!selectedBuildingId.value) {
    floors.value = [];
    selectedFloorId.value = undefined;
    await loadFloorDetails();
    return;
  }
  const { data } = await http.get<{ records: Record<string, unknown>[] }>(`/buildings/${selectedBuildingId.value}/floors`);
  floors.value = (data.records || []).map(normalizeFloor);
  if (preferredId && floors.value.some((item) => item.id === preferredId)) {
    selectedFloorId.value = preferredId;
  } else if (!selectedFloorId.value && floors.value.length) {
    selectedFloorId.value = floors.value[0].id;
  } else if (selectedFloorId.value && !floors.value.some((item) => item.id === selectedFloorId.value)) {
    selectedFloorId.value = floors.value[0]?.id;
  }
  await loadFloorDetails();
}

async function loadFloorDetails() {
  if (!selectedFloorId.value) {
    rooms.value = [];
    maps.value = [];
    markers.value = [];
    selectedMapId.value = undefined;
    selectedMarkerId.value = undefined;
    selectedMarkerRoomId.value = undefined;
    return;
  }
  await Promise.all([loadRooms(), loadMaps(), loadMarkers()]);
}

async function loadRooms() {
  if (!selectedFloorId.value) {
    rooms.value = [];
    selectedMarkerRoomId.value = undefined;
    return;
  }
  const { data } = await http.get<{ records: Record<string, unknown>[] }>(`/floors/${selectedFloorId.value}/rooms`);
  rooms.value = (data.records || []).map(normalizeRoom);
  if (selectedMarkerRoomId.value && !rooms.value.some((room) => room.id === selectedMarkerRoomId.value)) {
    selectedMarkerRoomId.value = undefined;
  }
}

async function loadMaps(preferredMapId?: number) {
  if (!selectedFloorId.value) {
    maps.value = [];
    selectedMapId.value = undefined;
    return;
  }
  const { data } = await http.get<{ records: Record<string, unknown>[] }>('/maps', {
    params: { current: 1, size: 200, floorId: selectedFloorId.value }
  });
  maps.value = (data.records || []).map(normalizeMapAsset);
  if (preferredMapId && maps.value.some((item) => item.id === preferredMapId)) {
    selectedMapId.value = preferredMapId;
  } else if (!selectedMapId.value && maps.value.length) {
    selectedMapId.value = maps.value[0].id;
  } else if (selectedMapId.value && !maps.value.some((item) => item.id === selectedMapId.value)) {
    selectedMapId.value = maps.value[0]?.id;
  }
}

async function loadMarkers() {
  if (!selectedFloorId.value) {
    markers.value = [];
    return;
  }
  const { data } = await http.get<Record<string, unknown>[]>(`/floors/${selectedFloorId.value}/markers`);
  markers.value = (data || []).map(normalizeMarker);
  if (selectedMarkerId.value && !markers.value.some((item) => item.id === selectedMarkerId.value)) {
    selectedMarkerId.value = undefined;
  }
}

async function loadInfoPointDetail() {
  const room = detailRoom.value;
  if (!selectedFloorId.value || !room) {
    infoPointDetail.value = undefined;
    infoPointSummary.value = { count: 0, names: [], records: [] };
    infoPointOperationDetail.value = undefined;
    selectedDialogInfoPointId.value = undefined;
    return;
  }
  infoPointDetailLoading.value = true;
  try {
    const { data } = await http.get<InfoPointSummary>('/info-points/room-summary', {
      params: { floorId: selectedFloorId.value, roomId: room.id }
    });
    infoPointSummary.value = {
      count: Number(data.count || 0),
      names: data.names || [],
      records: data.records || []
    };
    infoPointDetail.value = infoPointSummary.value.records[0];
    selectedDialogInfoPointId.value = infoPointDetail.value?.id;
    syncInfoPointDialogForm(infoPointDetail.value);
    await loadInfoPointOperationDetail(selectedDialogInfoPointId.value);
  } catch (error) {
    infoPointDetail.value = undefined;
    infoPointSummary.value = { count: 0, names: [], records: [] };
    infoPointOperationDetail.value = undefined;
    selectedDialogInfoPointId.value = undefined;
    syncInfoPointDialogForm(undefined);
    ElMessage.error(readError(error));
  } finally {
    infoPointDetailLoading.value = false;
  }
}

async function loadDtuLocationOptions() {
  const room = detailRoom.value;
  if (!room || !room.wiringRoom) {
    dtuLocationOptions.value = [];
    dtuLocationRacks.value = [];
    Object.assign(dtuLocationForm, { dtuId: undefined, rackId: undefined, uPosition: 1 });
    return;
  }
  dtuLocationLoading.value = true;
  try {
    const [dtuResult, rackResult] = await Promise.all([
      http.get<{ records: Record<string, unknown>[] }>('/dtus', { params: { current: 1, size: 500 } }),
      http.get<{ records: Record<string, unknown>[] }>('/racks', { params: { current: 1, size: 200, roomId: room.id } })
    ]);
    dtuLocationOptions.value = (dtuResult.data.records || []).map(normalizeDtuLocationOption);
    dtuLocationRacks.value = (rackResult.data.records || []).map(normalizeRackLocationOption);
    if (dtuLocationForm.dtuId && !dtuLocationOptions.value.some((item) => item.id === dtuLocationForm.dtuId)) {
      dtuLocationForm.dtuId = undefined;
    }
    if (dtuLocationForm.rackId && !dtuLocationRacks.value.some((item) => item.id === dtuLocationForm.rackId)) {
      dtuLocationForm.rackId = undefined;
    }
    if (!dtuLocationForm.rackId && dtuLocationRacks.value.length) {
      dtuLocationForm.rackId = dtuLocationRacks.value[0].id;
    }
    syncSelectedDtuLocation();
  } catch (error) {
    ElMessage.error(readError(error));
  } finally {
    dtuLocationLoading.value = false;
  }
}

function syncSelectedDtuLocation() {
  const dtu = selectedDtuLocationOption.value;
  if (!dtu) {
    return;
  }
  if (dtu.rackId && dtuLocationRacks.value.some((rack) => rack.id === dtu.rackId)) {
    dtuLocationForm.rackId = dtu.rackId;
  }
  if (dtu.uPosition) {
    dtuLocationForm.uPosition = dtu.uPosition;
  }
}

function handleDtuLocationDtuChange() {
  syncSelectedDtuLocation();
}

function handleDtuLocationRackChange() {
  const rack = selectedDtuLocationRack.value;
  if (rack && dtuLocationForm.uPosition > rack.capacityU) {
    dtuLocationForm.uPosition = rack.capacityU;
  }
}

async function saveDtuLocation() {
  const room = detailRoom.value;
  if (!room?.wiringRoom) {
    ElMessage.warning('请选择配线间房间');
    return;
  }
  if (!dtuLocationForm.dtuId) {
    ElMessage.warning('请选择 DTU');
    return;
  }
  if (!dtuLocationForm.rackId) {
    ElMessage.warning('请选择机柜');
    return;
  }
  if (!Number.isInteger(dtuLocationForm.uPosition) || dtuLocationForm.uPosition < 1) {
    ElMessage.warning('请输入有效 U 位');
    return;
  }
  dtuLocationSaving.value = true;
  try {
    await http.post(`/dtus/${dtuLocationForm.dtuId}/location`, {
      rackId: dtuLocationForm.rackId,
      uPosition: dtuLocationForm.uPosition
    });
    ElMessage.success('DTU 位置已关联');
    await loadDtuLocationOptions();
  } catch (error) {
    ElMessage.error(readError(error));
  } finally {
    dtuLocationSaving.value = false;
  }
}

async function clearDtuLocation() {
  if (!dtuLocationForm.dtuId) {
    ElMessage.warning('请选择 DTU');
    return;
  }
  dtuLocationSaving.value = true;
  try {
    await http.delete(`/dtus/${dtuLocationForm.dtuId}/location`);
    Object.assign(dtuLocationForm, { rackId: dtuLocationRacks.value[0]?.id, uPosition: 1 });
    ElMessage.success('DTU 位置关联已清除');
    await loadDtuLocationOptions();
  } catch (error) {
    ElMessage.error(readError(error));
  } finally {
    dtuLocationSaving.value = false;
  }
}

function goRackManageForDtuLocation() {
  const room = detailRoom.value;
  if (!room) {
    ElMessage.warning('请先选择配线间房间');
    return;
  }
  router.push({ path: '/racks', query: { roomId: String(room.id) } });
}

async function loadInfoPointOperationDetail(pointId?: number) {
  if (!pointId) {
    infoPointOperationDetail.value = undefined;
    return;
  }
  infoPointTopologyLoading.value = true;
  try {
    const { data } = await http.get<InfoPointOperationDetail>(`/info-points/${pointId}/operation-detail`);
    infoPointOperationDetail.value = data;
    syncInfoPointDialogForm(data.point);
  } catch (error) {
    infoPointOperationDetail.value = undefined;
    ElMessage.error(readError(error));
  } finally {
    infoPointTopologyLoading.value = false;
  }
}

function selectDialogInfoPoint(point: InfoPointDetail) {
  if (!point.id || selectedDialogInfoPointId.value === point.id) {
    return;
  }
  selectedDialogInfoPointId.value = point.id;
  infoPointDetail.value = point;
  syncInfoPointDialogForm(point);
  void loadInfoPointOperationDetail(point.id);
}

function syncInfoPointDialogForm(point?: InfoPointDetail) {
  Object.assign(infoPointDialogForm, {
    code: point?.code || '',
    roomName: detailRoom.value ? roomOptionLabel(detailRoom.value) : '',
    macAddress: point?.macAddress || '',
    ipAddress: point?.ipAddress || '',
    department: point?.department || '',
    importanceLevel: point?.importanceLevel || 'NORMAL',
    name: point?.name || '',
    personName: point?.personName || '',
    phone: point?.phone || '',
    serviceType: point?.serviceType || 'DATA'
  });
}

async function saveInfoPointDialog() {
  const point = activeDialogInfoPoint.value;
  if (!point?.id || infoPointDialogSaving.value) {
    return;
  }
  if (!infoPointDialogForm.name.trim()) {
    ElMessage.warning('请输入信息点名称');
    return;
  }
  infoPointDialogSaving.value = true;
  try {
    await http.put(`/info-points/${point.id}`, {
      floorId: selectedFloorId.value,
      roomId: detailRoom.value?.id,
      code: infoPointDialogForm.code,
      name: infoPointDialogForm.name.trim(),
      macAddress: infoPointDialogForm.macAddress,
      ipAddress: infoPointDialogForm.ipAddress.trim(),
      department: infoPointDialogForm.department.trim(),
      personName: infoPointDialogForm.personName.trim(),
      phone: infoPointDialogForm.phone.trim(),
      importanceLevel: infoPointDialogForm.importanceLevel,
      serviceType: infoPointDialogForm.serviceType,
      status: point.status || 'ACTIVE'
    });
    ElMessage.success('信息点已保存');
    await loadInfoPointDetail();
  } catch (error) {
    ElMessage.error(readError(error));
  } finally {
    infoPointDialogSaving.value = false;
  }
}

async function reloadAll() {
  if (loading.value) {
    return;
  }
  closeContextMenu();
  loading.value = true;
  try {
    await loadBuildings(selectedBuildingId.value);
    await loadFloors(selectedFloorId.value);
  } finally {
    loading.value = false;
  }
}

async function loadSearchFloors(buildingId?: number) {
  searchFloorOptions.value = [];
  if (!buildingId) {
    return;
  }
  searchFloorLoading.value = true;
  try {
    const { data } = await http.get<{ records: Record<string, unknown>[] }>(`/buildings/${buildingId}/floors`);
    searchFloorOptions.value = (data.records || []).map(normalizeFloor);
  } catch (error) {
    ElMessage.error(readError(error));
  } finally {
    searchFloorLoading.value = false;
  }
}

async function handleSearchBuildingChange(value: unknown) {
  const buildingId = numberOrUndefined(value);
  searchForm.buildingId = buildingId;
  searchForm.floorId = undefined;
  await loadSearchFloors(buildingId);
}

async function applySearch() {
  if (loading.value) {
    return;
  }
  if (!searchForm.buildingId) {
    ElMessage.warning('请选择楼栋名称');
    return;
  }
  if (!searchForm.floorId) {
    ElMessage.warning('请选择楼层名称');
    return;
  }
  closeContextMenu();
  loading.value = true;
  activeFilters.buildingId = searchForm.buildingId;
  activeFilters.floorId = searchForm.floorId;
  activeFilters.roomType = searchForm.roomType;
  selectedBuildingId.value = searchForm.buildingId;
  selectedFloorId.value = searchForm.floorId;
  selectedMarkerId.value = undefined;
  selectedMarkerRoomId.value = undefined;
  try {
    await loadFloors(searchForm.floorId);
    const firstRoom = filteredRooms.value[0];
    selectedMarkerRoomId.value = firstRoom?.id;
    if (firstRoom) {
      ElMessage.success(`已定位到 ${selectedBuilding.value?.name || '楼栋'} / ${selectedFloor.value?.name || '楼层'} / ${roomOptionLabel(firstRoom)}`);
    } else {
      ElMessage.warning('当前楼层没有匹配的房间');
    }
  } finally {
    loading.value = false;
  }
}

function resetSearch() {
  Object.assign(searchForm, { buildingId: undefined, floorId: undefined, roomType: '' });
  Object.assign(activeFilters, { buildingId: undefined, floorId: undefined, roomType: '' });
  searchFloorOptions.value = [];
  selectedMarkerRoomId.value = undefined;
  selectedMarkerId.value = undefined;
}

function openBuildingDialog() {
  closeContextMenu();
  Object.assign(buildingForm, { name: '', floorCount: 1, address: '', remark: '' });
  buildingDialogVisible.value = true;
}

async function saveBuilding() {
  if (actionSaving.value) {
    return;
  }
  if (!buildingForm.name.trim()) {
    ElMessage.warning('请输入楼栋名称');
    return;
  }
  if (!Number.isInteger(buildingForm.floorCount) || buildingForm.floorCount < 1) {
    ElMessage.warning('楼层数量必须是大于 0 的整数');
    return;
  }
  actionSaving.value = true;
  try {
    const { data } = await http.post<Building>('/buildings', {
      name: buildingForm.name.trim(),
      floorCount: buildingForm.floorCount,
      address: buildingForm.address.trim(),
      remark: buildingForm.remark.trim()
    });
    buildingDialogVisible.value = false;
    selectedBuildingId.value = data.id;
    selectedFloorId.value = undefined;
    await loadBuildings(data.id);
    await loadFloors();
    ElMessage.success('楼栋已创建');
  } catch (error) {
    ElMessage.error(readError(error));
  } finally {
    actionSaving.value = false;
  }
}

async function deleteSelectedBuilding() {
  if (actionSaving.value) {
    return;
  }
  const building = selectedBuilding.value;
  if (!building) {
    ElMessage.warning('请先选择要删除的楼栋');
    return;
  }
  try {
    await ElMessageBox.confirm(
      `删除楼栋「${building.name}」会同步删除其下所有楼层、房间、户型图、信息点、机柜、设备、端口和链路数据，确认继续？`,
      '删除楼栋',
      { type: 'warning', confirmButtonText: '确认删除', cancelButtonText: '取消' }
    );
  } catch {
    return;
  }
  actionSaving.value = true;
  try {
    await http.delete(`/buildings/${building.id}`);
    selectedBuildingId.value = undefined;
    selectedFloorId.value = undefined;
    selectedMapId.value = undefined;
    selectedMarkerRoomId.value = undefined;
    resetSearch();
    await loadBuildings();
    await loadFloors();
    ElMessage.success('楼栋及其下属资源已删除');
  } catch (error) {
    ElMessage.error(readError(error));
  } finally {
    actionSaving.value = false;
  }
}

function openFloorDialog() {
  closeContextMenu();
  if (!selectedBuildingId.value) {
    ElMessage.warning('请先在左侧选择楼栋');
    return;
  }
  floorDialogMode.value = 'create';
  editingFloorId.value = undefined;
  Object.assign(floorForm, { name: '', floorNo: nextFloorNo(), remark: '' });
  floorDialogVisible.value = true;
}

async function openEditFloorDialog(floor: Floor) {
  closeContextMenu();
  if (selectedBuildingId.value !== floor.buildingId) {
    selectedBuildingId.value = floor.buildingId;
    await loadFloors(floor.id);
  } else if (selectedFloorId.value !== floor.id) {
    await selectFloor(floor.id);
  }
  floorDialogMode.value = 'edit';
  editingFloorId.value = floor.id;
  Object.assign(floorForm, { name: floor.name, floorNo: floor.floorNo, remark: floor.remark || '' });
  floorDialogVisible.value = true;
}

async function saveFloor() {
  if (actionSaving.value) {
    return;
  }
  if (!selectedBuildingId.value) {
    ElMessage.warning('请先选择楼栋');
    return;
  }
  if (!floorForm.name.trim()) {
    ElMessage.warning('请输入楼层名称');
    return;
  }
  if (!Number.isInteger(floorForm.floorNo) || floorForm.floorNo === 0) {
    ElMessage.warning('楼层号必须是非 0 整数');
    return;
  }
  actionSaving.value = true;
  try {
    const payload = {
      buildingId: selectedBuildingId.value,
      name: floorForm.name.trim(),
      floorNo: floorForm.floorNo,
      remark: floorForm.remark.trim()
    };
    let data: Floor;
    if (floorDialogMode.value === 'edit' && editingFloorId.value) {
      ({ data } = await http.put<Floor>(`/floors/${editingFloorId.value}`, payload));
    } else {
      ({ data } = await http.post<Floor>('/floors', payload));
    }
    floorDialogVisible.value = false;
    selectedFloorId.value = data.id;
    await loadFloors(data.id);
    ElMessage.success(floorDialogMode.value === 'edit' ? '楼层名称已修改' : '楼层已创建');
  } catch (error) {
    ElMessage.error(readError(error));
  } finally {
    actionSaving.value = false;
  }
}

async function deleteFloor(floor: Floor) {
  if (actionSaving.value) {
    return;
  }
  closeContextMenu();
  try {
    await ElMessageBox.confirm(
      `删除楼层「${floor.name}」会删除该楼层下所有房间、户型图、信息点、机柜、设备、端口和链路数据，确认继续？`,
      '删除楼层',
      { type: 'warning', confirmButtonText: '确认删除', cancelButtonText: '取消' }
    );
  } catch {
    return;
  }
  actionSaving.value = true;
  try {
    await http.delete(`/floors/${floor.id}`);
    if (selectedFloorId.value === floor.id) {
      selectedFloorId.value = undefined;
      selectedMapId.value = undefined;
      selectedMarkerId.value = undefined;
      selectedMarkerRoomId.value = undefined;
    }
    if (searchForm.floorId === floor.id) {
      searchForm.floorId = undefined;
      activeFilters.floorId = undefined;
    }
    await loadFloors();
    if (searchForm.buildingId) {
      await loadSearchFloors(searchForm.buildingId);
    }
    ElMessage.success('楼层及其下属资源已删除');
  } catch (error) {
    ElMessage.error(readError(error));
  } finally {
    actionSaving.value = false;
  }
}

function openRoomDialog() {
  closeContextMenu();
  if (!selectedFloorId.value) {
    ElMessage.warning('请先在左侧选择楼层');
    return;
  }
  roomDialogMode.value = 'create';
  editingRoomId.value = undefined;
  Object.assign(roomForm, { code: '', name: '', normalRoom: true, wiringRoom: false, remark: '' });
  roomDialogVisible.value = true;
}

async function openEditRoomDialog(room: Room) {
  closeContextMenu();
  if (selectedFloorId.value !== room.floorId) {
    selectedFloorId.value = room.floorId;
    await loadFloorDetails();
  }
  selectedMarkerRoomId.value = room.id;
  roomDialogMode.value = 'edit';
  editingRoomId.value = room.id;
  Object.assign(roomForm, {
    code: room.code || '',
    name: room.name,
    normalRoom: Boolean(room.normalRoom),
    wiringRoom: Boolean(room.wiringRoom),
    remark: room.remark || ''
  });
  roomDialogVisible.value = true;
}

async function saveRoom() {
  if (actionSaving.value) {
    return;
  }
  if (!selectedFloorId.value) {
    ElMessage.warning('请先选择楼层');
    return;
  }
  if (!roomForm.code.trim()) {
    ElMessage.warning('请输入房间号');
    return;
  }
  if (!roomForm.name.trim()) {
    ElMessage.warning('请输入房间名称');
    return;
  }
  if (!roomForm.normalRoom && !roomForm.wiringRoom) {
    ElMessage.warning('请至少选择一种房间类型');
    return;
  }
  actionSaving.value = true;
  try {
    const payload = {
      floorId: selectedFloorId.value,
      code: roomForm.code.trim(),
      name: roomForm.name.trim(),
      normalRoom: roomForm.normalRoom,
      wiringRoom: roomForm.wiringRoom,
      remark: roomForm.remark.trim()
    };
    let data: Room;
    if (roomDialogMode.value === 'edit' && editingRoomId.value) {
      ({ data } = await http.put<Room>(`/rooms/${editingRoomId.value}`, payload));
    } else {
      ({ data } = await http.post<Room>('/rooms', payload));
    }
    roomDialogVisible.value = false;
    selectedMarkerRoomId.value = data.id;
    await loadRooms();
    await loadMarkers();
    ElMessage.success(roomDialogMode.value === 'edit' ? '房间已修改' : '房间已创建');
  } catch (error) {
    ElMessage.error(readError(error));
  } finally {
    actionSaving.value = false;
  }
}

async function deleteRoom(room: Room) {
  if (actionSaving.value) {
    return;
  }
  closeContextMenu();
  try {
    await ElMessageBox.confirm(
      `删除房间「${roomOptionLabel(room)}」会删除该房间下的信息点、机柜、设备、端口、链路和户型图标记，确认继续？`,
      '删除房间',
      { type: 'warning', confirmButtonText: '确认删除', cancelButtonText: '取消' }
    );
  } catch {
    return;
  }
  actionSaving.value = true;
  try {
    await http.delete(`/rooms/${room.id}`);
    if (selectedMarkerRoomId.value === room.id) {
      selectedMarkerRoomId.value = undefined;
    }
    selectedMarkerId.value = undefined;
    await loadRooms();
    await loadMarkers();
    ElMessage.success('房间及其下属资源已删除');
  } catch (error) {
    ElMessage.error(readError(error));
  } finally {
    actionSaving.value = false;
  }
}

async function uploadFloorPlan(options: UploadRequestOptions) {
  if (!selectedFloorId.value) {
    ElMessage.warning('请先选择楼层');
    options.onError?.(uploadError('请选择楼层'));
    return;
  }
  if (selectedMap.value || markers.value.length) {
    try {
      await ElMessageBox.confirm('上传户型图会覆盖当前楼层旧底图，并清空该楼层所有户型图标记，房间和信息点数据会保留。确认继续？', '覆盖上传户型图', {
        type: 'warning',
        confirmButtonText: '确认上传',
        cancelButtonText: '取消'
      });
    } catch {
      options.onError?.(uploadError('已取消上传'));
      return;
    }
  }
  await sendFloorPlanUpload(options, true);
}

async function sendFloorPlanUpload(options: UploadRequestOptions, replace: boolean) {
  if (uploading.value || replacingPlan.value) {
    options.onError?.(uploadError('正在上传，请稍候'));
    return;
  }
  if (!selectedFloorId.value) {
    ElMessage.warning('请先选择楼层');
    options.onError?.(uploadError('请选择楼层'));
    return;
  }
  uploading.value = true;
  replacingPlan.value = replace;
  try {
    const formData = new FormData();
    formData.append('file', options.file);
    const { data } = await http.post<MapAsset>('/maps/upload', formData, {
      params: { floorId: selectedFloorId.value, replace },
      headers: { 'Content-Type': 'multipart/form-data' },
      timeout: 60000
    });
    const asset = normalizeMapAsset(data as unknown as Record<string, unknown>);
    await loadMaps(asset.id);
    await nextTick();
    options.onSuccess?.(data);
    if (replace) {
      selectedMarkerId.value = undefined;
      await loadMarkers();
    }
    ElMessage.success(`户型图已上传：${asset.fileName}`);
  } catch (error) {
    options.onError?.(uploadError(readError(error)));
    ElMessage.error(readError(error));
  } finally {
    uploading.value = false;
    replacingPlan.value = false;
  }
}

async function addMarker(event: MouseEvent) {
  if (markerSaving.value || uploading.value || replacingPlan.value || deletingPlan.value) {
    return;
  }
  if (!selectedFloorId.value) {
    ElMessage.warning('请先选择楼层');
    return;
  }
  if (!selectedMap.value) {
    ElMessage.warning('请先选择或上传户型图');
    return;
  }
  if (!canUsePlanImage.value) {
    ElMessage.warning('当前户型图不可直接标记，请上传图片格式底图');
    return;
  }
  const markerType = activeMarkerType.value;
  if (!selectedMarkerRoom.value) {
    ElMessage.warning('请先选择房间号/房间名称');
    return;
  }
  if (!markerRoomCompatible(markerType, selectedMarkerRoom.value)) {
    ElMessage.warning(markerType === 'WIRING_ROOM' ? '配线间标记只能选择配线间房间' : '信息点和普通房间标记只能选择普通房间');
    return;
  }
  if (duplicateRoomMarkerExists(markerType, selectedMarkerRoom.value.id)) {
    ElMessage.warning(`同一房间只能标记一次${markerTypes.find((item) => item.type === markerType)?.label || '房间类型'}`);
    return;
  }
  const target = planStage.value;
  if (!target) {
    return;
  }
  const rect = target.getBoundingClientRect();
  if (rect.width <= 0 || rect.height <= 0) {
    return;
  }
  const xPercent = clamp(((event.clientX - rect.left) / rect.width) * 100);
  const yPercent = clamp(((event.clientY - rect.top) / rect.height) * 100);
  const markerTypeInfo = markerTypes.find((item) => item.type === markerType);
  markerSaving.value = true;
  try {
    const { data } = await http.post<FloorMarker>(`/floors/${selectedFloorId.value}/markers`, {
      markerType,
      label: markerTypeInfo?.label || '标记',
      targetType: 'ROOM',
      targetId: selectedMarkerRoom.value.id,
      xPercent,
      yPercent
    });
    selectedMarkerId.value = data.id;
    await loadMarkers();
  } catch (error) {
    ElMessage.error(readError(error));
  } finally {
    markerSaving.value = false;
  }
}

async function deleteSelectedMarker() {
  if (actionSaving.value) {
    return;
  }
  if (!selectedFloorId.value || !selectedMarkerId.value) {
    ElMessage.warning('请先选择一个标记');
    return;
  }
  try {
    await ElMessageBox.confirm('确认删除选中的户型图标记？', '删除标记', { type: 'warning' });
  } catch {
    return;
  }
  actionSaving.value = true;
  try {
    await http.delete(`/floors/${selectedFloorId.value}/markers/${selectedMarkerId.value}`);
    selectedMarkerId.value = undefined;
    await loadMarkers();
    ElMessage.success('标记已删除');
  } catch (error) {
    ElMessage.error(readError(error));
  } finally {
    actionSaving.value = false;
  }
}

async function deleteSelectedFloorPlan() {
  if (!selectedMap.value || deletingPlan.value) {
    return;
  }
  try {
    await ElMessageBox.confirm('删除户型图会清空该楼层已绑定的房间、信息点和户型图标记，确认继续？', '删除户型图', {
      type: 'warning',
      confirmButtonText: '确认删除',
      cancelButtonText: '取消'
    });
  } catch {
    return;
  }
  deletingPlan.value = true;
  try {
    await http.delete(`/maps/${selectedMap.value.id}`);
    selectedMapId.value = undefined;
    selectedMarkerId.value = undefined;
    selectedMarkerRoomId.value = undefined;
    await Promise.all([loadMaps(), loadRooms(), loadMarkers()]);
    ElMessage.success('户型图已删除，关联房间、信息点和标记已清空');
  } catch (error) {
    ElMessage.error(readError(error));
  } finally {
    deletingPlan.value = false;
  }
}

async function selectBuilding(id: number) {
  if (selectedBuildingId.value === id) {
    return;
  }
  closeContextMenu();
  selectedBuildingId.value = id;
  selectedFloorId.value = undefined;
  selectedMapId.value = undefined;
  selectedMarkerRoomId.value = undefined;
  await loadFloors();
}

async function selectFloor(id: number) {
  if (selectedFloorId.value === id) {
    return;
  }
  closeContextMenu();
  selectedFloorId.value = id;
  selectedMarkerId.value = undefined;
  selectedMarkerRoomId.value = undefined;
  await loadFloorDetails();
}

async function selectRoom(room: Room) {
  closeContextMenu();
  if (selectedFloorId.value !== room.floorId) {
    selectedFloorId.value = room.floorId;
    await loadFloorDetails();
  }
  selectedMarkerRoomId.value = room.id;
}

function handleTreeNodeClick(data: ResourceTreeNode) {
  if (data.type === 'building') {
    void selectBuilding(data.id);
  } else if (data.type === 'floor') {
    void selectFloor(data.id);
  } else if (data.room) {
    void selectRoom(data.room);
  }
}

function handleTreeNodeContextMenu(event: MouseEvent, data: ResourceTreeNode) {
  event.preventDefault();
  contextMenu.visible = true;
  contextMenu.x = event.clientX;
  contextMenu.y = event.clientY;
  contextMenu.node = data;
}

async function createFloorFromContext() {
  const node = contextMenu.node;
  closeContextMenu();
  if (!node || node.type !== 'building') {
    return;
  }
  if (selectedBuildingId.value !== node.id) {
    selectedBuildingId.value = node.id;
    selectedFloorId.value = undefined;
    await loadFloors();
  }
  openFloorDialog();
}

async function createRoomFromContext() {
  const node = contextMenu.node;
  closeContextMenu();
  if (!node || node.type !== 'floor') {
    return;
  }
  if (selectedFloorId.value !== node.id) {
    selectedFloorId.value = node.id;
    selectedMarkerId.value = undefined;
    selectedMarkerRoomId.value = undefined;
    await loadFloorDetails();
  }
  openRoomDialog();
}

async function editFloorFromContext() {
  const node = contextMenu.node;
  closeContextMenu();
  if (!node?.floor) {
    return;
  }
  await openEditFloorDialog(node.floor);
}

async function deleteFloorFromContext() {
  const node = contextMenu.node;
  if (!node?.floor) {
    closeContextMenu();
    return;
  }
  await deleteFloor(node.floor);
}

async function editRoomFromContext() {
  const node = contextMenu.node;
  closeContextMenu();
  if (!node?.room) {
    return;
  }
  await openEditRoomDialog(node.room);
}

async function deleteRoomFromContext() {
  const node = contextMenu.node;
  if (!node?.room) {
    closeContextMenu();
    return;
  }
  await deleteRoom(node.room);
}

function closeContextMenu() {
  contextMenu.visible = false;
  contextMenu.node = undefined;
}

function openMarkerTarget(marker: FloorMarker) {
  selectedMarkerId.value = marker.id;
  if (!marker.targetId) {
    ElMessage.warning('该标记未绑定房间，无法跳转');
    return;
  }
  if (marker.markerType === 'INFO_POINT') {
    selectedMarkerRoomId.value = marker.targetId;
    void loadInfoPointDetail();
    infoPointDialogVisible.value = true;
    return;
  }
  if (marker.markerType === 'WIRING_ROOM') {
    router.push({ path: '/racks', query: { roomId: String(marker.targetId) } });
    return;
  }
  router.push({ path: '/info-points', query: { roomId: String(marker.targetId) } });
}

function selectMarker(marker: FloorMarker) {
  selectedMarkerId.value = marker.id;
  if (marker.targetId) {
    selectedMarkerRoomId.value = marker.targetId;
  }
}

function markerClass(type: MarkerType) {
  return {
    'floor-marker': true,
    'marker-info': type === 'INFO_POINT',
    'marker-normal': type === 'NORMAL_ROOM',
    'marker-wiring': type === 'WIRING_ROOM'
  };
}

function markerLabel(type: MarkerType) {
  return markerTypes.find((item) => item.type === type)?.icon || '标';
}

function markerTooltip(marker: FloorMarker) {
  const room = markerRoomLabel(marker);
  if (marker.markerType === 'INFO_POINT') {
    return `信息点归属房间：${room}`;
  }
  if (marker.markerType === 'WIRING_ROOM') {
    return `配线间：${room}`;
  }
  return `普通房间：${room}`;
}

function markerRoomLabel(marker: FloorMarker) {
  const room = marker.targetId ? rooms.value.find((item) => item.id === marker.targetId) : undefined;
  const code = marker.targetCode || room?.code || `房间ID ${marker.targetId || '-'}`;
  const name = marker.targetName || room?.name || '未绑定房间';
  return `${code} / ${name}`;
}

function roomOptionLabel(room: Room) {
  return `${room.code || `房间ID ${room.id}`} / ${room.name}`;
}

function importanceText(value?: string) {
  return value === 'IMPORTANT' ? '重要' : '普通';
}

function serviceTypeText(value?: string) {
  return value === 'VOICE' ? '语音' : '数据';
}

function topologyText(value?: string) {
  return value && value.trim() ? value : '未绑定';
}

function relationStatusText(value?: string) {
  const status = (value || '').toUpperCase();
  return {
    NORMAL: '正常',
    PLANNED: '规划',
    UNBOUND: '未绑定',
    UNKNOWN: '未知',
    ERROR: '异常'
  }[status] || status || '未知';
}

function roomTreeLabel(room: Room) {
  return `${room.name} ${room.code || '未编号'} ${roomTypeText(room)}`;
}

function markerRoomCompatible(type: MarkerType, room: Room) {
  if (type === 'WIRING_ROOM') {
    return Boolean(room.wiringRoom);
  }
  return Boolean(room.normalRoom);
}

function duplicateRoomMarkerExists(type: MarkerType, roomId: number) {
  if (type === 'INFO_POINT') {
    return false;
  }
  return markers.value.some((marker) => marker.markerType === type && marker.targetId === roomId);
}

function roomTypeText(room: Room) {
  const labels: string[] = [];
  if (room.normalRoom) {
    labels.push('普通房间');
  }
  if (room.wiringRoom) {
    labels.push('配线间');
  }
  return labels.join(' / ') || '未设置';
}

function treeNodeIcon(type: TreeNodeType) {
  if (type === 'building') {
    return OfficeBuilding;
  }
  if (type === 'floor') {
    return FolderOpened;
  }
  return House;
}

function nextFloorNo() {
  const positive = floors.value.filter((item) => item.floorNo > 0).map((item) => item.floorNo);
  return positive.length ? Math.max(...positive) + 1 : 1;
}

function markerCount(type: MarkerType) {
  return markers.value.filter((marker) => marker.markerType === type).length;
}

function normalizeBuilding(value: unknown): Building {
  const item = record(value);
  return {
    id: numberValue(item.id),
    code: stringValue(item.code),
    name: stringValue(item.name),
    floorCount: numberValue(item.floorCount ?? item.floor_count ?? 1),
    address: stringValue(item.address),
    remark: stringValue(item.remark)
  };
}

function normalizeFloor(value: unknown): Floor {
  const item = record(value);
  return {
    id: numberValue(item.id),
    buildingId: numberValue(item.buildingId ?? item.building_id),
    name: stringValue(item.name),
    floorNo: numberValue(item.floorNo ?? item.floor_no),
    remark: stringValue(item.remark)
  };
}

function normalizeRoom(value: unknown): Room {
  const item = record(value);
  const roomType = stringValue(item.roomType ?? item.room_type).toUpperCase();
  const normalRoom = booleanValue(item.normalRoom ?? item.normal_room ?? (roomType.includes('NORMAL') || !roomType.includes('WIRING')));
  const wiringRoom = booleanValue(item.wiringRoom ?? item.wiring_room ?? roomType.includes('WIRING'));
  return {
    id: numberValue(item.id),
    floorId: numberValue(item.floorId ?? item.floor_id),
    code: stringValue(item.code),
    name: stringValue(item.name),
    roomType,
    normalRoom,
    wiringRoom,
    remark: stringValue(item.remark)
  };
}

function normalizeMapAsset(value: unknown): MapAsset {
  const item = record(value);
  return {
    id: numberValue(item.id),
    floorId: numberValue(item.floorId ?? item.floor_id),
    fileName: stringValue(item.fileName ?? item.file_name),
    fileUrl: stringValue(item.fileUrl ?? item.file_url),
    contentType: stringValue(item.contentType ?? item.content_type)
  };
}

function normalizeMarker(value: unknown): FloorMarker {
  const item = record(value);
  return {
    id: numberValue(item.id),
    floorId: numberValue(item.floorId ?? item.floor_id),
    markerType: stringValue(item.markerType ?? item.marker_type) as MarkerType,
    label: stringValue(item.label),
    xPercent: numberValue(item.xPercent ?? item.x_percent),
    yPercent: numberValue(item.yPercent ?? item.y_percent),
    targetType: stringValue(item.targetType ?? item.target_type),
    targetId: numberOrUndefined(item.targetId ?? item.target_id),
    targetCode: stringValue(item.targetCode ?? item.target_code),
    targetName: stringValue(item.targetName ?? item.target_name),
    targetNormalRoom: booleanValue(item.targetNormalRoom ?? item.target_normal_room),
    targetWiringRoom: booleanValue(item.targetWiringRoom ?? item.target_wiring_room)
  };
}

function normalizeDtuLocationOption(value: unknown): DtuLocationOption {
  const item = record(value);
  return {
    id: numberValue(item.id),
    code: stringValue(item.code),
    name: stringValue(item.name),
    rackId: numberOrUndefined(item.rackId ?? item.rack_id),
    uPosition: numberOrUndefined(item.uPosition ?? item.u_position),
    displayLocation: stringValue(item.displayLocation ?? item.display_location)
  };
}

function normalizeRackLocationOption(value: unknown): RackLocationOption {
  const item = record(value);
  return {
    id: numberValue(item.id),
    code: stringValue(item.code),
    name: stringValue(item.name),
    capacityU: numberValue(item.capacityU ?? item.capacity_u ?? 42)
  };
}

function numberValue(value: unknown) {
  if (typeof value === 'number') {
    return value;
  }
  if (value === null || value === undefined || value === '') {
    return 0;
  }
  return Number(value);
}

function numberOrUndefined(value: unknown) {
  if (value === null || value === undefined || value === '') {
    return undefined;
  }
  const number = Number(value);
  return Number.isFinite(number) ? number : undefined;
}

function stringValue(value: unknown) {
  return value === null || value === undefined ? '' : String(value);
}

function booleanValue(value: unknown) {
  if (typeof value === 'boolean') {
    return value;
  }
  if (typeof value === 'string') {
    return value === 'true' || value === '1';
  }
  return Boolean(value);
}

function clamp(value: number) {
  return Math.max(0, Math.min(100, Math.round(value * 100) / 100));
}

function readError(error: unknown) {
  const response = error as { response?: { data?: { message?: string; error?: string } } };
  return response.response?.data?.message || response.response?.data?.error || '操作失败';
}

function uploadError(message: string) {
  return {
    name: 'UploadAjaxError',
    message,
    status: 0,
    method: 'POST',
    url: '/api/maps/upload'
  };
}

function record(value: unknown): Record<string, unknown> {
  return (value || {}) as Record<string, unknown>;
}

watch(
  () => [effectiveMarkerType.value, detailRoom.value?.id, selectedFloorId.value],
  () => {
    void loadInfoPointDetail();
    void loadDtuLocationOptions();
  }
);

onMounted(() => {
  window.addEventListener('click', closeContextMenu);
  void reloadAll();
});

onBeforeUnmount(() => {
  window.removeEventListener('click', closeContextMenu);
});
</script>

<template>
  <div v-loading="loading" class="building-workbench">
    <section class="page-block workbench-shell">
      <div class="page-toolbar">
        <div>
          <h2>楼栋工作台</h2>
          <p>楼栋、楼层、房间与户型图标记</p>
        </div>
        <div class="toolbar-actions">
          <el-button :icon="Refresh" :loading="loading" :disabled="actionSaving || deletingPlan" @click="reloadAll">
            刷新
          </el-button>
        </div>
      </div>

      <section class="search-band">
        <el-form class="search-form" inline>
          <el-form-item label="楼栋名称">
            <el-select
              v-model="searchForm.buildingId"
              clearable
              placeholder="请选择楼栋"
              style="width: 210px"
              @change="handleSearchBuildingChange"
            >
              <el-option v-for="building in buildings" :key="building.id" :label="building.name" :value="building.id" />
            </el-select>
          </el-form-item>
          <el-form-item label="楼层名称">
            <el-select
              v-model="searchForm.floorId"
              clearable
              placeholder="请选择楼层"
              style="width: 210px"
              :loading="searchFloorLoading"
              :disabled="!searchForm.buildingId"
            >
              <el-option
                v-for="floor in searchFloorOptions"
                :key="floor.id"
                :label="`${floor.name} / ${floor.floorNo}F`"
                :value="floor.id"
              />
            </el-select>
          </el-form-item>
          <el-form-item label="房间类型">
            <el-select v-model="searchForm.roomType" clearable placeholder="全部类型" style="width: 160px">
              <el-option label="普通房间" value="NORMAL" />
              <el-option label="配线间" value="WIRING" />
              <el-option label="普通房间+配线间" value="BOTH" />
            </el-select>
          </el-form-item>
          <el-form-item class="search-button-item">
            <el-button type="primary" :icon="Search" :disabled="loading" @click="applySearch">搜索</el-button>
            <el-button :disabled="loading" @click="resetSearch">重置</el-button>
          </el-form-item>
        </el-form>
        <div class="search-actions">
          <el-button type="primary" :icon="Plus" :disabled="actionSaving || deletingPlan" @click="openBuildingDialog">
            创建楼栋
          </el-button>
          <el-button
            type="danger"
            plain
            :icon="Delete"
            :loading="actionSaving"
            :disabled="!selectedBuilding || actionSaving || deletingPlan"
            @click="deleteSelectedBuilding"
          >
            删除楼栋
          </el-button>
        </div>
      </section>

      <div class="building-layout">
        <aside class="resource-panel">
          <div class="panel-title">
            <span>
              <el-icon><OfficeBuilding /></el-icon>
              资源树
            </span>
            <small>右键资源可创建、修改或删除</small>
          </div>
          <el-tree
            class="resource-tree"
            :data="resourceTreeData"
            :props="treeProps"
            node-key="key"
            highlight-current
            default-expand-all
            :expand-on-click-node="false"
            @node-click="handleTreeNodeClick"
            @node-contextmenu="handleTreeNodeContextMenu"
          >
            <template #default="{ data }">
              <div class="tree-node" :class="`tree-node-${data.type}`">
                <span class="node-main">
                  <el-icon><component :is="treeNodeIcon(data.type)" /></el-icon>
                  <strong>{{ data.type === 'room' ? data.room?.name : data.label }}</strong>
                </span>
                <span v-if="data.type === 'building'" class="node-meta">{{ data.building?.floorCount || 0 }} 层</span>
                <span v-if="data.type === 'floor'" class="node-meta">{{ data.floor?.floorNo }}F</span>
                <span v-if="data.type === 'room'" class="node-meta">{{ data.room?.code || '未编号' }}</span>
                <span v-if="data.type === 'room'" class="node-tags">
                  <el-tag v-if="data.room?.normalRoom" size="small" type="success" effect="plain">普通</el-tag>
                  <el-tag v-if="data.room?.wiringRoom" size="small" type="danger" effect="plain">配线</el-tag>
                </span>
              </div>
            </template>
          </el-tree>
          <el-empty v-if="!resourceTreeData.length" description="暂无楼栋" :image-size="88" />
        </aside>

        <main class="workspace-panel">
          <section class="location-bar">
            <div class="current-location">
              <el-icon><Location /></el-icon>
              <span>当前位置：</span>
              <strong>{{ currentLocationText }}</strong>
            </div>
            <div class="plan-actions">
              <el-select
                v-model="selectedMapId"
                placeholder="选择户型图"
                clearable
                style="width: 240px"
                :disabled="!selectedFloorId || !maps.length"
              >
                <el-option v-for="map in maps" :key="map.id" :label="map.fileName" :value="map.id" />
              </el-select>
              <el-upload
                accept=".png,.jpg,.jpeg,.webp,.gif,.dxf,.dwg"
                :show-file-list="false"
                :http-request="uploadFloorPlan"
                :disabled="!selectedFloorId || uploading || replacingPlan || deletingPlan"
              >
                <el-button
                  type="primary"
                  :icon="UploadFilled"
                  :loading="uploading"
                  :disabled="!selectedFloorId || uploading || replacingPlan || deletingPlan"
                >
                  上传户型图
                </el-button>
              </el-upload>
              <el-button
                type="danger"
                plain
                :icon="Delete"
                :loading="deletingPlan"
                :disabled="!selectedMap || uploading || replacingPlan || deletingPlan"
                @click="deleteSelectedFloorPlan"
              >
                删除户型图
              </el-button>
            </div>
          </section>

          <section class="workspace-grid">
            <div class="plan-card">
              <div class="marker-toolbar">
                <div class="marker-mode">
                  <span>标记类型</span>
                  <el-radio-group v-model="activeMarkerType" @change="selectedMarkerId = undefined">
                    <el-radio-button v-for="item in markerTypes" :key="item.type" :label="item.type">
                      {{ item.label }}
                    </el-radio-button>
                  </el-radio-group>
                </div>
                <el-select
                  v-model="selectedMarkerRoomId"
                  placeholder="选择房间号/房间名称"
                  filterable
                  clearable
                  style="width: 260px"
                  :disabled="!selectedFloorId || !rooms.length"
                  @change="selectedMarkerId = undefined"
                >
                  <el-option v-for="room in rooms" :key="room.id" :label="roomOptionLabel(room)" :value="room.id" />
                </el-select>
                <el-button
                  :icon="Delete"
                  :loading="actionSaving"
                  :disabled="!selectedMarker || actionSaving"
                  @click="deleteSelectedMarker"
                >
                  删除选中标记
                </el-button>
              </div>

              <div ref="planStage" class="plan-stage" @click="addMarker">
                <img v-if="selectedMap && canUsePlanImage" class="plan-image" :src="selectedMap.fileUrl" :alt="selectedMap.fileName" />
                <div v-else class="plan-placeholder">
                  <el-icon><Picture /></el-icon>
                  <strong>{{ selectedMap ? '当前文件不是可直接预览的图片' : '请选择或上传楼层户型图' }}</strong>
                  <span>{{ selectedMap ? '请上传图片格式底图后再标记，CAD/DXF 可在导入模块转换后使用' : '上传失败或未选择底图时不能标记，支持 PNG/JPG/WEBP/GIF/DXF/DWG' }}</span>
                </div>
                <el-tooltip
                  v-for="marker in markers"
                  :key="marker.id"
                  :content="markerTooltip(marker)"
                  placement="top"
                >
                  <button
                    type="button"
                    :class="[markerClass(marker.markerType), { selected: marker.id === selectedMarkerId }]"
                    :style="{ left: `${marker.xPercent}%`, top: `${marker.yPercent}%` }"
                    :title="markerTooltip(marker)"
                    @click.stop="selectMarker(marker)"
                    @dblclick.stop="openMarkerTarget(marker)"
                  >
                    {{ markerLabel(marker.markerType) }}
                  </button>
                </el-tooltip>
              </div>

              <div class="marker-summary">
                <span v-for="item in markerTypes" :key="item.type">
                  <i :class="['legend-dot', item.type.toLowerCase().replace('_', '-')]" />
                  {{ item.label }} {{ markerCount(item.type) }}
                </span>
                <strong v-if="selectedMarker">选中：{{ selectedMarker.label }} · {{ markerRoomLabel(selectedMarker) }}</strong>
              </div>
            </div>

            <aside class="inspector">
              <section class="inspector-section">
                <h3>楼层信息</h3>
                <dl>
                  <dt>楼栋</dt>
                  <dd>{{ selectedBuilding?.name || '-' }}</dd>
                  <dt>楼层</dt>
                  <dd>{{ selectedFloor ? `${selectedFloor.name} / ${selectedFloor.floorNo}F` : '-' }}</dd>
                  <dt>户型图</dt>
                  <dd>{{ selectedMap?.fileName || '未选择' }}</dd>
                  <dt>房间数量</dt>
                  <dd>{{ rooms.length }}</dd>
                </dl>
              </section>

              <section class="inspector-section">
                <h3>标记详情</h3>
                <dl>
                  <dt>标记类型</dt>
                  <dd>{{ markerDetailTypeText }}</dd>
                  <dt>标记房间</dt>
                  <dd>{{ markerDetailRoomText }}</dd>
                </dl>
              </section>

              <section v-if="canManageDtuLocation" v-loading="dtuLocationLoading" class="inspector-section">
                <h3>DTU 位置关联</h3>
                <div class="dtu-location-form">
                  <el-select
                    v-model="dtuLocationForm.dtuId"
                    filterable
                    clearable
                    placeholder="选择 DTU"
                    class="full-input"
                    @change="handleDtuLocationDtuChange"
                  >
                    <el-option
                      v-for="dtu in dtuLocationOptions"
                      :key="dtu.id"
                      :label="`${dtu.code} / ${dtu.name}`"
                      :value="dtu.id"
                    />
                  </el-select>
                  <el-select
                    v-model="dtuLocationForm.rackId"
                    filterable
                    clearable
                    placeholder="选择机柜"
                    class="full-input"
                    :disabled="!dtuLocationRacks.length"
                    @change="handleDtuLocationRackChange"
                  >
                    <el-option
                      v-for="rack in dtuLocationRacks"
                      :key="rack.id"
                      :label="`${rack.code} / ${rack.name}`"
                      :value="rack.id"
                    />
                  </el-select>
                  <el-input-number
                    v-model="dtuLocationForm.uPosition"
                    :min="1"
                    :max="selectedDtuLocationRack?.capacityU || 42"
                    :precision="0"
                    class="full-input"
                  />
                  <div class="dtu-location-actions">
                    <el-button
                      type="primary"
                      :icon="SetUp"
                      :loading="dtuLocationSaving"
                      :disabled="!dtuLocationForm.dtuId || !dtuLocationForm.rackId || dtuLocationSaving"
                      @click="saveDtuLocation"
                    >
                      保存关联
                    </el-button>
                    <el-button
                      :loading="dtuLocationSaving"
                      :disabled="!dtuLocationForm.dtuId || dtuLocationSaving"
                      @click="clearDtuLocation"
                    >
                      清除关联
                    </el-button>
                  </div>
                  <el-button v-if="!dtuLocationRacks.length" text type="primary" @click="goRackManageForDtuLocation">
                    当前房间暂无机柜，进入机柜管理创建
                  </el-button>
                  <p class="dtu-location-current">
                    当前：{{ selectedDtuLocationOption?.displayLocation || '未关联位置' }}
                  </p>
                </div>
              </section>

              <section v-if="shouldShowInfoPointDetail" v-loading="infoPointDetailLoading" class="inspector-section">
                <h3>信息点详情</h3>
                <dl>
                  <dt>信息点数量</dt>
                  <dd>{{ infoPointSummary.count }}</dd>
                  <dt>信息点名称</dt>
                  <dd>
                    <span v-if="infoPointSummary.names.length">{{ infoPointSummary.names.join('、') }}</span>
                    <span v-else>暂无信息点</span>
                  </dd>
                </dl>
                <dl v-if="effectiveMarkerType === 'INFO_POINT'">
                  <dt>位置</dt>
                  <dd>{{ infoPointDetail?.location || '-' }}</dd>
                  <dt>归属部门</dt>
                  <dd>{{ infoPointDetail?.department || '-' }}</dd>
                  <dt>联系人</dt>
                  <dd>{{ infoPointDetail?.personName || '-' }}</dd>
                  <dt>MAC地址</dt>
                  <dd>{{ infoPointDetail?.macAddress || '-' }}</dd>
                  <dt>IP地址</dt>
                  <dd>{{ infoPointDetail?.ipAddress || '-' }}</dd>
                  <dt>电话</dt>
                  <dd>{{ infoPointDetail?.phone || '-' }}</dd>
                </dl>
              </section>
            </aside>
          </section>
        </main>
      </div>
    </section>

    <div
      v-if="contextMenu.visible"
      class="tree-context-menu"
      :style="{ left: `${contextMenu.x}px`, top: `${contextMenu.y}px` }"
      @click.stop
    >
      <button v-if="contextMenu.node?.type === 'building'" type="button" @click="createFloorFromContext">
        <el-icon><Plus /></el-icon>
        创建楼层
      </button>
      <button v-if="contextMenu.node?.type === 'floor'" type="button" @click="createRoomFromContext">
        <el-icon><Plus /></el-icon>
        创建房间
      </button>
      <button v-if="contextMenu.node?.type === 'floor'" type="button" @click="editFloorFromContext">
        <el-icon><Edit /></el-icon>
        修改楼层名称
      </button>
      <button v-if="contextMenu.node?.type === 'floor'" type="button" class="danger" @click="deleteFloorFromContext">
        <el-icon><Delete /></el-icon>
        删除楼层
      </button>
      <button v-if="contextMenu.node?.type === 'room'" type="button" @click="editRoomFromContext">
        <el-icon><Edit /></el-icon>
        修改房间
      </button>
      <button v-if="contextMenu.node?.type === 'room'" type="button" class="danger" @click="deleteRoomFromContext">
        <el-icon><Delete /></el-icon>
        删除房间
      </button>
    </div>

    <el-dialog v-model="buildingDialogVisible" title="创建楼栋" width="520px">
      <el-form label-width="96px">
        <el-form-item label="楼栋名称" required>
          <el-input v-model="buildingForm.name" placeholder="例如：研发楼" />
        </el-form-item>
        <el-form-item label="楼层数量" required>
          <el-input-number v-model="buildingForm.floorCount" :min="1" :precision="0" :step="1" class="full-input" />
        </el-form-item>
        <el-form-item label="地址">
          <el-input v-model="buildingForm.address" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="buildingForm.remark" type="textarea" :rows="3" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button :disabled="actionSaving" @click="buildingDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="actionSaving" :disabled="actionSaving" @click="saveBuilding">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="floorDialogVisible" :title="floorDialogTitle" width="520px">
      <el-form label-width="96px">
        <el-form-item label="所属楼栋">
          <el-input :model-value="selectedBuilding?.name || ''" disabled />
        </el-form-item>
        <el-form-item label="楼层名称" required>
          <el-input v-model="floorForm.name" placeholder="例如：1F 办公区、B1 设备层" />
        </el-form-item>
        <el-form-item label="楼层号" required>
          <el-input-number
            v-model="floorForm.floorNo"
            :precision="0"
            :step="1"
            class="full-input"
            :disabled="floorDialogMode === 'edit'"
          />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="floorForm.remark" type="textarea" :rows="3" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button :disabled="actionSaving" @click="floorDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="actionSaving" :disabled="actionSaving" @click="saveFloor">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="roomDialogVisible" :title="roomDialogTitle" width="520px">
      <el-form label-width="96px">
        <el-form-item label="所属楼层">
          <el-input :model-value="selectedFloor ? `${selectedBuilding?.name || ''} / ${selectedFloor.name} · ${selectedFloor.floorNo}F` : ''" disabled />
        </el-form-item>
        <el-form-item label="房间号" required>
          <el-input
            v-model="roomForm.code"
            placeholder="例如：101、A102、弱电间-1"
            :disabled="roomDialogMode === 'edit'"
          />
        </el-form-item>
        <el-form-item label="房间名称" required>
          <el-input v-model="roomForm.name" placeholder="例如：办公室、弱电间" />
        </el-form-item>
        <el-form-item label="房间类型" required>
          <el-checkbox v-model="roomForm.normalRoom">普通房间</el-checkbox>
          <el-checkbox v-model="roomForm.wiringRoom">配线间</el-checkbox>
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="roomForm.remark" type="textarea" :rows="3" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button :disabled="actionSaving" @click="roomDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="actionSaving" :disabled="actionSaving" @click="saveRoom">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="infoPointDialogVisible" :title="infoPointDialogTitle" width="960px" class="info-point-dialog">
      <div v-loading="infoPointDetailLoading || infoPointTopologyLoading" class="info-point-dialog-body">
        <el-empty v-if="!infoPointSummary.records.length" description="该房间暂无信息点" :image-size="80" />
        <template v-else>
          <div v-if="infoPointSummary.records.length > 1" class="info-point-switcher">
            <span>信息点</span>
            <el-radio-group v-model="selectedDialogInfoPointId" size="small">
              <el-radio-button
                v-for="point in infoPointSummary.records"
                :key="point.id"
                :value="point.id"
                @click="selectDialogInfoPoint(point)"
              >
                {{ point.code || point.name }}
              </el-radio-button>
            </el-radio-group>
          </div>

          <section class="info-point-topology">
            <div class="topology-node" :class="{ missing: !hasTopologySwitch }">
              <strong>{{ activeInfoPointTopology.switchName || '' }}</strong>
              <span>{{ activeInfoPointTopology.switchPort || '' }}</span>
              <i v-if="hasTopologySwitch" class="lan-icon">LAN</i>
            </div>
            <div class="topology-line" :class="{ broken: !switchToPatchOk }">
              <span v-if="!switchToPatchOk" class="topology-cross">×</span>
            </div>
            <div class="topology-node" :class="{ missing: !hasTopologyPatchPanel }">
              <strong>{{ activeInfoPointTopology.patchPanelName || '' }}</strong>
              <span>{{ activeInfoPointTopology.patchPanelPort || '' }}</span>
              <i v-if="hasTopologyPatchPanel" class="lan-icon">LAN</i>
            </div>
            <div class="topology-line" :class="{ broken: !patchToInfoPointOk }">
              <span v-if="!patchToInfoPointOk" class="topology-cross">×</span>
            </div>
            <div class="topology-node info-node">
              <strong>{{ topologyText(activeInfoPointTopology.infoPointName || activeDialogInfoPoint?.name) }}</strong>
              <span>{{ activeDialogInfoPoint?.code || '未绑定编号' }}</span>
            </div>
          </section>

          <div class="info-point-status-row">
            <el-tag :type="activeInfoPointTopology.hasTopology ? 'success' : 'warning'">
              {{ activeInfoPointTopology.hasTopology ? '链路已绑定' : '链路未绑定' }}
            </el-tag>
            <el-tag>{{ relationStatusText(activeInfoPointTopology.relationStatus) }}</el-tag>
            <span v-if="activeInfoPointTopology.staticLinkCode">静态链路：{{ activeInfoPointTopology.staticLinkCode }}</span>
          </div>

          <section class="info-point-form-grid">
            <label>编号</label>
            <el-input v-model="infoPointDialogForm.code" disabled />
            <label>房间名称</label>
            <el-input v-model="infoPointDialogForm.roomName" disabled />
            <label>MAC地址</label>
            <el-input v-model="infoPointDialogForm.macAddress" disabled />
            <label>信息点名称</label>
            <el-input v-model="infoPointDialogForm.name" />
            <label>IP地址</label>
            <el-input v-model="infoPointDialogForm.ipAddress" />
            <label>联系人</label>
            <el-input v-model="infoPointDialogForm.personName" />
            <label>归属部门</label>
            <el-input v-model="infoPointDialogForm.department" />
            <label>电话</label>
            <el-input v-model="infoPointDialogForm.phone" />
            <label>等级</label>
            <el-select v-model="infoPointDialogForm.importanceLevel">
              <el-option label="普通" value="NORMAL" />
              <el-option label="重要" value="IMPORTANT" />
            </el-select>
            <label>类型</label>
            <el-select v-model="infoPointDialogForm.serviceType">
              <el-option label="数据" value="DATA" />
              <el-option label="语音" value="VOICE" />
            </el-select>
          </section>
        </template>
      </div>
      <template #footer>
        <el-button :disabled="infoPointDialogSaving" @click="infoPointDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="infoPointDialogSaving" :disabled="!activeDialogInfoPoint?.id" @click="saveInfoPointDialog">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.building-workbench {
  min-width: 0;
}

.workbench-shell {
  padding: 22px;
}

.search-band {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 16px;
  padding: 16px;
  border: 1px solid #dfe7f2;
  border-radius: 8px;
  background: #ffffff;
}

.search-form {
  display: flex;
  flex-wrap: wrap;
  gap: 8px 12px;
}

.search-form :deep(.el-form-item) {
  margin: 0;
}

.search-actions,
.plan-actions,
.marker-toolbar,
.marker-mode,
.marker-summary,
.current-location,
.panel-title span {
  display: flex;
  align-items: center;
  gap: 10px;
}

.search-actions {
  flex-wrap: wrap;
  justify-content: flex-end;
}

.action-divider {
  width: 1px;
  height: 24px;
  background: #d8e2f1;
}

.building-layout {
  display: grid;
  grid-template-columns: 320px minmax(0, 1fr);
  gap: 16px;
}

.resource-panel,
.workspace-panel,
.plan-card,
.inspector {
  min-width: 0;
  border: 1px solid #dfe7f2;
  border-radius: 8px;
  background: #ffffff;
}

.resource-panel {
  padding: 14px;
}

.panel-title {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 12px;
  color: #172033;
  font-weight: 700;
}

.panel-title small {
  max-width: 150px;
  color: #7a8699;
  font-size: 12px;
  font-weight: 400;
  line-height: 1.5;
  text-align: right;
}

.resource-tree {
  min-height: 620px;
}

.tree-node {
  display: flex;
  align-items: center;
  justify-content: space-between;
  width: 100%;
  gap: 8px;
  padding-right: 8px;
}

.node-main {
  display: inline-flex;
  align-items: center;
  min-width: 0;
  gap: 8px;
}

.node-main strong {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.node-meta {
  flex: 0 0 auto;
  color: #7a8699;
  font-size: 12px;
}

.node-tags {
  display: inline-flex;
  flex: 0 0 auto;
  gap: 4px;
}

.workspace-panel {
  padding: 16px;
  background: #fbfdff;
}

.location-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 14px;
  padding: 12px 14px;
  border: 1px solid #dfe7f2;
  border-radius: 8px;
  background: #ffffff;
}

.current-location {
  min-width: 0;
  color: #536179;
}

.current-location strong {
  color: #172033;
  font-size: 15px;
}

.plan-actions {
  flex-wrap: wrap;
  justify-content: flex-end;
}

.workspace-grid {
  display: grid;
  grid-template-columns: minmax(560px, 1fr) 300px;
  gap: 14px;
}

.plan-card {
  padding: 14px;
}

.marker-toolbar {
  flex-wrap: wrap;
  justify-content: space-between;
  margin-bottom: 12px;
}

.marker-mode {
  flex-wrap: wrap;
}

.marker-mode > span {
  color: #536179;
  font-weight: 700;
}

.plan-stage {
  position: relative;
  min-height: 590px;
  overflow: hidden;
  border: 1px solid #d8e2f1;
  border-radius: 8px;
  background: #eef3f8;
  cursor: crosshair;
}

.plan-image {
  display: block;
  width: 100%;
  min-height: 590px;
  object-fit: contain;
  background: #ffffff;
}

.plan-placeholder {
  display: grid;
  min-height: 590px;
  place-items: center;
  align-content: center;
  gap: 8px;
  padding: 20px;
  color: #6b7280;
  text-align: center;
}

.plan-placeholder .el-icon {
  font-size: 36px;
}

.floor-marker {
  position: absolute;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 30px;
  height: 30px;
  color: #ffffff;
  font-size: 12px;
  font-weight: 700;
  border: 2px solid #ffffff;
  border-radius: 6px;
  box-shadow: 0 6px 16px rgba(20, 33, 61, 0.22);
  transform: translate(-50%, -50%);
  cursor: pointer;
}

.floor-marker.selected {
  outline: 3px solid rgba(47, 111, 237, 0.35);
}

.marker-info {
  background: #8d9a88;
}

.marker-normal {
  background: #24a35a;
}

.marker-wiring {
  background: #d92d0b;
}

.marker-summary {
  flex-wrap: wrap;
  justify-content: space-between;
  margin-top: 12px;
  color: #536179;
  font-size: 13px;
}

.marker-summary span {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.legend-dot {
  width: 10px;
  height: 10px;
  border-radius: 3px;
  background: #8d9a88;
}

.legend-dot.normal-room {
  background: #24a35a;
}

.legend-dot.wiring-room {
  background: #d92d0b;
}

.inspector {
  padding: 14px;
}

.inspector-section + .inspector-section {
  margin-top: 14px;
  padding-top: 14px;
  border-top: 1px solid #e8edf5;
}

.inspector-section h3 {
  display: flex;
  align-items: center;
  gap: 6px;
  margin: 0 0 12px;
  font-size: 16px;
}

.inspector-section dl {
  display: grid;
  grid-template-columns: 74px minmax(0, 1fr);
  gap: 8px 10px;
  margin: 0;
  font-size: 14px;
}

.inspector-section dt {
  color: #7a8699;
}

.inspector-section dd {
  min-width: 0;
  margin: 0;
  color: #172033;
  word-break: break-all;
}

.tree-context-menu {
  position: fixed;
  z-index: 3000;
  min-width: 150px;
  padding: 6px;
  border: 1px solid #d8e2f1;
  border-radius: 8px;
  background: #ffffff;
  box-shadow: 0 12px 30px rgba(15, 23, 42, 0.16);
}

.tree-context-menu button {
  display: flex;
  align-items: center;
  width: 100%;
  gap: 8px;
  padding: 9px 10px;
  color: #172033;
  font: inherit;
  text-align: left;
  border: 0;
  border-radius: 6px;
  background: transparent;
  cursor: pointer;
}

.tree-context-menu button:hover {
  background: #eef5ff;
  color: #2f6fed;
}

.tree-context-menu button.danger {
  color: #b91c1c;
}

.tree-context-menu button.danger:hover {
  background: #fef2f2;
  color: #dc2626;
}

.full-input {
  width: 100%;
}

.info-point-dialog-body {
  min-height: 360px;
}

.info-point-switcher {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 14px;
  color: #536179;
  font-weight: 700;
}

.info-point-topology {
  display: grid;
  grid-template-columns: minmax(170px, 1fr) 70px minmax(170px, 1fr) 70px minmax(170px, 1fr);
  align-items: center;
  gap: 0;
  padding: 8px 10px 18px;
}

.topology-node {
  display: grid;
  min-height: 92px;
  place-items: center;
  gap: 6px;
  padding: 12px;
  border: 1px solid #d8e2f1;
  border-radius: 8px;
  background: #f8fafc;
  box-shadow: 0 8px 20px rgba(15, 23, 42, 0.06);
  text-align: center;
}

.topology-node strong {
  max-width: 100%;
  color: #4b5563;
  font-size: 15px;
  word-break: break-all;
}

.topology-node span {
  color: #6b7280;
  font-size: 12px;
}

.topology-node.missing {
  background: #fbfcff;
}

.topology-node.missing strong,
.topology-node.missing span {
  min-height: 18px;
}

.lan-icon {
  display: inline-grid;
  width: 46px;
  height: 32px;
  place-items: center;
  border: 3px solid #2f6fed;
  color: #2f6fed;
  font-size: 13px;
  font-style: normal;
  font-weight: 800;
}

.topology-line {
  position: relative;
  height: 3px;
  background: #2f6fed;
}

.topology-line.broken {
  background: #e60000;
}

.topology-cross {
  position: absolute;
  left: 50%;
  top: 50%;
  transform: translate(-50%, -52%);
  color: #e60000;
  font-size: 42px;
  font-weight: 900;
  line-height: 1;
  text-shadow:
    -2px -2px 0 #fff,
    2px -2px 0 #fff,
    -2px 2px 0 #fff,
    2px 2px 0 #fff;
}

.info-point-status-row {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
  margin: 4px 0 18px;
  color: #536179;
}

.dtu-location-form {
  display: grid;
  gap: 10px;
}

.dtu-location-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.dtu-location-current {
  margin: 0;
  color: #657287;
  line-height: 1.6;
}

.info-point-form-grid {
  display: grid;
  grid-template-columns: 110px minmax(0, 1fr) 120px minmax(0, 1fr);
  gap: 14px 16px;
  padding-top: 18px;
  border-top: 1px solid #e8edf5;
}

.info-point-form-grid label {
  align-self: center;
  justify-self: end;
  color: #5b6472;
  font-weight: 700;
}

.info-point-form-grid :deep(.el-input),
.info-point-form-grid :deep(.el-select) {
  width: 100%;
}

.info-point-form-grid :deep(.el-input__wrapper),
.info-point-form-grid :deep(.el-select__wrapper) {
  min-height: 42px;
  border-radius: 6px;
  box-shadow: 0 0 0 1px #1f2937 inset;
}

@media (max-width: 1360px) {
  .building-layout,
  .workspace-grid {
    grid-template-columns: 1fr;
  }

  .resource-tree {
    min-height: 280px;
  }
}

@media (max-width: 920px) {
  .info-point-topology,
  .info-point-form-grid {
    grid-template-columns: 1fr;
  }

  .topology-line {
    width: 3px;
    height: 30px;
    margin: 0 auto;
  }

  .info-point-form-grid label {
    justify-self: start;
  }
}
</style>
