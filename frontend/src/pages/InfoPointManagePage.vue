<script setup lang="ts">
import TypeIcon from "../icons/TypeIcon.vue"
import AccessDevices from '../components/AccessDevices.vue';
import LinkHealth from '../components/operations/LinkHealth.vue';
import { useBasicData } from '../composables/useBasicData';
import { Delete, Download, Edit, Plus, Refresh, Search, UploadFilled } from '@element-plus/icons-vue';
import type { UploadRequestOptions } from 'element-plus';
import { ElMessage, ElMessageBox } from 'element-plus';
import { computed, onMounted, reactive, ref, watch } from 'vue';
import { useRoute } from 'vue-router';
import http, { downloadBlob, listResource } from '../api/http';
import { useAuthStore } from '../stores/auth';

interface InfoPoint {
  id: number;
  floorId?: number;
  roomId?: number;
  code: string;
  hostName?: string;
  location?: string;
  macAddress?: string;
  ipAddress?: string;
  department?: string;
  personName?: string;
  phone?: string;
  importanceLevel?: string;
  serviceType?: string;
  status?: string;
  remark?: string;
  buildingName?: string;
  floorName?: string;
  floorNo?: number;
  roomName?: string;
  roomCode?: string;
  roomType?: string;
}

interface OptionRecord {
  id: number;
  code?: string;
  name?: string;
  floorNo?: number;
  buildingCode?: string;
  buildingName?: string;
  buildingId?: number;
  floorId?: number;
  roomType?: string;
}

const route = useRoute();
const auth = useAuthStore();
const canOperate = computed(() => ['SUPER_ADMIN', 'ADMIN'].includes(String(auth.user?.role || '').toUpperCase()));
const loading = ref(false);
const saving = ref(false);
const importing = ref(false);
const committingImport = ref(false);
const dialogVisible = ref(false);
const importDialogVisible = ref(false);
const editingId = ref<number>();
const deletingId = ref<number>();
const selectedPointId = ref<number>();
const current = ref(1);
const size = ref(10);
const total = ref(0);
const keyword = ref('');
const serviceTypeFilter = ref('');
const points = ref<InfoPoint[]>([]);
const buildings = ref<OptionRecord[]>([]);
const floors = ref<OptionRecord[]>([]);
const rooms = ref<OptionRecord[]>([]);
const importPreview = ref<ImportPreview>();
const duplicateStrategy = ref<'overwrite' | 'skip' | 'error'>('overwrite');
const linkedFloorId = computed(() => numericQuery(route.query.floorId));
const linkedFloor = computed(() => floors.value.find(row => row.id === linkedFloorId.value));
const roomId = computed(() => numericQuery(route.query.roomId));
const linkedPointId = computed(() => numericQuery(route.query.infoPointId));
const dialogTitle = computed(() => (editingId.value ? '编辑信息点' : '新增信息点'));
const availableFloors = computed(() => form.buildingId
  ? floors.value.filter((item) => item.buildingId === form.buildingId)
  : []);
const availableRooms = computed(() => form.floorId
  ? rooms.value.filter((item) => item.floorId === form.floorId)
  : []);

