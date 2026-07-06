<script setup lang="ts">
import { Delete, Download, Edit, Plus, Refresh, Search, UploadFilled } from '@element-plus/icons-vue';
import type { UploadRequestOptions } from 'element-plus';
import { ElMessage, ElMessageBox } from 'element-plus';
import { computed, onMounted, reactive, ref, watch } from 'vue';
import { useRoute } from 'vue-router';
import http, { downloadBlob } from '../api/http';

interface InfoPoint {
  id: number;
  floorId?: number;
  roomId?: number;
  code: string;
  name: string;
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
}

interface OptionRecord {
  id: number;
  code?: string;
  name?: string;
  floorNo?: number;
  buildingCode?: string;
  buildingName?: string;
}

const route = useRoute();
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
const points = ref<InfoPoint[]>([]);
const floors = ref<OptionRecord[]>([]);
const rooms = ref<OptionRecord[]>([]);
const importPreview = ref<ImportPreview>();
const duplicateStrategy = ref<'overwrite' | 'skip' | 'error'>('overwrite');
const roomId = computed(() => numericQuery(route.query.roomId));
const dialogTitle = computed(() => (editingId.value ? '编辑信息点' : '新增信息点'));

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

const infoPointImportColumns = [
  'A 楼栋名称',
  'B 楼层名称',
  'C 房间名称',
  'D 房间类型',
  'E 信息点ID',
  'F 信息点IP',
  'G 信息点MAC',
  'H 信息点主机名称',
  'I 部门',
  'J 联系人',
  'K 电话',
  'L 类型',
  'M 重要程度'
];

const form = reactive({
  floorId: undefined as number | undefined,
  roomId: undefined as number | undefined,
  code: '',
  name: '',
  location: '',
  macAddress: '',
  ipAddress: '',
  department: '',
  personName: '',
  phone: '',
  importanceLevel: 'NORMAL',
  serviceType: 'DATA',
  status: 'ACTIVE',
  remark: ''
});

async function loadPoints() {
  if (loading.value) {
    return;
  }
  loading.value = true;
  try {
    const { data } = await http.get<{ records: InfoPoint[]; total: number }>('/info-points', {
      params: {
        current: current.value,
        size: size.value,
        keyword: keyword.value || undefined,
        roomId: roomId.value || undefined
      }
    });
    points.value = data.records || [];
    total.value = data.total || 0;
    if (!selectedPointId.value && points.value.length) {
      selectedPointId.value = points.value[0].id;
    } else if (selectedPointId.value && !points.value.some((point) => point.id === selectedPointId.value)) {
      selectedPointId.value = points.value[0]?.id;
    }
  } catch (error) {
    ElMessage.error(readError(error));
  } finally {
    loading.value = false;
  }
}

async function loadOptions() {
  const [floorResponse, roomResponse] = await Promise.all([
    http.get<{ records: OptionRecord[] }>('/floors/options'),
    http.get<{ records: OptionRecord[] }>('/rooms', { params: { current: 1, size: 500 } })
  ]);
  floors.value = floorResponse.data.records || [];
  rooms.value = roomResponse.data.records || [];
}

function openCreate() {
  editingId.value = undefined;
  Object.assign(form, {
    floorId: undefined,
    roomId: roomId.value,
    code: '',
    name: '',
    location: '',
    macAddress: '',
    ipAddress: '',
    department: '',
    personName: '',
    phone: '',
    importanceLevel: 'NORMAL',
    serviceType: 'DATA',
    status: 'ACTIVE',
    remark: ''
  });
  dialogVisible.value = true;
}

