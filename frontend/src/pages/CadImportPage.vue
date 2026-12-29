
<script setup lang="ts">
import DrawingScaleTools from '../components/DrawingScaleTools.vue';
import type { Calibration, DrawingScale } from '../utils/drawingScale';
import MenuLink from '../components/MenuLink.vue';
import { cadDiagnosis } from '../utils/cadDiagnosis';
import CadCandidateList from '../components/CadCandidateList.vue';
import TypeIcon from "../icons/TypeIcon.vue"
import { useBasicData } from '../composables/useBasicData';
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue';
import { useRouter, onBeforeRouteLeave } from 'vue-router';
import { ElMessage, ElMessageBox, type UploadFile, type UploadFiles } from 'element-plus';
import http from '../api/http';
import CadAssistanceDialog from "../components/CadAssistanceDialog.vue";
import CadBatchDeleteDialog from "../components/CadBatchDeleteDialog.vue";
import CadDrawingViewer from '../components/CadDrawingViewer.vue';
import CadRecognitionAssets from '../components/CadRecognitionAssets.vue';
import CadRecognitionTemplates from '../components/CadRecognitionTemplates.vue';
import CadRecognitionReport from '../components/CadRecognitionReport.vue';
import { compositeCadDrawing } from '../utils/cadGeometryView';
import { deletionImpact, eligibleForAssignment, groupByReason, isWithdrawn, pointInRings, type ReasonGroup } from '../utils/cadReview';
import type {
  CadAsset, CadAssistanceItem, CadAssistanceOperation, CadAssistanceResult, CadBatchDeletePlan, CadBounds, CadDecision, CadDiffChoice, CadEvidence,
  CadGeometryResult, CadLayer, CadPosition,
  CadProgress, CadRegistration, CadRoomGeometry, CadRun, CadShape, CadTemplate, CadUnknownGroup
} from '../types/cadRecognition';
import { canView } from '../utils/menuAccess';
import { useAuthStore } from '../stores/auth';
import { readApiErrorMessage } from '../utils/apiError';

interface Building { id: number; code: string; name: string }
interface FloorOption {
  mapId?: number; mapUrl?: string; mapVersion?: number; roomCount?: number; pointCount?: number; rackCount?: number;
  id: number; buildingId: number; name: string; floorNo: number }
interface RoomOption { id: number; floorId: number; code: string; name: string; candidateRoomType: string }
interface CadSheet {
  scale?: DrawingScale;
  bounds: { minX: number; minY: number; maxX: number; maxY: number };
  sheetKey: string; layout?: string; hasGeometry?: boolean; planSheet?: boolean; registration?: CadRegistration;
  id: number; sheetTitle: string; floorLabel: string; professionalType: string; previewIssue?: string; previewUrl?: string;
  selected: boolean; primaryFloorPlan: boolean; entityCount: number; confidence: number;
}
interface RoomCandidate {
  confidenceLevel?: string; evidence?: CadEvidence;
  measurementWarning?: string; id: number; sourceText: string; proposedCode: string; proposedName: string; proposedRoomType: string; proposedClassification?: string;
  action: string; targetRoomId?: number; selected: boolean; confidence: number; issueMessage?: string;
  xPercent?: number; yPercent?: number; sourceSheetId?: number; coordinateSheetId?: number; confirmed: boolean;
}
interface PointCandidate {
  confidenceLevel?: string; evidence?: CadEvidence;
  id: number; cadLocalId: string; floorAdjustedCode?: string; proposedCode: string; serviceType: string; roomCandidateId?: number;
  action: string; selected: boolean; confidence: number; issueMessage?: string;
  xPercent?: number; yPercent?: number; sourceSheetId?: number; coordinateSheetId?: number; confirmed: boolean; mergedIntoId?: number;
}
interface FloorCandidate {
  publishedFloorId?: number;
  floorVersion?: string;
  mapPolicy?: 'KEEP' | 'UPDATE';
  mapPlan?: { policy?: 'KEEP' | 'UPDATE'; aligned: boolean; positioned: boolean; issue?: string };
  mappingConflict?: boolean; mappingAcknowledged?: boolean; floorKey?: string;
  id: number; detectedLabel: string; proposedName: string; proposedFloorNo?: number; action: string;
  targetFloorId?: number; primarySheetId?: number; selected: boolean; confidence: number; issueMessage?: string;
  rooms: RoomCandidate[]; points: PointCandidate[];
}
type FloorReview = Pick<FloorCandidate, 'action' | 'proposedName' | 'proposedFloorNo' | 'targetFloorId' | 'primarySheetId' | 'mapPolicy'>;
interface CadJob {
  earlyReview?: boolean;
  existingPointCodes?: string[];
  reviewVersion: number;
  existingFloors: FloorOption[]; existingRooms: RoomOption[];
  floorCapacity: { configured: number; existing: number; creating: number; required: number };
  id: number; jobNo: string; buildingId: number; buildingName: string; originalFileName: string;
  fileSize: number; status: string; progress: number; errorMessage?: string; createdAt: string;
  layers?: CadLayer[]; sheets?: CadSheet[]; floors?: FloorCandidate[]; summary?: Record<string, unknown>;
}
interface RecognitionRule { id: number; buildingId: number; sourcePattern: string; serviceType: string; enabled: boolean }

const router = useRouter();
const auth = useAuthStore();
const canOperate = computed(() => ['SUPER_ADMIN', 'ADMIN'].includes(String(auth.user?.role || '').toUpperCase()));
const buildings = ref<Building[]>([]);
const jobs = ref<CadJob[]>([]);
const selectedBuildingId = ref<number>();
const floorNumbers = ref('');
const pointsOnly = ref(false);
const stagedDrawing = ref('');
function closeStaged() {
  if (stagedDrawing.value) URL.revokeObjectURL(stagedDrawing.value);
  stagedDrawing.value = '';
}
onBeforeUnmount(closeStaged);
async function viewStaged(index: number) {
  const job = detail.value?.id, token = jobProgress.value?.parseToken;
  if (!job || !token) return;
  try {
    const { data } = await http.get<Blob>(`/cad/imports/${job}/progress/${index}`, { params: { parseToken: token }, responseType: 'blob' });
    if (detail.value?.id !== job || token !== jobProgress.value?.parseToken) return;
    closeStaged();
    stagedDrawing.value = URL.createObjectURL(new Blob([data], { type: 'image/svg+xml' }));
  } catch { ElMessage.error('图框暂不可用，请刷新进度后重试'); }
}
const uploadFiles = ref<UploadFiles>([]);
const uploading = ref(false);
const loading = ref(false);
const retrying = ref(false);
const ruleDialog = ref(false);
const ruleSaving = ref(false);
const recognitionRules = ref<RecognitionRule[]>([]);
const editingRuleId = ref<number>();
const ruleForm = ref({ sourcePattern: '', serviceType: 'DATA', enabled: true });
const saving = ref(false);
const publishing = ref(false);
const detail = ref<CadJob>();
const activeFloorId = ref<number>();
const selectedSheetId = ref<number>();
let pollTimer: number | undefined;
const savedPayload = ref('');
const dirty = computed(() => !!detail.value && JSON.stringify(buildReviewPayload()) !== savedPayload.value);
const earlyReview = computed(() => !!detail.value?.earlyReview);
const editable = computed(() => canOperate.value && !currentFloor.value?.publishedFloorId && (earlyReview.value || ['NEEDS_REVIEW', 'READY_TO_PUBLISH'].includes(detail.value?.status || '')));
const floorReviewOpen = ref(false);
const floorReview = ref<FloorReview>();
const floorReviewTarget = computed(() => floorsForBuilding().find(floor => floor.id === floorReview.value?.targetFloorId));
const floorReviewSheets = computed(() => currentFloor.value
  ? sheetsForFloor(currentFloor.value).filter(sheet => sheet.selected && sheet.planSheet !== false)
  : []);
const floorReviewIssue = computed(() => {
  const draft = floorReview.value;
  if (!draft || draft.action === 'SKIP') return '';
  if (draft.action === 'MATCH' && !floorReviewTarget.value) return '请选择已有楼层';
  if (draft.action === 'CREATE') {
    if (!draft.proposedName.trim()) return '请输入楼层名称';
    if (!Number.isInteger(draft.proposedFloorNo) || draft.proposedFloorNo === 0) return '请输入非零整数楼层号';
    if (!earlyReview.value && floorsForBuilding().some(floor => floor.floorNo === draft.proposedFloorNo)) return '该楼层号已存在，请选择“关联已有楼层”';
    if (detail.value?.floors?.some(floor => floor.id !== currentFloor.value?.id && floor.selected && floor.action === 'CREATE'
        && floor.proposedFloorNo === draft.proposedFloorNo)) return '该楼层号已用于本任务的另一楼层';
  }
  if (!floorReviewSheets.value.some(sheet => sheet.id === draft.primarySheetId)) return '请选择已启用的主户型图';
  return '';
});
const selectedCandidateKey = ref('');
const focusRevision = ref(0);
const candidateFilter = ref('ALL');
const detailsCollapsed = ref(false);
const duplicateCodes = computed(() => {
  const seen = new Set<string>(), duplicates = new Set<string>();
  for (const floor of detail.value?.floors || []) {
    if (isWithdrawn(floor)) continue;
    for (const point of floor.points) {
      if (!eligibleForAssignment(point) || !point.proposedCode) continue;
      if (seen.has(point.proposedCode)) duplicates.add(point.proposedCode);
      seen.add(point.proposedCode);
    }
  }
  return duplicates;
});
function anchorReview(point: PointCandidate) {
  return !point.confirmed && ['CHECK_ANCHOR', 'REVIEW_ANCHOR'].includes(String(point.evidence?.evidence?.room));
}
const existingPointCodes = computed(() => new Set(detail.value?.existingPointCodes || []));
const filteredPoints = computed(() => visiblePoints.value.filter(p => {
  switch (candidateFilter.value) {
    case 'ANCHOR': return anchorReview(p);
    case 'UNCONFIRMED': return !p.confirmed;
    case 'ROOM': return !p.roomCandidateId;
    case 'COORDINATE': return p.coordinateSheetId !== currentFloor.value?.primarySheetId;
    case 'DUPLICATE': return duplicateCodes.value.has(p.proposedCode);
    case 'EXISTING': return existingPointCodes.value.has(p.proposedCode);
    default: return true;
  }
}));
const BATCH_LIMIT = 500;
const showSkipped = ref(false);
// Withdrawn candidates stay in the review but are hidden once the withdrawal has been saved,
// so an unsaved change never makes a row disappear under the reviewer's hand.
function withdrawnKeys(payload: string) {
  try {
    const saved = JSON.parse(payload);
    const rows = (kind: string) => (saved[kind] as { id: number; selected: boolean; action: string }[] ?? [])
      .filter(row => !row.selected || row.action === 'SKIP').map(row => `${kind}:${row.id}`);
    return new Set([...rows('rooms'), ...rows('points')]);
  } catch {
    return new Set<string>();
  }
}
const savedWithdrawn = computed(() => withdrawnKeys(savedPayload.value));
const withdrawnRecently = (kind: string, row: RoomCandidate | PointCandidate) => !currentFloor.value?.publishedFloorId && isWithdrawn(row) && !savedWithdrawn.value.has(`${kind}:${row.id}`);
const showDiagnostics = ref(false);
const visibleRooms = computed(() => (currentFloor.value?.rooms || []).filter(row => showSkipped.value || (showDiagnostics.value && unlabelled(row)) || !isWithdrawn(row) || withdrawnRecently('rooms', row)));
const visiblePoints = computed(() => (currentFloor.value?.points || []).filter(row => showSkipped.value || !isWithdrawn(row) || withdrawnRecently('points', row)));
const withdrawnRooms = computed(() => (currentFloor.value?.rooms || []).filter(isWithdrawn).length);
const withdrawnPoints = computed(() => (currentFloor.value?.points || []).filter(isWithdrawn).length);

const advancedTools = ref(false);
const activeRoom = computed(() => currentFloor.value?.rooms.find(row => 'R' + row.id === selectedCandidateKey.value));
const roomPoints = computed(() => activeRoom.value ? activePoints.value.filter(p => p.roomCandidateId === activeRoom.value!.id) : []);
const unlabelled = (r: RoomCandidate) => r.proposedName === '待命名空间' && r.action === 'CREATE';
const showRoom = (r: RoomCandidate) => (!assignmentRoom.value || assignmentRoom.value.id === r.id) && (showSkipped.value || !isWithdrawn(r) || (showDiagnostics.value && unlabelled(r))) &&
  (!unlabelled(r) || showDiagnostics.value || selectedCandidateKey.value === 'R' + r.id || highlighted.value?.has('R' + r.id));
const numbering = ref({ prefix: '', start: 1, direction: 'X' });
const numberOpen = ref(false);
const pendingIssues = computed(() => {
  const floor = currentFloor.value;
  if (!floor) return [];
  const rooms = floor.rooms.filter(r => !isWithdrawn(r));
  const points = floor.points.filter(p => !isWithdrawn(p));
  return [
    { name: '未命名空间', kind: 'R', rows: rooms.filter(unlabelled) },
    { name: '仅有房名', kind: 'R', rows: rooms.filter(r => !r.confirmed && r.evidence?.evidence?.boundary === 'LABEL_ONLY') },
    { name: '未配准点位', kind: 'P', rows: points.filter(p => p.coordinateSheetId !== floor.primarySheetId) },
    { name: '未分配房间', kind: 'P', rows: points.filter(p => !p.roomCandidateId) },
    { name: '缺少系统 ID', kind: 'P', rows: points.filter(p => !p.proposedCode) },
    { name: '台账 ID 已存在', kind: 'P', rows: points.filter(p => existingPointCodes.value.has(p.proposedCode)) },
    { name: '重复编号', kind: 'P', rows: points.filter(p => duplicateCodes.value.has(p.proposedCode)) },
    { name: '房名归属待核对', kind: 'P', rows: points.filter(anchorReview) },
    { name: '仅有编号文字', kind: 'P', rows: points.filter(p => !p.confirmed && p.evidence?.evidence?.identifier === 'LABEL_ONLY') }
  ].filter(group => group.rows.length).sort((a,b) => b.rows.length - a.rows.length);
});
function areaText(room: RoomCandidate) {
  const note = room.evidence?.evidence?.areaAnnotation;
  return note ? (note.explicit ? '面积标注 ' : '疑似面积 ') + note.text : '';
}

const markers = computed(() => {
  const current = [
    ...(visibleFeatures.value.includes('room') ? visibleRooms.value.filter(showRoom) : []).map(r => ({ key: `R${r.id}`, x: r.xPercent, y: r.yPercent, label: visibleFeatures.value.includes('area') && areaText(r) ? r.proposedName + '\n' + areaText(r) : r.proposedName, confirmed: r.confirmed, sheet: r.coordinateSheetId })),
    ...(visibleFeatures.value.includes('point') ? visiblePoints.value : []).map(p => ({ textOnly: p.evidence?.evidence?.identifier === 'LABEL_ONLY', key: `P${p.id}`, serviceType:p.serviceType, x: p.xPercent, y: p.yPercent, label: p.cadLocalId || p.proposedCode || '待编号信息点', confirmed: p.confirmed, sheet: p.coordinateSheetId })),
    ...(visibleFeatures.value.includes('asset') ? assets.value.filter(row => row.kind !== 'ROUTE') : []).map(row => ({
      key: assetKey(row), x: row.xPercent ?? row.position?.[0], y: row.yPercent ?? row.position?.[1],
      label: row.label || row.category || row.kind, confirmed: !!row.decision, sheet: selectedSheetId.value
    })),
  ].filter(m => m.sheet === selectedSheetId.value && m.x != null && m.y != null)
    .map(m => ({ ...m, x: Number(m.x), y: Number(m.y), highlight: highlighted.value?.has(m.key) ?? false }));
  if (focusPoint.value?.key === selectedCandidateKey.value) current.push({ ...focusPoint.value, confirmed: false, sheet: selectedSheetId.value, highlight: false });
  return current;
});
const picked = ref({ x: 50, y: 50 });
const moving = ref(false);
type AnchorSide = 'source' | 'target';
const pendingAnchor = ref<{ index: number; side: AnchorSide }>();
function pickPosition(x: number, y: number) {
  picked.value = { x, y };
  if (adding.value) { adding.value = ''; supplement.value = true; return; }
  if (pendingAnchor.value) {
    const { index, side } = pendingAnchor.value;
    const anchor = anchors.value[index];
    if (anchor) {
      if (side === 'source') { anchor.sourceX = x; anchor.sourceY = y; }
      else { anchor.targetX = x; anchor.targetY = y; }
    }
    pendingAnchor.value = undefined;
    registering.value = true;
    return;
  }
  if (!editable.value || !moving.value) return;
  const key = selectedCandidateKey.value;
  const row = key.startsWith('R') ? currentFloor.value?.rooms.find(r => `R${r.id}` === key) : currentFloor.value?.points.find(p => `P${p.id}` === key);
  if (row) {
    row.xPercent = x;
    row.yPercent = y;
    row.coordinateSheetId = selectedSheetId.value;
    row.confirmed = false;
    if (key.startsWith('R')) invalidateRoomPoints(row.id);
    moving.value = false;
  }
}
function locate(kind: string, row: RoomCandidate | PointCandidate) {
  detailsCollapsed.value = false;
  revealFeature(kind);
  side.value = kind;
  showSkipped.value = isWithdrawn(row);
  if (kind === 'P' && !filteredPoints.value.some(p => p.id === row.id)) candidateFilter.value = 'ALL';
  selectedSheetId.value = row.coordinateSheetId || currentFloor.value?.primarySheetId;
  selectedCandidateKey.value = kind + row.id;
  focusRevision.value++;
}
const supplement = ref(false);
const addition = ref({ kind: 'ROOM', code: '', name: '' });
const deleting = ref(false);
const skipping = ref(false);
const deleteBusy = computed(() => deleting.value || skipping.value || saving.value || retrying.value || publishing.value || toolLoading.value || assisting.value);
const selectedRoomIds = ref<number[]>([]);

const deletePlan = ref<CadBatchDeletePlan>();
const deleteOpen = ref(false);
const highlighted = computed(() => assistanceOpen.value && assistance.value
  ? new Set(assistance.value.changes.filter(item => item.kind !== 'FLOOR').map(item => `${item.kind === 'ROOM' ? 'R' : 'P'}${item.id}`))
  : new Set([...(assignmentRoom.value ? [] : roomPoints.value.map(p => "P" + p.id)), ...selectedPointIds.value.map(id => "P" + id), ...selectedRoomIds.value.map(id => "R" + id)]));
function clearRoomSelection() { selectedRoomIds.value = []; }
function resetCandidateSelection() {
  clearPointSelection(); clearRoomSelection(); batchRoomId.value = undefined;
  selectedCandidateKey.value = ''; focusPoint.value = undefined; interaction.value = undefined; moving.value = false;
}
function selectedRooms() { return (currentFloor.value?.rooms || []).filter(row => selectedRoomIds.value.includes(row.id)); }
function selectedPoints() { return (currentFloor.value?.points || []).filter(row => selectedPointIds.value.includes(row.id)); }
const assignableSelection = computed(() => selectedPoints().filter(eligibleForAssignment).map(row => row.id));

