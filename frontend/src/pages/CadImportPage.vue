<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue';
import { ElMessage, ElMessageBox, type UploadFile, type UploadFiles } from 'element-plus';
import http from '../api/http';
import CadDrawingViewer from '../components/CadDrawingViewer.vue';
import { useAuthStore } from '../stores/auth';
import { readApiErrorMessage } from '../utils/apiError';

interface Building { id: number; code: string; name: string }
interface FloorOption { id: number; buildingId: number; name: string; floorNo: number }
interface RoomOption { id: number; floorId: number; code: string; name: string }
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
  id: number; jobNo: string; buildingId: number; buildingName: string; originalFileName: string;
  fileSize: number; status: string; progress: number; errorMessage?: string; createdAt: string;
  sheets?: CadSheet[]; floors?: FloorCandidate[]; summary?: Record<string, unknown>;
}

const auth = useAuthStore();
const canOperate = computed(() => ['SUPER_ADMIN', 'ADMIN'].includes(String(auth.user?.role || '').toUpperCase()));
const buildings = ref<Building[]>([]);
const floorOptions = ref<FloorOption[]>([]);
const roomOptions = ref<RoomOption[]>([]);
const jobs = ref<CadJob[]>([]);
const selectedBuildingId = ref<number>();
const uploadFiles = ref<UploadFiles>([]);
const uploading = ref(false);
const loading = ref(false);
const retrying = ref(false);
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
function confirmVisiblePoints() {
  for (const point of filteredPoints.value) if (point.roomCandidateId && point.coordinateSheetId === currentFloor.value?.primarySheetId) point.confirmed = true;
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
  const [buildingResponse, floorResponse, roomResponse] = await Promise.all([
    http.get('/buildings', { params: { current: 1, size: 500 } }),
    http.get('/floors/options'),
    http.get('/rooms', { params: { current: 1, size: 2000 } })
  ]);
  buildings.value = buildingResponse.data.records || [];
  floorOptions.value = floorResponse.data.records || [];
  roomOptions.value = roomResponse.data.records || [];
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
  return floorOptions.value.filter((floor) => floor.buildingId === detail.value?.buildingId);
}

function targetFloorId(floor: FloorCandidate) {
  return floor.action === 'MATCH' ? floor.targetFloorId : undefined;
}

function roomsForCandidate(floor: FloorCandidate) {
  const floorId = targetFloorId(floor);
  return floorId ? roomOptions.value.filter((room) => room.floorId === floorId) : [];
}

function sheetsForFloor(floor: FloorCandidate) {
  return detail.value?.sheets?.filter((sheet) => sheet.floorLabel === floor.detectedLabel) || [];
}

