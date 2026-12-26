<script setup lang="ts">
import { useAuthStore } from '../stores/auth';
import { Connection, Finished, UserFilled } from '@element-plus/icons-vue';
import { ElMessage } from 'element-plus';
import { reactive, ref, watch } from 'vue';
import { useRoute } from 'vue-router';
import { queryId, useOpsRequest } from '../utils/operations';
import OpsError from '../components/operations/OpsError.vue';
import http from '../api/http';
import CrudPage from '../components/CrudPage.vue';
import { resourceConfigs } from './resourceConfigs';

const auth = useAuthStore();

const loading = ref(false);
const actionForm = reactive({ alertId: 1, workOrderId: 1, assignee: 'admin', message: '现场处理中' });

const route = useRoute();
const linkedOrder = useOpsRequest();
function loadLinkedOrder() {
  if (route.query.workOrderId == null) return linkedOrder.cancel(true);
  void linkedOrder.run(async signal => {
    const id = queryId(route.query.workOrderId);
    if (!id) throw new Error('工单链接中的标识无效');
    const { data } = await http.get('/phase3/work-orders/' + id, { signal });
    if (!data?.id) throw new Error('关联工单不存在');
    return data;
  }, true).then(order => { if (order) actionForm.workOrderId = order.id; });
}
watch(() => route.query.workOrderId, loadLinkedOrder, { immediate: true });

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
  await http.post(`/work-orders/${actionForm.workOrderId}/process`, { message: actionForm.message });
  ElMessage.success('处理记录已提交');
}

async function close() {
  await http.post(`/work-orders/${actionForm.workOrderId}/close`, { close_result: '问题已处理并关闭' });
  ElMessage.success('工单已关闭');
}
</script>

<template>
  <section v-if="route.query.workOrderId != null" class="page-block">
    <OpsError :error="linkedOrder.error.value" @retry="loadLinkedOrder" />
    <el-descriptions v-if="linkedOrder.data.value" :title="linkedOrder.data.value.order_no" :column="2" border>
      <el-descriptions-item label="关联工单">{{ linkedOrder.data.value.title }}</el-descriptions-item>
      <el-descriptions-item label="状态">{{ linkedOrder.data.value.status }}</el-descriptions-item>
      <el-descriptions-item label="处理人">{{ linkedOrder.data.value.assignee || '—' }}</el-descriptions-item>
      <el-descriptions-item label="关闭说明">{{ linkedOrder.data.value.close_result || '—' }}</el-descriptions-item>
    </el-descriptions>
  </section>
  <section v-if="auth.canWrite" class="page-block">
    <div class="page-toolbar">
      <div aria-hidden="true"></div>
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