async function deleteCandidate(kind: 'ROOM' | 'POINT', row: RoomCandidate | PointCandidate) {
  const job = detail.value;
  if (!job || !editable.value || deleteBusy.value) return;
  if (dirty.value) {
    ElMessage.warning('请先保存复核修改，再删除候选');
    return;
  }
  const room = kind === 'ROOM';
  const label = 'proposedName' in row ? row.proposedName : row.proposedCode || row.cadLocalId || '待编号';
  const type = room ? '房间' : '信息点';
  const affected = (job.floors || []).flatMap(floor => floor.points)
    .filter(point => (room ? point.roomCandidateId : point.mergedIntoId) === row.id).length;
  const impact = !affected ? '' : room
    ? `关联的 ${affected} 个信息点将保留，清除房间归属和确认状态。`
    : `合并到此点的 ${affected} 个来源点将解除合并，恢复为待复核的新建候选。`;
  try {
    await ElMessageBox.confirm(`确定删除${type}候选“${label}”（#${row.id}）？${impact}永久删除立即生效且无法撤销，不影响正式资产和原图。`,
      `删除${type}候选`, { type: 'warning', confirmButtonText: '确认删除', cancelButtonText: '取消', confirmButtonClass: 'el-button--danger' });
  } catch { return; }
  if (detail.value !== job || dirty.value || deleteBusy.value || !editable.value) return;
  deleting.value = true;
  try {
    const { data } = await http.delete<CadJob>(`/cad/imports/${job.id}/candidates/${kind}/${row.id}`, {
      params: { reviewVersion: job.reviewVersion }
    });
    if (detail.value !== job) return;
    useJob(data);
    resetCandidateSelection();
    ElMessage.success(`已删除${type}候选。${impact}`);
    await loadJobs().catch(() => ElMessage.warning('删除已生效，任务列表刷新失败，请重新加载'));
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, `${type}候选删除失败`));
  } finally {
    deleting.value = false;
  }
}

function selectRows(kind: 'ROOM' | 'POINT', rows: (RoomCandidate | PointCandidate)[]) {
  (kind === 'ROOM' ? selectedRoomIds : selectedPointIds).value = rows.map(r => r.id);
}

async function previewBatchDelete() {
  const job = detail.value;
  if (!job || !editable.value || deleteBusy.value || !selectedRoomIds.value.length && !selectedPointIds.value.length) return;
  if (dirty.value) {
    ElMessage.warning('请先保存复核修改，再删除候选');
    return;
  }
  if (selectedRoomIds.value.length + selectedPointIds.value.length > BATCH_LIMIT) {
    ElMessage.warning(`单次最多删除 ${BATCH_LIMIT} 项，请分批处理`);
    return;
  }
  deleting.value = true;
  try {
    const { data } = await http.post<CadBatchDeletePlan>(`/cad/imports/${job.id}/candidates/batch-delete/preview`, {
      reviewVersion: job.reviewVersion,
      items: [...selectedRooms().map(row => ({ kind: 'ROOM' as const, id: row.id })), ...selectedPoints().map(row => ({ kind: 'POINT' as const, id: row.id }))]
    });
    if (detail.value !== job) return;
    deletePlan.value = data;
    deleteOpen.value = true;
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, '批量删除预览失败'));
  } finally {
    deleting.value = false;
  }
}

async function confirmBatchDelete() {
  const plan = deletePlan.value, job = detail.value;
  if (!plan || !job || !editable.value || deleteBusy.value || !plan.deletable.length) return;
  if (dirty.value || job.reviewVersion !== plan.reviewVersion) {
    deleteOpen.value = false;
    ElMessage.warning('复核草稿或版本已变化，请重新预览后删除');
    return;
  }
  const impact = deletionImpact(plan);
  deleting.value = true;
  try {
    const { data } = await http.post<{ job: CadJob; deleted: number; blocked: CadBatchDeletePlan['blocked'] }>(`/cad/imports/${job.id}/candidates/batch-delete`, {
      reviewVersion: plan.reviewVersion, items: plan.deletable.map(row => ({ kind: row.kind, id: row.id }))
    });
    if (detail.value !== job) return;
    deleteOpen.value = false;
    useJob(data.job);
    resetCandidateSelection();
    // Only removable candidates were sent, so anything kept back is what the preview already reported.
    const kept = plan.blocked.length;
    ElMessage.success(`已删除 ${data.deleted} 项候选。${kept ? `${kept} 项保留未删。` : ''}${impact ? `${impact}。` : ''}`);
    await loadJobs().catch(() => ElMessage.warning('删除已生效，任务列表刷新失败，请重新加载'));
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, '批量删除失败'));
  } finally {
    deleting.value = false;
  }
}

const side = ref('R');
const adding = ref('');
const assignmentRoom = computed(() => currentFloor.value?.rooms.find(r => r.id === batchRoomId.value));
const activePoints = computed(() => currentFloor.value?.points.filter(eligibleForAssignment) || []);
const roomCounts = computed(() => {
  const counts = new Map<number, number>();
  for (const p of activePoints.value) if (p.roomCandidateId) counts.set(p.roomCandidateId, (counts.get(p.roomCandidateId) || 0) + 1);
  return counts;
});
function floorState(f: FloorCandidate) {
  if (f.publishedFloorId) return '已更新台账';
  if (isWithdrawn(f)) return '跳过';
  const rows = [...f.rooms, ...f.points].filter(r => !isWithdrawn(r));
  if (!f.proposedFloorNo || !f.primarySheetId || f.mappingConflict && !f.mappingAcknowledged) return '核对楼层';
  if (!rows.some(r => r.confirmed)) return '仅底图';
  return rows.length && rows.every(r => r.confirmed) ? '已确认' : '部分确认';
}
function beginAdd(kind: string) {
  if (!currentFloor.value?.primarySheetId) return;
  selectedSheetId.value = currentFloor.value.primarySheetId;
  interaction.value = undefined;
  moving.value = false;
  revealFeature(kind);
  adding.value = kind;
  addition.value = { kind, name: '', code: '' };
}
function selectMarker(key: string) {
  if (assignmentRoom.value) {
    if (assisting.value || saving.value) return;
    detailsCollapsed.value = false;
    const point = activePoints.value.find(p => 'P' + p.id === key);
    if (!point) return;
    if (!assignmentPoints.value.some(p => p.id === point.id)) assignmentFilter.value = 'all';
    selectedCandidateKey.value = key;
    focusRevision.value++;
    const ids = selectedPointIds.value;
    selectedPointIds.value = ids.includes(point.id) ? ids.filter(id => id !== point.id) : [...ids, point.id];
    return;
  }
  const rows = key.startsWith('R') ? currentFloor.value?.rooms : currentFloor.value?.points;
  const row = rows?.find(item => key === key[0] + item.id);
  if (row && /^[RP]\d+$/.test(key)) locate(key[0], row);
  else selectedCandidateKey.value = key;
}
function startAssignment(room: RoomCandidate) {
  resetCandidateSelection();
  showSkipped.value = false;
  candidateFilter.value = 'ALL';
  batchRoomId.value = room.id;
  assignmentFilter.value = activePoints.value.some(p => !p.roomCandidateId) ? 'free' : 'all';
  locate('R', room);
}
async function detachPoints() {
  const owner = assignmentRoom.value;
  const points = selectedPoints();
  if (!owner || !points.length || points.some(p => p.roomCandidateId !== owner.id)) return;
  try {
    await ElMessageBox.confirm(points.map(p => p.proposedCode || p.cadLocalId).join('、'),
      '解除与「' + owner.proposedName + '」的归属，保留点位？',
      { confirmButtonText: '解除并保存', cancelButtonText: '取消', customClass: 'cad-risk-list' });
  } catch { return; }
  if (assignmentRoom.value !== owner) return;
  const ids = new Set(points.map(p => p.id));
  await saveReview('已解除 ' + ids.size + ' 个点位的归属', undefined, draft => {
    for (const point of draft.points) {
      if (ids.has(point.id)) Object.assign(point, { roomCandidateId: null, confirmed: false });
    }
  });
}
type Confirmation = { floorId: number; roomCandidateId?: number; rooms: number[]; points: number[] };
async function confirmRows(rooms: RoomCandidate[], points: PointCandidate[]) {
  const floor = currentFloor.value;
  if (!floor || deleteBusy.value || !editable.value) return;
  const rows = [...rooms, ...points].filter(r => !isWithdrawn(r));
  if (!rows.length) return ElMessage.info('请先选择本层纳入的候选');
  const risks = rows.flatMap(r => {
    const notes = [r.issueMessage, r.confidenceLevel === 'LOW' && '低置信度', !r.proposedCode && '缺号',
      r.coordinateSheetId !== floor.primarySheetId && '未配准', (r.xPercent == null || r.yPercent == null) && '位置缺失', 'cadLocalId' in r && !r.roomCandidateId && '未分配',
      'proposedName' in r && r.proposedName === r.sourceText && r.measurementWarning,
      'proposedName' in r && unlabelled(r) && '未命名',
      'cadLocalId' in r && existingPointCodes.value.has(r.proposedCode) && '台账 ID 已存在',
      'cadLocalId' in r && r.proposedCode && duplicateCodes.value.has(r.proposedCode) && '重复编号'
    ].filter(Boolean);
    return notes.length ? [(r.proposedCode || '#' + r.id) + ' · ' + notes.join('、')] : [];
  });
  const ids = (items: (RoomCandidate | PointCandidate)[]) => items.filter(r => !isWithdrawn(r)).map(r => r.id);
  const scope = { floorId: floor.id, rooms: ids(rooms), points: ids(points) };
  try {
    await ElMessageBox.confirm(['房间 ' + scope.rooms.length + ' 个，信息点 ' + scope.points.length + ' 个，疑点 ' + risks.length + ' 项。',
      '同时保存任务草稿，发布时仍需通过业务校验。', ...risks].join('\n'), floor.proposedName + ' · 人工确认',
      { confirmButtonText: '确认并保存', cancelButtonText: '取消', customClass: 'cad-risk-list' });
  } catch { return; }
  if (currentFloor.value === floor) await saveReview('人工确认已保存', scope);
}

async function undoConfirmation(kind: 'rooms' | 'points', rows: (RoomCandidate | PointCandidate)[]) {
  const floor = currentFloor.value;
  if (!floor || !editable.value || deleteBusy.value || !rows.length) return;
  const ids = new Set(rows.map(r => r.id));
  const linked = kind === 'rooms' ? floor.points.filter(p => p.confirmed && p.roomCandidateId && ids.has(p.roomCandidateId)) : [];
  const message = '将所选 ' + ids.size + ' 项恢复为待确认。' +
    (linked.length ? '同时取消 ' + linked.length + ' 个关联信息点的确认，保留房间归属。' : '');
  try { await ElMessageBox.confirm(message, '取消确认', { confirmButtonText: '确认并保存' }); }
  catch { return; }
  if (floor !== currentFloor.value || !editable.value || deleteBusy.value) return;
  await saveReview('已取消确认', undefined, draft => {
    for (const row of draft[kind]) if (ids.has(row.id)) row.confirmed = false;
    const points = new Set(linked.map(p => p.id));
    for (const point of draft.points) if (points.has(point.id)) point.confirmed = false;
  });
}

async function withdrawRows(rooms: RoomCandidate[], points: PointCandidate[]) {
  const floor = currentFloor.value;
  if (!floor || !editable.value || deleteBusy.value) return;
  const affected = floor.points.filter(p => rooms.some(r => r.id === p.roomCandidateId));
  const merged = floor.points.filter(p => points.some(t => t.id === p.mergedIntoId));
  if (merged.length) return ElMessage.warning('请先解除来源点合并：' + merged.map(p => p.cadLocalId).join('、'));
  const names = (items: (RoomCandidate | PointCandidate)[]) => items.map(r => r.proposedCode || '#' + r.id).join('、');
  try {
    await ElMessageBox.confirm(['删除 ' + (rooms.length + points.length) + ' 项：' + names([...rooms, ...points]),
      affected.length ? '解除归属并保留 ' + affected.length + ' 个点位：' + names(affected) : '',
      '同时保存任务草稿，可从未纳入 / 已删除列表恢复。'].filter(Boolean).join('\n'), floor.proposedName + ' · 删除候选',
      { confirmButtonText: '确认删除', cancelButtonText: '取消', customClass: 'cad-risk-list' });
  } catch { return; }
  if (floor !== currentFloor.value) return;
  await saveReview('已删除 ' + (rooms.length + points.length) + ' 项', undefined, draft => {
    for (const r of draft.rooms) if (rooms.some(row => row.id === r.id)) Object.assign(r, { action: 'SKIP', confirmed: false });
    for (const p of draft.points) {
      if (points.some(row => row.id === p.id)) Object.assign(p, { action: 'SKIP', confirmed: false });
      if (affected.some(row => row.id === p.id)) Object.assign(p, { roomCandidateId: undefined, confirmed: false });
    }
  });
}
async function restoreSelected() {
  const rooms = side.value === 'R' ? selectedRooms() : [];
  const points = side.value === 'P' ? selectedPoints() : [];
  if (points.some(p => p.mergedIntoId)) return ElMessage.warning('请先在编辑窗口解除来源点合并');
  await saveReview('已恢复 ' + (rooms.length + points.length) + ' 项为待复核的新建候选', undefined, draft => {
    for (const r of draft.rooms) if (rooms.some(row => row.id === r.id))
      Object.assign(r, { action: 'CREATE', selected: true, confirmed: false, targetRoomId: undefined });
    for (const p of draft.points) if (points.some(row => row.id === p.id))
      Object.assign(p, { action: 'CREATE', selected: true, confirmed: false });
  });
}

function ownerName(point: PointCandidate) {
  return currentFloor.value?.rooms.find(r => r.id === point.roomCandidateId)?.proposedName || '未分配';
}
watch(showSkipped, () => { clearPointSelection(); clearRoomSelection(); });
watch(activeFloorId, () => {
  resetCandidateSelection(); side.value = 'R'; showSkipped.value = false; adding.value = ''; candidateFilter.value = 'ALL';
}, { flush: 'sync' });

async function addCandidate() {
  if (!detail.value || !currentFloor.value || dirty.value) return;
  try {
    const { data } = await http.post<CadJob>(`/cad/imports/${detail.value.id}/candidates`, { ...addition.value, floorCandidateId: currentFloor.value.id, reviewVersion: detail.value.reviewVersion, xPercent: picked.value.x, yPercent: picked.value.y });
    useJob(data); supplement.value = false;
  } catch (e) { ElMessage.error(readApiErrorMessage(e, '补录失败')); }
}
const registering = ref(false);
const regionDialog = ref(false);
const regions = ref<{ title: string; layout?: string; floorNo?: number; minX: number; minY: number; maxX: number; maxY: number }[]>([]);
function editRegions() {
  regions.value = (detail.value?.sheets || []).map(s => ({ title: s.sheetTitle, layout: s.layout || "Model", floorNo: detail.value?.floors?.find(f => f.detectedLabel === s.floorLabel)?.proposedFloorNo, ...s.bounds }));
  regionDialog.value = true;
}
async function replaceRegions() {
  if (!detail.value || dirty.value) return;
  try {
    await ElMessageBox.confirm('将按完整区域清单重新识别。现有候选和复核保留，识别报告会显示本次图纸与候选差异。', '重新划分图纸', { type: 'warning' });
    const { data } = await http.post<CadJob>(`/cad/imports/${detail.value.id}/regions`, { reviewVersion: detail.value.reviewVersion, regions: regions.value });
    useJob(data); regionDialog.value = false; schedulePolling(data);
  } catch (e) { if (e !== 'cancel' && e !== 'close') ElMessage.error(readApiErrorMessage(e, '图纸划分失败')); }
}
const sourceSheetId = ref<number>();
const anchors = ref(Array.from({ length: 3 }, () => ({ sourceX: 0, sourceY: 0, targetX: 0, targetY: 0 })));
function captureAnchor(index: number, side: AnchorSide) {
  if (!currentFloor.value || !sourceSheetId.value) return;
  pendingAnchor.value = { index, side };
  selectedSheetId.value = side === 'source' ? sourceSheetId.value : currentFloor.value.primarySheetId;
  registering.value = false;
}
async function registerSheet() {
  if (!detail.value || dirty.value) return;
  try {
    const { data } = await http.post<CadJob>(`/cad/imports/${detail.value.id}/registration`, { reviewVersion: detail.value.reviewVersion, floorCandidateId: currentFloor.value?.id, sourceSheetId: sourceSheetId.value, anchors: anchors.value });
    useJob(data); registering.value = false;
    selectedSheetId.value = currentFloor.value?.primarySheetId;
    ElMessage.success('已配准到主图，请检查标记并确认');
  } catch (e) { ElMessage.error(readApiErrorMessage(e, '配准失败')); }
}
const assisting = ref(false);
const assistance = ref<CadAssistanceResult>();
const assistanceOpen = ref(false);
const assistanceSnapshot = ref('');
const selectedPointIds = ref<number[]>([]);

function clearPointSelection() { selectedPointIds.value = []; }
// Only rows of the open floor can be selected from the held-back list; other floors are counted separately.
const reasonGroups = computed<ReasonGroup[]>(() => currentFloor.value && assistance.value
  ? groupByReason(assistance.value.skipped, new Set(currentFloor.value.rooms.map(row => row.id)), new Set(currentFloor.value.points.map(row => row.id)))
  : []);
const batchRoomId = ref<number>();
const editingRoom = ref<RoomCandidate>();
const editingPoint = ref<PointCandidate>();
const roomEditorOpen = ref(false);
const pointEditorOpen = ref(false);
const capacityOpen = ref(false);
const capacitySaving = ref(false);
const requestedFloorCount = ref(1);
const issueOpen = ref<string[]>([]);
const capacity = computed(() => detail.value?.floorCapacity);
const draftCreatingFloors = computed(() => detail.value?.floors?.filter(f => !f.publishedFloorId && f.selected && f.action === 'CREATE').length || 0);
const draftRequiredFloors = computed(() => (capacity.value?.existing || 0) + draftCreatingFloors.value);
function openHelp() { window.open(router.resolve('/cad-imports/help').href, '_blank', 'noopener'); }
async function openRules() {
  if (!selectedBuildingId.value) {
    ElMessage.warning('请先选择目标楼栋');
    return;
  }
  try {
    const { data } = await http.get<RecognitionRule[]>('/cad/recognition-rules', { params: { buildingId: selectedBuildingId.value } });
    recognitionRules.value = data;
    editingRuleId.value = undefined;
    ruleForm.value = { sourcePattern: '', serviceType: 'DATA', enabled: true };
    ruleDialog.value = true;
  } catch (error) { ElMessage.error(readApiErrorMessage(error, '识别规则加载失败')); }
}
function editRule(rule: RecognitionRule) {
  editingRuleId.value = rule.id;
  ruleForm.value = { sourcePattern: rule.sourcePattern, serviceType: rule.serviceType, enabled: rule.enabled };
}
async function saveRule() {
  if (!selectedBuildingId.value || !ruleForm.value.sourcePattern.trim()) return;
  ruleSaving.value = true;
  try {
    const payload = { ...ruleForm.value, buildingId: selectedBuildingId.value };
    if (editingRuleId.value) await http.put(`/cad/recognition-rules/${editingRuleId.value}`, payload);
    else await http.post('/cad/recognition-rules', payload);
    const { data } = await http.get<RecognitionRule[]>('/cad/recognition-rules', { params: { buildingId: selectedBuildingId.value } });
    recognitionRules.value = data;
    editingRuleId.value = undefined;
    ruleForm.value = { sourcePattern: '', serviceType: 'DATA', enabled: true };
    ElMessage.success('识别规则已保存；已有任务需点击“按当前规则重新识别”才会生效');
  } catch (error) { ElMessage.error(readApiErrorMessage(error, '识别规则保存失败')); }
  finally { ruleSaving.value = false; }
}
async function deleteRule(rule: RecognitionRule) {
  try {
    await ElMessageBox.confirm(`删除规则 ${rule.sourcePattern}？`, '删除识别规则', { type: 'warning' });
    await http.delete(`/cad/recognition-rules/${rule.id}`);
    recognitionRules.value = recognitionRules.value.filter(item => item.id !== rule.id);
  } catch (error) { if (error !== 'cancel' && error !== 'close') ElMessage.error(readApiErrorMessage(error, '识别规则删除失败')); }
}
function invalidateRoomPoints(id: number) {
  currentFloor.value?.points.filter(p => p.roomCandidateId === id).forEach(p => { p.confirmed = false; });
}
function roomChanged() {
  if (!editingRoom.value) return;
  editingRoom.value.confirmed = false;
  invalidateRoomPoints(editingRoom.value.id);
}
function editRoom(row: RoomCandidate) { editingRoom.value = row; roomEditorOpen.value = true; }
function editPoint(row: PointCandidate) { editingPoint.value = row; pointEditorOpen.value = true; }
function openFloorReview() {
  const floor = currentFloor.value;
  if (!editable.value || !floor) return;
  const { action, proposedName, proposedFloorNo, targetFloorId, primarySheetId } = floor;
  floorReview.value = { action, proposedName, proposedFloorNo, targetFloorId, primarySheetId, mapPolicy: floor.mapPolicy };
  floorReviewOpen.value = true;
}

