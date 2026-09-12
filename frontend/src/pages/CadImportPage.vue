<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue';
import { useRouter } from 'vue-router';
import { ElMessage, ElMessageBox, type UploadFile, type UploadFiles, type TableInstance } from 'element-plus';
import http from '../api/http';
import CadDrawingViewer from '../components/CadDrawingViewer.vue';
import { useAuthStore } from '../stores/auth';
import { readApiErrorMessage } from '../utils/apiError';

interface Building { id: number; code: string; name: string }
interface FloorOption { id: number; buildingId: number; name: string; floorNo: number }
interface RoomOption { id: number; floorId: number; code: string; name: string; candidateRoomType: string }
interface CadSheet {
  bounds: { minX: number; minY: number; maxX: number; maxY: number };
  id: number; sheetTitle: string; floorLabel: string; professionalType: string; previewUrl?: string;
  selected: boolean; primaryFloorPlan: boolean; entityCount: number; confidence: number;
}
interface RoomCandidate {
  id: number; sourceText: string; proposedCode: string; proposedName: string; proposedRoomType: string;
  action: string; targetRoomId?: number; selected: boolean; confidence: number; issueMessage?: string;
  xPercent?: number; yPercent?: number; sourceSheetId?: number; coordinateSheetId?: number; confirmed: boolean;
}
interface PointCandidate {
  id: number; cadLocalId: string; proposedCode: string; serviceType: string; roomCandidateId?: number;
  action: string; selected: boolean; confidence: number; issueMessage?: string;
  xPercent?: number; yPercent?: number; sourceSheetId?: number; coordinateSheetId?: number; confirmed: boolean; mergedIntoId?: number;
}
interface FloorCandidate {
  id: number; detectedLabel: string; proposedName: string; proposedFloorNo?: number; action: string;
  targetFloorId?: number; primarySheetId?: number; selected: boolean; confidence: number; issueMessage?: string;
  rooms: RoomCandidate[]; points: PointCandidate[];
}
interface CadJob {
  reviewVersion: number;
  existingFloors: FloorOption[]; existingRooms: RoomOption[];
  floorCapacity: { configured: number; existing: number; creating: number; required: number };
  id: number; jobNo: string; buildingId: number; buildingName: string; originalFileName: string;
  fileSize: number; status: string; progress: number; errorMessage?: string; createdAt: string;
  sheets?: CadSheet[]; floors?: FloorCandidate[]; summary?: Record<string, unknown>;
}
interface RecognitionRule { id: number; buildingId: number; sourcePattern: string; serviceType: string; enabled: boolean }

