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
  UploadFilled
} from '@element-plus/icons-vue';
import type { UploadRequestOptions } from 'element-plus';
import { ElMessage, ElMessageBox } from 'element-plus';
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import http, { listResource } from '../api/http';
import WorkbenchLayout from '../components/WorkbenchLayout.vue';
import { useAuthStore } from '../stores/auth';
import { cadTransform } from '../utils/cadGeometryView';
import type { CadGeometry, CadPosition, CadRegistration } from '../types/cadRecognition';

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
  assetType?: 'RASTER' | 'CAD_SVG' | 'CAD_RASTER';
  sourceType?: 'MANUAL_UPLOAD' | 'CAD_IMPORT';
  sourceSheetId?: number;
  versionNo?: number;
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
  floorId?: number;
  roomId?: number;
  mapAssetId?: number;
  code?: string;
  name?: string;
  hostName?: string;
  location?: string;
  department?: string;
  personName?: string;
  macAddress?: string;
  ipAddress?: string;
  phone?: string;
  importanceLevel?: string;
  serviceType?: string;
  status?: string;
  xPercent?: number;
  yPercent?: number;
  buildingName?: string;
  floorName?: string;
  floorNo?: number;
  roomName?: string;
  roomCode?: string;
  roomType?: string;
}

interface InfoPointSummary {
  count: number;
  names: string[];
  records: InfoPointDetail[];
}

interface InfoPointTopology {
  dtuName?: string;
  dtuCode?: string;
  rs485PanelId?: string;
  rs485BusNo?: number;
  switchName?: string;
  switchPort?: string;
  patchPanelName?: string;
  patchPanelPort?: string;
  infoPointName?: string;
  relationStatus?: string;
  comparisonStatus?: 'MATCHED' | 'NOT_CONNECTED' | 'MISMATCH' | 'UNKNOWN' | 'NO_STATIC' | 'STATIC_INVALID';
  staticLinkCode?: string;
  staticLinkName?: string;
  relationCode?: string;
  hasTopology?: boolean;
  hasSwitch?: boolean;
  hasPatchPanel?: boolean;
  hasInfoPoint?: boolean;
  hasDtu?: boolean;
  dtuToPatchOk?: boolean;
  switchToPatchOk?: boolean;
  patchToInfoPointOk?: boolean;
  switchBusinessPortId?: number;
  switchRackId?: number;
  switchStartU?: number;
  switchUHeight?: number;
  patchPanelBusinessPortId?: number;
  patchPanelRackId?: number;
  patchPanelStartU?: number;
  patchPanelUHeight?: number;
  verificationState?: string;
  verificationReasonCode?: string;
  verificationLevel?: string;
  verificationAt?: string;
}

interface InfoPointOperationDetail {
  point: InfoPointDetail;
  topology: InfoPointTopology;
}

const router = useRouter();
const route = useRoute();
const auth = useAuthStore();
const canOperate = computed(() => ['SUPER_ADMIN', 'ADMIN'].includes(String(auth.user?.role || '').toUpperCase()));
const buildings = ref<Building[]>([]);
const floors = ref<Floor[]>([]);
const rooms = ref<Room[]>([]);
const maps = ref<MapAsset[]>([]);
const markers = ref<FloorMarker[]>([]);
const infoPoints = ref<InfoPointDetail[]>([]);
const infoPointDetail = ref<InfoPointDetail>();
const infoPointSummary = ref<InfoPointSummary>({ count: 0, names: [], records: [] });
const infoPointOperationDetail = ref<InfoPointOperationDetail>();
const selectedDialogInfoPointId = ref<number>();
const selectedBuildingId = ref<number>();
const selectedFloorId = ref<number>();
const selectedMapId = ref<number>();
const selectedMarkerId = ref<number>();
const selectedMarkerRoomId = ref<number>();
const selectedInfoPointId = ref<number>();
const activeMarkerType = ref<MarkerType>('INFO_POINT');
const loading = ref(false);
const uploading = ref(false);
const replacingPlan = ref(false);
const deletingPlan = ref(false);
const planZoom = ref(1);
const actionSaving = ref(false);
const markerSaving = ref(false);
const buildingDialogVisible = ref(false);
const floorDialogVisible = ref(false);
const roomDialogVisible = ref(false);
const infoPointDialogVisible = ref(false);
const infoPointCreateDialogVisible = ref(false);
const floorDialogMode = ref<'create' | 'edit'>('create');
const roomDialogMode = ref<'create' | 'edit'>('create');
const editingFloorId = ref<number>();
const editingRoomId = ref<number>();
const planStage = ref<HTMLElement>();
const infoPointDetailLoading = ref(false);
const infoPointTopologyLoading = ref(false);
const infoPointDialogSaving = ref(false);
const infoPointCreateSaving = ref(false);

const searchForm = reactive<{
  buildingName: string;
  floorName: string;
  roomType: string;
}>({
  buildingName: '',
  floorName: '',
  roomType: ''
});
const resourceTreeData = ref<ResourceTreeNode[]>([]);

const dragState = reactive<{
  active: boolean;
  kind?: 'marker' | 'info-point';
  id?: number;
  pointerId?: number;
  originX: number;
  originY: number;
  startClientX: number;
  startClientY: number;
  moved: boolean;
}>({
  active: false,
  originX: 0,
  originY: 0,
  startClientX: 0,
  startClientY: 0,
  moved: false
});
const suppressPlanClick = ref(false);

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
  roomType: 'NORMAL' as 'NORMAL' | 'WIRING',
  remark: ''
});

const infoPointDialogForm = reactive({
  code: '',
  roomName: '',
  macAddress: '',
  ipAddress: '',
  department: '',
  importanceLevel: '',
  hostName: '',
  personName: '',
  phone: '',
  serviceType: ''
});

const infoPointCreateForm = reactive({
  code: '',
  xPercent: 0,
  yPercent: 0
});

const treeProps = {
  label: 'label',
  children: 'children'
};

const selectedBuilding = computed(() => buildings.value.find((item) => item.id === selectedBuildingId.value));
const selectedFloor = computed(() => floors.value.find((item) => item.id === selectedFloorId.value));
const selectedMap = computed(() => maps.value.find((item) => item.id === selectedMapId.value));
type PublishedDrawingFeature = {
  id: number; sheetId: number; targetSheetId?: number; registration?: CadRegistration; featureType: string;
  geometry?: CadGeometry; plannedPath?: CadGeometry; xPercent?: number; yPercent?: number; label?: string;
  estimatedMeters?: number;
};
const publishedDrawing = ref<PublishedDrawingFeature[]>([]);
const showPlanning = ref(false);
const planningWarning = ref('');
const floorPlanning = computed(() => {
  const sheet = selectedMap.value?.sourceSheetId;
  if (!sheet) return [];
  return publishedDrawing.value.flatMap(feature => {
    const transform = feature.sheetId !== sheet && feature.targetSheetId === sheet && feature.registration
      ? cadTransform(feature.registration) : undefined;
    if (feature.sheetId !== sheet && !transform) return [];
    const apply = transform?.apply || ((point: CadPosition) => point);
    const geometry = feature.plannedPath || feature.geometry;
    const asPath = (points: CadPosition[]) => points.map(apply).map(([x, y]) => `${x},${y}`).join(' L ');
    const symbol = feature.featureType === 'CABINET' || feature.featureType === 'DEVICE';
    return [{
      ...feature,
      path: geometry?.type === 'LineString' ? `M ${asPath(geometry.coordinates)}`
        : geometry?.type === 'Polygon' ? geometry.coordinates.map(ring => `M ${asPath(ring)} Z`).join(' ') : undefined,
      position: symbol && feature.xPercent != null && feature.yPercent != null
        ? apply([feature.xPercent, feature.yPercent]) : undefined
    }];
  });
});