function resetDraftMapPolicy() {
  const draft = floorReview.value;
  const floor = currentFloor.value;
  if (!draft || !floor) return;
  const unchanged = draft.targetFloorId === targetFloorId(floor) && draft.primarySheetId === floor.primarySheetId;
  draft.mapPolicy = unchanged ? floor.mapPolicy : 'UPDATE';
}

function defaultFloorName(number?: number) {
  if (number == null || number === 0) return '待补楼层';
  return number < 0 ? `地下${-number}层` : `${number}层`;
}

function changeDraftFloorNumber(number?: number, previous?: number) {
  const draft = floorReview.value;
  if (draft && draft.proposedName === defaultFloorName(previous)) draft.proposedName = defaultFloorName(number);
}

function applyFloorReview() {
  const floor = currentFloor.value;
  const draft = floorReview.value;
  if (!editable.value || !floor || !draft || floorReviewIssue.value) return;
  const target = draft.action === 'MATCH' ? floorReviewTarget.value : undefined;
  const targetChanged = targetFloorId(floor) !== target?.id;
  const numberChanged = floor.proposedFloorNo !== (target?.floorNo ?? draft.proposedFloorNo);
  const mainSheetChanged = floor.primarySheetId !== draft.primarySheetId;
  Object.assign(floor, {
    ...draft,
    selected: draft.action !== 'SKIP',
    mapPolicy: target?.mapId ? draft.mapPolicy : 'KEEP',
    targetFloorId: target?.id,
    proposedName: target?.name ?? (draft.proposedName.trim() || floor.proposedName),
    proposedFloorNo: target?.floorNo ?? draft.proposedFloorNo
  });
  if (mainSheetChanged) {
    selectedSheetId.value = floor.primarySheetId;
    for (const sheet of sheetsForFloor(floor)) sheet.primaryFloorPlan = sheet.id === floor.primarySheetId;
  }
  if (targetChanged || mainSheetChanged || numberChanged) {
    floor.mappingAcknowledged = false;
    if (numberChanged) floor.mappingConflict = true;
    for (const room of floor.rooms) {
      if (numberChanged || mainSheetChanged || room.action === 'MATCH') room.confirmed = false;
      if (targetChanged) {
        room.targetRoomId = undefined;
        if (room.action === 'MATCH') room.action = 'CREATE';
      }
    }
    for (const point of floor.points) {
      if (numberChanged || mainSheetChanged || floor.rooms.some(r => r.id === point.roomCandidateId && !r.confirmed)) point.confirmed = false;
    }
  }
  if (numberChanged && floor.points.length) ElMessage.info('保存草稿时将按目标楼层更新自动生成的系统 ID');
  floorReviewOpen.value = false;
}
const assignmentConflict = computed(() => {
  const result = assistance.value;
  const floor = currentFloor.value;
  if (!floor || result?.operation !== 'ASSIGN_ROOM' || result.changes.length) return;
  return result.skipped.find(item => item.kind === 'FLOOR' && item.id === floor.id && item.code === 'FLOOR_MAPPING_CONFLICT');
});

function confirmAssignmentFloor() {
  if (!assignmentConflict.value || !currentFloor.value || !editable.value || assisting.value) return;
  currentFloor.value.mappingAcknowledged = true;
  return previewAssistance('ASSIGN_ROOM');
}

async function previewAssistance(operation: CadAssistanceOperation) {
  if (!detail.value || !editable.value) return;
  assisting.value = true;
  try {
    const draft = buildReviewPayload();
    const snapshot = JSON.stringify(draft);
    const owner = assignmentRoom.value;
    const ids = assignableSelection.value;
    const floor = currentFloor.value;
    const jobId = detail.value.id;
    const { data } = await http.post<CadAssistanceResult>(`/cad/imports/${jobId}/assistance`, {
      reviewVersion: detail.value.reviewVersion, draft, operation, floorCandidateId: currentFloor.value?.id,
      pointIds: ['NUMBER_POINTS', 'ASSIGN_ROOM'].includes(operation) ? assignableSelection.value : filteredPoints.value.map(p => p.id),
      roomCandidateId: operation === 'CONFIRM_SPACE' ? activeRoom.value?.id : batchRoomId.value,
      ...(operation === 'NUMBER_POINTS' ? numbering.value : {})
    });
    if (detail.value?.id !== jobId || JSON.stringify(buildReviewPayload()) !== snapshot) {
      ElMessage.warning('预览期间草稿已变化，请重新生成建议'); return;
    }
    if (operation === 'ASSIGN_ROOM') {
      const stillSelected = () => owner && assignmentRoom.value === owner && floor === currentFloor.value &&
        JSON.stringify(ids) === JSON.stringify(assignableSelection.value) && JSON.stringify(buildReviewPayload()) === snapshot;
      if (!owner || !floor || !stillSelected() || data.reviewVersion !== draft.reviewVersion) {
        ElMessage.warning('点位或版本发生变化，请重新确认'); return;
      }
      if (!data.skipped.length) {
        const approved = new Set(data.changes.filter(c => c.kind === 'POINT' && c.values?.roomCandidateId === owner.id).map(c => c.id));
        const changed = selectedPoints().filter(p => p.roomCandidateId !== owner.id);
        if (changed.some(p => !approved.has(p.id))) { ElMessage.warning('部分点位无法分配，请重新核对'); return; }
        assistanceOpen.value = false;
        const transfers = changed.filter(p => p.roomCandidateId);
        if (transfers.length) {
          try {
            await ElMessageBox.confirm(transfers.map(p => p.proposedCode + ' · ' + ownerName(p) + ' → ' + owner.proposedName).join('\n'),
              '确认改派 ' + transfers.length + ' 个信息点？', { confirmButtonText: '确认改派', cancelButtonText: '取消', customClass: 'cad-risk-list' });
          } catch { return; }
          if (!stillSelected()) return;
        }
        await saveReview('已分配并确认 ' + ids.length + ' 个信息点', {
          floorId: floor.id, roomCandidateId: owner.id, rooms: [], points: ids
        }, payload => {
          for (const point of payload.points) if (ids.includes(point.id)) point.roomCandidateId = owner.id;
        });
        return;
      }
      if (!data.skipped.some(item => item.code === 'FLOOR_MAPPING_CONFLICT')) {
        ElMessage.warning(data.skipped.map(item => item.reason).join('；')); return;
      }
    }
    numberOpen.value = false;
    assistance.value = data; assistanceSnapshot.value = snapshot; assistanceOpen.value = true;
  } catch (e) { ElMessage.error(readApiErrorMessage(e, '生成复核建议失败')); }
  finally { assisting.value = false; }
}
async function applyAssistance(save: boolean) {
  const result = assistance.value;
  if (!result || !detail.value) return;
  if (JSON.stringify(buildReviewPayload()) !== assistanceSnapshot.value || detail.value.reviewVersion !== result.reviewVersion) {
    ElMessage.warning('草稿或复核版本已变化，请重新生成建议'); assistanceOpen.value = false; return;
  }
  for (const item of result.changes) {
    const rows: (FloorCandidate | RoomCandidate | PointCandidate)[] = item.kind === 'FLOOR' ? detail.value.floors || [] : item.kind === 'ROOM' ? detail.value.floors?.flatMap(f => f.rooms) || [] : detail.value.floors?.flatMap(f => f.points) || [];
    const row = rows?.find(r => r.id === item.id);
    if (row && item.values) Object.assign(row, item.values);
  }
  assistanceOpen.value = false;
  if (save) await saveReview(`已应用 ${result.changes.length} 项，${result.skipped.length} 项仍需处理`);
  else {
    if (assignmentRoom.value) resetCandidateSelection();
    ElMessage.success(`已应用 ${result.changes.length} 项，${result.skipped.length} 项仍需处理；请保存草稿`);
  }
}
function locateAssistance(item: CadAssistanceItem) {
  if (item.kind === 'FLOOR') return;
  for (const floor of detail.value?.floors || []) {
    const row = (item.kind === 'ROOM' ? floor.rooms : floor.points).find(candidate => candidate.id === item.id);
    if (!row) continue;
    activeFloorId.value = floor.id;
    selectedSheetId.value = row.coordinateSheetId ?? floor.primarySheetId;
    revealFeature(item.kind);
    selectedCandidateKey.value = `${item.kind === 'ROOM' ? 'R' : 'P'}${row.id}`;
    return;
  }
}
function selectReason(group: ReasonGroup) {
  if (!editable.value) return;
  selectRows('ROOM', (currentFloor.value?.rooms || []).filter(row => group.rooms.includes(row.id)));
  selectRows('POINT', (currentFloor.value?.points || []).filter(row => group.points.includes(row.id)));
  assistanceOpen.value = false;
  ElMessage.success(`已选中 ${group.rooms.length + group.points.length} 项，可在候选表下方的批量操作栏处理`);
}
/** Points already placed on the main drawing are assigned by strict containment; distance is never guessed. */
async function assignRoomPoints(room: RoomCandidate) {
  const job = detail.value, floor = currentFloor.value;
  if (!job || !floor || !editable.value || assisting.value) return;
  const primary = floor.primarySheetId;
  if (!primary) {
    ElMessage.warning('请先为当前楼层选择主户型图');
    return;
  }
  const edited = roomGeometries.value[room.id];
  let polygon = edited?.sheetId === primary ? edited.geometry : undefined;
  if (!polygon) {
    try {
      const { data } = selectedSheetId.value === primary && geometry.value ? { data: geometry.value } : await http.get<CadGeometryResult>(
        `/cad/imports/${job.id}/geometry`, { params: { sheetId: primary } });
      polygon = data.rooms.find(row => row.id === room.id && row.sheetId === primary)?.geometry;
    } catch (e) {
      ElMessage.error(readApiErrorMessage(e, '房间边界读取失败'));
      return;
    }
  }
  if (!polygon) {
    ElMessage.warning('该房间在主图上没有边界。可先绘制房间边界，或框选点位后批量分配');
    return;
  }
  const rings = polygon.coordinates;
  const inside = floor.points.filter(row => eligibleForAssignment(row) && row.coordinateSheetId === primary
    && row.xPercent != null && row.yPercent != null && pointInRings([row.xPercent, row.yPercent], rings));
  if (!inside.length) {
    ElMessage.warning('该房间边界内没有已配准到主图的可分配点位');
    return;
  }
  if (assignmentRoom.value?.id === room.id && floor === currentFloor.value)
    selectedPointIds.value = inside.map(row => row.id);
}
function openCapacity() {
  requestedFloorCount.value = Math.max(draftRequiredFloors.value, capacity.value?.configured || 1); capacityOpen.value = true;
}
async function adjustCapacity() {
  if (!detail.value || dirty.value || !capacity.value) return;
  capacitySaving.value = true;
  try {
    const { data } = await http.post<CadJob>(`/cad/imports/${detail.value.id}/floor-capacity`, {
      reviewVersion: detail.value.reviewVersion, expectedFloorCount: capacity.value.configured, floorCount: requestedFloorCount.value
    });
    useJob(data); capacityOpen.value = false;
    await loadJobs(); ElMessage.success('楼栋层数已调整');
  } catch (e) { ElMessage.error(readApiErrorMessage(e, '调整楼栋层数失败')); }
  finally { capacitySaving.value = false; }
}

const currentFloor = computed(() => detail.value?.floors?.find((floor) => floor.id === activeFloorId.value));
const reviewIssues = computed(() => (detail.value?.summary?.reviewIssues as string[]) || []);
const recognitionWarnings = computed(() => (detail.value?.summary?.recognition as { warnings?: string[] })?.warnings || []);
const selectedSheet = computed(() => detail.value?.sheets?.find((sheet) => sheet.id === selectedSheetId.value));
const statusLabels: Record<string, string> = {
  UPLOADING: '上传中', UPLOADED: '已上传', QUEUED: '排队中', PARSING: '识别中', NEEDS_REVIEW: '待复核',
  READY_TO_PUBLISH: '待发布', PUBLISHING: '发布中', PUBLISHED: '已发布', FAILED: '失败', CANCELLED: '已取消'
};
const pointCatalog = useBasicData('info-point-types');
const roomCatalog = useBasicData('room-types');
const reviewSheets = computed(() => currentFloor.value ? sheetsForFloor(currentFloor.value) : detail.value?.sheets || []);

function reviewBlocked(job?: CadJob) {
  return job?.status === 'FAILED' || job?.status === 'CANCELLED';
}

const tab = ref('tasks');
const currentReviewBlocked = computed(() => reviewBlocked(detail.value));
watch(currentReviewBlocked, blocked => {
  if (blocked) tab.value = 'tasks';
});
const panel = ref('');
watch(panel, value => { if (value && detail.value) void updateReports(detail.value.id); });
watch([tab, () => detail.value?.id], () => {
  const query = { ...router.currentRoute.value.query };
  if (detail.value) query.jobId = String(detail.value.id);
  else delete query.jobId;
  if (tab.value === 'workbench') query.view = 'review';
  else query.view = 'tasks';
  void router.replace({ query });
});
const jobProgress = ref<CadProgress>();
const runs = ref<CadRun[]>([]);
const issues = ref<{ code: string; message: string; sheetKey?: string }[]>([]);
const unknown = ref<CadUnknownGroup[]>([]);
const legends = computed(() => runs.value.find(run => !run.local && run.status === 'SUCCEEDED')?.report.legends ?? []);
const geometry = ref<CadGeometryResult>();
const layerDraft = ref<CadLayer[]>([]);
const layerCategory: Record<string, string> = {
  WALL: '墙体', DOOR: '门', WINDOW: '窗', COLUMN: '柱体', ROOM_LABEL: '房间', DATA_POINT: '数据点', VOICE_POINT: '电话点',
  AP: '无线', CAMERA: '监控', ACCESS_CONTROL: '门禁', CABINET: '机柜', CABLE_TRAY: '桥架', CONDUIT: '管线',
  ANNOTATION: '标注', LEGEND: '图例及说明', DIMENSION: '尺寸', IGNORE: '无关', UNKNOWN: '未分类', AXIS: '轴网'
};
const featureChoices = ref<Record<number, string[]>>({});
const visibleFeatures = computed<string[]>({
  get: () => assignmentRoom.value ? ['room', 'point'] : featureChoices.value[activeFloorId.value || 0] || ['room', 'asset', 'route'],
  set: next => {
    if (!activeFloorId.value || assignmentRoom.value) return;
    featureChoices.value[activeFloorId.value] = next;
    if (!next.includes('room')) clearRoomSelection();
    if (!next.includes('point')) clearPointSelection();
    if ((!next.includes('room') && selectedCandidateKey.value.startsWith('R')) ||
        (!next.includes('point') && selectedCandidateKey.value.startsWith('P'))) {
      selectedCandidateKey.value = '';
      focusPoint.value = undefined;
      moving.value = false;
      interaction.value = undefined;
    }
  }
});
function revealFeature(kind: string) {
  const feature = kind === 'R' || kind === 'ROOM' ? 'room' : 'point';
  if (!visibleFeatures.value.includes(feature)) visibleFeatures.value = [...visibleFeatures.value, feature];
}
const assignmentFilter = ref('free');
const assignmentPoints = computed(() => activePoints.value.filter(p => assignmentFilter.value === 'all' ||
  (assignmentFilter.value === 'free' ? !p.roomCandidateId : p.roomCandidateId === batchRoomId.value && !p.confirmed)));
const overlaySheets = ref<number[]>([]);
const layerFilter = ref('');
const displayLayers = computed(() => layerDraft.value.filter(row => !layerFilter.value || row.layerName.toLowerCase().includes(layerFilter.value.toLowerCase())));
const hiddenLayers = ref<string[]>([]);
const profileName = ref('');
const profiles = ref<{ id: number; name: string; version: number; buildingId?: number | null; layers: CadLayer[] }[]>([]);
const profileId = ref<number>();
const sourceDiagramUrl = ref<string>();
const backgroundVisible = ref(true);
const backgroundStrength = ref(100);
const filteredEmpty = ref(false);
const repairing = ref(false);

function restoreDrawing() {
  hiddenLayers.value = [];
  backgroundVisible.value = true;
  backgroundStrength.value = 100;
}

async function repairDrawing() {
  const job = detail.value;
  const sheet = selectedSheet.value;
  if (!job || !sheet?.previewIssue || !editable.value || earlyReview.value || pollBlocked() || repairing.value) return;
  try {
    await ElMessageBox.confirm('从原文件重新生成当前图纸的底图，仅在图框和坐标范围一致时替换。已保存的房间、点位和校准保持不变。',
      '修复底图', { confirmButtonText: '开始修复', cancelButtonText: '取消' });
    if (job !== detail.value || sheet !== selectedSheet.value || pollBlocked()) return;
    repairing.value = true;
    const { data } = await http.post<CadJob>(`/cad/imports/${job.id}/sheets/${sheet.id}/repair-preview`, null,
      { params: { reviewVersion: job.reviewVersion } });
    if (job !== detail.value) return;
    useJob(data);
    schedulePolling(data);
    ElMessage.success('已提交底图修复，完成后自动刷新');
  } catch (error) {
    if (error !== 'cancel' && error !== 'close') ElMessage.error(readApiErrorMessage(error, '未能提交底图修复'));
  } finally { repairing.value = false; }
}
const overlayOptions = computed(() => (detail.value?.sheets || []).filter(s => s.registration?.targetSheetKey === selectedSheet.value?.sheetKey));
const decisions = ref<Record<string, CadDecision>>({});
const roomGeometries = ref<Record<number, CadRoomGeometry>>({});
const assets = computed(() => geometry.value ? [
  ...geometry.value.CABINET, ...geometry.value.DEVICE, ...geometry.value.ROUTE, ...geometry.value.TOPOLOGY
] : []);
const assetKey = (row: CadAsset) => `${row.kind}-${row.id}`;
const focusPoint = ref<{ key: string; x: number; y: number; label: string }>();
const shapeLayers = computed<CadShape[]>(() => {
  const results: CadShape[] = [];
  if (visibleFeatures.value.includes('room')) {
    const source = new Map((geometry.value?.rooms || []).map(row => [row.id, row]));
    Object.values(roomGeometries.value).filter(r => r.sheetId === selectedSheetId.value).forEach(r => source.set(r.id, r));
    source.forEach(row => {
      const room = currentFloor.value?.rooms.find(r => r.id === row.id);
      if (row.geometry && room && showRoom(room)) results.push({ key: `R${row.id}`, geometry: row.geometry, kind: 'room',
        uncertain: unlabelled(room), wiring: room.proposedRoomType === 'WIRING' });
     });
  }
  if (visibleFeatures.value.includes('route')) {
    (geometry.value?.ROUTE || []).forEach(row => { if (row.geometry) results.push({ key: assetKey(row), geometry: row.geometry, kind: 'route' }); });
  }
  return results;
});
const interaction = ref<'box' | 'draw-room' | 'edit-room' | 'move-marker'>();
const boxPurpose = ref<'region' | 'template' | 'select'>('region');
const drawnBox = ref<CadBounds>();
const localDialog = ref(false);
const localLayers = ref<string[]>([]);
const templateSelection = ref<Partial<CadTemplate>>();
const templateSelectionRevision = ref(0);
const publishPreviewOpen = ref(false);
const publishingFloor = ref<number>();
const checkingFloor = ref(false);
const hasPublished = computed(() => detail.value?.floors?.some(f => f.publishedFloorId));
const nextPending = computed(() => detail.value?.floors?.find(f => !f.publishedFloorId && !isWithdrawn(f) && f.id !== activeFloorId.value));
const publishFloors = computed(() => detail.value?.floors?.filter(f => f.id === publishingFloor.value));
const publishPlan = ref<Record<string, { action: string; count: number }[]>>({});
const switchSetup = ref<{ id: number; label: string; version: string; community: string; ipAddress: string }[]>([]);
const reportLoading = ref(false);
const toolLoading = ref(false);
const navError = ref('');
const selectedEvidence = computed(() => {
  const key = selectedCandidateKey.value;
  if (/^R\d+$/.test(key)) return currentFloor.value?.rooms.find(row => `R${row.id}` === key);
  if (/^P\d+$/.test(key)) return currentFloor.value?.points.find(row => `P${row.id}` === key);
  return undefined;
});