const router = useRouter();
const auth = useAuthStore();
const canOperate = computed(() => ['SUPER_ADMIN', 'ADMIN'].includes(String(auth.user?.role || '').toUpperCase()));
const buildings = ref<Building[]>([]);
const jobs = ref<CadJob[]>([]);
const selectedBuildingId = ref<number>();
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
const editable = computed(() => canOperate.value && ['NEEDS_REVIEW', 'READY_TO_PUBLISH'].includes(detail.value?.status || ''));
const selectedCandidateKey = ref('');
const candidateFilter = ref('ALL');
const filteredPoints = computed(() => (currentFloor.value?.points || []).filter(p => candidateFilter.value === 'ALL' || (candidateFilter.value === 'UNCONFIRMED' && !p.confirmed) || (candidateFilter.value === 'ROOM' && !p.roomCandidateId) || (candidateFilter.value === 'COORDINATE' && p.coordinateSheetId !== currentFloor.value?.primarySheetId) || (candidateFilter.value === 'DUPLICATE' && currentFloor.value!.points.filter(q => q.proposedCode === p.proposedCode && q.selected && q.action === 'CREATE').length > 1)));
const markers = computed(() => [
  ...(currentFloor.value?.rooms || []).map(r => ({ key: `R${r.id}`, x: r.xPercent, y: r.yPercent, label: r.proposedName, confirmed: r.confirmed, sheet: r.coordinateSheetId })),
  ...(currentFloor.value?.points || []).map(p => ({ key: `P${p.id}`, x: p.xPercent, y: p.yPercent, label: p.proposedCode, confirmed: p.confirmed, sheet: p.coordinateSheetId }))
].filter(m => m.sheet === selectedSheetId.value && m.x != null && m.y != null).map(m => ({ ...m, x: Number(m.x), y: Number(m.y) })));
const picked = ref({ x: 50, y: 50 });
const moving = ref(false);
type AnchorSide = 'source' | 'target';
const pendingAnchor = ref<{ index: number; side: AnchorSide }>();
function pickPosition(x: number, y: number) {
  picked.value = { x, y };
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
  if (row) { row.xPercent = x; row.yPercent = y; row.coordinateSheetId = selectedSheetId.value; row.confirmed = false; moving.value = false; }
}
function locate(kind: string, row: RoomCandidate | PointCandidate) { selectedSheetId.value = row.coordinateSheetId; selectedCandidateKey.value = `${kind}${row.id}`; }
const supplement = ref(false);
const addition = ref({ kind: 'ROOM', code: '', name: '' });
async function addCandidate() {
  if (!detail.value || !currentFloor.value || dirty.value) return;
  try {
    const { data } = await http.post<CadJob>(`/cad/imports/${detail.value.id}/candidates`, { ...addition.value, floorCandidateId: currentFloor.value.id, reviewVersion: detail.value.reviewVersion, xPercent: picked.value.x, yPercent: picked.value.y });
    detail.value = data; savedPayload.value = JSON.stringify(buildReviewPayload()); supplement.value = false;
  } catch (e) { ElMessage.error(readApiErrorMessage(e, '补录失败')); }
}
const registering = ref(false);
const regionDialog = ref(false);
const regions = ref<{ title: string; floorNo?: number; minX: number; minY: number; maxX: number; maxY: number }[]>([]);
function editRegions() {
  regions.value = (detail.value?.sheets || []).map(s => ({ title: s.sheetTitle, floorNo: detail.value?.floors?.find(f => f.detectedLabel === s.floorLabel)?.proposedFloorNo, ...s.bounds }));
  regionDialog.value = true;
}
async function replaceRegions() {
  if (!detail.value || dirty.value) return;
  try {
    await ElMessageBox.confirm('将按完整区域清单重新解析，并清除本任务当前候选及复核。请确认保留了所有需要的图纸区域。', '重新划分图纸', { type: 'warning' });
    const { data } = await http.post<CadJob>(`/cad/imports/${detail.value.id}/regions`, { reviewVersion: detail.value.reviewVersion, regions: regions.value });
    detail.value = data; savedPayload.value = JSON.stringify(buildReviewPayload()); regionDialog.value = false; schedulePolling(data);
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
    detail.value = data; savedPayload.value = JSON.stringify(buildReviewPayload()); registering.value = false;
    selectedSheetId.value = currentFloor.value?.primarySheetId;
    ElMessage.success('已配准到主图，请检查标记并确认');
  } catch (e) { ElMessage.error(readApiErrorMessage(e, '配准失败')); }
}
type AssistanceOperation = 'MATCH_FLOORS' | 'MATCH_ROOMS' | 'ASSIGN_ROOM' | 'CONFIRM_ROOMS' | 'CONFIRM_POINTS' | 'CONFIRM_ALL';
interface AssistanceItem { kind: 'FLOOR' | 'ROOM' | 'POINT'; id: number; label: string; reason: string; values?: Record<string, unknown> }
interface AssistanceResult { reviewVersion: number; operation: AssistanceOperation; changes: AssistanceItem[]; skipped: AssistanceItem[]; unchanged: number }
const assisting = ref(false);
const assistance = ref<AssistanceResult>();
const assistanceOpen = ref(false);
const assistanceSnapshot = ref('');
const acknowledged = ref(false);
const assistanceNeedsAcknowledgement = computed(() => assistance.value?.operation.startsWith('CONFIRM'));
const selectedPointIds = ref<number[]>([]);
const pointTable = ref<TableInstance>();
function clearPointSelection() { selectedPointIds.value = []; pointTable.value?.clearSelection(); }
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
const drawingUnits = computed(() => String(detail.value?.summary?.units || 'UNITLESS'));
const draftCreatingFloors = computed(() => detail.value?.floors?.filter(f => f.selected && f.action === 'CREATE').length || 0);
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
function roomChanged() {
  if (!editingRoom.value) return;
  editingRoom.value.confirmed = false;
  currentFloor.value?.points.filter(p => p.roomCandidateId === editingRoom.value?.id).forEach(p => { p.confirmed = false; });
}
function editRoom(row: RoomCandidate) { editingRoom.value = row; roomEditorOpen.value = true; }
function editPoint(row: PointCandidate) { editingPoint.value = row; pointEditorOpen.value = true; }
function changeFloorTarget() {
  if (!currentFloor.value) return;
  const floor = currentFloor.value;
  const target = detail.value?.existingFloors.find(f => f.id === floor.targetFloorId);
  if (floor.action === 'MATCH' && target) floor.proposedFloorNo = target.floorNo;
  for (const room of floor.rooms) { room.confirmed = false; room.targetRoomId = undefined; if (room.action === 'MATCH') room.action = 'CREATE'; }
  for (const point of floor.points) point.confirmed = false;
}
function changePrimarySheet() {
  selectedSheetId.value = currentFloor.value?.primarySheetId;
  currentFloor.value?.rooms.forEach(r => { r.confirmed = false; });
  currentFloor.value?.points.forEach(p => { p.confirmed = false; });
}
async function previewAssistance(operation: AssistanceOperation) {
  if (!detail.value || !editable.value) return;
  assisting.value = true;
  try {
    const draft = buildReviewPayload();
    const snapshot = JSON.stringify(draft);
    const jobId = detail.value.id;
    const { data } = await http.post<AssistanceResult>(`/cad/imports/${jobId}/assistance`, {
      reviewVersion: detail.value.reviewVersion, draft, operation, floorCandidateId: currentFloor.value?.id,
      pointIds: operation === 'ASSIGN_ROOM' ? selectedPointIds.value : filteredPoints.value.map(p => p.id), roomCandidateId: batchRoomId.value
    });
    if (detail.value?.id !== jobId || JSON.stringify(buildReviewPayload()) !== snapshot) {
      ElMessage.warning('预览期间草稿已变化，请重新生成建议'); return;
    }
    assistance.value = data; assistanceSnapshot.value = snapshot; acknowledged.value = false; assistanceOpen.value = true;
  } catch (e) { ElMessage.error(readApiErrorMessage(e, '生成复核建议失败')); }
  finally { assisting.value = false; }
}
function applyAssistance() {
  if (!assistance.value || !detail.value || (assistanceNeedsAcknowledgement.value && !acknowledged.value)) return;
  if (JSON.stringify(buildReviewPayload()) !== assistanceSnapshot.value || detail.value.reviewVersion !== assistance.value.reviewVersion) {
    ElMessage.warning('草稿或复核版本已变化，请重新生成建议'); assistanceOpen.value = false; return;
  }
  for (const item of assistance.value.changes) {
    const rows: (FloorCandidate | RoomCandidate | PointCandidate)[] = item.kind === 'FLOOR' ? detail.value.floors || [] : item.kind === 'ROOM' ? detail.value.floors?.flatMap(f => f.rooms) || [] : detail.value.floors?.flatMap(f => f.points) || [];
    const row = rows?.find(r => r.id === item.id);
    if (row && item.values) Object.assign(row, item.values);
  }
  ElMessage.success(`已应用 ${assistance.value.changes.length} 项，${assistance.value.skipped.length} 项仍需处理；请保存复核`);
  assistanceOpen.value = false;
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
    detail.value = data; savedPayload.value = JSON.stringify(buildReviewPayload()); capacityOpen.value = false;
    await loadJobs(); ElMessage.success('楼栋层数已调整');
  } catch (e) { ElMessage.error(readApiErrorMessage(e, '调整楼栋层数失败')); }
  finally { capacitySaving.value = false; }
}