watch([selectedFloorId, () => selectedMap.value?.sourceSheetId, showPlanning], async ([floor, source, enabled], _old, onCleanup) => {
  publishedDrawing.value = [];
  planningWarning.value = '';
  if (!floor || !source || !enabled) return;
  const controller = new AbortController();
  onCleanup(() => controller.abort());
  try {
    const result = await http.get<PublishedDrawingFeature[]>(`/cad/floors/${floor}/geometry`, { signal: controller.signal });
    if (!controller.signal.aborted) publishedDrawing.value = result.data;
  } catch {
    if (!controller.signal.aborted) planningWarning.value = '规划图层读取失败';
  }
});
const selectedMarker = computed(() => markers.value.find((item) => item.id === selectedMarkerId.value));
const selectedInfoPoint = computed(() => infoPoints.value.find((item) => item.id === selectedInfoPointId.value));
const visibleInfoPoints = computed(() => infoPoints.value.filter((item) => item.xPercent != null && item.yPercent != null));
const selectedMarkerRoom = computed(() => rooms.value.find((item) => item.id === selectedMarkerRoomId.value));
const currentTreeKey = computed(() => {
  if (selectedMarkerRoomId.value) return `room-${selectedMarkerRoomId.value}`;
  if (selectedFloorId.value) return `floor-${selectedFloorId.value}`;
  return selectedBuildingId.value ? `building-${selectedBuildingId.value}` : undefined;
});
const currentLocationText = computed(() => {
  const buildingName = selectedBuilding.value?.name || '未选择楼栋';
  const floorName = selectedFloor.value ? `${selectedFloor.value.name} / ${selectedFloor.value.floorNo}F` : '未选择楼层';
  const roomName = selectedMarkerRoom.value ? ` / ${selectedMarkerRoom.value.code || '未编号'} ${selectedMarkerRoom.value.name}` : '';
  return `${buildingName} / ${floorName}${roomName}`;
});
const detailRoom = computed(() => {
  const markerRoomId = selectedInfoPoint.value?.roomId || selectedMarker.value?.targetId;
  if (markerRoomId) {
    return rooms.value.find((room) => room.id === markerRoomId) || selectedMarkerRoom.value;
  }
  return selectedMarkerRoom.value;
});
const infoPointDialogTitle = computed(() => `信息点详情 · ${detailRoom.value ? roomOptionLabel(detailRoom.value) : ''}`);
const activeDialogInfoPoint = computed(() => infoPointOperationDetail.value?.point || infoPointSummary.value.records.find((item) => item.id === selectedDialogInfoPointId.value) || infoPointSummary.value.records[0]);
const activeInfoPointTopology = computed(() => infoPointOperationDetail.value?.topology || {});
const hasTopologySwitch = computed(() => Boolean(activeInfoPointTopology.value.hasSwitch ?? (activeInfoPointTopology.value.switchName || activeInfoPointTopology.value.switchPort)));
const hasTopologyPatchPanel = computed(() => Boolean(activeInfoPointTopology.value.hasPatchPanel ?? (activeInfoPointTopology.value.patchPanelName || activeInfoPointTopology.value.patchPanelPort)));
const hasTopologyInfoPoint = computed(() => Boolean(activeInfoPointTopology.value.hasInfoPoint ?? (activeInfoPointTopology.value.infoPointName || activeDialogInfoPoint.value?.name || activeDialogInfoPoint.value?.code)));
const switchToPatchOk = computed(() => Boolean(activeInfoPointTopology.value.switchToPatchOk ?? (hasTopologySwitch.value && hasTopologyPatchPanel.value)));
const patchToInfoPointOk = computed(() => Boolean(activeInfoPointTopology.value.patchToInfoPointOk ?? (hasTopologyPatchPanel.value && hasTopologyInfoPoint.value)));
const topologyComparisonStatus = computed(() => String(activeInfoPointTopology.value.comparisonStatus || activeInfoPointTopology.value.relationStatus || 'NO_STATIC').toUpperCase());
const topologyLineClass = computed(() => `topology-line--${topologyComparisonStatus.value.toLowerCase().replace('_', '-')}`);
const showTopologyCross = computed(() => ['MISMATCH', 'STATIC_INVALID'].includes(topologyComparisonStatus.value));
const topologyStatusTagType = computed(() => topologyComparisonStatus.value === 'MATCHED'
  ? 'success'
  : (['MISMATCH', 'STATIC_INVALID'].includes(topologyComparisonStatus.value) ? 'danger' : 'warning'));
const floorDialogTitle = computed(() => (floorDialogMode.value === 'edit' ? '修改楼层名称' : '创建楼层'));
const roomDialogTitle = computed(() => (roomDialogMode.value === 'edit' ? '修改房间' : '创建房间'));
const canUsePlanImage = computed(() => {
  const asset = selectedMap.value;
  if (!asset) {
    return false;
  }
  const type = asset.contentType || '';
  return ['image/png', 'image/jpeg', 'image/svg+xml'].includes(type.toLowerCase()) || /\.(png|jpe?g|svg)$/i.test(asset.fileName);
});

function changePlanZoom(delta: number) {
  planZoom.value = Math.max(0.5, Math.min(4, Number((planZoom.value + delta).toFixed(2))));
}

const markerTypes: Array<{ type: MarkerType; label: string; icon: string; hint: string }> = [
  { type: 'INFO_POINT', label: '信息点', icon: '点', hint: '普通房间内的信息点' },
  { type: 'NORMAL_ROOM', label: '普通房间', icon: '房', hint: '普通房间边界或区域标记' },
  { type: 'WIRING_ROOM', label: '配线间', icon: '配', hint: '配线间位置，双击进入机柜管理' }
];

const infoPointServiceTypeOptions = [
  { label: '数据', value: 'DATA' },
  { label: '语音', value: 'VOICE' },
  { label: '门禁', value: 'ACCESS_CONTROL' },
  { label: '监控', value: 'SURVEILLANCE' },
  { label: 'AP', value: 'AP' },
  { label: '打印机', value: 'PRINTER' },
  { label: '其他', value: 'OTHER' }
];

async function loadResourceTree() {
  const { data } = await http.get<{ records: Record<string, unknown>[] }>('/buildings/workbench-tree', {
    params: {
      buildingName: searchForm.buildingName.trim() || undefined,
      floorName: searchForm.floorName.trim() || undefined,
      roomType: searchForm.roomType || undefined
    }
  });
  resourceTreeData.value = (data.records || []).map((buildingValue) => {
    const buildingRecord = record(buildingValue);
    const building = normalizeBuilding(buildingRecord);
    const floorValues = Array.isArray(buildingRecord.floors) ? buildingRecord.floors : [];
    return {
      key: `building-${building.id}`,
      id: building.id,
      type: 'building' as const,
      label: building.name,
      building,
      children: floorValues.map((floorValue) => {
        const floorRecord = record(floorValue);
        const floor = normalizeFloor(floorRecord);
        const roomValues = Array.isArray(floorRecord.rooms) ? floorRecord.rooms : [];
        return {
          key: `floor-${floor.id}`,
          id: floor.id,
          type: 'floor' as const,
          label: floor.name,
          floor,
          children: roomValues.map((roomValue) => {
            const room = normalizeRoom(roomValue);
            return {
              key: `room-${room.id}`,
              id: room.id,
              type: 'room' as const,
              label: roomTreeLabel(room),
              room
            };
          })
        };
      })
    };
  });
}

async function loadBuildings(preferredId?: number) {
  const data = await listResource<Building>('/buildings', 1, 500);
  buildings.value = data.records.map(normalizeBuilding);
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
    infoPoints.value = [];
    selectedMapId.value = undefined;
    selectedMarkerId.value = undefined;
    selectedMarkerRoomId.value = undefined;
    return;
  }
  await Promise.all([loadRooms(), loadMaps(), loadMarkers(), loadInfoPoints()]);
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
  markers.value = (data || []).map(normalizeMarker).filter((marker) => marker.markerType !== 'INFO_POINT');
  if (selectedMarkerId.value && !markers.value.some((item) => item.id === selectedMarkerId.value)) {
    selectedMarkerId.value = undefined;
  }
}