async function updateProgress(id: number) {
  const response = await http.get<CadProgress>(`/cad/imports/${id}/progress`);
  if (detail.value?.id === id) jobProgress.value = response.data;
}

async function updateReports(id: number) {
  reportLoading.value = true;
  try {
    const [report, warnings, groups] = await Promise.all([
      http.get<{ runs: CadRun[] }>(`/cad/imports/${id}/report`),
      http.get<typeof issues.value>(`/cad/imports/${id}/issues`),
      http.get<CadUnknownGroup[]>(`/cad/imports/${id}/unknown-symbols`),
    ]);
    if (detail.value?.id !== id) return;
    runs.value = report.data.runs;
    issues.value = warnings.data;
    unknown.value = groups.data;
  } catch (error) { if (detail.value?.id === id) navError.value = readApiErrorMessage(error, '识别报告读取失败'); }
  finally { reportLoading.value = false; }
}

async function updateGeometry() {
  const job = detail.value?.id, sheet = selectedSheet.value, version = detail.value?.reviewVersion;
  geometry.value = undefined;
  if (!job || !sheet?.hasGeometry) return;
  try {
    const { data } = await http.get<CadGeometryResult>(`/cad/imports/${job}/geometry`, { params: { sheetId: sheet.id } });
    if (detail.value?.id === job && detail.value?.reviewVersion === version && selectedSheetId.value === sheet.id) geometry.value = data;
  } catch (error) {
    if (detail.value?.id === job && detail.value?.reviewVersion === version && selectedSheetId.value === sheet.id) navError.value = readApiErrorMessage(error, '几何图层读取失败');
  }
}

function useJob(data: CadJob, resetLayers = false) {
  for (const f of data.floors || []) f.mapPolicy = f.mapPlan?.policy || 'KEEP';
  detail.value = data;
  decisions.value = {};
  roomGeometries.value = {};
  if (resetLayers) {
    backgroundVisible.value = true;
    backgroundStrength.value = 100;
    layerDraft.value = (data.layers || []).map(row => ({ ...row }));
    hiddenLayers.value = layerDraft.value.filter(row => !row.visible).map(row => row.layerName);
  }
  savedPayload.value = JSON.stringify(buildReviewPayload());
  if (canOperate.value) {
    for (const floor of data.floors || []) for (const point of floor.points) {
      if (point.floorAdjustedCode) point.proposedCode = point.floorAdjustedCode;
    }
  }
}

function locateSheet(key: string, objectKey?: string) {
  if (currentReviewBlocked.value) return;
  const sheet = detail.value?.sheets?.find(row => row.sheetKey === key);
  if (!sheet) return;
  activeFloorId.value = detail.value?.floors?.find(row => row.detectedLabel === sheet.floorLabel)?.id;
  selectedSheetId.value = sheet.id;
  panel.value = ''; tab.value = 'workbench';
  if (!objectKey) return;
  const item = unknown.value.flatMap(group => group.members).find(member => member.key === objectKey)
    || legends.value.find(legend => legend.key === objectKey);
  if (item && typeof item.xPercent === 'number' && typeof item.yPercent === 'number') {
    focusPoint.value = { key: objectKey, x: item.xPercent, y: item.yPercent, label: '符号证据' };
    selectedCandidateKey.value = objectKey;
  }
}

function startBox(kind: 'R' | 'P') {
  if (!editable.value) return;
  if (!assignmentRoom.value) side.value = kind;
  revealFeature(kind);
  moving.value = false;
  adding.value = '';
  chooseBox('select');
}
function cancelBox(event: KeyboardEvent) {
  if (event.key === 'Escape' && interaction.value === 'box') interaction.value = undefined;
}
onMounted(() => window.addEventListener('keydown', cancelBox));
onBeforeUnmount(() => window.removeEventListener('keydown', cancelBox));
watch(side, () => { if (interaction.value === 'box') interaction.value = undefined; });

function chooseBox(purpose: typeof boxPurpose.value) {
  boxPurpose.value = purpose;
  interaction.value = 'box';
}

async function handleBox(bounds: CadBounds) {
  interaction.value = undefined;
  drawnBox.value = bounds;
  const contains = (x: number, y: number) => x >= bounds[0] && x <= bounds[2] && y >= bounds[1] && y <= bounds[3];
  if (boxPurpose.value === 'select') {
    detailsCollapsed.value = false;
    // The box selects rooms as well as points; only candidates placed on the displayed drawing can be selected.
    const placed = (row: RoomCandidate | PointCandidate) => row.coordinateSheetId === selectedSheetId.value
      && row.xPercent != null && row.yPercent != null && contains(row.xPercent, row.yPercent);
    if (!assignmentRoom.value && visibleFeatures.value.includes('room') &&
        (side.value === 'R' || !visibleFeatures.value.includes('point'))) {
      side.value = 'R';
      selectedRoomIds.value = visibleRooms.value.filter(r => isWithdrawn(r) === showSkipped.value && visibleFeatures.value.includes('room') && showRoom(r) && placed(r)).map(r => r.id);
    } else {
      if (!assignmentRoom.value && visibleFeatures.value.includes('point')) side.value = 'P';
      const pickedIds = (assignmentRoom.value ? activePoints.value : filteredPoints.value)
        .filter(p => isWithdrawn(p) === showSkipped.value && visibleFeatures.value.includes('point') && placed(p)).map(p => p.id);
      selectedPointIds.value = assignmentRoom.value ? [...new Set([...selectedPointIds.value, ...pickedIds])] : pickedIds;
      if (assignmentRoom.value && pickedIds.length) {
        assignmentFilter.value = 'all';
        selectedCandidateKey.value = 'P' + pickedIds[0];
        focusRevision.value++;
      }
    }
  } else if (boxPurpose.value === 'template') {
    localLayers.value = [];
    localDialog.value = true;
  } else {
    localDialog.value = true;
  }
}

function learnRawTemplate(geometry: CadPosition[][]) {
  if (!editable.value || dirty.value) return;
  templateSelection.value = { geometry };
  panel.value = 'templates';
  templateSelectionRevision.value++;
}

function savePolygon(coordinates: CadPosition[][]) {
  const id = Number(selectedCandidateKey.value.substring(1));
  const row = currentFloor.value?.rooms.find(room => room.id === id);
  if (!row || !selectedSheetId.value || !editable.value) return;
  row.confirmed = false;
  invalidateRoomPoints(id);
  roomGeometries.value = { ...roomGeometries.value,
    [id]: { id, sheetId: selectedSheetId.value, geometry: { type: 'Polygon', coordinates } } };
  interaction.value = undefined;
}

function moveMarker(key: string, position: CadPosition) {
  if (!editable.value) return;
  selectedCandidateKey.value = key;
  moving.value = true;
  pickPosition(...position);
  interaction.value = undefined;
}

async function submitLocal() {
  const job = detail.value, sheet = selectedSheet.value;
  if (!job || !sheet || dirty.value || !editable.value) return;
  toolLoading.value = true;
  try {
    const { data } = await http.post<CadProgress>(`/cad/imports/${job.id}/recognize-region`, {
      reviewVersion: job.reviewVersion, sheetKey: sheet.sheetKey, layers: localLayers.value, bounds: drawnBox.value,
      pointsOnly: boxPurpose.value !== 'template' && pointsOnly.value,
    });
    if (detail.value?.id !== job.id) return;
    localDialog.value = false;
    jobProgress.value = data;
    await openJob(job.id, true);
    ElMessage.success('局部识别已入队');
  } catch (error) { ElMessage.error(readApiErrorMessage(error, '局部识别入队失败')); }
  finally { toolLoading.value = false; }
}

function reprocessGroup(member: CadUnknownGroup['members'][number]) {
  locateSheet(member.sheetKey, member.key);
  localLayers.value = [member.layer];
  drawnBox.value = undefined;
  if (editable.value && !dirty.value) localDialog.value = true;
}

async function applyLocal(parseToken: string, roomKeys: string[], pointKeys: string[], applyOther: boolean) {
  const job = detail.value;
  if (!job || dirty.value || !editable.value) return;
  try {
    const { data } = await http.post<CadJob>(`/cad/imports/${job.id}/recognize-region/apply`, {
      reviewVersion: job.reviewVersion, parseToken, roomKeys, pointKeys, applyOther
    });
    useJob(data, true);
    await updateGeometry();
    ElMessage.success('选中的新增成果已纳入复核');
  } catch (error) { ElMessage.error(readApiErrorMessage(error, '应用局部识别结果失败')); }
}

async function adoptRecognition(parseToken: string, choices: CadDiffChoice[]) {
  const job = detail.value;
  if (!job || dirty.value || !editable.value || toolLoading.value || !choices.length) return;
  toolLoading.value = true;
  try {
    const { data } = await http.post<CadJob>(`/cad/imports/${job.id}/recognition-diff/apply`, {
      parseToken, choices, reviewVersion: job.reviewVersion
    });
    useJob(data, true);
    await Promise.all([updateGeometry(), updateReports(job.id)]);
    ElMessage.success('已采纳选中的识别差异');
  } catch (error) { ElMessage.error(readApiErrorMessage(error, '采纳识别差异失败')); }
  finally { toolLoading.value = false; }
}

async function cancelJob() {
  const job = detail.value;
  if (!job || !canOperate.value) return;
  try {
    await http.post(`/cad/imports/${job.id}/cancel`);
    await Promise.all([openJob(job.id, true), loadJobs()]);
  } catch (error) { ElMessage.error(readApiErrorMessage(error, '取消识别失败')); }
}

async function applyLayers() {
  const job = detail.value;
  if (!job || !editable.value || dirty.value) return;
  try {
    const { data } = await http.put<CadJob>(`/cad/imports/${job.id}/layers`, { reviewVersion: job.reviewVersion, layers: layerDraft.value });
    useJob(data, true);
    ElMessage.success('图层配置已保存，重新识别时生效');
  } catch (error) { ElMessage.error(readApiErrorMessage(error, '图层配置保存失败')); }
}

async function loadProfiles() {
  try {
    const res = await http.get<typeof profiles.value>('/cad/layer-profiles', { params: { buildingId: selectedBuildingId.value } });
    profiles.value = res.data;
  } catch (error) { ElMessage.error(readApiErrorMessage(error, '图层模板加载失败')); }
}

function chooseProfile() {
  const profile = profiles.value.find(item => item.id === profileId.value);
  if (!profile) { profileName.value = ''; return; }
  profileName.value = profile.name;
  const rows = new Map(profile.layers.map(row => [row.layerName, row]));
  layerDraft.value = layerDraft.value.map(layer => ({ ...layer, ...rows.get(layer.layerName) }));
}

async function saveProfile() {
  if (!canOperate.value || !profileName.value.trim()) return;
  const selected = profiles.value.find(item => item.id === profileId.value);
  try {
    await http.post('/cad/layer-profiles', {
      id: selected?.id, version: selected?.version, name: profileName.value,
      buildingId: selected ? selected.buildingId : selectedBuildingId.value, layers: layerDraft.value,
    });
    await loadProfiles();
    ElMessage.success('图层模板已保存');
  } catch (error) { ElMessage.error(readApiErrorMessage(error, '图层模板保存失败')); }
}

async function saveCalibration(input: Calibration) {
  const job = detail.value;
  const sheetId = selectedSheetId.value;
  if (!job || !sheetId || dirty.value || !editable.value) throw new Error('请刷新后重新校准');
  const { data } = await http.put<CadJob>(`/cad/imports/${job.id}/calibration`, {
    ...input, reviewVersion: job.reviewVersion, sheetId
  });
  if (detail.value === job) useJob(data);
}

watch(() => [detail.value?.id, detail.value?.reviewVersion, selectedSheetId.value], () => void updateGeometry());
watch([panel, selectedBuildingId], ([next]) => { if (next === 'rules') void loadProfiles(); });
watch(selectedSheetId, () => { overlaySheets.value = []; drawnBox.value = undefined; interaction.value = undefined; });
watch(() => [selectedSheet.value?.previewUrl, ...hiddenLayers.value, '|', ...overlaySheets.value], async (_, _previous, onCleanup) => {
  const url = selectedSheet.value?.previewUrl;
  const controller = new AbortController();
  let blob: string | undefined;
  onCleanup(() => { controller.abort(); if (blob) URL.revokeObjectURL(blob); });
  filteredEmpty.value = false;
  sourceDiagramUrl.value = url;
  if (!url || !selectedSheet.value?.hasGeometry || (!hiddenLayers.value.length && !overlaySheets.value.length)) return;
  try {
    const composed = await compositeCadDrawing(url, new Set(hiddenLayers.value), overlayOptions.value.filter(s =>
      overlaySheets.value.includes(s.id) && s.previewUrl && s.registration).map(s => ({ url: s.previewUrl!, registration: s.registration! })), controller.signal);
    blob = composed.url;
    if (controller.signal.aborted) URL.revokeObjectURL(blob);
    else {
      sourceDiagramUrl.value = blob;
      filteredEmpty.value = composed.empty;
    }
  } catch (error) {
    if (!controller.signal.aborted) navError.value = readApiErrorMessage(error, '图层叠加失败');
  }
}, { immediate: true });

function statusType(status: string) {
  if (status === 'PUBLISHED') return 'success';
  if (status === 'FAILED') return 'danger';
  if (status === 'NEEDS_REVIEW') return 'warning';
  return 'info';
}

function formatSize(size: number) {
  return `${(size / 1024 / 1024).toFixed(2)} MiB`;
}

async function loadBaseData() {
  const { data } = await http.get('/buildings/options');
  buildings.value = data.records || [];
}

async function loadJobs() {
  const { data } = await http.get<CadJob[]>('/cad/imports');
  jobs.value = data;
}

let jobGeneration = 0;
async function showJob(row: CadJob, report: boolean) {
  if (detail.value?.id !== row.id) await openJob(row.id);
  if (detail.value?.id !== row.id) return;
  if (report) panel.value = 'report';
  else if (!currentReviewBlocked.value) tab.value = 'workbench';
}
async function openJob(id: number, quiet = false) {
  if (!quiet && dirty.value) {
    try { await ElMessageBox.confirm('当前复核修改尚未保存，是否放弃修改并打开任务？', '未保存修改', { type: 'warning' }); }
    catch { return; }
  }
  const sequence = ++jobGeneration;
  if (!quiet) loading.value = true;
  try {
    if (!quiet) {
      advancedTools.value = false;
      sourceSheetId.value = undefined;
      pendingAnchor.value = undefined;
      anchors.value = Array.from({ length: 3 }, () => ({ sourceX: 0, sourceY: 0, targetX: 0, targetY: 0 }));
    }
    const { data } = await http.get<CadJob>(`/cad/imports/${id}`);
    if (jobGeneration !== sequence) return;
    if (quiet && detail.value && detail.value.reviewVersion > data.reviewVersion) { schedulePolling(detail.value); return; }
    if (quiet && pollBlocked() && detail.value) { schedulePolling(detail.value); return; }
    useJob(data, !quiet || data.status !== detail.value?.status);
    selectedBuildingId.value = data.buildingId;
    if (!quiet) {
      tab.value = 'tasks';
      jobProgress.value = undefined;
      runs.value = [];
      issues.value = [];
      unknown.value = [];
      navError.value = '';
      focusPoint.value = undefined;
      selectedCandidateKey.value = '';
    }
    clearPointSelection(); clearRoomSelection(); batchRoomId.value = undefined;
    assistanceOpen.value = false; roomEditorOpen.value = false; pointEditorOpen.value = false; floorReviewOpen.value = false;
    const firstFloor = data.floors?.find(f => !f.publishedFloorId && !isWithdrawn(f)) || data.floors?.[0];
    if (!activeFloorId.value || !data.floors?.some((floor) => floor.id === activeFloorId.value)) {
      activeFloorId.value = firstFloor?.id;
    }
    const preferredSheet = data.sheets?.find((sheet) => sheet.id === currentFloor.value?.primarySheetId)
      || data.sheets?.find((sheet) => sheet.floorLabel === currentFloor.value?.detectedLabel && sheet.selected);
    if (!selectedSheetId.value || !data.sheets?.some((sheet) => sheet.id === selectedSheetId.value)) {
      selectedSheetId.value = preferredSheet?.id || data.sheets?.[0]?.id;
    }
    if (panel.value) void updateReports(id);
    void updateProgress(id).catch(error => { if (detail.value?.id === id) navError.value = readApiErrorMessage(error, '识别状态读取失败'); });
    schedulePolling(data);
  } catch (error) {
    if (jobGeneration === sequence) ElMessage.error(readApiErrorMessage(error, '任务详情读取失败'));
  } finally {
    if (jobGeneration === sequence) loading.value = false;
  }
}

async function toggleJob(row: CadJob) {
  if (detail.value?.id !== row.id) {
    await openJob(row.id);
    return;
  }
  if (dirty.value) {
    try { await ElMessageBox.confirm('当前复核修改尚未保存，是否放弃修改并收起任务？', '未保存修改', { type: 'warning' }); }
    catch { return; }
  }
  closeRecord();
}

const removingRecord = ref<number>();
async function removeRecord(row: CadJob) {
  if (removingRecord.value != null) return;
  removingRecord.value = row.id;
  try {
    const warning = detail.value?.id === row.id && dirty.value ? '未保存的复核修改将丢失。' : '';
    await ElMessageBox.confirm(
      `确定删除「${row.originalFileName}」的识别记录（${row.jobNo}）？${warning}删除后无法再复核，原图和已发布的台账、底图保留。`,
      '删除识别记录', { type: 'warning', confirmButtonText: '确认删除', cancelButtonText: '取消' });
    await http.delete(`/cad/imports/${row.id}`);
    jobs.value = jobs.value.filter(job => job.id !== row.id);
    if (detail.value?.id === row.id) closeRecord();
    ElMessage.success('识别记录已删除');
  } catch (error) {
    if (error !== 'cancel' && error !== 'close') ElMessage.error(readApiErrorMessage(error, '删除识别记录失败'));
  } finally {
    removingRecord.value = undefined;
  }
}

function closeRecord() {
  if (pollTimer) window.clearTimeout(pollTimer);
  pollTimer = undefined;
  jobGeneration++;
  detail.value = undefined;
  tab.value = 'tasks';
  activeFloorId.value = undefined;
  selectedSheetId.value = undefined;
  selectedCandidateKey.value = '';
}