const currentFloor = computed(() => detail.value?.floors?.find((floor) => floor.id === activeFloorId.value));
const reviewIssues = computed(() => (detail.value?.summary?.reviewIssues as string[]) || []);
const recognitionWarnings = computed(() => (detail.value?.summary?.recognition as { warnings?: string[] })?.warnings || []);
const selectedSheet = computed(() => detail.value?.sheets?.find((sheet) => sheet.id === selectedSheetId.value));
const statusLabels: Record<string, string> = {
  UPLOADING: '上传中', UPLOADED: '已上传', PARSING: '解析中', NEEDS_REVIEW: '待复核',
  READY_TO_PUBLISH: '待发布', PUBLISHING: '发布中', PUBLISHED: '已发布', FAILED: '失败', CANCELLED: '已取消'
};
const serviceLabels: Record<string, string> = {
  DATA: '数据', VOICE: '语音', ACCESS_CONTROL: '门禁', SURVEILLANCE: '监控', AP: 'AP', PRINTER: '打印机', OTHER: '其他'
};
const professionalLabels: Record<string, string> = { WEAK_CURRENT: '弱电/综合布线', SECURITY: '监控/门禁', UNKNOWN: '未分类' };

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
  const { data } = await http.get('/buildings', { params: { current: 1, size: 500 } });
  buildings.value = data.records || [];
}

async function loadJobs() {
  const { data } = await http.get<CadJob[]>('/cad/imports');
  jobs.value = data;
}

async function openJob(id: number, quiet = false) {
  if (!quiet && dirty.value) {
    try { await ElMessageBox.confirm('当前复核修改尚未保存，是否放弃修改并打开任务？', '未保存修改', { type: 'warning' }); }
    catch { return; }
  }
  if (!quiet) loading.value = true;
  try {
    if (!quiet) {
      sourceSheetId.value = undefined;
      pendingAnchor.value = undefined;
      anchors.value = Array.from({ length: 3 }, () => ({ sourceX: 0, sourceY: 0, targetX: 0, targetY: 0 }));
    }
    const { data } = await http.get<CadJob>(`/cad/imports/${id}`);
    detail.value = data;
    selectedBuildingId.value = data.buildingId;
    clearPointSelection(); batchRoomId.value = undefined;
    assistanceOpen.value = false; roomEditorOpen.value = false; pointEditorOpen.value = false;
    savedPayload.value = JSON.stringify(buildReviewPayload());
    const firstFloor = data.floors?.[0];
    if (!activeFloorId.value || !data.floors?.some((floor) => floor.id === activeFloorId.value)) {
      activeFloorId.value = firstFloor?.id;
    }
    const preferredSheet = data.sheets?.find((sheet) => sheet.id === currentFloor.value?.primarySheetId)
      || data.sheets?.find((sheet) => sheet.floorLabel === currentFloor.value?.detectedLabel && sheet.selected);
    if (!selectedSheetId.value || !data.sheets?.some((sheet) => sheet.id === selectedSheetId.value)) {
      selectedSheetId.value = preferredSheet?.id || data.sheets?.[0]?.id;
    }
    schedulePolling(data);
  } finally {
    loading.value = false;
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
  if (pollTimer) window.clearTimeout(pollTimer);
  pollTimer = undefined;
  detail.value = undefined;
  activeFloorId.value = undefined;
  selectedSheetId.value = undefined;
  selectedCandidateKey.value = '';
}

function schedulePolling(job: CadJob) {
  if (pollTimer) window.clearTimeout(pollTimer);
  if (['UPLOADING', 'UPLOADED', 'PARSING', 'PUBLISHING'].includes(job.status)) {
    pollTimer = window.setTimeout(async () => {
      await Promise.all([openJob(job.id, true), loadJobs()]);
    }, 2500);
  }
}

function onFileChange(_file: UploadFile, files: UploadFiles) {
  uploadFiles.value = files.slice(-1);
}

async function upload() {
  const raw = uploadFiles.value[0]?.raw;
  if (!selectedBuildingId.value || !raw) {
    ElMessage.warning('请选择目标楼栋和 DXF 文件');
    return;
  }
  const form = new FormData();
  form.append('buildingId', String(selectedBuildingId.value));
  form.append('file', raw);
  uploading.value = true;
  try {
    const { data } = await http.post<CadJob>('/cad/imports', form, {
      headers: { 'Content-Type': 'multipart/form-data' },
      timeout: 10 * 60 * 1000
    });
    ElMessage.success('DXF 已上传，正在后台解析');
    uploadFiles.value = [];
    await loadJobs();
    await openJob(data.id);
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, 'DXF 上传失败'));
  } finally {
    uploading.value = false;
  }
}

function floorsForBuilding() {
  return detail.value?.existingFloors || [];
}

function targetFloorId(floor: FloorCandidate) {
  return floor.action === 'MATCH' ? floor.targetFloorId : undefined;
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
  clearPointSelection(); batchRoomId.value = undefined;
  const sheet = detail.value?.sheets?.find((item) => item.id === floor.primarySheetId) || sheetsForFloor(floor)[0];
  selectedSheetId.value = sheet?.id;
  sourceSheetId.value = undefined;
  pendingAnchor.value = undefined;
  anchors.value = Array.from({ length: 3 }, () => ({ sourceX: 0, sourceY: 0, targetX: 0, targetY: 0 }));
}

