<script setup lang="ts">
import { Search, Tickets } from '@element-plus/icons-vue';
import { ElMessage } from 'element-plus';
import { onMounted, reactive, ref } from 'vue';
import { useRoute } from 'vue-router';
import http from '../api/http';
import CrudPage from '../components/CrudPage.vue';
import { resourceConfigs } from './resourceConfigs';

const loading = ref(false);
const route = useRoute();
const form = reactive({ qrCode: '', exceptionId: 1 });
const lookupResult = ref<Record<string, unknown>>();

async function lookupQr() {
  loading.value = true;
  try {
    const { data } = await http.get('/inspection/qr-lookup', { params: { code: form.qrCode } });
    lookupResult.value = data;
  } finally {
    loading.value = false;
  }
}

async function exceptionToWorkOrder() {
  const { data } = await http.post(`/inspection/exceptions/${form.exceptionId}/to-work-order`);
  ElMessage.success(`已生成工单 ${data.order_no}`);
}

onMounted(() => {
  if (route.query.qr) {
    form.qrCode = String(route.query.qr);
    lookupQr();
  }
});
</script>

<template>
  <section class="page-block">
    <div class="page-toolbar">
      <div aria-hidden="true"></div>
      <div class="toolbar-actions">
        <el-input v-model="form.qrCode" class="map-select" />
        <el-button type="primary" :icon="Search" :loading="loading" @click="lookupQr">查询</el-button>
        <el-input-number v-model="form.exceptionId" :min="1" />
        <el-button :icon="Tickets" @click="exceptionToWorkOrder">异常转工单</el-button>
      </div>
    </div>
    <el-descriptions v-if="lookupResult" :column="3" border>
      <el-descriptions-item label="类型">{{ lookupResult.type }}</el-descriptions-item>
      <el-descriptions-item label="编号">{{ lookupResult.code }}</el-descriptions-item>
      <el-descriptions-item :label="lookupResult.type === 'DEVICE' ? '设备ID' : '名称'">
        {{ lookupResult.type === 'DEVICE' ? lookupResult.deviceId : lookupResult.name }}
      </el-descriptions-item>
    </el-descriptions>
  </section>

  <CrudPage :config="resourceConfigs.inspectionTasks" />
  <CrudPage :config="resourceConfigs.inspectionRecords" />
  <CrudPage :config="resourceConfigs.inspectionExceptions" />
</template>