function pollBlocked() {
  return !!(dirty.value || saving.value || roomEditorOpen.value || pointEditorOpen.value || floorReviewOpen.value ||
    assistanceOpen.value || assignmentRoom.value || assisting.value || interaction.value || moving.value);
}
function schedulePolling(job: CadJob) {
  if (pollTimer) window.clearTimeout(pollTimer);
  if (['UPLOADING', 'QUEUED', 'PARSING', 'PUBLISHING'].includes(job.status)) {
    pollTimer = window.setTimeout(async () => {
      if (detail.value?.id !== job.id) return;
      try {
        await updateProgress(job.id);
        if (detail.value?.id !== job.id) return;
        const changed = jobProgress.value?.status !== detail.value.status ||
          (jobProgress.value?.storedFloors ?? 0) > (detail.value.floors?.length ?? 0);
        if (changed && !pollBlocked()) await openJob(job.id, true);
        else schedulePolling(job);
        await loadJobs();
      } catch (error) {
        if (detail.value?.id === job.id) {
          navError.value = readApiErrorMessage(error, '识别状态读取失败');
          schedulePolling(job);
        }
      }
    }, 2500);
  }
}

function onFileChange(_file: UploadFile, files: UploadFiles) {
  uploadFiles.value = files.slice(-1);
}

function parseFloorScope(input: string) {
  const numbers = input.trim().split(/[,，\s]+/);
  if (numbers.length > 80 || new Set(numbers).size !== numbers.length ||
    numbers.some(n => !/^-?[1-9]\d*$/.test(n) || Math.abs(Number(n)) > 2147483647)) return null;
  return numbers.join(',');
}

async function upload() {
  const raw = uploadFiles.value[0]?.raw;
  if (!selectedBuildingId.value || !raw) {
    ElMessage.warning('请选择目标楼栋和 CAD 文件');
    return;
  }
  if (dirty.value) {
    ElMessage.warning('请先保存当前任务的复核草稿，再上传新图纸');
    return;
  }
  const form = new FormData();
  form.append('buildingId', String(selectedBuildingId.value));
  form.append('file', raw);
  if (floorNumbers.value.trim()) {
    const floors = parseFloorScope(floorNumbers.value);
    if (!floors) { ElMessage.warning('请输入最多 80 个不重复的非零楼层号，用逗号分隔，地下层用负数'); return; }
    form.append('floorNumbers', floors);
  }
  uploading.value = true;
  try {
    const { data } = await http.post<CadJob>('/cad/imports', form, {
      headers: { 'Content-Type': 'multipart/form-data' },
      timeout: 10 * 60 * 1000
    });
    ElMessage.success('CAD 图纸已上传并入队');
    uploadFiles.value = []; floorNumbers.value = "";
    await loadJobs().catch(() => ElMessage.warning('已入队，任务列表刷新失败'));
    await openJob(data.id);
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, 'CAD 图纸上传失败'));
  } finally {
    uploading.value = false;
  }
}

function floorsForBuilding() {
  return detail.value?.existingFloors || [];
}

function targetFloorId(floor?: FloorCandidate) {
  return floor?.action === 'MATCH' ? floor.targetFloorId : undefined;
}

function mapAction(floor: FloorCandidate) {
  if (floor.publishedFloorId) return '已更新台账';
  if (isWithdrawn(floor)) return '跳过';
  if (!floorsForBuilding().find(o => o.id === targetFloorId(floor))?.mapId) return '新增户型图';
  return floor.mapPolicy === 'UPDATE' ? '更新户型图，保留旧版本' : '保留原户型图';
}
function floorDestination(floor: FloorCandidate) {
  if (floor.publishedFloorId) return floor.proposedName + '（已更新）';
  if (!floor.selected || floor.action === 'SKIP') return '跳过';
  const target = floorsForBuilding().find(option => option.id === targetFloorId(floor));
  if (floor.action === 'MATCH' && !target) return '待选已有楼层';
  const name = target?.name ?? floor.proposedName;
  const number = target?.floorNo ?? floor.proposedFloorNo;
  return `${target ? '关联' : '新建'} ${name}${number == null ? '（待填楼层号）' : `（楼层号 ${number}）`}`;
}

function mainSheetTitle(floor: FloorCandidate) {
  return sheetsForFloor(floor).find(sheet => sheet.id === floor.primarySheetId)?.sheetTitle || '待选择';
}

function roomsForCandidate(floor: FloorCandidate) {
  const floorId = targetFloorId(floor);
  return floorId ? (detail.value?.existingRooms || []).filter((room) => room.floorId === floorId) : [];
}

function sheetsForFloor(floor: FloorCandidate) {
  return detail.value?.sheets?.filter((sheet) => sheet.floorLabel === floor.detectedLabel) || [];
}

function selectFloor(floor: FloorCandidate) {
  activeFloorId.value = floor.id;
  clearPointSelection(); clearRoomSelection(); batchRoomId.value = undefined;
  const sheet = detail.value?.sheets?.find((item) => item.id === floor.primarySheetId) || sheetsForFloor(floor)[0];
  selectedSheetId.value = sheet?.id;
  sourceSheetId.value = undefined;
  pendingAnchor.value = undefined;
  anchors.value = Array.from({ length: 3 }, () => ({ sourceX: 0, sourceY: 0, targetX: 0, targetY: 0 }));
}

function buildReviewPayload() {
  const floors = detail.value?.floors?.filter(f => !f.publishedFloorId) || [];
  const locked = new Set(detail.value?.floors?.filter(f => f.publishedFloorId).map(f => f.detectedLabel));
  return {
    reviewVersion: detail.value?.reviewVersion,
    decisions: Object.values(decisions.value),
    roomGeometries: Object.values(roomGeometries.value),
    sheets: (detail.value?.sheets || []).filter(s => !locked.has(s.floorLabel)).map((sheet) => ({
      id: sheet.id, selected: sheet.selected, primaryFloorPlan: sheet.primaryFloorPlan
    })),
    floors: floors.map((floor) => ({
      mapPolicy: floor.action === 'MATCH' ? floor.mapPolicy || 'KEEP' : undefined,
      expectedMapId: floorsForBuilding().find(o => o.id === targetFloorId(floor))?.mapId,
      id: floor.id, floorVersion: floor.floorVersion, mappingAcknowledged: floor.mappingAcknowledged, proposedName: floor.proposedName, proposedFloorNo: floor.proposedFloorNo,
      action: floor.action, targetFloorId: floor.targetFloorId, primarySheetId: floor.primarySheetId, selected: floor.selected
    })),
    rooms: floors.flatMap((floor) => floor.rooms.map((room) => ({
      id: room.id, proposedCode: room.proposedCode, proposedName: room.proposedName,
      proposedRoomType: room.proposedRoomType, proposedClassification: room.proposedClassification, action: room.action, targetRoomId: room.targetRoomId, selected: room.selected,
      confirmed: room.confirmed, xPercent: room.xPercent, yPercent: room.yPercent, coordinateSheetId: room.coordinateSheetId
    }))),
    points: floors.flatMap((floor) => floor.points.map((point) => ({
      id: point.id, proposedCode: point.proposedCode, serviceType: point.serviceType,
      roomCandidateId: point.roomCandidateId ?? null, action: point.action, selected: point.selected,
      targetInfoPointId: undefined, confirmed: point.confirmed, xPercent: point.xPercent, yPercent: point.yPercent, coordinateSheetId: point.coordinateSheetId, mergedIntoId: point.mergedIntoId
    })))
  };
}

/** A prefix lets batch actions say what was saved before the usual readiness result. */
async function saveReview(prefix = '', confirmation?: Confirmation, prepare?: (draft: ReturnType<typeof buildReviewPayload>) => void) {
  if (!detail.value) return;
  saving.value = true;
  try {
    const draft = buildReviewPayload();
    prepare?.(draft);
    if (confirmation) {
      for (const r of draft.rooms) if (confirmation.rooms.includes(r.id)) r.confirmed = true;
      for (const p of draft.points) if (confirmation.points.includes(p.id)) p.confirmed = true;
    }
    const { data } = await http.put<CadJob>(`/cad/imports/${detail.value.id}/review`, { ...draft, confirmation });
    resetCandidateSelection();
    useJob(data);
    if (earlyReview.value) schedulePolling(data);
    const result = data.earlyReview ? '已保存完成楼层的草稿，等待全图识别成功' : data.status === 'READY_TO_PUBLISH' ? '复核已保存，任务可以发布' : '复核已保存，仍有阻断项';
    ElMessage.success(confirmation?.roomCandidateId ? prefix : prefix ? `${prefix}；${result}` : result);
    await loadJobs().catch(() => ElMessage.warning('已保存，任务列表刷新失败'));
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, '复核保存失败'));
  } finally {
    saving.value = false;
  }
}

async function openPublishPreview(floor: FloorCandidate) {
  if (earlyReview.value || !detail.value || checkingFloor.value || deleteBusy.value || !editable.value) return;
  const jobId = detail.value.id;
  checkingFloor.value = true;
  try {
    if (dirty.value) await saveReview('楼层草稿已保存');
    if (dirty.value || detail.value.id !== jobId || currentFloor.value?.id !== floor.id) return;
    publishingFloor.value = floor.id;
    const { data } = await http.get<{
      reviewVersion: number; floorCandidateIds?: number[]; blockingPointIds?: number[]; changes: typeof publishPlan.value; issues: string[];
      switches: { id: number; label: string }[];
    }>(`/cad/imports/${jobId}/publish-preview`, { params: { floorCandidateId: floor.id } });
    if (detail.value?.id !== jobId || dirty.value || currentFloor.value?.id !== floor.id) return;
    if (data.reviewVersion !== detail.value.reviewVersion) { ElMessage.warning('复核版本已变化，请刷新任务'); return; }
    if (data.floorCandidateIds?.length !== 1 || data.floorCandidateIds[0] !== floor.id) {
      ElMessage.error('未能核对单层更新范围，已停止更新，请检查服务版本'); return;
    }
    if (data.issues.length) {
      const first = data.blockingPointIds?.[0];
      const target = detail.value.floors?.find(f => f.points.some(p => p.id === first));
      const point = target?.points.find(p => p.id === first);
      const accepted = await ElMessageBox.alert(data.issues.join('\n'), '请先处理以下问题', {
        confirmButtonText: point ? '定位信息点' : '返回复核', customClass: 'cad-risk-list'
      }).catch(() => false);
      if (accepted && target && point && detail.value?.id === jobId) {
        selectFloor(target);
        await nextTick();
        locate('P', point);
      }
      return;
    }
    publishPlan.value = Object.fromEntries(Object.entries(data.changes).filter(([, counts]) => counts.length));
    switchSetup.value = (data.switches || []).map(row => ({ ...row, version: 'v2c', community: '', ipAddress: '' }));
    publishPreviewOpen.value = true;
  } catch (error) { ElMessage.error(readApiErrorMessage(error, '更新校验失败')); }
  finally { checkingFloor.value = false; }
}

async function publish() {
  if (!detail.value || !editable.value || earlyReview.value || !publishingFloor.value || publishingFloor.value !== currentFloor.value?.id || dirty.value || publishing.value) return;
  publishing.value = true;
  const jobId = detail.value.id;
  try {
    const credentials = Object.fromEntries(switchSetup.value.map(row => [row.id, {
      version: row.version, community: row.community, ipAddress: row.ipAddress
    }]));
    const { data } = await http.post<CadJob>(`/cad/imports/${detail.value.id}/publish`, credentials,
      { timeout: 2 * 60 * 1000, params: { reviewVersion: detail.value.reviewVersion, floorCandidateId: publishingFloor.value } });
    if (detail.value?.id !== data.id) return;
    resetCandidateSelection();
    useJob(data);
    publishPreviewOpen.value = false;
    switchSetup.value = [];
    const updated = data.floors?.find(f => f.id === publishingFloor.value);
    if (!updated?.publishedFloorId) { ElMessage.warning('未获取到楼层更新结果，请刷新核对'); return; }
    selectFloor(updated);
    ElMessage.success(updated.proposedName + ' 已更新到楼栋管理和信息点管理');
    await loadJobs().catch(() => ElMessage.warning('台账已更新，任务列表刷新失败'));
  } catch (error) {
    // The transaction may have committed before the client lost the response.
    if (publishingFloor.value && !(error as { response?: unknown })?.response) {
      const latest = await http.get<CadJob>(`/cad/imports/${jobId}`).catch(() => undefined);
      if (detail.value?.id !== jobId) return;
      const updated = latest?.data.floors?.find(f => f.id === publishingFloor.value);
      if (latest && updated?.publishedFloorId) {
        useJob(latest.data);
        selectFloor(updated);
        publishPreviewOpen.value = false;
        ElMessage.success(updated.proposedName + ' 已更新台账，已重新核实');
      } else ElMessage.warning('未收到更新结果，请刷新核对楼层状态后再试');
      return;
    }
    ElMessage.error(readApiErrorMessage(error, '更新台账失败'));
  }
  finally { publishing.value = false; }
}

async function retryParse() {
  if (!detail.value || dirty.value) return;
  const job = detail.value.id;
  let scope: string | undefined;
  try {
    const { value } = await ElMessageBox.prompt(
      '留空沿用上次范围，输入“全部”恢复整图，或按顺序输入楼层号（如 2,1,3）。只预览差异，不修改已复核内容。',
      '按当前规则重新识别', {
        inputPlaceholder: '沿用上次识别范围', confirmButtonText: '开始识别', cancelButtonText: '取消',
        inputValidator: input => !input?.trim() || input.trim() === '全部' || !!parseFloorScope(input)
          || '请输入最多 80 个不重复的非零楼层号'
      });
    if (value?.trim()) scope = value.trim() === '全部' ? '' : parseFloorScope(value)!;
  } catch (error) { if (error === 'cancel' || error === 'close') return; throw error; }
  if (detail.value?.id !== job || dirty.value) return;
  retrying.value = true;
  try {
    const { data } = await http.post<CadJob>(`/cad/imports/${job}/parse`, null, { params: { floorNumbers: scope } });
    if (detail.value?.id !== job) return;
    advancedTools.value = false;
    useJob(data);
    void updateProgress(data.id);
    schedulePolling(data);
    if (data.status === 'FAILED') {
      ElMessage.error(data.errorMessage || '重新解析已启动，但转换器立即返回失败');
    } else {
      ElMessage.success('已重新提交解析，页面将自动刷新进度');
    }
    try { await loadJobs(); }
    catch (error) { ElMessage.warning(readApiErrorMessage(error, '解析已提交，但任务列表刷新失败')); }
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, '重新解析失败'));
  } finally {
    retrying.value = false;
  }
}

function warnBeforeUnload(event: BeforeUnloadEvent) {
  if (!dirty.value) return;
  event.preventDefault();
  event.returnValue = true;
}
onBeforeRouteLeave(async () => {
  if (!dirty.value) return true;
  try {
    await ElMessageBox.confirm('离开后将丢失未保存的复核修改，确定离开？', '未保存草稿');
    return true;
  } catch { return false; }
});
onBeforeUnmount(() => window.removeEventListener('beforeunload', warnBeforeUnload));
onMounted(async () => {
  window.addEventListener('beforeunload', warnBeforeUnload);
  loading.value = true;
  try {
    await Promise.all([loadBaseData(), loadJobs()]);
    const { jobId, view } = router.currentRoute.value.query;
    if (Number.isSafeInteger(Number(jobId)) && Number(jobId) > 0) await openJob(Number(jobId));
    if (!currentReviewBlocked.value && (view === 'review' || (jobId && view !== 'tasks'))) tab.value = 'workbench';
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, 'CAD 识别页面加载失败'));
  } finally {
    loading.value = false;
  }
});
onBeforeUnmount(() => pollTimer && window.clearTimeout(pollTimer));
</script>

