<script setup lang="ts">
import { Connection, Finished, UserFilled } from '@element-plus/icons-vue';
import { ElMessage } from 'element-plus';
import { reactive, ref } from 'vue';
import http from '../api/http';
import CrudPage from '../components/CrudPage.vue';
import { resourceConfigs } from './resourceConfigs';

const loading = ref(false);
const actionForm = reactive({ alertId: 1, workOrderId: 1, assignee: 'admin', message: '现场处理中' });

async function alertToWorkOrder() {
  loading.value = true;
  try {
    const { data } = await http.post(`/alerts/${actionForm.alertId}/to-work-order`);
    actionForm.workOrderId = data.id;
    ElMessage.success(`已生成工单 ${data.order_no}`);
  } finally {
    loading.value = false;
  }
}

async function assign() {
  await http.post(`/work-orders/${actionForm.workOrderId}/assign`, { assignee: actionForm.assignee });
  ElMessage.success('工单已派发');
}

async function process() {
  await http.post(`/work-orders/${actionForm.workOrderId}/process`, { operator: actionForm.assignee, message: actionForm.message });
  ElMessage.success('处理记录已提交');
}

async function close() {
  await http.post(`/work-orders/${actionForm.workOrderId}/close`, { operator: actionForm.assignee, close_result: '问题已处理并关闭' });
  ElMessage.success('工单已关闭');
}
</script>

<template>
  <section class="page-block">
    <div class="page-toolbar">
      <div>
        <h2>工单动作</h2>
        <p>告警转工单、派发、处理、关闭和日志追踪</p>
      </div>
      <div class="toolbar-actions">
        <el-input-number v-model="actionForm.alertId" :min="1" />
        <el-button type="primary" :icon="Connection" :loading="loading" @click="alertToWorkOrder">告警转工单</el-button>
      </div>
    </div>
    <div class="toolbar-actions">
      <el-input-number v-model="actionForm.workOrderId" :min="1" />
      <el-input v-model="actionForm.assignee" class="map-select" />
      <el-button :icon="UserFilled" @click="assign">派发</el-button>
      <el-button @click="process">处理</el-button>
      <el-button type="success" :icon="Finished" @click="close">关闭</el-button>
    </div>
  </section>

  <CrudPage :config="resourceConfigs.workOrders" />
  <CrudPage :config="resourceConfigs.workOrderLogs" />
</template>