async function loadInfoPoints() {
  if (!selectedFloorId.value) {
    infoPoints.value = [];
    selectedInfoPointId.value = undefined;
    return;
  }
  const { data } = await http.get<Record<string, unknown>[]>('/info-points/map-markers', {
    params: { floorId: selectedFloorId.value }
  });
  infoPoints.value = (data || []).map(normalizeInfoPoint);
  if (selectedInfoPointId.value && !infoPoints.value.some((point) => point.id === selectedInfoPointId.value)) {
    selectedInfoPointId.value = undefined;
  }
}

function handleMarkerTypeChange() {
  selectedMarkerId.value = undefined;
  selectedInfoPointId.value = undefined;
}

function markerTypeDisabled(type: MarkerType) {
  const room = selectedMarkerRoom.value;
  if (!room) {
    return true;
  }
  if (type === 'INFO_POINT') {
    return false;
  }
  return !markerRoomCompatible(type, room);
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
    importanceLevel: point?.importanceLevel || '',
    hostName: point?.hostName || point?.name || '',
    personName: point?.personName || '',
    phone: point?.phone || '',
    serviceType: point?.serviceType || ''
  });
}

async function saveInfoPointDialog() {
  const point = activeDialogInfoPoint.value;
  if (!point?.id || infoPointDialogSaving.value) {
    return;
  }
  if (!/^[A-Za-z0-9-]+$/.test(infoPointDialogForm.code.trim())) {
    ElMessage.warning('信息点ID仅支持英文字母、数字和短横线');
    return;
  }
  infoPointDialogSaving.value = true;
  try {
    await http.put(`/info-points/${point.id}`, {
      floorId: selectedFloorId.value,
      roomId: detailRoom.value?.id,
      code: infoPointDialogForm.code,
      hostName: infoPointDialogForm.hostName.trim(),
      macAddress: infoPointDialogForm.macAddress.trim(),
      ipAddress: infoPointDialogForm.ipAddress.trim(),
      department: infoPointDialogForm.department.trim(),
      personName: infoPointDialogForm.personName.trim(),
      phone: infoPointDialogForm.phone.trim(),
      importanceLevel: infoPointDialogForm.importanceLevel,
      serviceType: infoPointDialogForm.serviceType,
      status: point.status || 'ACTIVE'
    });
    ElMessage.success('信息点已保存');
    await loadInfoPoints();
    await loadInfoPointOperationDetail(point.id);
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
    await loadResourceTree();
  } finally {
    loading.value = false;
  }
}

async function initializeWorkbench() {
  const requestedFloorId = Number(route.query.floorId || 0);
  if (requestedFloorId > 0) {
    const { data } = await http.get<{ records: Record<string, unknown>[] }>('/floors/options');
    const floor = (data.records || []).find((item) => Number(item.id) === requestedFloorId);
    if (floor) {
      selectedBuildingId.value = Number(floor.buildingId);
      selectedFloorId.value = requestedFloorId;
    }
  }
  await reloadAll();
  const requestedPointId = Number(route.query.pointId || 0);
  const point = infoPoints.value.find((item) => item.id === requestedPointId);
  if (point) {
    openInfoPointTarget(point);
  }
}

async function applySearch() {
  if (loading.value) {
    return;
  }
  closeContextMenu();
  loading.value = true;
  selectedMarkerId.value = undefined;
  selectedInfoPointId.value = undefined;
  selectedMarkerRoomId.value = undefined;
  try {
    await loadResourceTree();
    if (!resourceTreeData.value.length) {
      ElMessage.warning('没有符合条件的楼栋资源');
    }
  } finally {
    loading.value = false;
  }
}

function resetSearch() {
  Object.assign(searchForm, { buildingName: '', floorName: '', roomType: '' });
  selectedMarkerRoomId.value = undefined;
  selectedMarkerId.value = undefined;
  selectedInfoPointId.value = undefined;
  void loadResourceTree();
}