<template>
  <div v-loading="loading || deleting || saving" class="cad-import-page" :inert="deleting || saving || publishing || checkingFloor">
    <el-tabs v-model="tab" class="cad-nav">
      <el-tab-pane label="图纸识别" name="tasks" />
      <el-tab-pane label="图纸复核" name="workbench" :disabled="currentReviewBlocked" />
    </el-tabs>
    <el-alert v-if="canOperate && !loading && !buildings.length && tab === 'tasks'" type="info" :closable="false">
      请先在 <MenuLink to="/building-workbench">楼栋管理</MenuLink> 创建楼栋，楼层可在发布时新建。
    </el-alert>
    <el-alert v-if="navError" :title="navError" type="warning" :closable="false" />
    <el-card v-show="tab === 'tasks'" shadow="never" class="upload-card">
      <div class="upload-row">
        <template v-if="canOperate">
        <el-select v-model="selectedBuildingId" filterable placeholder="选择已有目标楼栋" style="width: 260px">
          <el-option v-for="building in buildings" :key="building.id" :label="`${building.name}（${building.code}）`" :value="building.id" />
        </el-select>
        <el-upload
          v-model:file-list="uploadFiles"
          action="#"
          accept=".dxf,.dwg"
          :auto-upload="false"
          :limit="1"
          :on-change="onFileChange"
        >
          <el-button>选择 CAD 图纸</el-button>
        </el-upload>
        <el-input v-model="floorNumbers" aria-label="识别楼层范围" clearable style="width: 235px" placeholder="全部楼层，或按顺序输入 2,1,3" />
        <el-button type="primary" :loading="uploading" @click="upload">上传并识别</el-button>
        <el-button @click="panel = 'rules'">高级设置</el-button>
        <span class="upload-tip">DWG / DXF · 最大 256 MiB</span>
        </template>
        <el-button class="cad-help-link" link type="primary" @click="openHelp">CAD识别使用帮助</el-button>
      </div>
    </el-card>

    <el-card v-show="tab === 'tasks'" shadow="never">
      <el-table :data="jobs" max-height="300" @row-dblclick="(row: CadJob) => openJob(row.id)">
        <el-table-column prop="jobNo" label="任务号" min-width="206" show-overflow-tooltip />
        <el-table-column prop="buildingName" label="目标楼栋" min-width="140" show-overflow-tooltip />
        <el-table-column prop="originalFileName" label="CAD 文件" min-width="190" show-overflow-tooltip />
        <el-table-column label="大小" width="98"><template #default="{ row }">{{ formatSize(row.fileSize) }}</template></el-table-column>
        <el-table-column label="状态" align="center" width="98"><template #default="{ row }"><el-tag :type="statusType(row.status)">{{ statusLabels[row.status] || row.status }}</el-tag></template></el-table-column>
        <el-table-column label="进度" width="132"><template #default="{ row }"><span v-if="['NEEDS_REVIEW','READY_TO_PUBLISH','PUBLISHED'].includes(row.status)">识别完成</span><el-progress v-else :percentage="row.progress" /></template></el-table-column>
        <el-table-column label="操作" align="center" :width="canOperate ? 190 : 228" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="toggleJob(row)">{{ detail?.id === row.id ? '收起' : '查看' }}</el-button>
            <el-button link type="primary" class="review-entry" :disabled="reviewBlocked(row)" @click="showJob(row, false)">进入复核</el-button>
            <el-dropdown v-if="canOperate" trigger="click" style="margin-left: 12px; vertical-align: middle" @dblclick.stop>
              <el-button link :loading="removingRecord === row.id">更多</el-button>
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item @click="showJob(row, true)">查看识别报告</el-dropdown-item>
                  <el-dropdown-item :disabled="loading || saving || publishing || ['QUEUED', 'PARSING', 'PUBLISHING'].includes(row.status)"
                    @click="removeRecord(row)">删除</el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
            <el-button v-else link type="primary" @click="showJob(row, true)">查看识别报告</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-drawer :model-value="!!panel" @close="panel = ''" size="min(1050px, 94vw)" :title="panel === 'report' ? '识别报告' : '高级设置'">
      <div v-if="panel !== 'report'" class="review-tools">
        <el-button @click="panel = 'rules'">识别规则</el-button>
        <el-button @click="panel = 'templates'">符号模板</el-button>
      </div>
      <template v-else-if="detail">
        <strong>{{ detail.jobNo }} · {{ detail.originalFileName }}</strong>
        <p>房间与点位为识别候选，需对照原图核实遗漏。警告可继续复核。</p>
        <el-alert v-if="jobProgress?.errorMessage || detail.errorMessage" type="error" :closable="false"
          :title="jobProgress?.errorMessage || detail.errorMessage" :description="cadDiagnosis('', jobProgress?.errorMessage || detail.errorMessage || '')" />
        <details v-if="jobProgress?.stage?.completed?.length">
          <summary>图框耗时、进程峰值和缓存命中</summary>
          <p v-for="item in jobProgress.stage.completed" :key="item.index">
            {{ item.title }} · {{ item.elapsedMs ?? '—' }} ms · {{ item.processPeakMb ?? '—' }} MiB · {{ item.reused ? '已复用' : '重新处理' }}
          </p>
        </details>
        <div v-for="floor in detail.floors" :key="floor.id">
          <b>{{ floor.proposedName }}</b>
          <el-button v-for="sheet in sheetsForFloor(floor)" :key="sheet.id" link type="primary" class="review-entry" :disabled="currentReviewBlocked" @click="locateSheet(sheet.sheetKey)">
            {{ sheet.sheetTitle }} · {{ issues.filter(i => i.sheetKey === sheet.sheetKey).length }} 项
          </el-button>
        </div>
      </template>
    <CadRecognitionTemplates v-if="panel === 'templates'" :building-id="selectedBuildingId" :buildings="buildings"
      :can-operate="canOperate" :legends="legends" :unknown="unknown" :selection="templateSelection"
      :selection-revision="templateSelectionRevision" @locate="locateSheet" @reprocess="reprocessGroup" />
    <CadRecognitionReport v-if="panel === 'report'" v-loading="reportLoading" :runs="runs" :issues="issues"
      :sheets="detail?.sheets || []" :editable="editable && !earlyReview && !hasPublished && !dirty && !toolLoading" @locate="locateSheet" @apply="applyLocal" @adopt="adoptRecognition" @learn="learnRawTemplate" />
    <el-card v-if="panel === 'rules'" shadow="never">
      <div class="review-tools">
        <el-select v-model="selectedBuildingId" filterable placeholder="目标楼栋" style="width: 220px">
          <el-option v-for="building in buildings" :key="building.id" :label="building.name" :value="building.id" />
        </el-select>
        <el-button v-if="canOperate" @click="openRules">楼栋编号规则</el-button>
        <el-select v-model="profileId" clearable filterable placeholder="应用图层模板" style="width: 220px" @change="chooseProfile">
          <el-option v-for="profile in profiles" :key="profile.id" :value="profile.id" :label="`${profile.name} · V${profile.version}`" />
        </el-select>
      </div>
      <el-table :data="displayLayers" max-height="560" empty-text="打开图纸任务后配置该图的 CAD 图层">
        <el-table-column prop="layerName" label="源图层" min-width="160" show-overflow-tooltip />
        <el-table-column prop="entityCount" label="图元数" align="center" width="87" />
        <el-table-column label="分类" min-width="150"><template #default="{ row }">
          <el-select v-model="row.category" :disabled="!editable"><el-option v-for="(label, value) in layerCategory" :key="value" :label="label" :value="value" /></el-select>
        </template></el-table-column>
        <el-table-column label="默认显示" width="100"><template #default="{ row }"><el-checkbox v-model="row.visible" :disabled="!editable" aria-label="默认显示此图层" /></template></el-table-column>
        <el-table-column label="参与识别" width="100"><template #default="{ row }"><el-checkbox v-model="row.selected" :disabled="!editable" aria-label="此图层参与识别" /></template></el-table-column>
      </el-table>
      <div v-if="editable && layerDraft.length" class="review-tools">
        <el-input v-model="layerFilter" placeholder="按图层名过滤" style="width: 210px" />
        <el-button type="primary" :disabled="dirty" @click="applyLayers">保存图层配置</el-button>
        <el-input v-model="profileName" placeholder="图层模板名称" style="width: 200px" />
        <el-button :disabled="!profileName.trim()" @click="saveProfile">{{ profileId ? '更新图层模板' : '保存为楼栋模板' }}</el-button>
      </div>
    </el-card>
    </el-drawer>
    <el-empty v-if="tab === 'workbench' && !detail" description="请先选择一份图纸"><el-button @click="tab = 'tasks'">返回识别</el-button></el-empty>
    <template v-if="detail">
      <el-card shadow="never" class="detail-card">
        <div class="detail-toolbar">
          <div>
            <el-tag :type="statusType(detail.status)">{{ statusLabels[detail.status] || detail.status }}</el-tag>
            <strong>{{ detail.originalFileName }}</strong>
            <span>{{ detail.buildingName }} / {{ detail.jobNo }}{{ tab === 'workbench' && currentFloor ? ' / ' + currentFloor.proposedName : '' }}</span>
            <small v-if="detail.floors?.length">已识别 {{ detail.floors.length }} 层 · 已更新台账 {{ detail.floors.filter(f => f.publishedFloorId).length }}/{{ detail.floors.length }} 层</small>
          </div>
          <div class="detail-actions">
            <el-button v-if="tab === 'tasks' && ['UPLOADED', 'FAILED', 'CANCELLED', 'NEEDS_REVIEW', 'READY_TO_PUBLISH'].includes(detail.status) && canOperate && !hasPublished" :loading="retrying" :disabled="dirty" @click="retryParse">{{ ['FAILED', 'UPLOADED', 'CANCELLED'].includes(detail.status) ? '重新识别' : '按当前规则重新识别' }}</el-button>
            <el-button v-if="tab === 'workbench' && editable" :loading="saving" @click="saveReview()">保存草稿</el-button>
            <el-button v-if="tab === 'tasks' && canOperate && ['QUEUED', 'PARSING'].includes(detail.status)" :disabled="jobProgress?.cancelRequested" @click="cancelJob">{{ jobProgress?.cancelRequested ? '取消中' : '取消识别' }}</el-button>
            <el-tag v-if="dirty" type="warning">有未保存修改</el-tag>

            <el-button v-if="tab === 'tasks'" type="primary" class="review-entry" :disabled="currentReviewBlocked" @click="tab = 'workbench'">图纸复核</el-button>
            <el-button v-else @click="tab = 'tasks'">返回识别</el-button>
            <el-button link type="primary" @click="panel = 'report'">识别报告</el-button>
          </div>
        </div>
        <el-alert v-if="jobProgress?.errorMessage || detail.errorMessage" type="warning" :closable="false"
          :title="jobProgress?.errorMessage || detail.errorMessage" :description="cadDiagnosis('', jobProgress?.errorMessage || detail.errorMessage || '')" />
        <div v-if="tab === 'tasks'">
          <p v-if="jobProgress?.stage?.totalFloors">已暂存 {{ jobProgress.stage.completedFloors }}/{{ jobProgress.stage.totalFloors }} 层 · {{ jobProgress.stage.currentFloor }}</p>
          <div v-for="floor in detail.floors" :key="floor.id" class="review-tools cad-wrap">
            <b>{{ floor.proposedName }}</b>{{ floor.rooms.length }} 房间 / {{ floor.points.length }} 点位候选
            <span class="muted">{{ floorState(floor) }} · {{ [...floor.rooms, ...floor.points].filter(r => r.issueMessage).length }} 项候选提示</span>
            <span v-if="!floor.points.length">未检出点位，请核对专业图和图层</span>
            <el-button link type="primary" class="review-entry" :disabled="currentReviewBlocked" @click="selectFloor(floor); tab = 'workbench'">查看图纸</el-button>
          </div>
        </div>
        <div v-if="jobProgress && ['QUEUED', 'PARSING'].includes(jobProgress.status)" class="cad-progress">
          <span>{{ jobProgress.status === 'QUEUED' ? `队列位置 ${jobProgress.queuePosition ?? '—'}` : jobProgress.stage?.message || '正在领取任务' }}</span>
          <el-progress :percentage="jobProgress.progress" />
        </div>
        <el-alert v-if="earlyReview" type="info" :closable="false" title="已完成楼层可编辑、分配并确认。补录、高级处理与发布在识别成功后开放。" />
        <div v-if="jobProgress?.stage?.completed?.length && ['PARSING','FAILED','CANCELLED'].includes(detail.status)" class="review-tools cad-wrap">
          <span>{{ currentReviewBlocked ? '暂存图框仅供预览，请重新识别后复核' : '暂存图框可预览，同层专业图处理完成后可进入复核' }}</span>
          <el-button v-for="item in jobProgress.stage.completed" :key="item.index" link type="primary" @click="viewStaged(item.index)">
            {{ item.title }} · {{ item.rooms }} 房间 / {{ item.points }} 点位 {{ item.reused ? '· 已复用' : '' }}
          </el-button>
        </div>

        <el-collapse v-if="tab === 'tasks'" v-model="issueOpen">
          <el-collapse-item v-if="reviewIssues.length" name="blockers" :title="`上次保存：${reviewIssues.length} 项发布阻断，点击查看`">
            <ul class="issue-list"><li v-for="issue in reviewIssues" :key="issue">{{ issue }}</li></ul>
          </el-collapse-item>
          <el-collapse-item v-if="recognitionWarnings.length" name="recognition" :title="`识别警告（${recognitionWarnings.length}），请结合原图核对`">
            <ul class="issue-list"><li v-for="issue in recognitionWarnings" :key="issue">{{ issue }}</li></ul>
          </el-collapse-item>
        </el-collapse>
      </el-card>

      <div v-if="tab === 'workbench' && detail.sheets?.length" class="review-layout" :class="{ expanded: detailsCollapsed }">
        <el-card shadow="never" class="floor-list-card">
          <h3>楼层（{{ detail.floors?.length }}）</h3>
          <div
            v-for="floor in detail.floors || []"
            :key="floor.id"
            class="floor-item"
            :class="{ active: floor.id === activeFloorId }"
            @click="selectFloor(floor)"
          >

            <div><strong>{{ floor.proposedName }}</strong>
              <small :class="{ done: floor.publishedFloorId || floorState(floor) === '已确认' }">{{ floorState(floor) }}</small>
              <small>{{ floor.rooms.filter(r => !isWithdrawn(r)).length }} 房间 / {{ floor.points.filter(p => !isWithdrawn(p)).length }} 点</small></div>
          </div>
          <el-button v-if="editable && currentFloor" class="assign" @click="openFloorReview">编辑楼层</el-button>
          <details v-if="currentFloor" class="floor-review-summary">
            <summary>楼层信息</summary>识别楼层{{ currentFloor.detectedLabel }} · {{ floorDestination(currentFloor) }} · {{ mainSheetTitle(currentFloor) }}
          </details>
          <details class="cad-layer-tree">
            <summary>CAD 图层</summary>
            <label>底图不透明度 {{ backgroundStrength }}%</label>
            <el-slider v-model="backgroundStrength" aria-label="底图不透明度" :min="10" :step="10" />
            <el-button link type="primary" @click="restoreDrawing">恢复底图显示</el-button>
            <el-input v-model="layerFilter" clearable size="small" placeholder="筛选图层" />
            <el-scrollbar max-height="310px">
              <div v-for="layer in displayLayers" :key="layer.id">
                <el-checkbox :model-value="!hiddenLayers.includes(layer.layerName)" :title="layer.layerName"
                  @change="(value: string | number | boolean) => hiddenLayers = value ? hiddenLayers.filter(name => name !== layer.layerName) : [...hiddenLayers, layer.layerName]">{{ layer.layerName }}</el-checkbox>
              </div>
            </el-scrollbar>
          </details>
          <details v-if="!earlyReview && !assignmentRoom" class="cad-layer-tree" :open="advancedTools"
            @toggle="advancedTools = ($event.target as HTMLDetailsElement).open">
            <summary>高级处理</summary>
            <el-button v-if="editable" link @click="previewAssistance('MATCH_FLOORS')">楼层匹配建议</el-button>
            <el-button v-if="editable && currentFloor && !isWithdrawn(currentFloor)" link @click="previewAssistance('MATCH_ROOMS')">本层已有房间匹配建议</el-button>
            <el-checkbox v-model="showDiagnostics">显示未命名空间</el-checkbox>
            <el-button v-if="editable" link @click="panel = 'templates'">符号管理</el-button>
            <el-button v-if="editable" link :disabled="dirty" @click="registering = true">专业图配准到主图</el-button>
            <el-button v-if="editable && !hasPublished" link :disabled="dirty" @click="editRegions">划分图框与楼层</el-button>
            <p class="muted">画布下方可辅助确认，右侧可查看诊断与规划。</p>
          </details>
          <div v-if="detail.sheets.some(sheet => !sheet.planSheet)" class="cad-layer-tree">
            <strong>系统图和详图</strong>
            <el-button v-for="sheet in detail.sheets.filter(item => !item.planSheet)" :key="sheet.id" link
              @click="currentFloor && selectFloor(currentFloor); selectedSheetId = sheet.id">{{ sheet.sheetTitle }}</el-button>
          </div>
        </el-card>

        <div class="review-content" :class="{ 'review-readonly': !editable }">
          <el-card v-if="currentFloor && !isWithdrawn(currentFloor)" shadow="never">
            <div v-if="currentFloor.publishedFloorId" class="review-tools cad-wrap">
              <el-tag type="success">{{ currentFloor.proposedName }} 已更新台账</el-tag>
              <el-button v-if="canView(auth.user, '/building-workbench')" @click="router.push({ path: '/building-workbench', query: { floorId: currentFloor.publishedFloorId } })">查看楼栋管理</el-button>
              <el-button v-if="canView(auth.user, '/info-points')" @click="router.push({ path: '/info-points', query: { floorId: currentFloor.publishedFloorId } })">查看信息点管理</el-button>
              <el-button v-if="nextPending" type="primary" @click="selectFloor(nextPending)">继续复核 · {{ nextPending.proposedName }}</el-button>
            </div>
            <div v-else class="review-tools cad-wrap">
              <strong>{{ currentFloor.detectedLabel }} → {{ floorDestination(currentFloor) }}</strong>
              <span>房间 {{ currentFloor.rooms.filter(r => !isWithdrawn(r) && r.confirmed).length }}/{{ currentFloor.rooms.length - withdrawnRooms }} · 信息点 {{ currentFloor.points.filter(p => !isWithdrawn(p) && p.confirmed).length }}/{{ currentFloor.points.length - withdrawnPoints }} 已确认</span>
              <span>{{ mapAction(currentFloor) }}</span>
              <el-button v-if="editable && !earlyReview" type="primary" :loading="checkingFloor || publishing"
                :disabled="deleteBusy || !!assignmentRoom"
                @click="openPublishPreview(currentFloor)">确认本层并更新台账</el-button>
              <span v-else-if="!canOperate">需管理员更新台账</span>
            </div>
          </el-card>
          <div v-if="editable && !earlyReview && capacity && draftRequiredFloors > capacity.configured" class="capacity-row cad-wrap">
            <span>楼栋设置为 {{ capacity.configured }} 层，全部待建楼层入账后需要 {{ draftRequiredFloors }} 层。{{ dirty ? '请先保存草稿。' : '' }}</span>
            <el-button :disabled="dirty" @click="openCapacity">调整楼栋层数</el-button>
          </div>
          <details v-if="editable && !earlyReview && reviewIssues.length">
            <summary>上次保存时整份图纸有 {{ reviewIssues.length }} 项问题，更新时单独校验本层</summary>
            <ul class="issue-list"><li v-for="issue in reviewIssues" :key="issue">{{ issue }}</li></ul>
          </details>
          <el-card v-if="currentFloor?.mappingConflict && !currentFloor.publishedFloorId" shadow="never">
            <el-alert v-if="currentFloor.mappingConflict" type="warning" :closable="false" title="请核对文件、图名与发布楼层">
              {{ detail.originalFileName }} · {{ mainSheetTitle(currentFloor) }}
              <el-checkbox v-model="currentFloor.mappingAcknowledged" :disabled="!editable">确认用于 {{ floorDestination(currentFloor) }}</el-checkbox>
            </el-alert>

          </el-card>

          <el-card shadow="never">
            <div v-if="reviewSheets.length > 1" class="sheet-tabs">
              <el-button v-for="(sheet, index) in reviewSheets" :key="sheet.id" :type="sheet.id === selectedSheetId ? 'primary' : 'default'" @click="selectedSheetId = sheet.id">
                {{ sheet.sheetTitle || '图纸 ' + (index + 1) }}
              </el-button>
            </div>
            <div class="review-tools" v-if="advancedTools && selectedSheet?.hasGeometry">
              <el-checkbox-group v-model="visibleFeatures">
                <el-checkbox value="asset">资产</el-checkbox><el-checkbox value="route">管线</el-checkbox>
              </el-checkbox-group>
              <el-select v-if="overlayOptions.length" v-model="overlaySheets" multiple collapse-tags placeholder="叠加已配准专业图" style="width: 235px">
                <el-option v-for="sheet in overlayOptions" :key="sheet.id" :value="sheet.id" :label="sheet.sheetTitle" />
              </el-select>
              <el-tag v-if="selectedSheet.registration">已配准 <span v-if="selectedSheet.registration.residual !== undefined">· 残差 {{ selectedSheet.registration.residual.toFixed(2) }}</span></el-tag>
            </div>
            <el-alert v-if="selectedSheet?.previewIssue" type="warning" :closable="false" :title="selectedSheet.previewIssue">
              <span v-if="detail.status === 'QUEUED' || detail.status === 'PARSING'">正在处理图纸，完成后自动刷新。</span>
              <template v-else-if="editable && !earlyReview">
                <span>{{ dirty ? '请先保存草稿。' : '修复不会更改已保存的房间和信息点。' }}</span>
                <el-button link type="primary" :loading="repairing" :disabled="pollBlocked()" @click="repairDrawing">修复底图</el-button>
              </template>
              <span v-else-if="currentFloor?.publishedFloorId">已入账楼层只读，请通过新任务核对并更新底图。</span>
            </el-alert>
            <el-alert v-else-if="filteredEmpty || !backgroundVisible" type="info" :closable="false" title="当前显示设置已隐藏底图">
              <el-button link type="primary" @click="restoreDrawing">恢复底图显示</el-button>
            </el-alert>
            <div v-if="currentFloor" class="review-tools cad-wrap">
              <strong>楼层平面图</strong>
              <DrawingScaleTools v-if="selectedSheet?.scale && selectedSheet.previewUrl && !selectedSheet.previewIssue && !assignmentRoom"
                :key="selectedSheet.id" :scale="selectedSheet.scale" :url="selectedSheet.previewUrl"
                :title="selectedSheet.sheetTitle" :editable="editable && !earlyReview" :dirty="dirty" :save="saveCalibration" />
              <el-checkbox v-if="!assignmentRoom" v-model="backgroundVisible">CAD底图</el-checkbox>
              <el-checkbox-group v-if="!assignmentRoom" v-model="visibleFeatures" aria-label="显示标记">
                <el-checkbox value="room">房间</el-checkbox><el-checkbox value="point">信息点</el-checkbox>
                <el-checkbox v-if="currentFloor.rooms.some(r => areaText(r))" value="area" :disabled="!visibleFeatures.includes('room')">面积标注</el-checkbox>
              </el-checkbox-group>
              <el-button v-if="!assignmentRoom" link type="primary" @click="backgroundVisible = true; visibleFeatures = [...new Set([...visibleFeatures, 'room', 'point'])]">全部显示</el-button>
              <el-tag v-else>分配到 {{ assignmentRoom.proposedName }}</el-tag>
              <el-button @click="detailsCollapsed = !detailsCollapsed">{{ detailsCollapsed ? '展开详情' : '收起详情' }}</el-button>
              <template v-if="editable && !earlyReview && !assignmentRoom">
                <el-button :disabled="dirty || !currentFloor.primarySheetId" @click="beginAdd('ROOM')">新增房间</el-button>
                <el-button :disabled="dirty || !currentFloor.primarySheetId" @click="beginAdd('POINT')">新增点位</el-button>
              </template>
              <el-button v-if="adding" link type="primary" @click="adding = ''">请点击主图选址 · 取消</el-button>
              <el-button v-if="interaction === 'box'" link @click="interaction = undefined">取消框选</el-button>
            </div>
            <CadDrawingViewer :background-opacity="backgroundVisible || assignmentRoom ? backgroundStrength / 100 : 0" :width-meters="selectedSheet?.scale?.widthMeters" :picking="!!adding || moving || !!pendingAnchor" :url="sourceDiagramUrl" :markers="markers" :shapes="shapeLayers" :selected-key="selectedCandidateKey"
              :interaction="interaction" :interaction-key="selectedCandidateKey" @select="selectMarker"
              @pick="pickPosition" @box="handleBox" @polygon="savePolygon" @move="moveMarker" />
            <small class="muted">蓝色圈选 · 橙色待核对 · 绿色已确认 · 滚轮缩放，拖动画布。图内位置仅供参考。</small>
            <div v-if="advancedTools && editable && !assignmentRoom" class="review-tools">
              <el-button @click="previewAssistance('CONFIRM_FLOOR')">预览本层归属与确认</el-button>
              <el-button @click="previewAssistance('CONFIRM_ALL')">一键确认符合条件项</el-button>
              <el-button @click="previewAssistance('CONFIRM_ROOMS')">确认本层符合条件的房间</el-button>
              <el-button @click="previewAssistance('CONFIRM_POINTS')">确认筛选中符合条件的点位</el-button>
            </div>
            <div v-if="editable && !assignmentRoom && (advancedTools || !currentFloor || pendingAnchor)" class="detail-actions cad-wrap">
              <template v-if="currentFloor">
                <el-button :disabled="!selectedCandidateKey" @click="moving = !moving">{{ moving ? '请点击图纸设置位置' : '调整选中标记位置' }}</el-button>

              </template>
              <el-button v-if="!currentFloor && !hasPublished" :disabled="dirty" @click="editRegions">划分图框与楼层</el-button>
              <span v-if="pendingAnchor">请在{{ pendingAnchor.side === 'source' ? '来源图' : '主图' }}点击第 {{ pendingAnchor.index + 1 }} 个控制点</span>
              <span v-else-if="currentFloor">点击图纸读取坐标：{{ picked.x.toFixed(2) }}，{{ picked.y.toFixed(2) }}%</span>
            </div>
            <div v-if="editable && !assignmentRoom && !earlyReview && selectedSheet?.hasGeometry && (advancedTools || (interaction && interaction !== 'box') || !currentFloor)" class="review-tools cad-wrap">
              <el-button v-if="!hasPublished" :disabled="dirty" @click="boxPurpose = 'region'; drawnBox = undefined; localLayers = []; localDialog = true">局部重新识别</el-button>
              <el-button v-if="!hasPublished" :disabled="dirty" @click="chooseBox('region')">框选识别区域</el-button>
              <el-button @click="chooseBox('template')">框选学习符号</el-button>
              <el-button v-if="interaction && interaction !== 'box'" link @click="interaction = undefined">取消画布操作</el-button>
            </div>
          </el-card>
        </div>
        <el-card v-if="currentFloor" shadow="never" class="cad-evidence-card" v-show="!detailsCollapsed">
          <template v-if="assignmentRoom">
            <strong>分配信息点 · {{ assignmentRoom.proposedName }}</strong>
            <p>点击或框选点位，贴墙和未配准点请对照原图。转移前核对原房间。</p>
            <div class="review-tools">
              <el-button @click="assignRoomPoints(assignmentRoom)">选中边界内点位</el-button>
              <el-button @click="resetCandidateSelection">取消分配</el-button>
              <el-button type="primary" :loading="assisting || saving" :disabled="!assignableSelection.length || deleteBusy" @click="previewAssistance('ASSIGN_ROOM')">确认分配 {{ assignableSelection.length }} 个信息点</el-button>
              <el-button :disabled="!selectedPointIds.length || selectedPoints().some(p => p.roomCandidateId !== batchRoomId)" @click="detachPoints">解除归属</el-button>
            </div>
            <el-radio-group v-model="assignmentFilter" size="small" @change="clearPointSelection">
              <el-radio-button value="free">未分配</el-radio-button>
              <el-radio-button value="own">本房间待确认</el-radio-button>
              <el-radio-button value="all">全部</el-radio-button>
            </el-radio-group>
            <CadCandidateList :focus-revision="focusRevision" v-model="selectedPointIds" :all="activePoints" :rows="assignmentPoints" kind="P" assigning
              :editable="editable" :advanced="false" :deleted="false" :active-key="selectedCandidateKey" @box="startBox('P')" @locate="p => selectMarker('P' + p.id)">
              <template #default="{ row }">{{ ownerName(row) }}</template>
            </CadCandidateList>
          </template>
          <template v-else>
            <el-tabs :key="currentFloor.id" v-model="side">
              <el-tab-pane name="R" :label="'房间清单（' + (currentFloor.rooms.length - withdrawnRooms) + '）'">
                <el-checkbox v-model="showSkipped">未纳入 / 已删除（{{ withdrawnRooms }}）</el-checkbox>
                <CadCandidateList :focus-revision="focusRevision" v-model="selectedRoomIds" :rows="visibleRooms" :all="currentFloor.rooms" kind="R" @box="startBox('R')" @unconfirm="rows => undoConfirmation('rooms', rows)"
                  :active-key="selectedCandidateKey" :editable="editable" :advanced="advancedTools" :deleted="showSkipped"
                  @locate="r => locate('R', r)" @edit="editRoom" @confirm="rows => confirmRows(rows, [])"
                  @withdraw="rows => withdrawRows(rows, [])" @restore="restoreSelected" @remove="r => deleteCandidate('ROOM', r)"
                  @purge="clearPointSelection(); previewBatchDelete()">
                  <template #tools v-if="!earlyReview && selectedSheet?.hasGeometry">
                    <el-button link @click="interaction = 'move-marker'">调整位置</el-button>
                    <el-button link @click="interaction = shapeLayers.some(item => item.key === selectedCandidateKey) ? 'edit-room' : 'draw-room'">编辑边界</el-button>
                  </template>
                  <template #default="{ row }">{{ roomCounts.get(row.id) || 0 }} 点</template>
                  <template #note="{ row }">
                    <span v-if="row.proposedName === '房间'">待核实名称　</span>{{ areaText(row) }}
                    <span v-if="row.measurementWarning && row.proposedName === row.sourceText">{{ row.measurementWarning }}</span>
                  </template>
                </CadCandidateList>
                <section v-if="activeRoom" class="room-detail">
                  <strong>{{ activeRoom.proposedName }} · {{ roomCatalog.label(activeRoom.proposedClassification || activeRoom.proposedRoomType) }}</strong>
                  <p>已分配信息点（{{ roomPoints.length }}）</p>
                  <el-scrollbar max-height="90px">
                    <el-button v-for="p in roomPoints" :key="p.id" link type="primary" :title="p.proposedCode" @click="locate('P', p)">{{ p.cadLocalId || p.proposedCode || '待编号' }}</el-button>
                  </el-scrollbar>
                  <el-button v-if="editable && !isWithdrawn(activeRoom)" type="primary" class="assign" @click="startAssignment(activeRoom)">分配信息点</el-button>
                  <el-button v-if="advancedTools && editable" link @click="previewAssistance('CONFIRM_SPACE')">确认房间及合格点位</el-button>
                </section>
              </el-tab-pane>
              <el-tab-pane name="P" :label="'信息点清单（' + (currentFloor.points.length - withdrawnPoints) + '）'">
                <el-select v-model="candidateFilter" style="width: 160px" @change="clearPointSelection"><el-option label="全部点位" value="ALL" /><el-option label="房名归属待核对" value="ANCHOR" /><el-option label="待确认" value="UNCONFIRMED" /><el-option label="未分配房间" value="ROOM" /><el-option label="未配准主图" value="COORDINATE" /><el-option label="重复编号" value="DUPLICATE" /><el-option label="台账 ID 已存在" value="EXISTING" /></el-select>
                <el-checkbox v-model="showSkipped">未纳入 / 已删除（{{ withdrawnPoints }}）</el-checkbox>
                <CadCandidateList :focus-revision="focusRevision" v-model="selectedPointIds" :rows="filteredPoints" :all="currentFloor.points" kind="P" @box="startBox('P')" @unconfirm="rows => undoConfirmation('points', rows)"
                  :active-key="selectedCandidateKey" :editable="editable" :advanced="advancedTools" :deleted="showSkipped"
                  @locate="p => locate('P', p)" @edit="editPoint" @confirm="rows => confirmRows([], rows)"
                  @withdraw="rows => withdrawRows([], rows)" @restore="restoreSelected" @remove="p => deleteCandidate('POINT', p)"
                  @purge="clearRoomSelection(); previewBatchDelete()">
                  <template #tools v-if="!earlyReview && selectedSheet?.hasGeometry">
                    <el-button link @click="interaction = 'move-marker'">调整位置</el-button>
                  </template>
                  <template #default="{ row }">
                    {{ pointCatalog.label(row.serviceType) }} · {{ ownerName(row) }}
                    <span v-if="existingPointCodes.has(row.proposedCode)">台账 ID 已存在</span>
                    <span v-if="advancedTools && anchorReview(row)">待核对 · 图纸建议 {{ row.evidence?.evidence?.anchorName }}</span>
                    <span v-if="row.coordinateSheetId !== currentFloor.primarySheetId">待配准主图</span>
                  </template>
                </CadCandidateList>
                <p class="muted">归属只读，请从房间列表选择房间并分配信息点。</p>
                <el-button v-if="editable && selectedPoints().some(p => eligibleForAssignment(p) && !p.confirmed && !p.cadLocalId && !p.proposedCode)" @click="numberOpen = true">批量生成系统 ID</el-button>
              </el-tab-pane>
            </el-tabs>
          </template>

          <details v-if="advancedTools && !assignmentRoom">
            <summary>识别诊断</summary>
            <div v-for="group in pendingIssues" :key="group.name">
              <strong>{{ group.name }} · {{ group.rows.length }}</strong>
              <el-button v-for="r in group.rows" :key="r.id" link @click="locate(group.kind, r)">{{ r.proposedCode || '#' + r.id }}</el-button>
            </div>
          </details>
          <details v-if="advancedTools && !assignmentRoom"><summary>证据与规划候选</summary>
          <section v-if="selectedEvidence" class="candidate-evidence">
            <strong>{{ selectedEvidence.proposedCode || '待编号' }} · {{ selectedEvidence.confidenceLevel || '历史候选' }}</strong>
            <p v-if="selectedEvidence.issueMessage">{{ selectedEvidence.issueMessage }}</p>
            <div v-if="selectedEvidence.evidence?.evidence?.anchorName" class="muted">
              房名定位 · {{ selectedEvidence.evidence.evidence.anchorName }} · 图内距离 {{ selectedEvidence.evidence.evidence.anchorDistanceMm }} mm
              <div>相交墙线 {{ selectedEvidence.evidence.evidence.wallCrossings }} 条</div>
              <div v-if="selectedEvidence.evidence.evidence.alternativeNames?.length">备选 {{ selectedEvidence.evidence.evidence.alternativeNames.join('、') }}</div>
              仅供复核，不代表房间实际范围
            </div>
            <template v-for="(value, field) in selectedEvidence.evidence?.evidence" :key="field"><div v-if="typeof value === 'string'">{{ field }} · {{ value }}</div></template>
            <p v-if="selectedEvidence.evidence?.sourceHandles?.length">图元 {{ selectedEvidence.evidence.sourceHandles.join('、') }}</p>
            <el-button v-if="selectedEvidence.evidence?.mergeSuggestions?.length" link @click="panel = 'report'">查看融合报告</el-button>
          </section>
          <CadRecognitionAssets :rows="assets" :editable="editable" :selected-key="selectedCandidateKey"
            :decisions="decisions" :floors="detail.floors?.filter(f => !f.publishedFloorId) || []" :default-floor-id="currentFloor?.id"
            @locate="selectedCandidateKey = $event" @save="decision => decisions[`${decision.kind}-${decision.id}`] = decision" />
          </details>
        </el-card>
      </div>
    </template>
    <el-dialog v-model="floorReviewOpen" title="调整楼层与户型" width="min(560px, 94vw)" @closed="floorReview = undefined">
      <el-form v-if="floorReview && currentFloor" :model="floorReview" label-width="96px">
        <el-form-item label="识别楼层">{{ currentFloor.detectedLabel || '未识别' }}</el-form-item>
        <el-form-item v-if="!earlyReview" label="楼层处理">
          <el-radio-group v-model="floorReview.action">
            <el-radio-button value="CREATE">新建楼层</el-radio-button>
            <el-radio-button value="MATCH">关联已有楼层</el-radio-button>
            <el-radio-button value="SKIP">跳过</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <template v-if="floorReview.action === 'CREATE'">
          <el-form-item label="楼层号" required>
            <el-input-number v-model="floorReview.proposedFloorNo" :min="-2147483648" :max="2147483647" :controls="false" :precision="0" @change="changeDraftFloorNumber" />
          </el-form-item>
          <el-form-item label="楼层名称" required>
            <el-input v-model="floorReview.proposedName" maxlength="128" />
          </el-form-item>
        </template>
        <el-form-item v-if="!earlyReview && floorReview.action === 'MATCH'" label="已有楼层" required>
          <el-select v-model="floorReview.targetFloorId" @change="resetDraftMapPolicy" filterable placeholder="请选择">
            <el-option v-for="floor in floorsForBuilding()" :key="floor.id" :label="`${floor.name}（楼层号 ${floor.floorNo}）`" :value="floor.id" />
          </el-select>
        </el-form-item>
        <p v-if="floorReview.action === 'SKIP'">本层房间和信息点均不写入台账，可重新编辑楼层恢复。</p>
        <p v-if="earlyReview">识别完成后可关联已有楼层或跳过本层。</p>
        <el-form-item v-if="floorReview.action !== 'SKIP'" label="主户型图" required>
          <el-select v-model="floorReview.primarySheetId" @change="resetDraftMapPolicy" filterable placeholder="选择作为楼层底图发布的图纸">
            <el-option v-for="sheet in floorReviewSheets" :key="sheet.id" :label="sheet.sheetTitle" :value="sheet.id" />
          </el-select>
        </el-form-item>
        <div v-if="!earlyReview && floorReview.action === 'MATCH' && floorReviewTarget?.mapId" class="map-choice">
          <p>原图 V{{ floorReviewTarget.mapVersion }} · 已有 {{ floorReviewTarget.roomCount }} 房间 / {{ floorReviewTarget.pointCount }} 点 / {{ floorReviewTarget.rackCount }} 机柜</p>
          <div class="map-pair">
            <el-image v-for="(url, index) in [floorReviewTarget.mapUrl, floorReviewSheets.find(s => s.id === floorReview?.primarySheetId)?.previewUrl]"
              :key="index" :src="url" fit="contain" :preview-src-list="url ? [url] : []" preview-teleported />
          </div>
          <el-radio-group v-model="floorReview.mapPolicy" aria-label="底图处理">
            <el-radio value="KEEP">保留原户型图</el-radio>
            <el-radio value="UPDATE">更新为右侧主图，保留旧版本</el-radio>
          </el-radio-group>
          <p>{{ dirty || floorReview.targetFloorId !== targetFloorId(currentFloor) || floorReview.primarySheetId !== currentFloor.primarySheetId || floorReview.mapPolicy !== currentFloor.mapPolicy
            ? '保存草稿后核验坐标' : currentFloor.mapPlan?.issue || (currentFloor.mapPlan?.aligned ? '同源图框，沿用原坐标' : '无既有定位') }}</p>
        </div>
      </el-form>
      <el-alert v-if="floorReviewIssue" :title="floorReviewIssue" type="warning" :closable="false" show-icon />
      <p v-else-if="floorReview && floorReview.action !== 'SKIP' && !earlyReview" class="muted">应用后请核对房间和信息点，再确认本层并更新台账。</p>
      <template #footer>
        <el-button @click="floorReviewOpen = false">取消</el-button>
        <el-button type="primary" :disabled="!editable || !!floorReviewIssue" @click="applyFloorReview">应用到复核</el-button>
      </template>
    </el-dialog>
    <el-dialog :model-value="!!stagedDrawing" width="85vw" title="图框预览 · 原图只读" @close="closeStaged">
      <CadDrawingViewer v-if="stagedDrawing" :url="stagedDrawing" />
    </el-dialog>
    <el-dialog v-model="localDialog" :title="boxPurpose === 'template' ? '提取框内 CAD 图元' : '局部重新识别'" width="570px">
      <p>{{ selectedSheet?.sheetTitle }} · {{ drawnBox ? drawnBox.map(x => x.toFixed(2)).join(' / ') + '%' : '整张选中图纸' }}</p>
      <el-checkbox v-if="boxPurpose !== 'template'" v-model="pointsOnly">仅补点位，沿用已复核房间，不重算房间、资产及管线</el-checkbox>
      <el-select v-model="localLayers" multiple clearable filterable collapse-tags placeholder="选择识别图层，留空使用全部已启用图层" style="width: 100%">
        <el-option v-for="layer in layerDraft.filter(row => row.selected)" :key="layer.id" :value="layer.layerName" :label="layer.layerName" />
      </el-select>
      <template #footer><el-button type="primary" :loading="toolLoading" :disabled="!editable || dirty" @click="submitLocal">提交识别</el-button></template>
    </el-dialog>
    <el-dialog v-model="publishPreviewOpen" title="核对更新内容" width="650px" @closed="switchSetup = []">
      <strong>{{ detail?.buildingName }}</strong>
      <p>未确认项不会写入台账，已有正式房间和信息点不会被删除。更新后本层只读，可在楼栋管理中手动补充。</p>
      <div class="floor-publication-list">
        <div v-for="floor in publishFloors" :key="floor.id" class="floor-publication-item">
          <strong>{{ floor.detectedLabel }} → {{ floorDestination(floor) }}</strong>
          <span>{{ mainSheetTitle(floor) }} · {{ mapAction(floor) }}</span>
          <strong v-if="!isWithdrawn(floor) && ![...floor.rooms, ...floor.points].some(r => !isWithdrawn(r) && r.confirmed)">
            {{ mapAction(floor) === '保留原户型图' ? '保留原图，本次不新增资产' : '本次仅更新楼层平面图' }}，不写入房间、信息点及规划
          </strong>
        </div>
      </div>
      <el-descriptions :column="1" border>
        <el-descriptions-item v-for="(counts, key) in publishPlan" :key="key" :label="({cad_floor_candidates:'楼层',cad_room_candidates:'房间',cad_info_point_candidates:'信息点',CABINET:'机柜',DEVICE:'设备',ROUTE:'管线',TOPOLOGY:'规划连接'} as Record<string, string>)[key] || key">
          <span v-for="entry in counts" :key="entry.action" class="publish-count">{{ ({CREATE:'新建',MATCH:'关联已有',PLAN:'发布规划图层',SKIP:'不纳入',PENDING:'未确认，跳过'} as Record<string, string>)[entry.action] || entry.action }} {{ entry.count }}</span>
        </el-descriptions-item>
      </el-descriptions>
      <el-form v-for="item in switchSetup" :key="item.id" label-width="120px" class="review-tools cad-wrap">
        <strong>{{ item.label }}</strong>
        <el-form-item label="SNMP 版本"><el-select v-model="item.version"><el-option label="v1" value="v1" /><el-option label="v2c" value="v2c" /></el-select></el-form-item>
        <el-form-item label="SNMP 团体字"><el-input v-model="item.community" type="password" show-password autocomplete="off" /></el-form-item>
        <el-form-item label="管理 IP"><el-input v-model="item.ipAddress" /></el-form-item>
      </el-form>
      <template #footer><el-button @click="publishPreviewOpen = false">返回复核</el-button>
        <el-button type="primary" :loading="publishing" :disabled="switchSetup.some(item => !item.community.trim())" @click="publish">确认更新台账</el-button>
      </template>
    </el-dialog>
    <el-dialog v-model="roomEditorOpen" title="编辑房间候选" width="620px">
      <el-form v-if="editingRoom && currentFloor" label-width="100px" :disabled="!editable" @change="roomChanged">
        <el-form-item label="CAD文字">{{ editingRoom.sourceText }}</el-form-item>
        <el-form-item label="房间编号"><el-input v-model="editingRoom.proposedCode" maxlength="64" /></el-form-item>
        <el-form-item label="房间名称"><el-input v-model="editingRoom.proposedName" maxlength="128" /></el-form-item>
        <el-form-item label="类型"><el-select :model-value="editingRoom.proposedClassification || editingRoom.proposedRoomType"
          @change="(value: string) => { if (editingRoom) { editingRoom.proposedClassification = value; editingRoom.proposedRoomType = roomCatalog.entries.value.find(item => item.code === value)?.base_category || 'NORMAL'; roomChanged(); } }">
          <el-option v-for="item in roomCatalog.options(editingRoom.proposedClassification)" :key="item.code" :label="item.name" :value="item.code" :disabled="!item.enabled" />
        </el-select></el-form-item>
        <el-form-item label="处理"><el-select v-model="editingRoom.action" @change="roomChanged"><el-option label="新建" value="CREATE" /><el-option label="关联已有" value="MATCH" /><el-option label="跳过" value="SKIP" /></el-select></el-form-item>
        <el-form-item v-if="editingRoom.action === 'MATCH'" label="关联房间"><el-select v-model="editingRoom.targetRoomId" filterable clearable placeholder="先关联已有楼层，再选择房间" @change="roomChanged"><el-option v-for="room in roomsForCandidate(currentFloor)" :key="room.id" :label="`${room.name}（${room.code}）`" :value="room.id" /></el-select></el-form-item>
      </el-form>
      <template #footer><el-button @click="roomEditorOpen = false">完成编辑，返回复核</el-button></template>
    </el-dialog>
    <el-dialog v-model="pointEditorOpen" title="编辑信息点候选" width="660px">
      <el-form v-if="editingPoint && currentFloor" label-width="120px" :disabled="!editable" @change="editingPoint.confirmed = false">
        <el-form-item label="CAD原始ID">{{ editingPoint.cadLocalId }}</el-form-item>
        <el-form-item v-if="editingPoint.evidence?.evidence?.identifierConflict" label="编号证据冲突">
          <div>
            <div v-for="(item, index) in editingPoint.evidence.evidence.identifierEvidence" :key="index">
              {{ item.values.map(value => value.identifier).join('、') }} · {{ item.attributeTag || item.method }} · 图元 {{ item.sourceHandle }}<template v-if="item.leaderHandle"> · 引线 {{ item.leaderHandle }}</template>
            </div>
            <div>核对证据后，保存编号并逐项确认。</div>
          </div>
        </el-form-item>
        <el-form-item label="系统信息点ID"><el-input v-model="editingPoint.proposedCode" maxlength="64" /></el-form-item>
        <el-form-item label="类型"><el-select v-model="editingPoint.serviceType" @change="editingPoint.confirmed = false"><template #prefix><TypeIcon v-if="editingPoint.serviceType" point :code="editingPoint.serviceType" /></template><el-option v-for="item in pointCatalog.options(editingPoint.serviceType)" :key="item.code" :label="item.name" :value="item.code" :disabled="!item.enabled" /></el-select></el-form-item>
        <el-form-item label="所属房间">{{ ownerName(editingPoint) }} · 请从房间列表分配</el-form-item>
        <el-form-item label="处理"><el-select v-model="editingPoint.action" @change="editingPoint.confirmed = false; editingPoint.mergedIntoId = undefined"><el-option label="新建" value="CREATE" /><el-option label="跳过" value="SKIP" /></el-select></el-form-item>
        <el-form-item label="重复合并到"><el-select v-model="editingPoint.mergedIntoId" filterable clearable @change="editingPoint.action = editingPoint.mergedIntoId ? 'SKIP' : 'CREATE'; editingPoint.confirmed = false"><el-option v-for="point in currentFloor.points.filter(p => p.id !== editingPoint?.id && p.selected && p.action === 'CREATE' && !p.mergedIntoId)" :key="point.id" :label="`${point.cadLocalId}（${point.proposedCode}，#${point.id}）`" :value="point.id" /></el-select></el-form-item>
        <el-form-item label="识别提示">{{ editingPoint.issueMessage }}</el-form-item>
      </el-form>
      <template #footer><el-button @click="pointEditorOpen = false">完成编辑，返回复核</el-button></template>
    </el-dialog>
    <el-dialog v-model="numberOpen" title="生成系统 ID 草稿" width="min(480px, 95vw)">
      <p>仅处理无原编号且系统 ID 为空的选中点位，保留原图编号。应用后仍需逐项核实。</p>
      <el-form label-width="90px">
        <el-form-item label="编号前缀"><el-input v-model="numbering.prefix" maxlength="54" placeholder="英文字母、数字或短横线" /></el-form-item>
        <el-form-item label="起号"><el-input-number v-model="numbering.start" :min="0" :max="999999999" :precision="0" /></el-form-item>
        <el-form-item label="排序方向"><el-radio-group v-model="numbering.direction"><el-radio value="X">从左到右</el-radio><el-radio value="Y">从上到下</el-radio></el-radio-group></el-form-item>
      </el-form>
      <template #footer><el-button type="primary" :loading="assisting" :disabled="!numbering.prefix" @click="previewAssistance('NUMBER_POINTS')">预览编号</el-button></template>
    </el-dialog>
    <CadAssistanceDialog v-model="assistanceOpen" :result="assistance" :groups="reasonGroups" :editable="editable" :busy="saving"
      @apply="applyAssistance" @locate="locateAssistance" @select="selectReason">
      <template v-if="assignmentConflict && currentFloor" #mapping>
        <el-alert type="warning" :closable="false" :title="assignmentConflict.reason" />
        <p>文件 {{ detail?.originalFileName }} · 图名 {{ mainSheetTitle(currentFloor) }} · 识别楼层 {{ currentFloor.detectedLabel }}</p>
        <p>目标楼层　<strong>{{ currentFloor.detectedLabel }} → {{ floorDestination(currentFloor) }}</strong></p>
        <p>拟分配到 {{ assignmentRoom?.proposedName }} 的 {{ assignableSelection.length }} 个信息点尚未变更。请核对原图，楼层有误时先编辑楼层。</p>
      </template>
      <template v-if="assignmentConflict" #mappingActions>
        <el-button :disabled="!editable || assisting" @click="assistanceOpen = false; openFloorReview()">编辑楼层</el-button>
        <el-button type="primary" :loading="assisting" :disabled="!editable || !assignmentRoom || !assignableSelection.length"
          @click="confirmAssignmentFloor">确认目标楼层并分配</el-button>
      </template>
    </CadAssistanceDialog>
    <CadBatchDeleteDialog v-model="deleteOpen" :plan="deletePlan" :busy="deleting" @confirm="confirmBatchDelete" @closed="deletePlan = undefined" />
    <el-dialog v-model="capacityOpen" title="明确调整楼栋层数" width="540px">
      <p>当前设置 {{ capacity?.configured }} 层；已有 {{ capacity?.existing }} 层，本次新建 {{ capacity?.creating }} 层，发布后需要 {{ capacity?.required }} 层。</p>
      <p>确认后立即更新楼栋层数，不创建楼层；CAD成果仍需单独发布。</p>
      <el-input-number v-model="requestedFloorCount" :min="Math.max(1, capacity?.required || 1)" :precision="0" />
      <template #footer><el-button @click="capacityOpen = false">取消</el-button><el-button type="primary" :loading="capacitySaving" :disabled="!editable || dirty" @click="adjustCapacity">确认调整楼栋层数</el-button></template>
    </el-dialog>
    <el-dialog v-model="supplement" title="人工补录候选（使用当前主图点击坐标）" width="480px">
      <el-form label-width="90px"><el-form-item label="类型"><el-select v-model="addition.kind"><el-option label="房间" value="ROOM" /><el-option label="信息点" value="POINT" /></el-select></el-form-item><el-form-item label="编号"><el-input v-model="addition.code" maxlength="64" /></el-form-item><el-form-item v-if="addition.kind === 'ROOM'" label="房间名称"><el-input v-model="addition.name" maxlength="128" /></el-form-item></el-form>
      <template #footer><el-button :disabled="!editable || dirty" @click="addCandidate">添加候选</el-button></template>
    </el-dialog>
    <el-dialog v-model="registering" title="专业图配准" width="760px">
      <p>先保存复核。选择来源图，每行分别从来源图和主图拾取同一个建筑位置；三个位置不能共线。配准后仍须核对并确认候选。</p>
      <el-select v-model="sourceSheetId" placeholder="来源专业图"><el-option v-for="sheet in (currentFloor ? sheetsForFloor(currentFloor).filter(s => s.id !== currentFloor?.primarySheetId) : [])" :key="sheet.id" :label="sheet.sheetTitle" :value="sheet.id" /></el-select>
      <el-table :data="anchors">
        <el-table-column label="序号" width="60"><template #default="{ $index }">{{ $index + 1 }}</template></el-table-column>
        <el-table-column v-for="(label, key) in { sourceX: '源图 X', sourceY: '源图 Y', targetX: '主图 X', targetY: '主图 Y' }" :key="key" :label="label"><template #default="{ row }"><el-input-number v-model="row[key]" :min="0" :max="100" :controls="false" style="width: 110px" /></template></el-table-column>
        <el-table-column label="图上拾取" width="190"><template #default="{ $index }"><el-button link :disabled="!sourceSheetId" @click="captureAnchor($index, 'source')">取源图点</el-button><el-button link @click="captureAnchor($index, 'target')">取主图点</el-button></template></el-table-column>
      </el-table>
      <template #footer><el-button :disabled="!editable || dirty || !sourceSheetId" @click="registerSheet">应用配准并复核</el-button></template>
    </el-dialog>
    <el-dialog v-model="regionDialog" title="人工划分图框与楼层" width="1050px">
      <p>以下范围使用 CAD 原始坐标。可修改图框、拆分图纸及指定楼层号。识别完成后，在识别报告中选择要采纳的图纸和候选。</p>
      <el-table :data="regions">
        <el-table-column label="图纸标题" min-width="180"><template #default="{ row }"><el-input v-model="row.title" /></template></el-table-column>
        <el-table-column label="楼层号" width="100"><template #default="{ row }"><el-input-number v-model="row.floorNo" :controls="false" style="width: 80px" /></template></el-table-column>
        <el-table-column v-for="key in ['minX', 'minY', 'maxX', 'maxY']" :key="key" :label="key" width="145"><template #default="{ row }"><el-input-number v-model="row[key]" :controls="false" style="width: 125px" /></template></el-table-column>
        <el-table-column label="操作" align="center" width="120"><template #default="{ row, $index }"><el-button link @click="regions.push({ ...row })">复制</el-button><el-button link @click="regions.splice($index, 1)">删除</el-button></template></el-table-column>
      </el-table>
      <template #footer><el-button :disabled="!editable || dirty || !regions.length" @click="replaceRegions">按区域清单重新解析</el-button></template>
    </el-dialog>
    <el-dialog v-model="ruleDialog" title="楼栋 CAD 信息点识别规则" width="760px">
      <p>规则按当前楼栋维护，# 表示连续数字，例如 WL# 可识别 WL1、WL02。保存规则不会自动改动已复核结果。</p>
      <el-form inline>
        <el-form-item label="来源格式"><el-input v-model="ruleForm.sourcePattern" maxlength="128" placeholder="例如 WL#" /></el-form-item>
        <el-form-item label="信息点用途"><el-select v-model="ruleForm.serviceType" style="width: 170px"><el-option v-for="type in pointCatalog.options().filter(item => item.builtin)" :key="type.code" :label="type.name" :value="type.code" /></el-select></el-form-item>
        <el-form-item label="启用"><el-switch v-model="ruleForm.enabled" /></el-form-item>
        <el-button type="primary" :loading="ruleSaving" :disabled="!ruleForm.sourcePattern.trim()" @click="saveRule">{{ editingRuleId ? '保存修改' : '新增规则' }}</el-button>
      </el-form>
      <el-table :data="recognitionRules" max-height="360">
        <el-table-column prop="sourcePattern" label="来源格式" min-width="180" show-overflow-tooltip />
        <el-table-column prop="serviceType" label="信息点用途" min-width="160" show-overflow-tooltip />
        <el-table-column label="状态" align="center" width="90"><template #default="{ row }"><el-tag :type="row.enabled ? 'success' : 'info'">{{ row.enabled ? '启用' : '停用' }}</el-tag></template></el-table-column>
        <el-table-column label="操作" align="center" width="150"><template #default="{ row }"><el-button link @click="editRule(row)">编辑</el-button><el-button link type="danger" @click="deleteRule(row)">删除</el-button></template></el-table-column>
      </el-table>
    </el-dialog>
  </div>
