<script setup lang="ts">
import { useAuthStore } from '../stores/auth';
import { Connection, Finished, UserFilled } from '@element-plus/icons-vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import { reactive, ref, watch } from 'vue';
import { readApiErrorMessage } from '../utils/apiError';
import { useRoute, useRouter } from 'vue-router';
import { queryId, useOpsRequest } from '../utils/operations';
import OpsError from '../components/operations/OpsError.vue';
import http from '../api/http';
import CrudPage from '../components/CrudPage.vue';
import { resourceConfigs } from './resourceConfigs';

const auth = useAuthStore();

const loading = ref(false);
const actionForm = reactive({
  alertId: undefined as number | undefined,
  workOrderId: undefined as number | undefined,
  assignee: '', message: '', closeResult: ''
});
const router = useRouter();
const logs = useOpsRequest();

const route = useRoute();
const linkedOrder = useOpsRequest();
function loadLogs() {
  const id = linkedOrder.data.value?.id;
  if (id) void logs.run(async signal => (await http.get('/work-orders/' + id + '/logs', { signal })).data, true);
}

function loadLinkedOrder() {
  logs.cancel(true);
  actionForm.workOrderId = undefined;
  actionForm.assignee = '';
  actionForm.message = '';
  actionForm.closeResult = '';
  if (route.query.workOrderId == null) return linkedOrder.cancel(true);
  void linkedOrder.run(async signal => {
    const id = queryId(route.query.workOrderId);
    if (!id) throw new Error('工单链接中的标识无效');
    const { data } = await http.get('/phase3/work-orders/' + id, { signal });
    if (!data?.id) throw new Error('关联工单不存在');
    return data;
  }, true).then(order => { if (order) {
    actionForm.workOrderId = order.id;
    loadLogs();
  } });
}
watch(() => route.query.workOrderId, loadLinkedOrder, { immediate: true });

const operations = { assign: '派发', process: '处理', close: '关闭', convert: '告警转工单' };
const revision = ref(0);

async function submit(action: keyof typeof operations) {
  const converting = action === 'convert';
  const id = converting ? actionForm.alertId : actionForm.workOrderId;
  if (!id || !Number.isSafeInteger(id) || loading.value) return;
  const label = operations[action];
  const value = { assign: actionForm.assignee, process: actionForm.message, close: actionForm.closeResult, convert: '' }[action].trim();
  if (!converting && !value) return ElMessage.warning('请填写' + (action === 'assign' ? '处理人' : label + '说明'));
  const order = linkedOrder.data.value;
  const target = converting ? '告警 #' + id : '工单 #' + id + (order?.id === id ? ' · ' + order.order_no : '');
  const confirmed = await ElMessageBox.confirm([target, value].filter(Boolean).join(' · '), '确认' + label,
    { confirmButtonText: '确认' + label, type: 'warning' }).then(() => true, () => false);
  if (!confirmed) return;
  loading.value = true;
  try {
    const payload = { assign: { assignee: value }, process: { message: value }, close: { close_result: value } };
    const { data } = converting
      ? await http.post('/alerts/' + id + '/to-work-order')
      : await http.post('/work-orders/' + id + '/' + action, payload[action]);
    ElMessage.success(converting ? '已关联工单 ' + data.order_no : target + ' · ' + label + '成功');
    revision.value++;
    const nextId = converting ? data.id : id;
    if (queryId(route.query.workOrderId) === nextId) loadLinkedOrder();
    else await router.push({ query: { ...route.query, workOrderId: nextId } });
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, label + '失败'));
  } finally {
    loading.value = false;
  }
}
</script>

<template>
  <section v-if="route.query.workOrderId != null" class="page-block">
    <OpsError :error="linkedOrder.error.value" @retry="loadLinkedOrder" />
    <el-descriptions v-if="linkedOrder.data.value" :title="linkedOrder.data.value.order_no" class="detail-fields" :column="2" border>
      <el-descriptions-item label="关联工单">{{ linkedOrder.data.value.title }}</el-descriptions-item>
      <el-descriptions-item label="状态">{{ linkedOrder.data.value.status }}</el-descriptions-item>
      <el-descriptions-item label="处理人">{{ linkedOrder.data.value.assignee || '—' }}</el-descriptions-item>
      <el-descriptions-item label="关闭说明">{{ linkedOrder.data.value.close_result || '—' }}</el-descriptions-item>
    </el-descriptions>
    <details v-if="linkedOrder.data.value" class="detail-fold">
      <summary>本单日志 · {{ logs.data.value?.records?.length ?? '—' }}</summary>
      <OpsError :error="logs.error.value" @retry="loadLogs" />
      <p v-for="log in logs.data.value?.records" :key="log.id">{{ log.created_at }} · {{ log.action }} · {{ log.operator_name }} · {{ log.message }}</p>
    </details>
  </section>
  <section v-if="auth.canWrite" class="page-block">
    <div class="toolbar-actions">
      <span>告警 ID</span><el-input-number v-model="actionForm.alertId" :min="1" :precision="0" aria-label="告警 ID" />
      <el-button :icon="Connection" :disabled="loading || !actionForm.alertId" @click="submit('convert')">告警转工单</el-button>
    </div>
    <el-divider />
    <div class="toolbar-actions">
      <strong>操作工单 ID</strong>
      <el-input-number v-model="actionForm.workOrderId" :min="1" :precision="0" aria-label="工单 ID" />
      <el-input v-model="actionForm.assignee" class="map-select" placeholder="处理人" />
      <el-button :disabled="loading || !actionForm.workOrderId" :icon="UserFilled" @click="submit('assign')">派发</el-button>
      <el-input v-model="actionForm.message" class="map-select" placeholder="处理说明" />
      <el-button :disabled="loading || !actionForm.workOrderId" @click="submit('process')">处理</el-button>
      <el-input v-model="actionForm.closeResult" class="map-select" placeholder="关闭说明" />
      <el-button :disabled="loading || !actionForm.workOrderId" type="success" :icon="Finished" @click="submit('close')">关闭</el-button>
    </div>
  </section>
  <CrudPage :key="revision" :config="resourceConfigs.workOrders" hide-page-heading>
    <template #row-actions="{ row }">
      <el-button link type="primary" @click="router.push({query:{workOrderId:row.id}})">查看工单</el-button>
    </template>
  </CrudPage>
  <details class="detail-fold"><summary>独立查询全部日志</summary>
    <CrudPage :key="revision" :config="resourceConfigs.workOrderLogs" hide-page-heading />
  </details>
</template>