function selectFloor(floor: FloorCandidate) {
  activeFloorId.value = floor.id;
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
    <el-alert
      title="整栋多层 DXF 先解析为候选，复核通过后才会一次发布；上传不会直接修改楼栋资源。"
      type="info"
      :closable="false"
      show-icon
    />

    <el-card v-if="canOperate" shadow="never" class="upload-card">
      <div class="upload-row">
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
        <span class="upload-tip">仅 ASCII DXF，最大 256 MiB</span>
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
            <el-button v-if="detail.status === 'FAILED' && canOperate" :loading="retrying" @click="retryParse">重新解析</el-button>
            <el-button v-if="['NEEDS_REVIEW', 'READY_TO_PUBLISH'].includes(detail.status) && canOperate" :loading="saving" @click="saveReview">保存复核</el-button>
            <el-tag v-if="dirty" type="warning">有未保存修改</el-tag>
            <el-button v-if="detail.status === 'READY_TO_PUBLISH' && canOperate" type="primary" :disabled="dirty" :loading="publishing" @click="publish">发布到楼栋</el-button>
          </div>
        </div>
        <el-alert v-if="detail.errorMessage" :title="detail.errorMessage" type="error" :closable="false" show-icon />
        <el-alert v-for="(issue, index) in reviewIssues" :key="index" :title="issue" type="warning" :closable="false" />
        <el-alert v-for="(issue, index) in recognitionWarnings" :key="`recognition-${index}`" :title="issue" type="warning" :closable="false" />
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
                <el-select v-model="currentFloor.action" style="width: 130px"><el-option label="新建" value="CREATE" /><el-option label="关联已有" value="MATCH" /><el-option label="跳过" value="SKIP" /></el-select>
              </el-form-item>
              <el-form-item label="楼层名称"><el-input v-model="currentFloor.proposedName" style="width: 150px" /></el-form-item>
              <el-form-item label="楼层号"><el-input-number v-model="currentFloor.proposedFloorNo" :controls="false" style="width: 110px" /></el-form-item>
              <el-form-item v-if="currentFloor.action === 'MATCH'" label="已有楼层">
                <el-select v-model="currentFloor.targetFloorId" style="width: 180px"><el-option v-for="floor in floorsForBuilding()" :key="floor.id" :label="`${floor.name}（${floor.floorNo}）`" :value="floor.id" /></el-select>
              </el-form-item>
              <el-form-item label="主户型图">
                <el-select v-model="currentFloor.primarySheetId" style="width: 230px" @change="selectedSheetId = currentFloor?.primarySheetId">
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
                <el-table :data="currentFloor.rooms" max-height="420" :inert="!editable || undefined">
                  <el-table-column label="位置" width="80"><template #default="{ row }"><el-button link @click="locate('R', row)">定位</el-button></template></el-table-column>
                  <el-table-column label="确认" width="70"><template #default="{ row }"><el-checkbox v-model="row.confirmed" :disabled="!editable || row.coordinateSheetId !== currentFloor.primarySheetId" /></template></el-table-column>
                  <el-table-column width="54"><template #default="{ row }"><el-checkbox v-model="row.selected" /></template></el-table-column>
                  <el-table-column prop="sourceText" label="CAD文字" min-width="150" show-overflow-tooltip />
                  <el-table-column label="房间编号" width="130"><template #default="{ row }"><el-input v-model="row.proposedCode" /></template></el-table-column>
                  <el-table-column label="房间名称" min-width="150"><template #default="{ row }"><el-input v-model="row.proposedName" /></template></el-table-column>
                  <el-table-column label="类型" width="125"><template #default="{ row }"><el-select v-model="row.proposedRoomType"><el-option label="普通房间" value="NORMAL" /><el-option label="配线间" value="WIRING" /></el-select></template></el-table-column>
                  <el-table-column label="处理" width="125"><template #default="{ row }"><el-select v-model="row.action"><el-option label="新建" value="CREATE" /><el-option label="关联" value="MATCH" /><el-option label="跳过" value="SKIP" /></el-select></template></el-table-column>
                  <el-table-column label="关联房间" min-width="170"><template #default="{ row }"><el-select v-model="row.targetRoomId" :disabled="row.action !== 'MATCH'" filterable clearable><el-option v-for="room in roomsForCandidate(currentFloor)" :key="room.id" :label="`${room.name}（${room.code}）`" :value="room.id" /></el-select></template></el-table-column>
                </el-table>
              </el-tab-pane>
              <el-tab-pane :label="`信息点候选（${currentFloor.points.length}）`">
                <div class="detail-actions">
                  <el-select v-model="candidateFilter" style="width: 170px"><el-option label="全部点位" value="ALL" /><el-option label="待确认" value="UNCONFIRMED" /><el-option label="未分配房间" value="ROOM" /><el-option label="未配准主图" value="COORDINATE" /><el-option label="重复编号" value="DUPLICATE" /></el-select>
                  <el-button v-if="editable" @click="confirmVisiblePoints">确认当前筛选的有效归属及位置</el-button>
                </div>
                <el-table :data="filteredPoints" max-height="500" :inert="!editable || undefined">
                  <el-table-column label="位置" width="80"><template #default="{ row }"><el-button link @click="locate('P', row)">定位</el-button></template></el-table-column>
                  <el-table-column label="确认" width="70"><template #default="{ row }"><el-checkbox v-model="row.confirmed" :disabled="!editable || !row.roomCandidateId || row.coordinateSheetId !== currentFloor.primarySheetId" /></template></el-table-column>
                  <el-table-column width="54"><template #default="{ row }"><el-checkbox v-model="row.selected" /></template></el-table-column>
                  <el-table-column prop="cadLocalId" label="CAD原始ID" width="120" />
                  <el-table-column label="系统信息点ID" min-width="230"><template #default="{ row }"><el-input v-model="row.proposedCode" /></template></el-table-column>
                  <el-table-column label="类型" width="140"><template #default="{ row }"><el-select v-model="row.serviceType"><el-option v-for="(label, value) in serviceLabels" :key="value" :label="label" :value="value" /></el-select></template></el-table-column>
                  <el-table-column label="所属房间" min-width="180"><template #default="{ row }"><el-select v-model="row.roomCandidateId" filterable clearable @change="row.confirmed = false"><el-option v-for="room in currentFloor.rooms.filter((item) => item.selected && item.action !== 'SKIP')" :key="room.id" :label="`${room.proposedName}（${room.proposedCode}）`" :value="room.id" /></el-select></template></el-table-column>
                  <el-table-column label="处理" width="120"><template #default="{ row }"><el-select v-model="row.action"><el-option label="新建" value="CREATE" /><el-option label="跳过" value="SKIP" /></el-select></template></el-table-column>
                  <el-table-column label="重复合并到" min-width="190"><template #default="{ row }"><el-select v-model="row.mergedIntoId" clearable filterable @change="row.action = row.mergedIntoId ? 'SKIP' : 'CREATE'; row.confirmed = false"><el-option v-for="target in currentFloor.points.filter(p => p.id !== row.id && p.action === 'CREATE' && p.selected && !p.mergedIntoId)" :key="target.id" :label="`${target.proposedCode} (#${target.id})`" :value="target.id" /></el-select></template></el-table-column>
                  <el-table-column prop="issueMessage" label="识别提示" min-width="190" show-overflow-tooltip />
                </el-table>
              </el-tab-pane>
            </el-tabs>
          </el-card>
        </div>
      </div>
    </template>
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
  </div>
</template>

<style scoped>
.cad-import-page { display: flex; flex-direction: column; gap: 14px; }
.review-readonly :deep(.el-table .el-input), .review-readonly :deep(.el-table .el-select), .review-readonly :deep(.el-table .el-checkbox) { pointer-events: none; opacity: 0.65; }
.upload-card, .detail-card { flex: none; }
.upload-row, .detail-toolbar, .detail-toolbar > div, .detail-actions, .sheet-tabs { display: flex; align-items: center; gap: 12px; }
.upload-row { min-height: 44px; }
.upload-row :deep(.el-upload-list) { position: absolute; margin-top: 4px; }
.upload-tip, .floor-item small { color: var(--el-text-color-secondary); font-size: 12px; }
.detail-toolbar { justify-content: space-between; }
.review-layout { display: grid; grid-template-columns: 250px minmax(0, 1fr); gap: 14px; align-items: start; }
.floor-list-card { position: sticky; top: 0; }
.floor-item { display: flex; align-items: center; gap: 10px; padding: 12px 8px; border-bottom: 1px solid var(--el-border-color-lighter); cursor: pointer; }
.floor-item.active { background: var(--el-color-primary-light-9); }
.floor-item div { display: flex; min-width: 0; flex-direction: column; gap: 4px; }
.review-content { display: flex; min-width: 0; flex-direction: column; gap: 14px; }
.sheet-tabs { margin-bottom: 12px; flex-wrap: wrap; }
.sheet-tabs :deep(.el-button + .el-button) { margin-left: 0; }
@media (max-width: 1100px) { .review-layout { grid-template-columns: 1fr; } .floor-list-card { position: static; } }
</style>