function openEdit(point: InfoPoint) {
  editingId.value = point.id;
  Object.assign(form, {
    floorId: point.floorId,
    roomId: point.roomId,
    code: point.code || '',
    name: point.name || '',
    location: point.location || '',
    macAddress: point.macAddress || '',
    ipAddress: point.ipAddress || '',
    department: point.department || '',
    personName: point.personName || '',
    phone: point.phone || '',
    importanceLevel: point.importanceLevel || 'NORMAL',
    serviceType: point.serviceType || 'DATA',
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
    ElMessage.warning('请输入信息点编号');
    return;
  }
  if (!form.macAddress.trim()) {
    ElMessage.warning('请输入 MAC 地址');
    return;
  }
  saving.value = true;
  try {
    const payload = {
      floorId: form.floorId,
      roomId: form.roomId,
      code: form.code.trim(),
      name: form.name.trim() || form.code.trim(),
      location: form.location.trim(),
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
      ElMessage.success('信息点已保存，编号和 MAC 地址保持不变');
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
  await downloadBlob('/exports/info-points', 'info-points-export.csv');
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

function roomLabel(id?: number) {
  const room = rooms.value.find((item) => item.id === id);
  if (!room) {
    return id ? `房间ID ${id}` : '-';
  }
  return `${room.code || ''} / ${room.name || ''}`.trim();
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

watch(roomId, () => {
  current.value = 1;
  selectedPointId.value = undefined;
  void loadPoints();
});
</script>

<template>
  <section class="page-block">
    <div class="page-toolbar">
      <div>
        <h2>信息点管理</h2>
        <p>{{ roomId ? `当前按房间过滤：${roomLabel(roomId)}` : '维护信息点资料、二维码和 Excel/CSV 导入数据' }}</p>
      </div>
      <div class="toolbar-actions">
        <el-input v-model="keyword" placeholder="编号 / MAC / IP / 部门 / 联系人" clearable class="table-search" @keyup.enter="loadPoints">
          <template #prefix><el-icon><Search /></el-icon></template>
        </el-input>
        <el-button :icon="Refresh" :loading="loading" @click="loadPoints">刷新</el-button>
        <el-button :icon="Download" @click="downloadTemplate">模板</el-button>
        <el-upload :show-file-list="false" :http-request="importFile" accept=".xlsx">
          <el-button :icon="UploadFilled" :loading="importing">导入</el-button>
        </el-upload>
        <el-button :icon="Download" @click="exportPoints">导出</el-button>
        <el-button type="primary" :icon="Plus" @click="openCreate">新增信息点</el-button>
      </div>
    </div>

    <div class="point-list-header">
      <el-select v-model="selectedPointId" filterable clearable placeholder="选择信息点下载二维码" style="width: 320px">
        <el-option v-for="point in points" :key="point.id" :label="`${point.code} · ${point.name}`" :value="point.id" />
      </el-select>
      <el-button type="primary" plain :icon="Download" :disabled="!selectedPointId" @click="downloadQr">下载二维码</el-button>
    </div>

    <el-table v-loading="loading" :data="points" border stripe table-layout="fixed">
      <el-table-column prop="code" label="编号" width="120" fixed />
      <el-table-column prop="location" label="位置" min-width="160" />
      <el-table-column prop="macAddress" label="MAC地址" min-width="150" />
      <el-table-column prop="ipAddress" label="IP地址" min-width="130" />
      <el-table-column prop="department" label="归属部门" width="120" />
      <el-table-column prop="personName" label="联系人" width="110" />
      <el-table-column prop="phone" label="电话" width="130" />
      <el-table-column prop="importanceLevel" label="重要等级" width="100">
        <template #default="{ row }">
          <el-tag :type="row.importanceLevel === 'IMPORTANT' ? 'danger' : 'info'" size="small">
            {{ row.importanceLevel === 'IMPORTANT' ? '重要' : '普通' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="serviceType" label="业务类型" width="100">
        <template #default="{ row }">{{ row.serviceType === 'VOICE' ? '语音' : '数据' }}</template>
      </el-table-column>
      <el-table-column label="楼层/房间" min-width="220">
        <template #default="{ row }">{{ floorLabel(row.floorId) }} / {{ roomLabel(row.roomId) }}</template>
      </el-table-column>
      <el-table-column label="操作" width="170" fixed="right">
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
      <el-form label-width="110px" class="crud-form">
        <el-form-item label="编号" required>
          <el-input v-model="form.code" :disabled="Boolean(editingId)" placeholder="例如 IP-001" />
        </el-form-item>
        <el-form-item label="MAC地址" required>
          <el-input v-model="form.macAddress" :disabled="Boolean(editingId)" placeholder="例如 AA:BB:CC:DD:EE:FF" />
        </el-form-item>
        <el-form-item label="信息点名称">
          <el-input v-model="form.name" placeholder="默认使用编号" />
        </el-form-item>
        <el-form-item label="位置">
          <el-input v-model="form.location" placeholder="例如 一号楼/1F/101/东墙" />
        </el-form-item>
        <el-form-item label="所属楼层">
          <el-select v-model="form.floorId" filterable clearable class="full-input">
            <el-option v-for="floor in floors" :key="floor.id" :label="floorLabel(floor.id)" :value="floor.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="所属房间">
          <el-select v-model="form.roomId" filterable clearable class="full-input">
            <el-option v-for="room in rooms" :key="room.id" :label="roomLabel(room.id)" :value="room.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="IP地址">
          <el-input v-model="form.ipAddress" />
        </el-form-item>
        <el-form-item label="归属部门">
          <el-input v-model="form.department" />
        </el-form-item>
        <el-form-item label="联系人">
          <el-input v-model="form.personName" />
        </el-form-item>
        <el-form-item label="电话">
          <el-input v-model="form.phone" />
        </el-form-item>
        <el-form-item label="重要等级">
          <el-select v-model="form.importanceLevel" class="full-input">
            <el-option label="普通" value="NORMAL" />
            <el-option label="重要" value="IMPORTANT" />
          </el-select>
        </el-form-item>
        <el-form-item label="业务类型">
          <el-select v-model="form.serviceType" class="full-input">
            <el-option label="数据" value="DATA" />
            <el-option label="语音" value="VOICE" />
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
        :data="importPreview.rows"
        border
        stripe
        height="520"
        class="import-preview-table"
        :row-class-name="importRowClass"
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
        <el-table-column v-for="column in infoPointImportColumns" :key="column" :label="column" min-width="130">
          <template #default="{ row }">{{ row.data[column] || '-' }}</template>
        </el-table-column>
      </el-table>
      <template #footer>
        <el-button :disabled="committingImport" @click="importDialogVisible = false">取消</el-button>
        <el-button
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
