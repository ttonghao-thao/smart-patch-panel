<script setup lang="ts">
import { Refresh, UploadFilled } from '@element-plus/icons-vue';
import type { UploadRequestOptions } from 'element-plus';
import { ElMessage } from 'element-plus';
import { computed, onMounted, reactive, ref } from 'vue';
import http, { listResource } from '../api/http';

interface TargetOption {
  id: number;
  name: string;
  code?: string;
  floorNo?: number;
}

interface CadJob {
  id: number;
  job_no: string;
  file_name: string;
  file_type: string;
  status: string;
  target_type: string;
  target_id: number;
  error_message?: string;
}

interface CadLayer {
  id: number;
  cad_layer_name: string;
  entity_count: number;
  entity_types_json?: string;
  bounds_json?: string;
  selected: boolean;
  target_gis_layer_id?: number;
}

const loading = ref(false);
const actionLoading = ref(false);
const jobs = ref<CadJob[]>([]);
const total = ref(0);
const current = ref(1);
const size = ref(10);
const selectedJob = ref<Record<string, any> | null>(null);
const campuses = ref<TargetOption[]>([]);
const floors = ref<TargetOption[]>([]);
const uploadForm = reactive({ targetType: 'FLOOR', targetId: undefined as number | undefined });
const calibration = reactive({ scale: 1, rotation: 0, translateX: 0, translateY: 0, sourceCrs: 'DXF local coordinates' });

const targetOptions = computed(() => (uploadForm.targetType === 'CAMPUS' ? campuses.value : floors.value));
const layers = computed<CadLayer[]>(() => selectedJob.value?.layers || []);
const failures = computed<Record<string, any>[]>(() => selectedJob.value?.failures || []);

async function loadTargets() {
  const [campusData, floorData] = await Promise.all([
    listResource<TargetOption>('/phase3/campuses', 1, 500),
    listResource<TargetOption>('/floors', 1, 500)
  ]);
  campuses.value = campusData.records;
  floors.value = floorData.records;
  if (!uploadForm.targetId && floors.value.length) {
    uploadForm.targetId = floors.value[0].id;
  }
}

async function loadJobs() {
  loading.value = true;
  try {
    const { data } = await http.get<{ records: CadJob[]; total: number }>('/cad/imports', {
      params: { current: current.value, size: size.value }
    });
    jobs.value = data.records;
    total.value = data.total;
    if (!selectedJob.value && jobs.value.length) {
      await loadDetail(jobs.value[0].id);
    }
  } finally {
    loading.value = false;
  }
}

async function uploadCad(options: UploadRequestOptions) {
  if (!uploadForm.targetId) {
    ElMessage.warning('请先选择导入目标');
    return;
  }
  const formData = new FormData();
  formData.append('file', options.file);
  actionLoading.value = true;
  try {
    const { data } = await http.post('/cad/imports', formData, {
      params: { targetType: uploadForm.targetType, targetId: uploadForm.targetId },
      headers: { 'Content-Type': 'multipart/form-data' }
    });
    ElMessage.success('CAD 文件已上传');
    await loadJobs();
    await loadDetail(data.id);
  } finally {
    actionLoading.value = false;
  }
}

async function loadDetail(id: number) {
  const { data } = await http.get(`/cad/imports/${id}`);
  selectedJob.value = data;
  Object.assign(calibration, data.calibration || { scale: 1, rotation: 0, translateX: 0, translateY: 0, sourceCrs: 'DXF local coordinates' });
}

async function parseJob() {
  if (!selectedJob.value) {
    return;
  }
  actionLoading.value = true;
  try {
    const { data } = await http.post(`/cad/imports/${selectedJob.value.id}/parse`);
    selectedJob.value = data;
    ElMessage.success('图层解析完成');
    await loadJobs();
  } finally {
    actionLoading.value = false;
  }
}

async function saveLayers() {
  if (!selectedJob.value) {
    return;
  }
  const payload = {
    layers: layers.value.map((layer) => ({
      cadLayerName: layer.cad_layer_name,
      selected: layer.selected,
      targetGisLayerId: layer.target_gis_layer_id
    }))
  };
  const { data } = await http.put(`/cad/imports/${selectedJob.value.id}/layers`, payload);
  selectedJob.value = data;
  ElMessage.success('图层选择已保存');
}

async function saveCalibration() {
  if (!selectedJob.value) {
    return;
  }
  const { data } = await http.put(`/cad/imports/${selectedJob.value.id}/calibration`, calibration);
  selectedJob.value = data;
  ElMessage.success('校准参数已保存');
}

async function convertJob() {
  if (!selectedJob.value) {
    return;
  }
  actionLoading.value = true;
  try {
    await saveLayers();
    await saveCalibration();
    const { data } = await http.post(`/cad/imports/${selectedJob.value.id}/convert`);
    selectedJob.value = data;
    ElMessage.success('转换完成，已生成 GIS 图层');
    await loadJobs();
  } finally {
    actionLoading.value = false;
  }
}

function formatJson(value?: string) {
  if (!value) {
    return '-';
  }
  try {
    return JSON.stringify(JSON.parse(value));
  } catch {
    return value;
  }
}