function buildReviewPayload() {
  const floors = detail.value?.floors || [];
  return {
    reviewVersion: detail.value?.reviewVersion,
    sheets: (detail.value?.sheets || []).map((sheet) => ({
      id: sheet.id, selected: sheet.selected, primaryFloorPlan: sheet.primaryFloorPlan
    })),
    floors: floors.map((floor) => ({
      id: floor.id, proposedName: floor.proposedName, proposedFloorNo: floor.proposedFloorNo,
      action: floor.action, targetFloorId: floor.targetFloorId, primarySheetId: floor.primarySheetId, selected: floor.selected
    })),
    rooms: floors.flatMap((floor) => floor.rooms.map((room) => ({
      id: room.id, proposedCode: room.proposedCode, proposedName: room.proposedName,
      proposedRoomType: room.proposedRoomType, action: room.action, targetRoomId: room.targetRoomId, selected: room.selected,
      confirmed: room.confirmed, xPercent: room.xPercent, yPercent: room.yPercent, coordinateSheetId: room.coordinateSheetId
    }))),
    points: floors.flatMap((floor) => floor.points.map((point) => ({
      id: point.id, proposedCode: point.proposedCode, serviceType: point.serviceType,
      roomCandidateId: point.roomCandidateId, action: point.action, selected: point.selected,
      targetInfoPointId: undefined, confirmed: point.confirmed, xPercent: point.xPercent, yPercent: point.yPercent, coordinateSheetId: point.coordinateSheetId, mergedIntoId: point.mergedIntoId
    })))
  };
}

async function saveReview() {
  if (!detail.value) return;
  saving.value = true;
  try {
    const { data } = await http.put<CadJob>(`/cad/imports/${detail.value.id}/review`, buildReviewPayload());
    detail.value = data;
    savedPayload.value = JSON.stringify(buildReviewPayload());
    ElMessage.success(data.status === 'READY_TO_PUBLISH' ? '复核已保存，任务可以发布' : '复核已保存，仍有阻断项');
    await loadJobs();
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, '复核保存失败'));
  } finally {
    saving.value = false;
  }
}

async function publish() {
  if (!detail.value || dirty.value) return;
  const floors = detail.value.floors?.filter(f => f.selected && f.action !== 'SKIP') || [];
  await ElMessageBox.confirm(
    `本次发布 ${floors.length} 层底图，新增 ${floors.filter(f => f.action === 'CREATE').length} 层、${floors.flatMap(f => f.rooms).filter(r => r.selected && r.action === 'CREATE').length} 个房间、${floors.flatMap(f => f.points).filter(p => p.selected && p.action === 'CREATE').length} 个信息点。请确认主图及所有位置已核对。`,
    '发布 CAD 识别成果',
    { type: 'warning', confirmButtonText: '确认发布', cancelButtonText: '取消' }
  );
  publishing.value = true;
  try {
    const { data } = await http.post<CadJob>(`/cad/imports/${detail.value.id}/publish`, undefined, { timeout: 2 * 60 * 1000, params: { reviewVersion: detail.value.reviewVersion } });
    detail.value = data;
    savedPayload.value = JSON.stringify(buildReviewPayload());
    ElMessage.success('CAD 识别成果已发布到楼栋资源台账');
    await Promise.all([loadJobs(), loadBaseData()]);
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, '发布失败'));
  } finally {
    publishing.value = false;
  }
}

async function retryParse() {
  if (!detail.value) return;
  if (['NEEDS_REVIEW', 'READY_TO_PUBLISH'].includes(detail.value.status)) {
    try {
      await ElMessageBox.confirm('将按楼栋当前识别规则重新解析，并清除该任务现有候选和未发布复核结果。', '按当前规则重新识别', { type: 'warning' });
    } catch (error) { if (error === 'cancel' || error === 'close') return; throw error; }
  }
  retrying.value = true;
  try {
    const { data } = await http.post<CadJob>(`/cad/imports/${detail.value.id}/parse`);
    detail.value = data;
    savedPayload.value = JSON.stringify(buildReviewPayload());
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

onMounted(async () => {
  loading.value = true;
  try {
    await Promise.all([loadBaseData(), loadJobs()]);
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, 'CAD 识别页面加载失败'));
  } finally {
    loading.value = false;
  }
});
onBeforeUnmount(() => pollTimer && window.clearTimeout(pollTimer));
</script>