</template>

<style scoped>
.review-entry.is-disabled {
  color: var(--el-text-color-disabled);
}
.review-entry.is-disabled:not(.is-link) {
  background: var(--el-fill-color-light);
  border-color: var(--el-border-color-light);
}
.cad-import-page { display: flex; flex-direction: column; gap: 14px; }
.review-readonly :deep(.el-table .el-input), .review-readonly :deep(.el-table .el-select), .review-readonly :deep(.el-table .el-checkbox) { pointer-events: none; opacity: 0.65; }
.upload-card, .detail-card { flex: none; }
.upload-row, .detail-toolbar, .detail-toolbar > div, .detail-actions, .sheet-tabs { display: flex; align-items: center; gap: 12px; }
.upload-row { min-height: 44px; flex-wrap: wrap; }
.cad-help-link { margin-left: auto; flex-shrink: 0; }
.upload-row > .el-button, .upload-tip { flex-shrink: 0; }
.review-tools, .capacity-row { display: flex; align-items: center; gap: 10px; margin: 12px 0; }
.capacity-row { justify-content: space-between; }
.row-actions { display: flex; gap: 12px; align-items: center; white-space: nowrap; }
.row-actions :deep(.el-button + .el-button) { margin-left: 0; }
.muted, .candidate-code { color: #64748b; font-size: 12px; }
.candidate-code { overflow-wrap: anywhere; line-height: 1.5; }
.issue-list { margin: 0; padding-left: 22px; line-height: 1.9; overflow-wrap: anywhere; }
.review-content :deep(.el-table .cell) { padding: 0 8px; }
.review-content :deep(.el-table .cad-row-withdrawn) { color: var(--el-text-color-secondary); background: var(--el-fill-color-lighter); }
.review-content :deep(.el-table__body .cell) { overflow-wrap: anywhere; }
.review-content :deep(.el-dialog .el-select) { width: 100%; }
.upload-row :deep(.el-upload-list) { position: absolute; margin-top: 4px; }
.upload-tip, .floor-item small { color: var(--el-text-color-secondary); font-size: 12px; }
.detail-toolbar { justify-content: space-between; }
.review-layout { display: grid; grid-template-columns: clamp(135px, 10vw, 190px) minmax(0, 1fr) clamp(325px, 25vw, 460px); gap: 14px; align-items: start; }
.floor-list-card { position: sticky; top: 0; }
.floor-item { display: flex; align-items: center; gap: 10px; padding: 12px 8px; border-bottom: 1px solid var(--el-border-color-lighter); cursor: pointer; }
.floor-item.active { background: var(--el-color-primary-light-9); }
.floor-item div { display: flex; min-width: 0; flex-direction: column; gap: 4px; }
.floor-review-summary { display: flex; flex-wrap: wrap; align-items: flex-start; justify-content: space-between; gap: 8px 16px; overflow-wrap: anywhere; }
.floor-publication-list { margin-bottom: 12px; }
.floor-publication-item { display: flex; flex-wrap: wrap; gap: 4px 12px; padding: 6px 0; overflow-wrap: anywhere; }
.review-content { display: flex; min-width: 0; flex-direction: column; gap: 14px; }
.sheet-tabs { margin-bottom: 12px; flex-wrap: wrap; }
.sheet-tabs :deep(.el-button) { max-width: 100%; height: auto; white-space: normal; overflow-wrap: anywhere; }
.sheet-tabs :deep(.el-button + .el-button) { margin-left: 0; }
.cad-nav :deep(.el-tabs__header) { margin-bottom: 0; }
.cad-layer-tree { display: flex; flex-direction: column; min-width: 0; gap: 7px; margin-top: 15px; }
.cad-layer-tree :deep(.el-checkbox__label) { white-space: nowrap; overflow: hidden; text-overflow: ellipsis; max-width: 108px; }
.cad-progress { margin: 10px 0; display: grid; grid-template-columns: minmax(180px, 330px) 1fr; gap: 18px; align-items: center; }
.cad-wrap { flex-wrap: wrap; }
.cad-evidence-card { min-width: 0; position: sticky; top: 0; max-height: 79vh; overflow: auto; }
summary { cursor: pointer; font-weight: 500; line-height: 1.8; }
.candidate-evidence { font-size: 13px; padding-bottom: 12px; overflow-wrap: anywhere; }
.publish-count { margin-right: 13px; }
@media (max-width: 1080px) { .review-layout { grid-template-columns: 150px minmax(0, 1fr); } .cad-evidence-card { position: static; grid-column: 2; } }
.review-layout.expanded { grid-template-columns: clamp(135px, 10vw, 190px) minmax(0, 1fr); }
@media (max-width: 960px) { .review-layout, .review-layout.expanded { grid-template-columns: 1fr; } .floor-list-card { position: static; } .cad-evidence-card { grid-column: 1; } }
.review-layout :deep(.el-card__body), .detail-card :deep(.el-card__body) { padding: 12px; }
.review-layout :deep(.el-button + .el-button), .detail-actions :deep(.el-button + .el-button) { margin-left: 0; }
.detail-toolbar, .detail-toolbar > div, .review-tools, .detail-actions { flex-wrap: wrap; gap: 8px; }
.floor-list-card h3 { margin: 0 0 12px; }
.floor-item { border: 1px solid transparent; background: #f6f8fc; border-radius: 7px; margin-bottom: 7px; }
.floor-item.active { border-color: var(--el-color-primary); color: var(--el-color-primary); }
.room-detail { border-top: 1px solid var(--el-border-color); padding-top: 14px; }
.assign { width: 100%; margin: 10px 0; }
:global(.cad-risk-list .el-message-box__message) { white-space: pre-line; overflow: auto; max-height: 52vh; overflow-wrap: anywhere; }
.map-choice { width: 100%; }
.map-pair { display: grid; grid-template-columns: 1fr 1fr; gap: 10px; }
.map-pair .el-image { width: 100%; height: 160px; background: #f2f5f8; }
.floor-publication-item { padding: 12px 0; border-bottom: 1px solid var(--el-border-color); align-items: center; }
.floor-publication-item strong { width: 100%; }
.floor-item small:first-of-type { color: #a05e00; }
.floor-item small.done { color: #16804a; }
@media (max-height: 820px) {
  .room-detail p { margin: 6px 0; }
  .review-content :deep(.cad-viewer__canvas) { height: 53vh; }
  .review-content :deep(.cad-viewer) { min-height: 380px; }
}
</style>