onMounted(async () => {
  await loadTargets();
  await loadJobs();
});
</script>

<template>
  <section class="page-block" v-loading="loading">
    <div class="page-toolbar">
      <div>
        <h2>CAD/DXF 导入</h2>
        <p>上传 DXF，解析 CAD 图层，校准后转换为 GIS 图层和要素</p>
      </div>
      <div class="toolbar-actions">
        <el-select v-model="uploadForm.targetType" class="map-select" @change="uploadForm.targetId = undefined">
          <el-option label="楼层" value="FLOOR" />
          <el-option label="园区" value="CAMPUS" />
        </el-select>
        <el-select v-model="uploadForm.targetId" class="map-select" filterable placeholder="导入目标">
          <el-option
            v-for="item in targetOptions"
            :key="item.id"
            :label="uploadForm.targetType === 'FLOOR' ? `${item.name} · ${item.floorNo ?? '-'}F` : `${item.name || item.code}`"
            :value="item.id"
          />
        </el-select>
        <el-upload :show-file-list="false" :http-request="uploadCad" accept=".dxf,.dwg">
          <el-button type="primary" :icon="UploadFilled" :loading="actionLoading">上传 CAD</el-button>
        </el-upload>
        <el-button :icon="Refresh" @click="loadJobs">刷新</el-button>
      </div>
    </div>

    <div class="cad-grid">
      <div class="cad-panel">
        <h3>导入任务</h3>
        <el-table :data="jobs" border stripe class="data-table" table-layout="fixed">
          <el-table-column prop="job_no" label="任务号" min-width="140" />
          <el-table-column prop="file_name" label="文件" min-width="160" />
          <el-table-column prop="status" label="状态" width="140">
            <template #default="{ row }">
              <el-tag :type="row.status === 'SUCCESS' ? 'success' : row.status === 'FAILED' ? 'danger' : 'warning'" size="small">
                {{ row.status }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="120">
            <template #default="{ row }">
              <el-button size="small" type="primary" @click="loadDetail(row.id)">查看</el-button>
            </template>
          </el-table-column>
        </el-table>
        <div class="pagination-row">
          <el-pagination
            v-model:current-page="current"
            v-model:page-size="size"
            layout="total, prev, pager, next"
            :total="total"
            @current-change="loadJobs"
            @size-change="loadJobs"
          />
        </div>
      </div>

      <div class="cad-panel">
        <template v-if="selectedJob">
          <div class="point-list-header">
            <h3>{{ selectedJob.job_no }}</h3>
            <el-tag>{{ selectedJob.status }}</el-tag>
          </div>
          <div class="context-strip">
            <span>文件：{{ selectedJob.file_name }}</span>
            <span>目标：{{ selectedJob.target_type }} #{{ selectedJob.target_id }}</span>
            <span>失败：{{ failures.length }}</span>
          </div>
          <div class="cad-actions">
            <el-button :loading="actionLoading" @click="parseJob">解析图层</el-button>
            <el-button type="primary" :loading="actionLoading" @click="convertJob">转换为 GIS 图层</el-button>
            <el-button v-if="selectedJob.id" tag="a" :href="`/api/cad/imports/${selectedJob.id}/artifacts/original`" target="_blank">
              下载原文件
            </el-button>
          </div>

          <h4>CAD 图层</h4>
          <el-table :data="layers" border stripe class="data-table" table-layout="fixed">
            <el-table-column label="导入" width="80">
              <template #default="{ row }">
                <el-switch v-model="row.selected" />
              </template>
            </el-table-column>
            <el-table-column prop="cad_layer_name" label="图层" />
            <el-table-column prop="entity_count" label="实体数" width="100" />
            <el-table-column label="实体类型">
              <template #default="{ row }">{{ formatJson(row.entity_types_json) }}</template>
            </el-table-column>
          </el-table>

          <h4>坐标校准</h4>
          <el-form label-width="110px" class="cad-calibration-form">
            <el-form-item label="比例">
              <el-input-number v-model="calibration.scale" :min="0.0001" :step="0.1" class="full-input" />
            </el-form-item>
            <el-form-item label="旋转角度">
              <el-input-number v-model="calibration.rotation" :step="1" class="full-input" />
            </el-form-item>
            <el-form-item label="X 平移">
              <el-input-number v-model="calibration.translateX" :step="1" class="full-input" />
            </el-form-item>
            <el-form-item label="Y 平移">
              <el-input-number v-model="calibration.translateY" :step="1" class="full-input" />
            </el-form-item>
            <el-form-item label="坐标说明">
              <el-input v-model="calibration.sourceCrs" />
            </el-form-item>
          </el-form>

          <h4>失败明细</h4>
          <el-table :data="failures" border stripe class="data-table" table-layout="fixed">
            <el-table-column prop="cad_layer_name" label="图层" />
            <el-table-column prop="entity_type" label="实体" width="120" />
            <el-table-column prop="error_message" label="错误" />
          </el-table>
        </template>
        <el-empty v-else description="暂无 CAD 导入任务" />
      </div>
    </div>
  </section>
</template>