async function createMarkedInfoPoint() {
  const room = selectedMarkerRoom.value;
  const code = infoPointCreateForm.code.trim();
  if (!room || !selectedFloorId.value || !selectedMapId.value || infoPointCreateSaving.value) {
    return;
  }
  if (!code) {
    ElMessage.warning('请输入信息点ID');
    return;
  }
  if (!/^[A-Za-z0-9-]+$/.test(code)) {
    ElMessage.warning('信息点ID仅支持英文字母、数字和短横线');
    return;
  }
  infoPointCreateSaving.value = true;
  try {
    const { data } = await http.post<InfoPointDetail>('/info-points/map-marker', {
      floorId: selectedFloorId.value,
      roomId: room.id,
      mapAssetId: selectedMapId.value,
      code,
      xPercent: infoPointCreateForm.xPercent,
      yPercent: infoPointCreateForm.yPercent,
      hostName: '',
      macAddress: '',
      ipAddress: '',
      department: '',
      personName: '',
      phone: '',
      importanceLevel: '',
      serviceType: '',
      status: 'ACTIVE'
    });
    await loadInfoPoints();
    const persisted = infoPoints.value.find((point) =>
      data.id ? point.id === data.id : point.code === code
    );
    if (
      !persisted?.id
      || persisted.mapAssetId !== selectedMapId.value
      || persisted.xPercent == null
      || persisted.yPercent == null
    ) {
      throw new Error('信息点地图坐标未保存，请重试');
    }
    infoPointCreateDialogVisible.value = false;
    selectedInfoPointId.value = persisted.id;
    ElMessage.success('信息点已新增并标记，可在当前房间继续添加');
  } catch (error) {
    ElMessage.error(readError(error, '信息点ID已存在或标记位置无效'));
  } finally {
    infoPointCreateSaving.value = false;
  }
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
  const buildingNameError = resourceNameError(buildingForm.name, '楼栋名称');
  if (buildingNameError) {
    ElMessage.warning(buildingNameError);
    return;
  }
  if (!Number.isInteger(buildingForm.floorCount) || buildingForm.floorCount < 1) {
    ElMessage.warning('楼层数量必须是大于 0 的整数');
    return;
  }
  actionSaving.value = true;
  try {
    const { data } = await http.post<Building>('/buildings', {
      name: buildingForm.name,
      floorCount: buildingForm.floorCount,
      address: buildingForm.address.trim(),
      remark: buildingForm.remark.trim()
    });
    buildingDialogVisible.value = false;
    selectedBuildingId.value = data.id;
    selectedFloorId.value = undefined;
    await loadBuildings(data.id);
    await loadFloors();
    await loadResourceTree();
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
    await loadResourceTree();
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
  const floorNameError = resourceNameError(floorForm.name, '楼层名称');
  if (floorNameError) {
    ElMessage.warning(floorNameError);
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
      name: floorForm.name,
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
    await loadResourceTree();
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
    await loadFloors();
    await loadResourceTree();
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
  Object.assign(roomForm, { code: '', name: '', roomType: 'NORMAL', remark: '' });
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
    roomType: room.wiringRoom ? 'WIRING' : 'NORMAL',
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
  if (roomForm.code !== roomForm.code.trim()) {
    ElMessage.warning('房间号首尾不能包含空格');
    return;
  }
  const roomNameError = resourceNameError(roomForm.name, '房间名称');
  if (roomNameError) {
    ElMessage.warning(roomNameError);
    return;
  }
  actionSaving.value = true;
  try {
    const payload = {
      floorId: selectedFloorId.value,
      code: roomForm.code,
      name: roomForm.name,
      normalRoom: roomForm.roomType === 'NORMAL',
      wiringRoom: roomForm.roomType === 'WIRING',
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
    await loadResourceTree();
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
    await loadResourceTree();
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
  if (!/\.(png|jpe?g)$/i.test(options.file.name)) {
    ElMessage.warning('楼层地图仅支持 JPG、JPEG、PNG');
    options.onError?.(uploadError('楼层地图仅支持 JPG、JPEG、PNG'));
    return;
  }
  if (selectedMap.value || markers.value.length) {
    try {
      await ElMessageBox.confirm('上传地图会覆盖当前楼层旧底图，房间、信息点、链路和图标坐标均会保留。确认继续？', '覆盖上传楼层地图', {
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
    await Promise.all([loadMarkers(), loadInfoPoints()]);
    ElMessage.success(`楼层图已上传：${asset.fileName}`);
  } catch (error) {
    options.onError?.(uploadError(readError(error)));
    ElMessage.error(readError(error));
  } finally {
    uploading.value = false;
    replacingPlan.value = false;
  }
}

async function addMarker(event: MouseEvent) {
  if (suppressPlanClick.value || !canOperate.value) {
    return;
  }
  if (markerSaving.value || uploading.value || replacingPlan.value || deletingPlan.value) {
    return;
  }
  if (!selectedFloorId.value) {
    ElMessage.warning('请先选择楼层');
    return;
  }
  if (!selectedMap.value) {
    ElMessage.warning('请先选择或上传楼层图');
    return;
  }
  if (!canUsePlanImage.value) {
    ElMessage.warning('当前楼层图不可直接标记，请上传图片格式底图');
    return;
  }
  const markerType = activeMarkerType.value;
  const room = selectedMarkerRoom.value;
  if (!room) {
    ElMessage.warning('请先从资源树选择具体房间');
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
  if (markerType === 'INFO_POINT') {
    Object.assign(infoPointCreateForm, { code: '', xPercent, yPercent });
    infoPointCreateDialogVisible.value = true;
    return;
  }
  if (!markerRoomCompatible(markerType, room)) {
    ElMessage.warning(markerType === 'WIRING_ROOM' ? '配线间标记只能选择配线间房间' : '信息点和普通房间标记只能选择普通房间');
    return;
  }
  if (duplicateRoomMarkerExists(markerType, room.id)) {
    ElMessage.warning('同一房间只能标记一次房间类型，可拖动已有房间标记调整位置');
    return;
  }
  const markerTypeInfo = markerTypes.find((item) => item.type === markerType);
  markerSaving.value = true;
  try {
    const { data } = await http.post<FloorMarker>(`/floors/${selectedFloorId.value}/markers`, {
      markerType,
      label: markerTypeInfo?.label || '标记',
      targetType: 'ROOM',
      targetId: room.id,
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

async function persistInfoPointPosition(point: InfoPointDetail, xPercent: number, yPercent: number) {
  if (!point.id || !selectedFloorId.value) {
    return;
  }
  markerSaving.value = true;
  try {
    await http.put(`/info-points/${point.id}/position`, {
      floorId: selectedFloorId.value,
      mapAssetId: selectedMapId.value,
      xPercent,
      yPercent
    });
    point.xPercent = xPercent;
    point.yPercent = yPercent;
    point.mapAssetId = selectedMapId.value;
  } catch (error) {
    throw error;
  } finally {
    markerSaving.value = false;
  }
}

function startIconDrag(event: PointerEvent, kind: 'marker' | 'info-point', id: number) {
  if (!canOperate.value || markerSaving.value) {
    return;
  }
  const item = kind === 'marker'
    ? markers.value.find((marker) => marker.id === id)
    : infoPoints.value.find((point) => point.id === id);
  if (!item || item.xPercent == null || item.yPercent == null) {
    return;
  }
  event.preventDefault();
  dragState.active = true;
  dragState.kind = kind;
  dragState.id = id;
  dragState.pointerId = event.pointerId;
  dragState.originX = item.xPercent;
  dragState.originY = item.yPercent;
  dragState.startClientX = event.clientX;
  dragState.startClientY = event.clientY;
  dragState.moved = false;
  if (kind === 'marker') {
    selectedInfoPointId.value = undefined;
    selectMarker(item as FloorMarker);
  } else {
    selectedMarkerId.value = undefined;
    selectedInfoPointId.value = id;
    selectedMarkerRoomId.value = (item as InfoPointDetail).roomId;
  }
}

function moveIconDrag(event: PointerEvent) {
  if (!dragState.active || event.pointerId !== dragState.pointerId || !planStage.value) {
    return;
  }
  const rect = planStage.value.getBoundingClientRect();
  if (rect.width <= 0 || rect.height <= 0) {
    return;
  }
  if (Math.hypot(event.clientX - dragState.startClientX, event.clientY - dragState.startClientY) > 3) {
    dragState.moved = true;
  }
  if (!dragState.moved) {
    return;
  }
  const xPercent = clamp(((event.clientX - rect.left) / rect.width) * 100);
  const yPercent = clamp(((event.clientY - rect.top) / rect.height) * 100);
  const item = dragState.kind === 'marker'
    ? markers.value.find((marker) => marker.id === dragState.id)
    : infoPoints.value.find((point) => point.id === dragState.id);
  if (item) {
    item.xPercent = xPercent;
    item.yPercent = yPercent;
  }
}

async function endIconDrag(event: PointerEvent) {
  if (!dragState.active || event.pointerId !== dragState.pointerId) {
    return;
  }
  const kind = dragState.kind;
  const id = dragState.id;
  const moved = dragState.moved;
  const originX = dragState.originX;
  const originY = dragState.originY;
  dragState.active = false;
  dragState.kind = undefined;
  dragState.id = undefined;
  dragState.pointerId = undefined;
  if (!moved || !kind || !id || !selectedFloorId.value) {
    return;
  }
  suppressPlanClick.value = true;
  window.setTimeout(() => { suppressPlanClick.value = false; }, 250);
  const item = kind === 'marker'
    ? markers.value.find((marker) => marker.id === id)
    : infoPoints.value.find((point) => point.id === id);
  if (!item || item.xPercent == null || item.yPercent == null) {
    return;
  }
  try {
    if (kind === 'marker') {
      markerSaving.value = true;
      await http.put(`/floors/${selectedFloorId.value}/markers/${id}`, {
        xPercent: item.xPercent,
        yPercent: item.yPercent
      });
    } else {
      await persistInfoPointPosition(item as InfoPointDetail, item.xPercent, item.yPercent);
    }
    ElMessage.success('图标位置已保存');
  } catch (error) {
    item.xPercent = originX;
    item.yPercent = originY;
    ElMessage.error(readError(error));
  } finally {
    markerSaving.value = false;
  }
}

async function deleteSelectedMarker() {
  if (actionSaving.value) {
    return;
  }
  const infoPoint = selectedInfoPoint.value;
  const marker = selectedMarker.value;
  if (!infoPoint?.id && (!selectedFloorId.value || !marker?.id)) {
    ElMessage.warning('请先选择一个标记');
    return;
  }
  try {
    const message = infoPoint?.id
      ? `确认删除信息点「${infoPoint.code || infoPoint.id}」？删除后信息点管理中的数据也会被删除。`
      : '确认删除选中的户型图标记？';
    await ElMessageBox.confirm(message, '删除标记', { type: 'warning' });
  } catch {
    return;
  }
  actionSaving.value = true;
  try {
    if (infoPoint?.id) {
      await http.delete(`/info-points/${infoPoint.id}`);
      selectedInfoPointId.value = undefined;
      selectedDialogInfoPointId.value = undefined;
      infoPointDialogVisible.value = false;
      await Promise.all([loadInfoPoints(), loadResourceTree()]);
      ElMessage.success('信息点标记及其台账数据已删除');
    } else {
      await http.delete(`/floors/${selectedFloorId.value}/markers/${marker?.id}`);
      selectedMarkerId.value = undefined;
      await Promise.all([loadMarkers(), loadResourceTree()]);
      ElMessage.success('标记已删除');
    }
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
    await ElMessageBox.confirm('删除地图只会移除当前底图，楼层、房间、信息点、链路和图标坐标均会保留。确认继续？', '删除楼层地图', {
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
    await Promise.all([loadMaps(), loadRooms(), loadMarkers(), loadInfoPoints()]);
    ElMessage.success('楼层地图已删除，业务数据和图标坐标已保留');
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
  selectedMarkerId.value = undefined;
  if (activeMarkerType.value !== 'INFO_POINT' && !markerRoomCompatible(activeMarkerType.value, room)) {
    activeMarkerType.value = room.wiringRoom ? 'WIRING_ROOM' : 'NORMAL_ROOM';
  }
  selectedInfoPointId.value = undefined;
}

async function handleTreeNodeClick(data: ResourceTreeNode) {
  if (data.type === 'building') {
    await selectBuilding(data.id);
  } else if (data.type === 'floor') {
    if (data.floor && selectedBuildingId.value !== data.floor.buildingId) {
      await selectBuilding(data.floor.buildingId);
    }
    await selectFloor(data.id);
  } else if (data.room) {
    const buildingNode = resourceTreeData.value.find((building) =>
      building.children?.some((floor) => floor.id === data.room?.floorId)
    );
    if (buildingNode && selectedBuildingId.value !== buildingNode.id) {
      await selectBuilding(buildingNode.id);
    }
    await selectRoom(data.room);
  }
}

function handleTreeNodeContextMenu(event: MouseEvent, data: ResourceTreeNode) {
  event.preventDefault();
  if (!canOperate.value) {
    return;
  }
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

function openInfoPointTarget(point: InfoPointDetail) {
  if (!point.id || suppressPlanClick.value) {
    return;
  }
  selectedMarkerId.value = undefined;
  selectedInfoPointId.value = point.id;
  selectedMarkerRoomId.value = point.roomId;
  infoPointDetail.value = point;
  infoPointSummary.value = { count: 1, names: [point.name || point.code || '信息点'], records: [point] };
  selectedDialogInfoPointId.value = point.id;
  syncInfoPointDialogForm(point);
  infoPointDialogVisible.value = true;
  void loadInfoPointOperationDetail(point.id);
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

function infoPointTooltip(point: InfoPointDetail) {
  const room = rooms.value.find((item) => item.id === point.roomId);
  return [
    `信息点：${point.code || '-'}`,
    `房间：${room ? roomOptionLabel(room) : '-'}`,
    `IP：${point.ipAddress || '-'}`,
    `MAC：${point.macAddress || '-'}`,
    `类型：${serviceTypeText(point.serviceType)}`,
    `重要程度：${importanceText(point.importanceLevel)}`
  ].join('；');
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
  return value === 'IMPORTANT' ? '重要' : value === 'NORMAL' ? '普通' : '-';
}

function serviceTypeText(value?: string) {
  return infoPointServiceTypeOptions.find((item) => item.value === value)?.label || '-';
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
    ERROR: '异常',
    MATCHED: '配线架 UID 匹配',
    NOT_CONNECTED: '尚未开始配线架 RFID 核验',
    MISMATCH: '配线架 RFID 核验异常',
    NO_STATIC: '未配置静态链路',
    STATIC_INVALID: '静态链路数据异常'
  }[status] || status || '未知';
}

function roomTreeLabel(room: Room) {
  return `${room.name} ${room.code || '未编号'} ${roomTypeText(room)}`;
}

function markerRoomCompatible(type: MarkerType, room: Room) {
  if (type === 'INFO_POINT') {
    return true;
  }
  if (type === 'WIRING_ROOM') {
    return Boolean(room.wiringRoom);
  }
  return Boolean(room.normalRoom);
}

function duplicateRoomMarkerExists(type: MarkerType, roomId: number) {
  if (type === 'INFO_POINT') {
    return false;
  }
  return markers.value.some((marker) => marker.targetId === roomId && ['NORMAL_ROOM', 'WIRING_ROOM'].includes(marker.markerType));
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
  if (type === 'INFO_POINT') {
    return visibleInfoPoints.value.length;
  }
  return markers.value.filter((marker) => marker.markerType === type).length;
}

function normalizeInfoPoint(value: unknown): InfoPointDetail {
  const item = record(value);
  return {
    id: numberValue(item.id),
    floorId: numberOrUndefined(item.floorId ?? item.floor_id),
    roomId: numberOrUndefined(item.roomId ?? item.room_id),
    mapAssetId: numberOrUndefined(item.mapAssetId ?? item.map_asset_id),
    code: stringValue(item.code),
    name: stringValue(item.name),
    hostName: stringValue(item.hostName ?? item.name),
    location: stringValue(item.location),
    department: stringValue(item.department),
    personName: stringValue(item.personName ?? item.person_name),
    macAddress: stringValue(item.macAddress ?? item.mac_address),
    ipAddress: stringValue(item.ipAddress ?? item.ip_address),
    phone: stringValue(item.phone),
    importanceLevel: stringValue(item.importanceLevel ?? item.importance_level),
    serviceType: stringValue(item.serviceType ?? item.service_type),
    status: stringValue(item.status),
    xPercent: item.xPercent == null && item.x_percent == null ? undefined : numberValue(item.xPercent ?? item.x_percent),
    yPercent: item.yPercent == null && item.y_percent == null ? undefined : numberValue(item.yPercent ?? item.y_percent),
    buildingName: stringValue(item.buildingName),
    floorName: stringValue(item.floorName),
    floorNo: numberOrUndefined(item.floorNo),
    roomName: stringValue(item.roomName),
    roomCode: stringValue(item.roomCode),
    roomType: stringValue(item.roomType)
  };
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
    contentType: stringValue(item.contentType ?? item.content_type),
    assetType: stringValue(item.assetType ?? item.asset_type) as MapAsset['assetType'],
    sourceType: stringValue(item.sourceType ?? item.source_type) as MapAsset['sourceType'],
    sourceSheetId: numberOrUndefined(item.sourceSheetId ?? item.source_sheet_id),
    versionNo: numberValue(item.versionNo ?? item.version_no)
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

function resourceNameError(value: string, label: string) {
  if (!value.trim()) {
    return `${label}不能为空`;
  }
  if (value !== value.trim()) {
    return `${label}首尾不能包含空格`;
  }
  if (!/^[\u3400-\u9fffa-zA-Z0-9 ]+$/.test(value)) {
    return `${label}只能包含中文、英文、数字和中间空格`;
  }
  return '';
}

function readError(error: unknown, fallback = '操作失败') {
  const response = error as { response?: { data?: { message?: string; error?: string } } };
  const message = response.response?.data?.message;
  const apiError = response.response?.data?.error;
  if (message && message !== 'Bad Request') {
    return message;
  }
  if (apiError && apiError !== 'Bad Request') {
    return apiError;
  }
  if (error instanceof Error && !response.response && error.message) {
    return error.message;
  }
  return fallback;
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
  () => [detailRoom.value?.id, selectedFloorId.value],
  () => {
    void loadInfoPointDetail();
  }
);

onMounted(() => {
  window.addEventListener('click', closeContextMenu);
  window.addEventListener('pointermove', moveIconDrag);
  window.addEventListener('pointerup', endIconDrag);
  window.addEventListener('pointercancel', endIconDrag);
  void initializeWorkbench();
});

onBeforeUnmount(() => {
  window.removeEventListener('click', closeContextMenu);
  window.removeEventListener('pointermove', moveIconDrag);
  window.removeEventListener('pointerup', endIconDrag);
  window.removeEventListener('pointercancel', endIconDrag);
});
</script>

<template>
  <div v-loading="loading" class="building-workbench" data-workbench-page>
    <section class="search-band ui-surface">
      <el-form class="search-form" inline>
        <el-form-item label="楼栋名称">
          <el-input
            v-model="searchForm.buildingName"
            clearable
            placeholder="输入楼栋名称"
            class="space-search-input"
            @keyup.enter="applySearch"
          />
        </el-form-item>
        <el-form-item label="楼层名称">
          <el-input
            v-model="searchForm.floorName"
            clearable
            placeholder="输入楼层名称"
            class="space-search-input"
            @keyup.enter="applySearch"
          />
        </el-form-item>
        <el-form-item label="房间类型">
          <el-select v-model="searchForm.roomType" clearable placeholder="全部类型" class="space-search-type">
            <el-option label="普通房间" value="NORMAL" />
            <el-option label="配线间" value="WIRING" />
          </el-select>
        </el-form-item>
        <el-form-item class="search-button-item">
          <el-button type="primary" :icon="Search" :disabled="loading" @click="applySearch">搜索</el-button>
          <el-button :disabled="loading" @click="resetSearch">重置</el-button>
        </el-form-item>
      </el-form>
      <div class="search-actions">
        <el-button :icon="Refresh" :loading="loading" :disabled="actionSaving || deletingPlan" @click="reloadAll">
          刷新
        </el-button>
        <el-button
          v-if="canOperate"
          type="danger"
          plain
          :icon="Delete"
          :loading="actionSaving"
          :disabled="!selectedBuilding || actionSaving || deletingPlan"
          @click="deleteSelectedBuilding"
        >
          删除楼栋
        </el-button>
        <el-button v-if="canOperate" type="primary" :icon="Plus" :disabled="actionSaving || deletingPlan" @click="openBuildingDialog">
          创建楼栋
        </el-button>
      </div>
    </section>
    <WorkbenchLayout view="building" :navigation-width="216" :inspector-width="236">
      <template #navigation>
        <div class="resource-panel">
          <div class="panel-title">
            <span>
              <el-icon><OfficeBuilding /></el-icon>
              资源树
            </span>
            <small v-if="canOperate">右键管理资源</small>
          </div>
          <el-tree
            class="resource-tree"
            :data="resourceTreeData"
            :props="treeProps"
            node-key="key"
            :current-node-key="currentTreeKey"
            highlight-current
            default-expand-all
            :indent="12"
            :expand-on-click-node="false"
            @node-click="handleTreeNodeClick"
            @node-contextmenu="handleTreeNodeContextMenu"
          >
            <template #default="{ data }">
              <div class="tree-node" :class="`tree-node-${data.type}`" :title="data.label">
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
        </div>
      </template>

      <template #tools>
        <div class="ui-action-row floor-plan-tools">
          <div class="current-location" :title="currentLocationText">
            <el-icon><Location /></el-icon>
            <strong>{{ currentLocationText }}</strong>
          </div>
          <div class="ui-action-row" aria-label="图纸缩放">
            <el-button size="small" :disabled="!selectedMap" @click="changePlanZoom(-0.25)">缩小</el-button>
            <span class="plan-zoom-label">{{ Math.round(planZoom * 100) }}%</span>
            <el-button size="small" :disabled="!selectedMap" @click="changePlanZoom(0.25)">放大</el-button>
            <el-button size="small" :disabled="!selectedMap" @click="planZoom = 1">适应</el-button>
          </div>
        </div>
      </template>

      <section class="floor-plan-panel" aria-label="楼层平面图">
        <div class="plan-actions ui-action-row">
          <el-select
            v-model="selectedMapId"
            placeholder="选择楼层图"
            clearable
            class="floor-plan-select"
            :disabled="!selectedFloorId || !maps.length"
          >
            <el-option v-for="map in maps" :key="map.id" :label="`${map.sourceType === 'CAD_IMPORT' ? '[CAD] ' : ''}${map.fileName}`" :value="map.id" />
          </el-select>
          <el-upload
            v-if="canOperate"
            accept=".png,.jpg,.jpeg"
            :show-file-list="false"
            :http-request="uploadFloorPlan"
            :disabled="!selectedFloorId || uploading || replacingPlan || deletingPlan"
          >
            <el-button
              :icon="UploadFilled"
              :loading="uploading"
              :disabled="!selectedFloorId || uploading || replacingPlan || deletingPlan"
            >
              上传楼层图
            </el-button>
          </el-upload>
          <el-button
            v-if="canOperate"
            type="danger"
            plain
            :icon="Delete"
            :loading="deletingPlan"
            :disabled="!selectedMap || uploading || replacingPlan || deletingPlan"
            @click="deleteSelectedFloorPlan"
          >
            删除楼层图
          </el-button>
        </div>
        <div class="marker-toolbar">
          <div class="marker-mode">
            <span>标记类型</span>
            <el-radio-group v-model="activeMarkerType" @change="handleMarkerTypeChange">
              <el-radio-button
                v-for="item in markerTypes"
                :key="item.type"
                :label="item.type"
                :disabled="markerTypeDisabled(item.type)"
              >
                {{ item.label }}
              </el-radio-button>
            </el-radio-group>
          </div>
          <el-button
            :icon="Delete"
            :loading="actionSaving"
            v-if="canOperate"
            :disabled="(!selectedMarker && !selectedInfoPoint) || actionSaving"
            @click="deleteSelectedMarker"
          >
            删除选中标记
          </el-button>
        </div>
        <div v-if="selectedMap?.sourceSheetId" class="ui-action-row">
          <el-checkbox v-model="showPlanning">显示已发布的 CAD 空间和规划</el-checkbox>
          <span v-if="planningWarning" role="status">{{ planningWarning }}</span>
        </div>
        <div class="plan-viewport" data-scroll-region="floor-plan">
          <div ref="planStage" class="plan-stage" :style="{ width: `${planZoom * 100}%` }" @click="addMarker">
            <img v-if="selectedMap && canUsePlanImage" class="plan-image" draggable="false" :src="selectedMap.fileUrl" :alt="selectedMap.fileName" />
            <div v-else class="plan-placeholder">
              <el-icon><Picture /></el-icon>
              <strong>{{ selectedMap ? '当前文件不是可直接预览的图片' : '请选择或上传楼层图' }}</strong>
              <span>{{ selectedMap ? '请重新上传 JPG、JPEG、PNG，或通过 CAD 图纸识别发布 SVG 底图' : '上传失败或未选择底图时不能标记' }}</span>
            </div>
            <svg v-if="showPlanning && floorPlanning.length" class="published-cad-geometry" viewBox="0 0 100 100"
              preserveAspectRatio="none" role="img" aria-label="已发布的 CAD 空间和规划">
              <template v-for="item in floorPlanning" :key="item.id">
                <path v-if="item.path" :d="item.path" fill-rule="evenodd" vector-effect="non-scaling-stroke"
                  :class="item.featureType === 'ROOM' ? 'room' : 'route'" />
                <rect v-if="item.position" :x="item.position[0] - 0.65" :y="item.position[1] - 0.65"
                  width="1.3" height="1.3" class="asset" vector-effect="non-scaling-stroke" />
              </template>
            </svg>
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
                :aria-label="markerTooltip(marker)"
                @pointerdown.stop="startIconDrag($event, 'marker', marker.id)"
                @click.stop="selectMarker(marker)"
                @dblclick.stop="openMarkerTarget(marker)"
              >
                {{ markerLabel(marker.markerType) }}
              </button>
            </el-tooltip>
            <el-tooltip
              v-for="point in visibleInfoPoints"
              :key="`info-${point.id}`"
              :content="infoPointTooltip(point)"
              placement="top"
            >
              <button
                type="button"
                :class="[markerClass('INFO_POINT'), { selected: point.id === selectedInfoPointId }]"
                :style="{ left: `${point.xPercent}%`, top: `${point.yPercent}%` }"
                :title="infoPointTooltip(point)"
                :aria-label="infoPointTooltip(point)"
                @pointerdown.stop="startIconDrag($event, 'info-point', Number(point.id))"
                @click.stop="selectedInfoPointId = point.id; selectedMarkerId = undefined; selectedMarkerRoomId = point.roomId"
                @dblclick.stop="openInfoPointTarget(point)"
              >
                <el-icon aria-hidden="true"><Location /></el-icon>
              </button>
            </el-tooltip>
          </div>
        </div>
      </section>

      <template #inspector>
        <section class="floor-inspector">
          <h3>楼层详情</h3>
          <dl v-if="selectedFloor" class="floor-properties">
            <div><dt>楼栋</dt><dd>{{ selectedBuilding?.name || '—' }}</dd></div>
            <div><dt>楼层</dt><dd>{{ selectedFloor.name }} · {{ selectedFloor.floorNo }}F</dd></div>
            <div><dt>底图</dt><dd>{{ selectedMap?.fileName || '未上传' }}</dd></div>
          </dl>
          <div class="marker-summary">
            <span v-for="item in markerTypes" :key="item.type">
              <i :class="['legend-marker', item.type.toLowerCase().replace('_', '-')]">
                <el-icon v-if="item.type === 'INFO_POINT'" aria-hidden="true"><Location /></el-icon>
                <template v-else>{{ item.icon }}</template>
              </i>
              {{ item.label }} {{ markerCount(item.type) }}
            </span>
          </div>
          <div class="floor-selection">
            <h3>当前对象</h3>
            <template v-if="selectedInfoPoint">
              <strong>{{ selectedInfoPoint.code }} · {{ selectedInfoPoint.name }}</strong>
              <span>{{ selectedMarkerRoom?.name || '未关联房间' }}</span>
              <el-button text type="primary" @click="openInfoPointTarget(selectedInfoPoint)">查看信息点</el-button>
            </template>
            <template v-else-if="selectedMarker">
              <strong>{{ selectedMarker.label }}</strong>
              <span>{{ markerRoomLabel(selectedMarker) }}</span>
              <el-button text type="primary" @click="openMarkerTarget(selectedMarker)">查看关联资源</el-button>
            </template>
            <template v-else-if="selectedMarkerRoom">
              <strong>{{ selectedMarkerRoom.code }} · {{ selectedMarkerRoom.name }}</strong>
              <span>{{ roomTypeText(selectedMarkerRoom) }}</span>
            </template>
            <span v-else>选择左侧房间或图纸标记</span>
          </div>
        </section>
      </template>
    </WorkbenchLayout>

    <div
      v-if="contextMenu.visible"
      class="tree-context-menu"
      :style="{ left: `${contextMenu.x}px`, top: `${contextMenu.y}px` }"
      @click.stop
    >
      <button v-if="canOperate && contextMenu.node?.type === 'building'" type="button" @click="createFloorFromContext">
        <el-icon><Plus /></el-icon>
        创建楼层
      </button>
      <button v-if="canOperate && contextMenu.node?.type === 'floor'" type="button" @click="createRoomFromContext">
        <el-icon><Plus /></el-icon>
        创建房间
      </button>
      <button v-if="canOperate && contextMenu.node?.type === 'floor'" type="button" @click="editFloorFromContext">
        <el-icon><Edit /></el-icon>
        修改楼层名称
      </button>
      <button v-if="canOperate && contextMenu.node?.type === 'floor'" type="button" class="danger" @click="deleteFloorFromContext">
        <el-icon><Delete /></el-icon>
        删除楼层
      </button>
      <button v-if="canOperate && contextMenu.node?.type === 'room'" type="button" @click="editRoomFromContext">
        <el-icon><Edit /></el-icon>
        修改房间
      </button>
      <button v-if="canOperate && contextMenu.node?.type === 'room'" type="button" class="danger" @click="deleteRoomFromContext">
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
          <div class="form-hint">实际创建的楼层数量不能超过该值</div>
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
          >
            <template #suffix>F</template>
          </el-input-number>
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
          <el-radio-group v-model="roomForm.roomType">
            <el-radio value="NORMAL">普通房间</el-radio>
            <el-radio value="WIRING">配线间</el-radio>
          </el-radio-group>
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

    <el-dialog v-model="infoPointCreateDialogVisible" title="新增信息点标记" width="520px" :close-on-click-modal="false">
      <el-form label-width="96px">
        <el-form-item label="位置信息">
          <el-input :model-value="currentLocationText" disabled />
        </el-form-item>
        <el-form-item label="信息点ID" required>
          <el-input
            v-model="infoPointCreateForm.code"
            maxlength="64"
            placeholder="仅支持英文字母、数字和短横线，例如 IP-001"
            @keyup.enter="createMarkedInfoPoint"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button :disabled="infoPointCreateSaving" @click="infoPointCreateDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="infoPointCreateSaving" :disabled="infoPointCreateSaving" @click="createMarkedInfoPoint">保存并标记</el-button>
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
              <strong>{{ hasTopologySwitch ? activeInfoPointTopology.switchName : '交换机' }}</strong>
              <span>{{ activeInfoPointTopology.switchPort || '' }}</span>
              <i v-if="hasTopologySwitch" class="lan-icon">LAN</i>
            </div>
            <div class="topology-line" :class="topologyLineClass">
              <span v-if="showTopologyCross" class="topology-cross">×</span>
              <span class="topology-line-label">配线架 RFID 核验</span>
            </div>
            <div class="topology-node" :class="{ missing: !hasTopologyPatchPanel }">
              <strong>{{ hasTopologyPatchPanel ? activeInfoPointTopology.patchPanelName : '配线架' }}</strong>
              <span>{{ activeInfoPointTopology.patchPanelPort || '' }}</span>
              <i v-if="hasTopologyPatchPanel" class="lan-icon">LAN</i>
            </div>
            <div class="topology-line" :class="topologyLineClass">
              <span v-if="showTopologyCross" class="topology-cross">×</span>
              <span class="topology-line-label">固定布线</span>
            </div>
            <div class="topology-node info-node" :class="{ missing: !activeInfoPointTopology.hasTopology }">
              <strong>{{ activeInfoPointTopology.hasTopology ? (activeInfoPointTopology.infoPointName || '信息点') : '信息点' }}</strong>
              <span>{{ activeInfoPointTopology.hasTopology ? (activeDialogInfoPoint?.code || '') : '' }}</span>
            </div>
          </section>

          <div class="info-point-status-row">
            <el-tag :type="activeInfoPointTopology.hasTopology ? 'info' : 'warning'">
              {{ activeInfoPointTopology.hasTopology ? '静态链路已配置' : '静态链路未配置' }}
            </el-tag>
            <el-tag :type="topologyStatusTagType">{{ relationStatusText(topologyComparisonStatus) }}</el-tag>
            <span v-if="activeInfoPointTopology.staticLinkCode">静态链路：{{ activeInfoPointTopology.staticLinkCode }}</span>
            <span v-if="activeInfoPointTopology.verificationAt">最近核验：{{ activeInfoPointTopology.verificationAt }}</span>
            <span v-if="activeInfoPointTopology.verificationReasonCode">原因：{{ activeInfoPointTopology.verificationReasonCode }}</span>
          </div>

          <section class="info-point-form-grid">
            <label>信息点ID</label>
            <el-input v-model="infoPointDialogForm.code" />
            <label>位置信息</label>
            <el-input :model-value="currentLocationText" disabled />
            <label>信息点MAC</label>
            <el-input v-model="infoPointDialogForm.macAddress" />
            <label>主机名称</label>
            <el-input v-model="infoPointDialogForm.hostName" />
            <label>信息点IP</label>
            <el-input v-model="infoPointDialogForm.ipAddress" />
            <label>联系人</label>
            <el-input v-model="infoPointDialogForm.personName" />
            <label>归属部门</label>
            <el-input v-model="infoPointDialogForm.department" />
            <label>电话</label>
            <el-input v-model="infoPointDialogForm.phone" />
            <label>等级</label>
            <el-select v-model="infoPointDialogForm.importanceLevel" clearable placeholder="可不选择">
              <el-option label="普通" value="NORMAL" />
              <el-option label="重要" value="IMPORTANT" />
            </el-select>
            <label>类型</label>
            <el-select v-model="infoPointDialogForm.serviceType" clearable placeholder="可不选择">
              <el-option v-for="item in infoPointServiceTypeOptions" :key="item.value" :label="item.label" :value="item.value" />
            </el-select>
          </section>
        </template>
      </div>
      <template #footer>
        <el-button :disabled="infoPointDialogSaving" @click="infoPointDialogVisible = false">取消</el-button>
        <el-button v-if="canOperate" type="primary" :loading="infoPointDialogSaving" :disabled="!activeDialogInfoPoint?.id" @click="saveInfoPointDialog">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.search-band {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--spp-gap);
  padding: var(--spp-gap) 10px;
}

.search-form,
.search-actions,
.marker-toolbar,
.marker-mode,
.marker-summary,
.current-location,
.panel-title > span {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--spp-gap);
}

.search-form :deep(.el-form-item) {
  margin: 0;
}

.search-actions {
  margin-inline-start: auto;
}

.search-actions :deep(.el-button + .el-button) {
  margin-left: 0;
}

.space-search-input { width: 132px; }
.space-search-type { width: 108px; }

.resource-panel {
  container-type: inline-size;
  min-width: 0;
  padding: 10px 8px;
}

.panel-title {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  gap: 3px var(--spp-gap);
  margin-bottom: 8px;
  padding-inline: 3px;
  font-size: 14px;
  font-weight: 650;
}

.panel-title small {
  color: var(--spp-text-muted);
  font-size: 11px;
  font-weight: 400;
}

.resource-tree {
  --el-tree-node-hover-bg-color: var(--spp-surface-muted);
  --el-tree-node-content-height: 31px;
}

.resource-tree :deep(.el-tree-node.is-current > .el-tree-node__content) {
  border-radius: var(--spp-radius-small);
  background: var(--spp-accent-soft);
  color: var(--spp-accent);
}

.tree-node,
.node-main {
  display: flex;
  align-items: center;
  min-width: 0;
  gap: 5px;
}

.tree-node {
  width: 100%;
  padding-inline-end: 4px;
}

.node-main {
  flex: 1;
}

.node-main strong,
.current-location strong {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.node-meta {
  flex: none;
  color: var(--spp-text-muted);
  font-size: 11px;
}

.node-tags {
  display: inline-flex;
  flex: none;
}

@container (max-width: 230px) {
  .node-tags { display: none; }
}

.floor-plan-tools {
  gap: var(--spp-section-gap);
}

.current-location {
  flex-wrap: nowrap;
  min-width: 0;
  color: var(--spp-text-secondary);
}

.current-location .el-icon {
  flex: none;
}

.floor-plan-panel {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 300px;
}

.plan-actions,
.marker-toolbar {
  padding: 6px 10px;
  border-bottom: 1px solid var(--spp-border-subtle);
}

.floor-plan-select {
  flex: 1 1 150px;
  max-width: 250px;
}

.marker-toolbar {
  justify-content: space-between;
}

.marker-toolbar :deep(.el-button) {
  flex-shrink: 0;
}

.marker-mode > span {
  color: var(--spp-text-muted);
  font-size: var(--spp-caption-size);
}

.plan-viewport {
  flex: 1;
  min-width: 0;
  min-height: 0;
  overflow: auto;
  padding: var(--spp-gap);
  background: var(--spp-canvas);
}

.plan-stage {
  position: relative;
  margin-inline: auto;
  overflow: hidden;
  border-radius: var(--spp-radius-small);
  background: var(--spp-surface);
  cursor: crosshair;
}

.plan-zoom-label {
  min-width: 39px;
  color: var(--spp-text-muted);
  font-variant-numeric: tabular-nums;
  text-align: center;
}

.plan-image {
  display: block;
  width: 100%;
  height: auto;
}

.published-cad-geometry { position: absolute; inset: 0; width: 100%; height: 100%; pointer-events: none; }
.published-cad-geometry .room { fill: #3675ba24; stroke: #2490d0; stroke-width: 1.5; }
.published-cad-geometry .route { fill: none; stroke: #087f75; stroke-width: 2; }
.published-cad-geometry .asset { fill: #ffc266; stroke: #8a4c08; stroke-width: 1.5; }

.plan-placeholder {
  display: grid;
  min-height: 245px;
  place-items: center;
  align-content: center;
  gap: var(--spp-gap);
  padding: 16px;
  color: var(--spp-text-muted);
  text-align: center;
}

.plan-placeholder .el-icon {
  font-size: 30px;
}

.floor-inspector {
  display: grid;
  gap: var(--spp-section-gap);
  padding: 10px;
}

.floor-inspector h3 {
  margin: 0;
  font-size: 14px;
}

.floor-properties,
.floor-selection {
  display: grid;
  gap: 6px;
  margin: 0;
}

.floor-properties > div {
  display: grid;
  grid-template-columns: 36px minmax(0, 1fr);
  gap: 6px;
}

.floor-properties dt,
.floor-selection span {
  color: var(--spp-text-muted);
}

.floor-properties dd {
  margin: 0;
  overflow-wrap: anywhere;
}

.floor-selection {
  padding-top: var(--spp-section-gap);
  border-top: 1px solid var(--spp-border-subtle);
}

.floor-selection .el-button {
  justify-self: start;
  padding-inline: 0;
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
  cursor: grab;
  touch-action: none;
  user-select: none;
}

.floor-marker:active {
  cursor: grabbing;
}

.floor-marker.selected {
  outline: 3px solid rgba(47, 111, 237, 0.35);
}

.marker-info {
  background: var(--spp-accent);
}

.marker-info .el-icon {
  font-size: 18px;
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
  color: var(--spp-text-secondary);
  font-size: var(--spp-caption-size);
}

.marker-summary span {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.legend-marker {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 24px;
  height: 24px;
  border-radius: 6px;
  background: var(--spp-accent);
  color: #ffffff;
  font-size: 12px;
  font-weight: 700;
  font-style: normal;
  box-shadow: 0 3px 8px rgba(47, 111, 237, 0.22);
}

.legend-marker .el-icon {
  font-size: 16px;
}

.legend-marker.normal-room {
  background: #24a35a;
}

.legend-marker.wiring-room {
  background: #d92d0b;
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

.info-point-topology.dtu-topology {
  grid-template-columns: minmax(220px, 1fr) 110px minmax(220px, 1fr);
  padding-bottom: 4px;
}

.dtu-topology .topology-line span:not(.topology-cross) {
  color: #64748b;
  font-size: 11px;
}

.form-hint {
  margin-left: 10px;
  color: #8492a6;
  font-size: 12px;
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
  background: #94a3b8;
}

.topology-line--matched {
  height: 4px;
  background: #22c55e;
  box-shadow: 0 0 8px rgba(34, 197, 94, 0.35);
}

.topology-line--mismatch,
.topology-line--static-invalid {
  background: #e60000;
}

.topology-line--not-connected,
.topology-line--no-static {
  height: 0;
  border-top: 3px dashed #94a3b8;
  background: transparent;
}

.topology-line--unknown {
  height: 0;
  border-top: 3px dashed #eab308;
  background: transparent;
}

.topology-line-label {
  position: absolute;
  left: 50%;
  top: -22px;
  transform: translateX(-50%);
  color: #64748b;
  font-size: 11px;
  white-space: nowrap;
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