interface ImportPreviewRow {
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

const infoPointImportColumns = [
  'A 楼栋名称',
  'B 楼层名称',
  'C 楼层号',
  'D 房间名称',
  'E 房间号',
  'F 房间类型',
  'G 信息点ID',
  'H 信息点IP',
  'I 信息点MAC',
  'J 信息点主机名称',
  'K 部门',
  'L 联系人',
  'M 电话',
  'N 类型',
  'O 重要程度'
];

const form = reactive({
  buildingId: undefined as number | undefined,
  floorId: undefined as number | undefined,
  roomId: undefined as number | undefined,
  code: '',
  hostName: '',
  macAddress: '',
  ipAddress: '',
  department: '',
  personName: '',
  phone: '',
  importanceLevel: '',
  serviceType: '',
  status: 'ACTIVE',
  remark: ''
});

const pointCatalog = useBasicData('info-point-types');
const roomCatalog = useBasicData('room-types');

function serviceTypeText(value?: string) {
  return pointCatalog.label(value);
}

type AccessSummary = {id:number; direct_ip?:string; direct_macs?:string; direct?:string; downstream?:number; mac_count?:number; observed_macs?:string};
const summaries=ref<Record<number,AccessSummary>>({});
async function loadAccess() {
  const ids=points.value.map(p=>p.id).join(',');
  summaries.value={};
  if(!ids) return;
  try {
    const {data}=await http.get<AccessSummary[]>('/nms/access/points',{params:{ids}});
    if (points.value.map(p=>p.id).join(',')===ids) summaries.value=Object.fromEntries(data.map(row=>[row.id,row]));
  } catch(e) { ElMessage.error('接入摘要读取失败，'+readError(e)); }
}
let pointsRequest = 0;
async function loadPoints() {
  const request = ++pointsRequest;
  loading.value = true;
  try {
    const { data } = await http.get<{ records: InfoPoint[]; total: number }>('/info-points', {
      params: {
        current: current.value,
        size: size.value,
        serviceType: serviceTypeFilter.value || undefined, keyword: keyword.value || undefined,
        floorId: linkedFloorId.value || undefined,
        roomId: roomId.value || undefined,
        infoPointId: linkedPointId.value || undefined
      }
    });
    if (request !== pointsRequest) return;
    points.value = data.records || [];
    void loadAccess();
    total.value = data.total || 0;
    if (linkedPointId.value && !points.value.length) ElMessage.warning('链接中的信息点已不存在，或不在指定房间');
    if (!selectedPointId.value && points.value.length) {
      selectedPointId.value = points.value[0].id;
    } else if (selectedPointId.value && !points.value.some((point) => point.id === selectedPointId.value)) {
      selectedPointId.value = points.value[0]?.id;
    }
  } catch (error) {
    if (request === pointsRequest) ElMessage.error(readError(error));
  } finally {
    if (request === pointsRequest) loading.value = false;
  }
}

async function loadOptions() {
  const [buildingRecords, floorResponse, roomResponse] = await Promise.all([
    listResource<OptionRecord>('/buildings/options', 1, 500),
    http.get<{ records: OptionRecord[] }>('/floors/options'),
    http.get<{ records: OptionRecord[] }>('/rooms/options')
  ]);
  buildings.value = buildingRecords.records || [];
  floors.value = floorResponse.data.records || [];
  rooms.value = roomResponse.data.records || [];
}

function openCreate() {
  editingId.value = undefined;
  Object.assign(form, {
    buildingId: undefined,
    floorId: undefined,
    roomId: roomId.value,
    code: '',
    hostName: '',
    macAddress: '',
    ipAddress: '',
    department: '',
    personName: '',
    phone: '',
    importanceLevel: '',
    serviceType: '',
    status: 'ACTIVE',
    remark: ''
  });
  if (form.roomId) {
    const room = rooms.value.find((item) => item.id === form.roomId);
    const floor = floors.value.find((item) => item.id === room?.floorId);
    form.floorId = room?.floorId;
    form.buildingId = floor?.buildingId;
  }
  dialogVisible.value = true;
}

function openEdit(point: InfoPoint) {
  const floor = floors.value.find((item) => item.id === point.floorId);
  editingId.value = point.id;
  Object.assign(form, {
    buildingId: floor?.buildingId,
    floorId: point.floorId,
    roomId: point.roomId,
    code: point.code || '',
    hostName: point.hostName || '',
    macAddress: point.macAddress || '',
    ipAddress: point.ipAddress || '',
    department: point.department || '',
    personName: point.personName || '',
    phone: point.phone || '',
    importanceLevel: point.importanceLevel || '',
    serviceType: point.serviceType || '',
    status: point.status || 'ACTIVE',
    remark: point.remark || ''
  });
  dialogVisible.value = true;
}

async function savePoint() {
  if (saving.value) {
    return;
  }
  if (!form.code.trim()) {
    ElMessage.warning('请输入信息点ID');
    return;
  }
  if (!/^[A-Za-z0-9-]+$/.test(form.code.trim())) {
    ElMessage.warning('信息点ID仅支持英文字母、数字和短横线');
    return;
  }
  if (!form.buildingId || !form.floorId || !form.roomId) {
    ElMessage.warning('请选择完整的位置信息');
    return;
  }
  saving.value = true;
  try {
    const payload = {
      floorId: form.floorId,
      roomId: form.roomId,
      code: form.code.trim(),
      hostName: form.hostName.trim(),
      macAddress: form.macAddress.trim(),
      ipAddress: form.ipAddress.trim(),
      department: form.department.trim(),
      personName: form.personName.trim(),
      phone: form.phone.trim(),
      importanceLevel: form.importanceLevel,
      serviceType: form.serviceType,
      status: form.status,
      remark: form.remark.trim()
    };
    if (editingId.value) {
      await http.put(`/info-points/${editingId.value}`, payload);
      ElMessage.success('信息点已保存');
    } else {
      await http.post('/info-points', payload);
      ElMessage.success('信息点已创建');
    }
    dialogVisible.value = false;
    await loadPoints();
  } catch (error) {
    ElMessage.error(readError(error));
  } finally {
    saving.value = false;
  }
}

async function deletePoint(point: InfoPoint) {
  if (deletingId.value) {
    return;
  }
  try {
    await ElMessageBox.confirm(`删除信息点「${point.code}」后，二维码和关联查询将不可用，确认继续？`, '删除信息点', {
      type: 'warning',
      confirmButtonText: '确认删除',
      cancelButtonText: '取消'
    });
  } catch {
    return;
  }
  deletingId.value = point.id;
  try {
    await http.delete(`/info-points/${point.id}`);
    ElMessage.success('信息点已删除');
    await loadPoints();
  } catch (error) {
    ElMessage.error(readError(error));
  } finally {
    deletingId.value = undefined;
  }
}

async function downloadQr() {
  if (!selectedPointId.value) {
    ElMessage.warning('请先选择信息点');
    return;
  }
  await downloadBlob(`/qrcodes/info-points/${selectedPointId.value}.png`, `info-point-${selectedPointId.value}.png`);
}

async function downloadTemplate() {
  await downloadBlob('/information-points/import/template', 'info-points-template.xlsx');
}

async function exportPoints() {
  await downloadBlob('/exports/info-points', 'info-points-export.xlsx');
}

async function importFile(options: UploadRequestOptions) {
  if (!isXlsxFile(options.file as File)) {
    const error = new Error('只允许上传 xlsx 文件');
    options.onError?.(error as any);
    ElMessage.error(error.message);
    return;
  }
  importing.value = true;
  try {
    const formData = new FormData();
    formData.append('file', options.file);
    const { data } = await http.post<ImportPreview>('/information-points/import/validate', formData, {
      headers: { 'Content-Type': 'multipart/form-data' }
    });
    importPreview.value = data;
    importDialogVisible.value = true;
    if (data.invalidCount > 0) {
      ElMessage.warning(`预校验完成：${data.validCount} 条可导入，${data.invalidCount} 条存在错误`);
    } else {
      ElMessage.success(`预校验通过：${data.validCount} 条可导入`);
    }
    options.onSuccess?.(data);
  } catch (error) {
    options.onError?.(new Error(readError(error)) as any);
    ElMessage.error(readError(error));
  } finally {
    importing.value = false;
  }
}

async function commitImport() {
  if (!canOperate.value) {
    ElMessage.error('当前账号没有信息点导入权限');
    return;
  }
  const preview = importPreview.value;
  if (!preview || committingImport.value) {
    return;
  }
  if (preview.validCount === 0) {
    ElMessage.warning('没有可导入的数据，请修正错误后重新上传');
    return;
  }
  committingImport.value = true;
  try {
    const { data } = await http.post('/information-points/import/commit', {
      importId: preview.importId,
      onlyValid: true,
      duplicateStrategy: duplicateStrategy.value
    });
    importDialogVisible.value = false;
    ElMessage.success(`信息点导入完成：成功 ${data.imported || 0} 条，失败 ${data.failed || 0} 条`);
    current.value = 1;
    await loadPoints();
  } catch (error) {
    if ((error as { response?: { status?: number } }).response?.status === 400) {
      importPreview.value = undefined;
      importDialogVisible.value = false;
    }
    ElMessage.error(readError(error));
  } finally {
    committingImport.value = false;
  }
}

function importRowClass({ row }: { row: ImportPreviewRow }) {
  return row.valid ? '' : 'import-invalid-row';
}

function downloadImportErrors() {
  const invalidRows = importPreview.value?.rows.filter((row) => !row.valid) || [];
  if (!invalidRows.length) {
    ElMessage.info('当前没有错误明细');
    return;
  }
  const header = ['行号', '错误原因', ...infoPointImportColumns];
  const lines = [
    header.map(csvCell).join(','),
    ...invalidRows.map((row) => [
      row.rowIndex,
      (row.errors || []).join('; '),
      ...infoPointImportColumns.map((column) => row.data[column] || '')
    ].map(csvCell).join(','))
  ];
  const blob = new Blob([`\uFEFF${lines.join('\n')}`], { type: 'text/csv;charset=utf-8' });
  const url = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = 'info-point-import-errors.csv';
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

function floorLabel(id?: number) {
  const floor = floors.value.find((item) => item.id === id);
  if (!floor) {
    return id ? `楼层ID ${id}` : '-';
  }
  return `${floor.buildingCode || floor.buildingName || ''} ${floor.name || ''} ${floor.floorNo ? `${floor.floorNo}F` : ''}`.trim();
}

function buildingLabel(id?: number) {
  const building = buildings.value.find((item) => item.id === id);
  return building ? `${building.code ? `${building.code} / ` : ''}${building.name || ''}` : '-';
}

function roomLabel(id?: number) {
  const room = rooms.value.find((item) => item.id === id);
  if (!room) {
    return id ? `房间ID ${id}` : '-';
  }
  return `${room.code || ''} / ${room.name || ''}`.trim();
}

function roomTypeText(value?: string) {
  return roomCatalog.label(value);
}

function combinedLocation(point: InfoPoint) {
  return [point.buildingName, point.floorName, point.floorNo != null ? `${point.floorNo}F` : '', point.roomName, point.roomCode, roomTypeText(point.roomType)]
    .filter((part, index, parts) => part && parts.indexOf(part) === index)
    .join('｜') || '-';
}

function handleBuildingChange() {
  form.floorId = undefined;
  form.roomId = undefined;
}

function handleFloorChange() {
  form.roomId = undefined;
}

function numericQuery(value: unknown) {
  const raw = Array.isArray(value) ? value[0] : value;
  const number = Number(raw);
  return Number.isFinite(number) && number > 0 ? number : undefined;
}

function readError(error: unknown) {
  const responseData = (error as { response?: { data?: unknown } }).response?.data;
  if (typeof responseData === 'string' && responseData.trim()) {
    return responseData;
  }
  if (responseData && typeof responseData === 'object') {
    const data = responseData as Record<string, unknown>;
    if (typeof data.message === 'string' && data.message.trim()) {
      return data.message;
    }
    if (typeof data.error === 'string' && data.error.trim()) {
      return data.error;
    }
  }
  return (error as { message?: string }).message || '操作失败';
}

onMounted(async () => {
  await loadOptions();
  await loadPoints();
});

let priorFilters: { keyword:string; serviceType:string; page:number } | undefined;
watch([linkedFloorId, roomId, linkedPointId, () => route.query.locate], () => {
  if (route.query.locate && (roomId.value || linkedPointId.value)) {
    priorFilters ??= {keyword:keyword.value, serviceType:serviceTypeFilter.value, page:current.value};
    keyword.value = serviceTypeFilter.value = '';
    current.value = 1;
  } else if (priorFilters) {
    keyword.value = priorFilters.keyword;
    serviceTypeFilter.value = priorFilters.serviceType;
    current.value = priorFilters.page;
    priorFilters = undefined;
  } else {
    current.value = 1;
  }
  selectedPointId.value = undefined;
  void loadPoints();
});
</script>

<template>
  <section class="page-block">
    <el-tag v-if="linkedFloorId" type="info">当前楼层 · {{ linkedFloor?.buildingName }} {{ linkedFloor?.name || linkedFloorId }}</el-tag>
    <div class="page-toolbar point-toolbar">
      <div v-if="canOperate" class="toolbar-actions point-qr">
        <el-select v-model="selectedPointId" filterable clearable placeholder="选择信息点下载二维码">
          <el-option v-for="point in points" :key="point.id" :label="point.code" :value="point.id" />
        </el-select>
        <el-button type="primary" plain :icon="Download" :disabled="!selectedPointId" @click="downloadQr">下载二维码</el-button>
      </div>
      <div class="toolbar-actions">
        <el-button v-if="linkedFloorId || roomId || linkedPointId" @click="$router.replace('/info-points')">清除定位</el-button>
        <el-input v-model="keyword" placeholder="筛选本页 · 编号 / 电话 / 房间 / IP / MAC" clearable class="table-search" @keyup.enter="current = 1; loadPoints()" @clear="current = 1; loadPoints()">
          <template #prefix><el-icon><Search /></el-icon></template>
        </el-input>
        <el-select v-model="serviceTypeFilter" placeholder="信息点用途" clearable class="point-usage" @change="current = 1; loadPoints()">
          <el-option v-for="item in pointCatalog.entries.value" :key="item.code" :label="item.name" :value="item.code" />
        </el-select>
        <el-button :icon="Refresh" :loading="loading" @click="loadPoints">刷新</el-button>
        <el-button v-if="canOperate" :icon="Download" @click="downloadTemplate">模板</el-button>
        <el-upload v-if="canOperate" :show-file-list="false" :http-request="importFile" accept=".xlsx,.xls">
          <el-button :icon="UploadFilled" :loading="importing">导入</el-button>
        </el-upload>
        <el-button v-if="canOperate" :icon="Download" @click="exportPoints">导出</el-button>
        <el-button v-if="canOperate" type="primary" :icon="Plus" @click="openCreate">新增信息点</el-button>
      </div>
    </div>

    <el-table v-loading="loading" :data="points" border stripe table-layout="fixed">
      <el-table-column type="expand"><template #default="{row}"><p>{{ row.code }} · {{ combinedLocation(row) }}</p>
          <AccessDevices :point-id="Number(row.id)" :point-code="row.code" @saved="loadAccess" />
          <span>直挂设备 IP · {{ summaries[row.id]?.direct_ip || '未登记' }}　登记 MAC · {{ summaries[row.id]?.direct_macs || '未登记' }}</span>
          <span>本次端口学习 MAC · {{ summaries[row.id]?.observed_macs || '暂无有效记录' }}</span>
          <details v-if="row.personName || row.department || row.phone" class="detail-fold">
            <summary>联系资料</summary>{{ [row.personName, row.department, row.phone].filter(Boolean).join(' · ') }}
          </details>
          <details class="detail-fold"><summary>链路诊断</summary><LinkHealth :filter="{pointId:Number(row.id)}" /></details></template></el-table-column>
      <el-table-column prop="code" label="信息点ID" width="150" fixed show-overflow-tooltip />
      <el-table-column label="登记直挂 / 下挂终端" min-width="170" show-overflow-tooltip>
        <template #default="{row}">{{ summaries[row.id]?.direct || '—' }} / {{ summaries[row.id]?.downstream ?? '—' }}</template>
      </el-table-column>
      <el-table-column label="可见 MAC" width="105"><template #default="{row}">{{ summaries[row.id]?.mac_count ?? '未知' }}</template></el-table-column>
      <el-table-column prop="ipAddress" label="台账 IP" width="145" show-overflow-tooltip />
      <el-table-column prop="macAddress" label="台账 MAC" width="172" show-overflow-tooltip />
      <el-table-column prop="hostName" label="主机名称" min-width="160" show-overflow-tooltip />
      <el-table-column prop="serviceType" label="用途" min-width="134" show-overflow-tooltip>
        <template #default="{ row }"><TypeIcon point :code="row.serviceType" /> {{ serviceTypeText(row.serviceType) }}</template>
      </el-table-column>
      <el-table-column prop="importanceLevel" label="重要程度" align="center" width="110">
        <template #default="{ row }">
          <el-tag v-if="row.importanceLevel" :type="row.importanceLevel === 'IMPORTANT' ? 'danger' : 'info'" size="small">
            {{ row.importanceLevel === 'IMPORTANT' ? '重要' : '普通' }}
          </el-tag>
          <span v-else>-</span>
        </template>
      </el-table-column>
      <el-table-column label="位置信息" min-width="260" show-overflow-tooltip>
        <template #default="{ row }">{{ combinedLocation(row) }}</template>
      </el-table-column>
      <el-table-column v-if="canOperate" label="操作" align="center" width="170" fixed="right">
        <template #default="{ row }">
          <el-button size="small" :icon="Edit" @click="openEdit(row)">编辑</el-button>
          <el-button size="small" type="danger" :icon="Delete" :loading="deletingId === row.id" @click="deletePoint(row)">删除</el-button>
        </template>
      </el-table-column>
      <template #empty>
        <el-empty description="暂无信息点" :image-size="96" />
      </template>
    </el-table>

    <div class="pagination-row">
      <el-pagination
        v-model:current-page="current"
        v-model:page-size="size"
        :page-sizes="[10, 20, 50, 100]"
        layout="total, sizes, prev, pager, next"
        :total="total"
        @current-change="loadPoints"
        @size-change="loadPoints"
      />
    </div>

    <el-dialog v-model="dialogVisible" :title="dialogTitle" width="min(860px, calc(100vw - 32px))">
      <p>台账 IP / MAC 保留原有规划与核验基线。当前设备请在信息点展开行登记。</p>
      <el-form label-width="110px" class="crud-form">
        <el-form-item label="信息点ID" required>
          <el-input v-model="form.code" placeholder="仅支持英文字母、数字和短横线，例如 IP-001" />
        </el-form-item>
        <el-form-item label="所属楼栋" required>
          <el-select v-model="form.buildingId" filterable class="full-input" @change="handleBuildingChange">
            <el-option v-for="building in buildings" :key="building.id" :label="buildingLabel(building.id)" :value="building.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="所属楼层" required>
          <el-select v-model="form.floorId" filterable class="full-input" :disabled="!form.buildingId" @change="handleFloorChange">
            <el-option v-for="floor in availableFloors" :key="floor.id" :label="floorLabel(floor.id)" :value="floor.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="所属房间" required>
          <el-select v-model="form.roomId" filterable class="full-input" :disabled="!form.floorId">
            <el-option v-for="room in availableRooms" :key="room.id" :label="`${roomLabel(room.id)} · ${roomTypeText(room.roomType)}`" :value="room.id" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="editingId" label="台账 IP">
          <el-input v-model="form.ipAddress" />
        </el-form-item>
        <el-form-item v-if="editingId" label="台账 MAC">
          <el-input v-model="form.macAddress" placeholder="例如 AA:BB:CC:DD:EE:FF" />
        </el-form-item>
        <el-form-item label="主机名称">
          <el-input v-model="form.hostName" />
        </el-form-item>
        <el-form-item label="部门">
          <el-input v-model="form.department" />
        </el-form-item>
        <el-form-item label="联系人">
          <el-input v-model="form.personName" />
        </el-form-item>
        <el-form-item label="电话">
          <el-input v-model="form.phone" />
        </el-form-item>
        <el-form-item label="重要程度">
          <el-select v-model="form.importanceLevel" clearable class="full-input" placeholder="可不选择">
            <el-option label="普通" value="NORMAL" />
            <el-option label="重要" value="IMPORTANT" />
          </el-select>
        </el-form-item>
        <el-form-item label="信息点用途">
          <el-select v-model="form.serviceType" clearable class="full-input" placeholder="可不选择">
            <template #prefix><TypeIcon point :code="form.serviceType" /></template>
            <el-option v-for="item in pointCatalog.options(form.serviceType)" :key="item.code" :label="item.name" :value="item.code" :disabled="!item.enabled" />
          </el-select>
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="form.status" class="full-input">
            <el-option label="启用" value="ACTIVE" />
            <el-option label="停用" value="DISABLED" />
          </el-select>
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="form.remark" type="textarea" :rows="3" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button :disabled="saving" @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" :disabled="saving" @click="savePoint">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="importDialogVisible" title="信息点导入预览" width="min(1180px, calc(100vw - 32px))">
      <el-alert :title="`预览有效至 ${previewExpiry(importPreview)}，仅在当前 Backend 进程内有效；过期、服务重启或请求切换到其他实例后需重新上传校验。已提交的数据不受影响。`" type="info" show-icon :closable="false" class="import-alert" />
      <div v-if="importPreview" class="import-dialog-summary">
        <el-tag type="info">总数 {{ importPreview.total }}</el-tag>
        <el-tag type="success">可导入 {{ importPreview.validCount }}</el-tag>
        <el-tag :type="importPreview.invalidCount ? 'danger' : 'success'">错误 {{ importPreview.invalidCount }}</el-tag>
        <el-select v-model="duplicateStrategy" size="small" style="width: 180px">
          <el-option label="重复时覆盖" value="overwrite" />
          <el-option label="重复时跳过" value="skip" />
          <el-option label="重复时报错" value="error" />
        </el-select>
        <el-button size="small" :icon="Download" :disabled="!importPreview.invalidCount" @click="downloadImportErrors">下载错误明细</el-button>
      </div>
      <el-table
        v-if="importPreview"
        :data="[...importPreview.rows].sort((a, b) => Number(a.valid) - Number(b.valid))"
        border
        stripe
        height="520"
        class="import-preview-table"
        :row-class-name="importRowClass"
      >
        <el-table-column prop="rowIndex" label="行号" align="center" width="72" fixed />
        <el-table-column label="状态" align="center" width="86" fixed>
          <template #default="{ row }">
            <el-tag :type="row.valid ? 'success' : 'danger'" size="small">{{ row.valid ? '通过' : '错误' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="错误原因" min-width="260" fixed>
          <template #default="{ row }">{{ (row.errors || []).join('；') || '-' }}</template>
        </el-table-column>
        <el-table-column v-for="column in infoPointImportColumns" :key="column" :label="column" min-width="130">
          <template #default="{ row }">{{ row.data[column] || '-' }}</template>
        </el-table-column>
      </el-table>
      <template #footer>
        <el-button :disabled="committingImport" @click="importDialogVisible = false">取消</el-button>
        <el-button
          v-if="canOperate"
          type="primary"
          :loading="committingImport"
          :disabled="!importPreview?.validCount || committingImport"
          @click="commitImport"
        >
          只导入校验通过的数据
        </el-button>
      </template>
    </el-dialog>
  </section>
</template>

<style scoped>
.point-toolbar,
.point-toolbar .toolbar-actions {
  flex-flow: row wrap;
  align-items: center;
}

.point-toolbar .el-button + .el-button {
  margin-left: 0;
}

.point-qr {
  flex: 1 1 265px;
  max-width: 450px;
}

.point-qr .el-select {
  flex: 1;
  min-width: 150px;
}

.point-usage {
  width: 150px;
}

@media (min-width: 981px) and (max-width: 1500px) {
  .point-toolbar .el-button {
    padding-inline: 8px;
  }

  .point-toolbar .table-search {
    width: 180px;
  }

  .point-usage {
    width: 128px;
  }
}

.import-dialog-summary {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 12px;
}

.import-preview-table :deep(.import-invalid-row) {
  --el-table-tr-bg-color: #fff1f2;
}

.import-preview-table :deep(.import-invalid-row td) {
  color: #991b1b;
}
</style>
  buildings.value = buildingRecords;
