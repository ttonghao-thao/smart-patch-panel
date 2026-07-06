<script setup lang="ts">
import { Download, UploadFilled } from '@element-plus/icons-vue';
import type { UploadRequestOptions } from 'element-plus';
import { ElMessage } from 'element-plus';
import { computed, reactive, ref } from 'vue';
import http, { downloadBlob } from '../api/http';
import CrudPage from '../components/CrudPage.vue';
import { resourceConfigs } from './resourceConfigs';

const moduleForm = reactive({ module: 'info-points' });
const importing = ref(false);
const modules = [
  { label: '信息点', value: 'info-points', importable: true },
  { label: '静态链接', value: 'static-links', importable: true },
  { label: '设备信息', value: 'devices', importable: true },
  { label: 'NMS 端口关联', value: 'nms-port-relations', importable: true },
  { label: '告警报表', value: 'alerts', importable: false },
  { label: '指令信息', value: 'commands', importable: false }
];
const currentModule = computed(() => modules.find((item) => item.value === moduleForm.module) ?? modules[0]!);

async function downloadTemplate() {
  await downloadBlob(`/imports/templates/${moduleForm.module}`, `${moduleForm.module}-template.csv`);
}

async function exportModule() {
  await downloadBlob(`/exports/${moduleForm.module}`, `${moduleForm.module}-export.csv`);
}

async function importFile(options: UploadRequestOptions) {
  importing.value = true;
  try {
    const formData = new FormData();
    formData.append('file', options.file);
    const { data } = await http.post(`/imports/${moduleForm.module}`, formData);
    ElMessage.success(`导入完成：成功 ${data.success_count}，失败 ${data.failure_count}`);
  } finally {
    importing.value = false;
  }
}

async function downloadQr() {
  const { data } = await http.post(
    '/qrcodes/batches/download',
    { module: moduleForm.module, codes: ['SPP-001', 'SPP-002', 'SPP-003'] },
    { responseType: 'blob' }
  );
  const url = URL.createObjectURL(data);
  const link = document.createElement('a');
  link.href = url;
  link.download = `${moduleForm.module}-qrcodes.zip`;
  link.click();
  URL.revokeObjectURL(url);
}
</script>

<template>
  <section class="page-block">
    <div class="page-toolbar">
      <div>
        <h2>批量导入导出</h2>
        <p>模板下载、Excel/CSV 导入、报表导出和二维码批量下载</p>
      </div>
      <div class="toolbar-actions">
        <el-select v-model="moduleForm.module" class="map-select">
          <el-option v-for="item in modules" :key="item.value" :label="item.label" :value="item.value" />
        </el-select>
        <el-button :icon="Download" :disabled="!currentModule.importable" @click="downloadTemplate">模板</el-button>
        <el-upload :show-file-list="false" :http-request="importFile" accept=".csv,.xlsx" :disabled="!currentModule.importable">
          <el-button type="primary" :icon="UploadFilled" :loading="importing">导入</el-button>
        </el-upload>
        <el-button :icon="Download" @click="exportModule">导出</el-button>
        <el-button :icon="Download" @click="downloadQr">二维码</el-button>
      </div>
    </div>
  </section>

  <CrudPage :config="resourceConfigs.importJobs" />
  <CrudPage :config="resourceConfigs.importFailures" />
</template>
