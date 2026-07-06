<script setup lang="ts">
import { Connection } from '@element-plus/icons-vue';
import { ElMessage } from 'element-plus';
import { reactive, ref } from 'vue';
import http from '../api/http';
import CrudPage from '../components/CrudPage.vue';
import { resourceConfigs } from './resourceConfigs';

const loading = ref(false);
const result = ref<any>();
const form = reactive({
  event_type: 'CONNECT',
  source_type: 'INFO_POINT',
  source_id: 1,
  source_label: '信息点 IP-001',
  target_type: 'PORT',
  target_id: 1,
  target_label: 'GE0/0/1'
});

async function mockEvent() {
  loading.value = true;
  try {
    const { data } = await http.post('/dynamic-events/mock', form);
    result.value = data;
    ElMessage.success(`事件已模拟：${data.comparison.result_type}`);
  } finally {
    loading.value = false;
  }
}
</script>

<template>
  <section class="page-block">
    <div class="page-toolbar">
      <div>
        <h2>智能跳线 Mock 事件</h2>
        <p>模拟连接/断开事件，并生成静动链路对比和异常告警</p>
      </div>
      <el-button type="primary" :icon="Connection" :loading="loading" @click="mockEvent">模拟事件</el-button>
    </div>
    <el-form :model="form" label-width="110px" class="phase2-form-grid">
      <el-form-item label="事件类型"><el-select v-model="form.event_type"><el-option label="CONNECT" value="CONNECT" /><el-option label="DISCONNECT" value="DISCONNECT" /></el-select></el-form-item>
      <el-form-item label="起点 ID"><el-input-number v-model="form.source_id" :min="1" /></el-form-item>
      <el-form-item label="起点名称"><el-input v-model="form.source_label" /></el-form-item>
      <el-form-item label="终点 ID"><el-input-number v-model="form.target_id" :min="1" /></el-form-item>
      <el-form-item label="终点名称"><el-input v-model="form.target_label" /></el-form-item>
    </el-form>
    <el-descriptions v-if="result" :column="3" border>
      <el-descriptions-item label="对比结果">{{ result.comparison.result_type }}</el-descriptions-item>
      <el-descriptions-item label="动态状态">{{ result.dynamicLink.status }}</el-descriptions-item>
      <el-descriptions-item label="说明">{{ result.comparison.message }}</el-descriptions-item>
    </el-descriptions>
  </section>

  <CrudPage :config="resourceConfigs.dynamicEvents" />
  <CrudPage :config="resourceConfigs.linkComparisons" />
</template>
