<script setup lang="ts">
import { Finished, UserFilled } from '@element-plus/icons-vue';
import { ElMessage } from 'element-plus';
import { reactive } from 'vue';
import http from '../api/http';
import CrudPage from '../components/CrudPage.vue';
import { resourceConfigs } from './resourceConfigs';

const actionForm = reactive({ workOrderId: 1, assignee: 'admin', message: '现场处理中' });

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
    <el-alert type="info" :closable="false" title="告警转工单请在【告警中心】详情中执行；该入口会自动携带告警上下文并避免重复创建。" />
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
