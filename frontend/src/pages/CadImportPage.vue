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
  id: number; sheetTitle: string; floorLabel: string; professionalType: string; previewUrl?: string;
  selected: boolean; primaryFloorPlan: boolean; entityCount: number; confidence: number;
}
interface RoomCandidate {
  id: number; sourceText: string; proposedCode: string; proposedName: string; proposedRoomType: string;
  action: string; targetRoomId?: number; selected: boolean; confidence: number; issueMessage?: string;
}
interface PointCandidate {
  id: number; cadLocalId: string; proposedCode: string; serviceType: string; roomCandidateId?: number;
  action: string; selected: boolean; confidence: number; issueMessage?: string;
}
interface FloorCandidate {
  id: number; detectedLabel: string; proposedName: string; proposedFloorNo?: number; action: string;
  targetFloorId?: number; primarySheetId?: number; selected: boolean; confidence: number; issueMessage?: string;
  rooms: RoomCandidate[]; points: PointCandidate[];
}
interface CadJob {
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
const saving = ref(false);
const publishing = ref(false);
const detail = ref<CadJob>();
const activeFloorId = ref<number>();
const selectedSheetId = ref<number>();
let pollTimer: number | undefined;

const currentFloor = computed(() => detail.value?.floors?.find((floor) => floor.id === activeFloorId.value));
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
  if (!quiet) loading.value = true;
  try {
    const { data } = await http.get<CadJob>(`/cad/imports/${id}`);
    detail.value = data;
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
}

function buildReviewPayload() {
  const floors = detail.value?.floors || [];
  return {
    sheets: (detail.value?.sheets || []).map((sheet) => ({
      id: sheet.id, selected: sheet.selected, primaryFloorPlan: sheet.primaryFloorPlan
    })),
    floors: floors.map((floor) => ({
      id: floor.id, proposedName: floor.proposedName, proposedFloorNo: floor.proposedFloorNo,
      action: floor.action, targetFloorId: floor.targetFloorId, primarySheetId: floor.primarySheetId, selected: floor.selected
    })),
    rooms: floors.flatMap((floor) => floor.rooms.map((room) => ({
      id: room.id, proposedCode: room.proposedCode, proposedName: room.proposedName,
      proposedRoomType: room.proposedRoomType, action: room.action, targetRoomId: room.targetRoomId, selected: room.selected
    }))),
    points: floors.flatMap((floor) => floor.points.map((point) => ({
      id: point.id, proposedCode: point.proposedCode, serviceType: point.serviceType,
      roomCandidateId: point.roomCandidateId, action: point.action, selected: point.selected,
      targetInfoPointId: undefined
    })))
  };
}

async function saveReview() {
  if (!detail.value) return;
  saving.value = true;
  try {
    const { data } = await http.put<CadJob>(`/cad/imports/${detail.value.id}/review`, buildReviewPayload());
    detail.value = data;
    ElMessage.success(data.status === 'READY_TO_PUBLISH' ? '复核已保存，任务可以发布' : '复核已保存，仍有阻断项');
    await loadJobs();
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, '复核保存失败'));
  } finally {
    saving.value = false;
  }
}

async function publish() {
  if (!detail.value) return;
  await ElMessageBox.confirm(
    '发布将按复核结果创建或关联楼层、房间、楼层图和信息点。现有人工坐标不会被覆盖，是否继续？',
    '发布 CAD 识别成果',
    { type: 'warning', confirmButtonText: '确认发布', cancelButtonText: '取消' }
  );
  publishing.value = true;
  try {
    const { data } = await http.post<CadJob>(`/cad/imports/${detail.value.id}/publish`, undefined, { timeout: 2 * 60 * 1000 });
    detail.value = data;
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
  await http.post(`/cad/imports/${detail.value.id}/parse`);
  ElMessage.success('已重新提交解析');
  await openJob(detail.value.id);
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
        <el-table-column label="操作" width="100" fixed="right"><template #default="{ row }"><el-button link type="primary" @click="openJob(row.id)">查看</el-button></template></el-table-column>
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
            <el-button v-if="detail.status === 'FAILED' && canOperate" @click="retryParse">重新解析</el-button>
            <el-button v-if="['NEEDS_REVIEW', 'READY_TO_PUBLISH'].includes(detail.status) && canOperate" :loading="saving" @click="saveReview">保存复核</el-button>
            <el-button v-if="detail.status === 'READY_TO_PUBLISH' && canOperate" type="primary" :loading="publishing" @click="publish">发布到楼栋</el-button>
          </div>
        </div>
        <el-alert v-if="detail.errorMessage" :title="detail.errorMessage" type="error" :closable="false" show-icon />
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
            <el-checkbox v-model="floor.selected" @click.stop />
            <div><strong>{{ floor.proposedName }}</strong><small>{{ floor.points.length }} 个点位 / {{ floor.rooms.length }} 个房间</small></div>
          </div>
        </el-card>

        <div v-if="currentFloor" class="review-content">
          <el-card shadow="never">
            <el-form inline label-width="88px">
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
            <CadDrawingViewer :url="selectedSheet?.previewUrl" />
          </el-card>

          <el-card shadow="never">
            <el-tabs>
              <el-tab-pane :label="`房间候选（${currentFloor.rooms.length}）`">
                <el-table :data="currentFloor.rooms" max-height="420">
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
                <el-table :data="currentFloor.points" max-height="500">
                  <el-table-column width="54"><template #default="{ row }"><el-checkbox v-model="row.selected" /></template></el-table-column>
                  <el-table-column prop="cadLocalId" label="CAD原始ID" width="120" />
                  <el-table-column label="系统信息点ID" min-width="230"><template #default="{ row }"><el-input v-model="row.proposedCode" /></template></el-table-column>
                  <el-table-column label="类型" width="140"><template #default="{ row }"><el-select v-model="row.serviceType"><el-option v-for="(label, value) in serviceLabels" :key="value" :label="label" :value="value" /></el-select></template></el-table-column>
                  <el-table-column label="所属房间" min-width="180"><template #default="{ row }"><el-select v-model="row.roomCandidateId" filterable clearable><el-option v-for="room in currentFloor.rooms.filter((item) => item.selected && item.action !== 'SKIP')" :key="room.id" :label="`${room.proposedName}（${room.proposedCode}）`" :value="room.id" /></el-select></template></el-table-column>
                  <el-table-column label="处理" width="120"><template #default="{ row }"><el-select v-model="row.action"><el-option label="新建" value="CREATE" /><el-option label="跳过" value="SKIP" /></el-select></template></el-table-column>
                  <el-table-column prop="issueMessage" label="识别提示" min-width="190" show-overflow-tooltip />
                </el-table>
              </el-tab-pane>
            </el-tabs>
          </el-card>
        </div>
      </div>
    </template>
  </div>
</template>

<style scoped>
.cad-import-page { display: flex; flex-direction: column; gap: 14px; }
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