<template>
  <div v-loading="loading" class="cad-import-page">
    <el-card shadow="never" class="upload-card">
      <div class="upload-row">
        <template v-if="canOperate">
        <el-select v-model="selectedBuildingId" filterable placeholder="选择已有目标楼栋" style="width: 260px">
          <el-option v-for="building in buildings" :key="building.id" :label="`${building.name}（${building.code}）`" :value="building.id" />
        </el-select>
        <el-upload
          v-model:file-list="uploadFiles"
          action="#"
          accept=".dxf"
          :auto-upload="false"
          :limit="1"
          :on-change="onFileChange"
        >
          <el-button>选择 DXF</el-button>
        </el-upload>
        <el-button type="primary" :loading="uploading" @click="upload">上传并识别</el-button>
        <el-button @click="openRules">维护识别规则</el-button>
        <span class="upload-tip">仅 ASCII DXF，最大 256 MiB</span>
        </template>
        <el-button class="cad-help-link" link type="primary" @click="openHelp">CAD识别使用帮助</el-button>
      </div>
    </el-card>

    <el-card shadow="never">
      <el-table :data="jobs" max-height="300" @row-dblclick="(row: CadJob) => openJob(row.id)">
        <el-table-column prop="jobNo" label="任务号" min-width="210" />
        <el-table-column prop="buildingName" label="目标楼栋" min-width="150" />
        <el-table-column prop="originalFileName" label="DXF 文件" min-width="220" show-overflow-tooltip />
        <el-table-column label="大小" width="110"><template #default="{ row }">{{ formatSize(row.fileSize) }}</template></el-table-column>
        <el-table-column label="状态" width="110"><template #default="{ row }"><el-tag :type="statusType(row.status)">{{ statusLabels[row.status] || row.status }}</el-tag></template></el-table-column>
        <el-table-column label="进度" width="160"><template #default="{ row }"><el-progress :percentage="row.progress" /></template></el-table-column>
        <el-table-column label="操作" width="100" fixed="right"><template #default="{ row }"><el-button link type="primary" @click="toggleJob(row)">{{ detail?.id === row.id ? '收起' : '查看' }}</el-button></template></el-table-column>
      </el-table>
    </el-card>

    <template v-if="detail">
      <el-card shadow="never" class="detail-card">
        <div class="detail-toolbar">
          <div>
            <el-tag :type="statusType(detail.status)">{{ statusLabels[detail.status] || detail.status }}</el-tag>
            <strong>{{ detail.jobNo }}</strong>
            <span>{{ detail.buildingName }} / {{ detail.originalFileName }}</span>
          </div>
          <div class="detail-actions">
            <el-button v-if="['FAILED', 'NEEDS_REVIEW', 'READY_TO_PUBLISH'].includes(detail.status) && canOperate" :loading="retrying" @click="retryParse">{{ detail.status === 'FAILED' ? '重新解析' : '按当前规则重新识别' }}</el-button>
            <el-button v-if="['NEEDS_REVIEW', 'READY_TO_PUBLISH'].includes(detail.status) && canOperate" :loading="saving" @click="saveReview">保存复核</el-button>
            <el-tag v-if="dirty" type="warning">有未保存修改</el-tag>
            <el-button v-if="detail.status === 'READY_TO_PUBLISH' && canOperate" type="primary" :disabled="dirty" :loading="publishing" @click="publish">发布到楼栋</el-button>
          </div>
        </div>
        <el-alert v-if="detail.errorMessage" :title="detail.errorMessage" type="error" :closable="false" show-icon />
        <el-alert
          :title="drawingUnits === 'UNITLESS' ? '图纸未声明长度单位：房间与信息点坐标仅用于图内相对定位，不能作为现场长度。' : `图纸单位：${drawingUnits}；系统发布的是图内相对位置，不作为现场测量长度。`"
          type="info"
          :closable="false"
          show-icon
        />
        <div v-if="capacity" class="capacity-row">
          <span>楼栋设置 {{ capacity.configured }} 层 · 已有 {{ capacity.existing }} 层 · 本次新建 {{ draftCreatingFloors }} 层 · 发布后共 {{ draftRequiredFloors }} 层</span>
          <el-button v-if="editable" :disabled="dirty" @click="openCapacity">调整楼栋层数</el-button>
        </div>
        <el-alert v-if="capacity && draftRequiredFloors > capacity.configured" type="warning" :closable="false" title="发布后楼层数量超过楼栋设置；请先保存复核，再明确调整层数，或跳过多余楼层。" />
        <div v-if="editable" class="review-tools">
          <el-button :loading="assisting" @click="previewAssistance('MATCH_FLOORS')">楼层匹配建议</el-button>
          <el-button :loading="assisting" @click="previewAssistance('CONFIRM_ALL')">一键确认符合条件项</el-button>
          <span class="muted">先查看处理清单，应用后保存复核</span>
        </div>
        <el-collapse v-model="issueOpen">
          <el-collapse-item v-if="reviewIssues.length" name="blockers" :title="`上次保存：${reviewIssues.length} 项发布阻断，点击查看`">
            <ul class="issue-list"><li v-for="issue in reviewIssues" :key="issue">{{ issue }}</li></ul>
          </el-collapse-item>
          <el-collapse-item v-if="recognitionWarnings.length" name="recognition" :title="`识别警告（${recognitionWarnings.length}），请结合原图核对`">
            <ul class="issue-list"><li v-for="issue in recognitionWarnings" :key="issue">{{ issue }}</li></ul>
          </el-collapse-item>
        </el-collapse>
      </el-card>

      <div v-if="detail.floors?.length" class="review-layout">
        <el-card shadow="never" class="floor-list-card">
          <div
            v-for="floor in detail.floors"
            :key="floor.id"
            class="floor-item"
            :class="{ active: floor.id === activeFloorId }"
            @click="selectFloor(floor)"
          >
            <el-checkbox v-model="floor.selected" :disabled="!editable" @click.stop />
            <div><strong>{{ floor.proposedName }}</strong><small>{{ floor.points.length }} 个点位 / {{ floor.rooms.length }} 个房间</small></div>
          </div>
        </el-card>

        <div v-if="currentFloor" class="review-content" :class="{ 'review-readonly': !editable }">
          <el-card shadow="never">
            <el-form inline label-width="88px" :disabled="!editable">
              <el-form-item label="处理方式">
                <el-select v-model="currentFloor.action" @change="changeFloorTarget" style="width: 130px"><el-option label="新建" value="CREATE" /><el-option label="关联已有" value="MATCH" /><el-option label="跳过" value="SKIP" /></el-select>
              </el-form-item>
              <el-form-item label="楼层名称"><el-input v-model="currentFloor.proposedName" style="width: 150px" /></el-form-item>
              <el-form-item label="楼层号"><el-input-number v-model="currentFloor.proposedFloorNo" :controls="false" style="width: 110px" /></el-form-item>
              <el-form-item v-if="currentFloor.action === 'MATCH'" label="已有楼层">
                <el-select v-model="currentFloor.targetFloorId" @change="changeFloorTarget" style="width: 180px"><el-option v-for="floor in floorsForBuilding()" :key="floor.id" :label="`${floor.name}（${floor.floorNo}）`" :value="floor.id" /></el-select>
              </el-form-item>
              <el-form-item label="主户型图">
                <el-select v-model="currentFloor.primarySheetId" style="width: 230px" @change="changePrimarySheet">
                  <el-option v-for="sheet in sheetsForFloor(currentFloor)" :key="sheet.id" :label="sheet.sheetTitle" :value="sheet.id" />
                </el-select>
              </el-form-item>
            </el-form>
          </el-card>

          <el-card shadow="never">
            <div class="sheet-tabs">
              <el-button v-for="sheet in sheetsForFloor(currentFloor)" :key="sheet.id" :type="sheet.id === selectedSheetId ? 'primary' : 'default'" @click="selectedSheetId = sheet.id">
                {{ professionalLabels[sheet.professionalType] || sheet.professionalType }}（{{ sheet.entityCount }}）
              </el-button>
            </div>
            <CadDrawingViewer :url="selectedSheet?.previewUrl" :markers="markers" :selected-key="selectedCandidateKey" @select="selectedCandidateKey = $event" @pick="pickPosition" />
            <div v-if="editable" class="detail-actions">
              <el-button :disabled="!selectedCandidateKey" @click="moving = !moving">{{ moving ? '请点击图纸设置位置' : '调整选中标记位置' }}</el-button>
              <el-button :disabled="dirty || selectedSheetId !== currentFloor.primarySheetId" @click="supplement = true">补录房间/点位</el-button>
              <el-button :disabled="dirty" @click="registering = true">专业图配准到主图</el-button>
              <el-button :disabled="dirty" @click="editRegions">划分图框与楼层</el-button>
              <span v-if="pendingAnchor">请在{{ pendingAnchor.side === 'source' ? '来源图' : '主图' }}点击第 {{ pendingAnchor.index + 1 }} 个控制点</span>
              <span v-else>点击图纸读取坐标：{{ picked.x.toFixed(2) }}，{{ picked.y.toFixed(2) }}%</span>
            </div>
          </el-card>

          <el-card shadow="never">
            <el-tabs>
              <el-tab-pane :label="`房间候选（${currentFloor.rooms.length}）`">
                <div v-if="editable" class="review-tools">
                  <el-button :loading="assisting" @click="previewAssistance('MATCH_ROOMS')">已有房间匹配建议</el-button>
                  <el-button :loading="assisting" @click="previewAssistance('CONFIRM_ROOMS')">确认本层符合条件的房间</el-button>
                </div>
                <el-table :data="currentFloor.rooms" max-height="520" row-key="id">
                  <el-table-column label="纳入" width="60"><template #default="{ row }"><el-checkbox v-model="row.selected" :disabled="!editable" aria-label="纳入发布" @change="row.confirmed = false" /></template></el-table-column>
                  <el-table-column label="确认" width="60"><template #default="{ row }"><el-checkbox v-model="row.confirmed" aria-label="房间已确认" :disabled="!editable || !row.selected || row.action === 'SKIP' || row.coordinateSheetId !== currentFloor.primarySheetId" /></template></el-table-column>
                  <el-table-column label="房间" min-width="170"><template #default="{ row }"><div>{{ row.proposedName }}</div><div class="muted">{{ row.proposedCode }}</div><div v-if="row.action === 'MATCH'" class="muted">关联：{{ roomsForCandidate(currentFloor).find(r => r.id === row.targetRoomId)?.name || '尚未选择' }}</div></template></el-table-column>
                  <el-table-column label="类型" width="96"><template #default="{ row }">{{ row.proposedRoomType === 'WIRING' ? '配线间' : '普通房间' }}</template></el-table-column>
                  <el-table-column label="处理" width="80"><template #default="{ row }">{{ { CREATE: '新建', MATCH: '关联', SKIP: '跳过' }[row.action as string] }}</template></el-table-column>
                  <el-table-column label="位置状态" min-width="120"><template #default="{ row }">{{ row.coordinateSheetId === currentFloor.primarySheetId ? '主图位置' : '待配准主图' }}</template></el-table-column>
                  <el-table-column label="操作" width="124"><template #default="{ row }"><div class="row-actions"><el-button link @click="locate('R', row)">定位</el-button><el-button link type="primary" :disabled="!editable" @click="editRoom(row)">编辑</el-button></div></template></el-table-column>
                </el-table>
              </el-tab-pane>
              <el-tab-pane :label="`信息点候选（${currentFloor.points.length}）`">
                <div class="review-tools">
                  <el-select v-model="candidateFilter" style="width: 160px" @change="clearPointSelection"><el-option label="全部点位" value="ALL" /><el-option label="待确认" value="UNCONFIRMED" /><el-option label="未分配房间" value="ROOM" /><el-option label="未配准主图" value="COORDINATE" /><el-option label="重复编号" value="DUPLICATE" /></el-select>
                  <el-button v-if="editable" :loading="assisting" @click="previewAssistance('CONFIRM_POINTS')">确认筛选中符合条件的点位</el-button>
                </div>
                <div v-if="editable" class="review-tools">
                  <span>已选择 {{ selectedPointIds.length }} 项</span>
                  <el-select v-model="batchRoomId" placeholder="批量分配到房间" filterable clearable style="width: 220px"><el-option v-for="room in currentFloor.rooms.filter(r => r.selected && r.action !== 'SKIP')" :key="room.id" :label="`${room.proposedName}（${room.proposedCode}）`" :value="room.id" /></el-select>
                  <el-button :loading="assisting" :disabled="!selectedPointIds.length || !batchRoomId" @click="previewAssistance('ASSIGN_ROOM')">预览分配</el-button>
                </div>
                <el-table ref="pointTable" :data="filteredPoints" max-height="520" row-key="id" @selection-change="(rows: PointCandidate[]) => selectedPointIds = rows.map(r => r.id)">
                  <el-table-column v-if="editable" type="selection" width="44" :selectable="(row: PointCandidate) => row.selected && row.action === 'CREATE'" />
                  <el-table-column label="纳入" width="60"><template #default="{ row }"><el-checkbox v-model="row.selected" aria-label="纳入发布" :disabled="!editable" @change="row.confirmed = false" /></template></el-table-column>
                  <el-table-column label="确认" width="60"><template #default="{ row }"><el-checkbox v-model="row.confirmed" aria-label="信息点已确认" :disabled="!editable || !row.selected || row.action === 'SKIP' || !row.roomCandidateId || row.coordinateSheetId !== currentFloor.primarySheetId" /></template></el-table-column>
                  <el-table-column label="信息点" min-width="180"><template #default="{ row }"><div>{{ row.cadLocalId }} · {{ serviceLabels[row.serviceType] }}</div><div class="candidate-code">{{ row.proposedCode }}</div></template></el-table-column>
                  <el-table-column label="所属房间" min-width="140"><template #default="{ row }">{{ currentFloor.rooms.find(r => r.id === row.roomCandidateId)?.proposedName || '未分配' }}<div v-if="row.coordinateSheetId !== currentFloor.primarySheetId" class="muted">待配准主图</div></template></el-table-column>
                  <el-table-column label="处理" width="80"><template #default="{ row }">{{ row.mergedIntoId ? '合并' : row.action === 'SKIP' ? '跳过' : '新建' }}</template></el-table-column>
                  <el-table-column label="操作" width="124"><template #default="{ row }"><div class="row-actions"><el-button link @click="locate('P', row)">定位</el-button><el-button link type="primary" :disabled="!editable" @click="editPoint(row)">编辑</el-button></div></template></el-table-column>
                </el-table>
              </el-tab-pane>
            </el-tabs>
          </el-card>
        </div>
      </div>
    </template>
    <el-dialog v-model="roomEditorOpen" title="编辑房间候选" width="620px">
      <el-form v-if="editingRoom && currentFloor" label-width="100px" :disabled="!editable" @change="roomChanged">
        <el-form-item label="CAD文字">{{ editingRoom.sourceText }}</el-form-item>
        <el-form-item label="房间编号"><el-input v-model="editingRoom.proposedCode" maxlength="64" /></el-form-item>
        <el-form-item label="房间名称"><el-input v-model="editingRoom.proposedName" maxlength="128" /></el-form-item>
        <el-form-item label="类型"><el-select v-model="editingRoom.proposedRoomType" @change="roomChanged"><el-option label="普通房间" value="NORMAL" /><el-option label="配线间" value="WIRING" /></el-select></el-form-item>
        <el-form-item label="处理"><el-select v-model="editingRoom.action" @change="roomChanged"><el-option label="新建" value="CREATE" /><el-option label="关联已有" value="MATCH" /><el-option label="跳过" value="SKIP" /></el-select></el-form-item>
        <el-form-item v-if="editingRoom.action === 'MATCH'" label="关联房间"><el-select v-model="editingRoom.targetRoomId" filterable clearable placeholder="先关联已有楼层，再选择房间" @change="roomChanged"><el-option v-for="room in roomsForCandidate(currentFloor)" :key="room.id" :label="`${room.name}（${room.code}）`" :value="room.id" /></el-select></el-form-item>
      </el-form>
      <template #footer><el-button @click="roomEditorOpen = false">完成编辑，返回复核</el-button></template>
    </el-dialog>
    <el-dialog v-model="pointEditorOpen" title="编辑信息点候选" width="660px">
      <el-form v-if="editingPoint && currentFloor" label-width="120px" :disabled="!editable" @change="editingPoint.confirmed = false">
        <el-form-item label="CAD原始ID">{{ editingPoint.cadLocalId }}</el-form-item>
        <el-form-item label="系统信息点ID"><el-input v-model="editingPoint.proposedCode" maxlength="64" /></el-form-item>
        <el-form-item label="类型"><el-select v-model="editingPoint.serviceType" @change="editingPoint.confirmed = false"><el-option v-for="(label, value) in serviceLabels" :key="value" :label="label" :value="value" /></el-select></el-form-item>
        <el-form-item label="所属房间"><el-select v-model="editingPoint.roomCandidateId" filterable clearable @change="editingPoint.confirmed = false"><el-option v-for="room in currentFloor.rooms.filter(r => r.selected && r.action !== 'SKIP')" :key="room.id" :label="`${room.proposedName}（${room.proposedCode}）`" :value="room.id" /></el-select></el-form-item>
        <el-form-item label="处理"><el-select v-model="editingPoint.action" @change="editingPoint.confirmed = false; editingPoint.mergedIntoId = undefined"><el-option label="新建" value="CREATE" /><el-option label="跳过" value="SKIP" /></el-select></el-form-item>
        <el-form-item label="重复合并到"><el-select v-model="editingPoint.mergedIntoId" filterable clearable @change="editingPoint.action = editingPoint.mergedIntoId ? 'SKIP' : 'CREATE'; editingPoint.confirmed = false"><el-option v-for="point in currentFloor.points.filter(p => p.id !== editingPoint?.id && p.selected && p.action === 'CREATE' && !p.mergedIntoId)" :key="point.id" :label="`${point.cadLocalId}（${point.proposedCode}，#${point.id}）`" :value="point.id" /></el-select></el-form-item>
        <el-form-item label="识别提示">{{ editingPoint.issueMessage }}</el-form-item>
      </el-form>
      <template #footer><el-button @click="pointEditorOpen = false">完成编辑，返回复核</el-button></template>
    </el-dialog>
    <el-dialog v-model="assistanceOpen" title="复核辅助处理清单" width="780px">
      <template v-if="assistance">
        <p>可处理 {{ assistance.changes.length }} 项，需人工处理 {{ assistance.skipped.length }} 项，未变更 {{ assistance.unchanged }} 项。</p>
        <el-tabs><el-tab-pane :label="`可处理（${assistance.changes.length}）`"><el-table :data="assistance.changes" max-height="380"><el-table-column prop="label" label="候选" min-width="220" /><el-table-column prop="reason" label="拟执行操作" min-width="320" /></el-table></el-tab-pane><el-tab-pane :label="`需人工处理（${assistance.skipped.length}）`"><el-table :data="assistance.skipped" max-height="380"><el-table-column prop="label" label="候选" min-width="220" /><el-table-column prop="reason" label="原因" min-width="320" /></el-table></el-tab-pane></el-tabs>
        <el-checkbox v-if="assistanceNeedsAcknowledgement" v-model="acknowledged">我已对照图纸核对本次可处理项的位置、房间及编号</el-checkbox>
        <p class="muted">应用只修改当前草稿，保存复核后才会重新检查发布条件。</p>
      </template>
      <template #footer><el-button @click="assistanceOpen = false">取消</el-button><el-button type="primary" :disabled="!editable || !assistance?.changes.length || (assistanceNeedsAcknowledgement && !acknowledged)" @click="applyAssistance">应用到复核草稿</el-button></template>
    </el-dialog>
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
      <p>以下范围使用 CAD 原始坐标。可修改图框范围、复制区域拆分图纸、删除不需要的区域、指定楼层号。重新解析会替换全部候选，请保留完整区域清单。</p>
      <el-table :data="regions">
        <el-table-column label="图纸标题" min-width="180"><template #default="{ row }"><el-input v-model="row.title" /></template></el-table-column>
        <el-table-column label="楼层号" width="100"><template #default="{ row }"><el-input-number v-model="row.floorNo" :controls="false" style="width: 80px" /></template></el-table-column>
        <el-table-column v-for="key in ['minX', 'minY', 'maxX', 'maxY']" :key="key" :label="key" width="145"><template #default="{ row }"><el-input-number v-model="row[key]" :controls="false" style="width: 125px" /></template></el-table-column>
        <el-table-column label="操作" width="120"><template #default="{ row, $index }"><el-button link @click="regions.push({ ...row })">复制</el-button><el-button link @click="regions.splice($index, 1)">删除</el-button></template></el-table-column>
      </el-table>
      <template #footer><el-button :disabled="!editable || dirty || !regions.length" @click="replaceRegions">按区域清单重新解析</el-button></template>
    </el-dialog>
    <el-dialog v-model="ruleDialog" title="楼栋 CAD 信息点识别规则" width="760px">
      <p>规则按当前楼栋维护，# 表示连续数字，例如 WL# 可识别 WL1、WL02。保存规则不会自动改动已复核结果。</p>
      <el-form inline>
        <el-form-item label="来源格式"><el-input v-model="ruleForm.sourcePattern" maxlength="128" placeholder="例如 WL#" /></el-form-item>
        <el-form-item label="信息点类型"><el-select v-model="ruleForm.serviceType" style="width: 170px"><el-option v-for="type in ['DATA','VOICE','ACCESS_CONTROL','SURVEILLANCE','AP','PRINTER','OTHER']" :key="type" :label="type" :value="type" /></el-select></el-form-item>
        <el-form-item label="启用"><el-switch v-model="ruleForm.enabled" /></el-form-item>
        <el-button type="primary" :loading="ruleSaving" :disabled="!ruleForm.sourcePattern.trim()" @click="saveRule">{{ editingRuleId ? '保存修改' : '新增规则' }}</el-button>
      </el-form>
      <el-table :data="recognitionRules" max-height="360">
        <el-table-column prop="sourcePattern" label="来源格式" min-width="180" />
        <el-table-column prop="serviceType" label="信息点类型" min-width="160" />
        <el-table-column label="状态" width="90"><template #default="{ row }"><el-tag :type="row.enabled ? 'success' : 'info'">{{ row.enabled ? '启用' : '停用' }}</el-tag></template></el-table-column>
        <el-table-column label="操作" width="150"><template #default="{ row }"><el-button link @click="editRule(row)">编辑</el-button><el-button link type="danger" @click="deleteRule(row)">删除</el-button></template></el-table-column>
      </el-table>
    </el-dialog>
  </div>
</template>

<style scoped>
.cad-import-page { display: flex; flex-direction: column; gap: 14px; }
.review-readonly :deep(.el-table .el-input), .review-readonly :deep(.el-table .el-select), .review-readonly :deep(.el-table .el-checkbox) { pointer-events: none; opacity: 0.65; }
.upload-card, .detail-card { flex: none; }
.upload-row, .detail-toolbar, .detail-toolbar > div, .detail-actions, .sheet-tabs { display: flex; align-items: center; gap: 12px; }
.upload-row { min-height: 44px; flex-wrap: nowrap; }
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
.review-content :deep(.el-table__body .cell) { overflow-wrap: anywhere; }
.review-content :deep(.el-dialog .el-select) { width: 100%; }
.upload-row :deep(.el-upload-list) { position: absolute; margin-top: 4px; }
.upload-tip, .floor-item small { color: var(--el-text-color-secondary); font-size: 12px; }
.detail-toolbar { justify-content: space-between; }
.review-layout { display: grid; grid-template-columns: 200px minmax(0, 1fr); gap: 14px; align-items: start; }
.floor-list-card { position: sticky; top: 0; }
.floor-item { display: flex; align-items: center; gap: 10px; padding: 12px 8px; border-bottom: 1px solid var(--el-border-color-lighter); cursor: pointer; }
.floor-item.active { background: var(--el-color-primary-light-9); }
.floor-item div { display: flex; min-width: 0; flex-direction: column; gap: 4px; }
.review-content { display: flex; min-width: 0; flex-direction: column; gap: 14px; }
.sheet-tabs { margin-bottom: 12px; flex-wrap: wrap; }
.sheet-tabs :deep(.el-button + .el-button) { margin-left: 0; }
@media (max-width: 1250px) { .review-layout { grid-template-columns: 1fr; } .floor-list-card { position: static; } }
</style>
