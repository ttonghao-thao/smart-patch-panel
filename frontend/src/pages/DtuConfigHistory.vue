<script setup lang="ts">
import { computed, onUnmounted, reactive, ref, watch } from 'vue';
import { useRouter } from 'vue-router';
import { ElMessage } from 'element-plus';
import http from '../api/http';
import { readApiErrorMessage } from '../utils/apiError';

type Task = {
  id: number; task_no: string; customer_id: string; config_version: string; scope: string; status: string;
  target_count: number; success_count: number; failed_count: number; unknown_count: number; waiting_count: number;
  issued_by: string; created_at: string; last_retry_at?: string; started_at?: string; current_round_completed_at?: string;
  items: Record<string, unknown>; force_apply: boolean;
};
type Target = { id: number; dtu_code: string; dtu_name?: string; status: string; attempt_id: number; attempt_no: number; actual_version?: string };
type RetryTarget = Target & { eligible: boolean; reason?: string };
type Attempt = {
  id: number; attempt_no: number; round_no: number; status: string; command_no?: string; operation_id?: number; message_id: string;
  issued_by: string; published_at?: string; responded_at?: string; error_code?: number; error_message?: string;
  response_evidence?: string; response_message_id?: string; response_topic?: string;
};
type Legacy = { message_id: string; customer_id: string; dtu_code?: string; config_version?: string; created_at: string; scope: string; transport_status: string };
type Page<T> = { records: T[]; total: number };

const props = defineProps<{ taskId?: number; requestKey: () => string }>();
const router = useRouter();
const api = '/dtu-config/tasks';
const base = '/system/config/dtu/history';
const task = ref<Task>();
const rows = ref<Task[]>([]);
const targets = ref<Target[]>([]);
const oldRows = ref<Legacy[]>([]);
const total = ref(0);
const current = ref(1);
const pageSize = 20;
const loading = ref(false);
const error = ref('');
const legacy = ref(false);
const selected = ref<Target[]>([]);
const targetStatus = ref('');
const filters = reactive({ customer: '', version: '', scope: '', status: '', dtuCode: '' });
const dates = ref<[string, string]>();
let controller: AbortController | undefined;
let timer: number | undefined;
const activeAttempt = ref<Target>();
const attempts = ref<Attempt[]>([]);
const attemptTotal = ref(0);
const attemptPage = ref(1);
const attemptError = ref('');
const attemptVisible = ref(false);
const preview = ref<{ task: Task; targets: RetryTarget[] }>();
const picked = computed(() => preview.value?.targets.filter((target) => target.eligible) || []);
const confirmForce = ref(false);
const retryBusy = ref(false);
let retryKey = '';

const taskStates: Record<string, string> = {
  IN_PROGRESS: '下发中', SUCCESS: '全部成功', PARTIAL_SUCCESS: '部分成功', FAILED: '全部失败', UNKNOWN: '结果未知', INCOMPLETE: '未完成'
};
const targetStates: Record<string, string> = {
  PENDING: '待发送', PUBLISHING: '发布中', WAITING_RESPONSE: '等待设备响应', SUCCESS: '执行成功',
  PUBLISH_FAILED: '发布失败', EXECUTION_FAILED: '执行失败', UNKNOWN: '结果未知'
};
// Protocol v3 has no APPLY_DTU_CONFIG, so the directed retry entry stays closed until firmware support returns.
const retryClosed = '当前 DTU 固件不支持定向重试，请按租户重新下发配置';
const hasRetry = (row?: Task) => Boolean(row && row.failed_count + row.unknown_count > 0);

async function load(showLoading = true) {
  if (!showLoading && controller) return;
  controller?.abort();
  const request = new AbortController();
  controller = request;
  if (showLoading) loading.value = true;
  try {
    const params = { current: current.value, size: pageSize };
    if (props.taskId) {
      const [summary, page] = await Promise.all([
        http.get<Task>(`${api}/${props.taskId}`, { signal: request.signal }),
        http.get<Page<Target>>(`${api}/${props.taskId}/targets`, { params: { ...params, status: targetStatus.value }, signal: request.signal })
      ]);
      if (request.signal.aborted) return;
      task.value = summary.data;
      targets.value = page.data.records;
      total.value = page.data.total;
    } else if (legacy.value) {
      const { data } = await http.get<Page<Legacy>>(api + '/legacy', { params, signal: request.signal });
      if (request.signal.aborted) return;
      oldRows.value = data.records;
      total.value = data.total;
    } else {
      const { data } = await http.get<Page<Task>>(api, {
        params: { ...params, ...filters, from: dates.value?.[0], to: dates.value?.[1] }, signal: request.signal
      });
      if (request.signal.aborted) return;
      rows.value = data.records;
      total.value = data.total;
    }
    error.value = '';
  } catch (failure) {
    if (!request.signal.aborted) error.value = readApiErrorMessage(failure, '读取配置下发记录失败');
  } finally {
    if (controller === request) {
      loading.value = false;
      controller = undefined;
    }
  }
}

watch(() => props.taskId, () => {
  window.clearInterval(timer);
  selected.value = [];
  preview.value = undefined;
  attemptVisible.value = false;
  task.value = undefined;
  current.value = 1;
  targetStatus.value = '';
  void load();
  if (props.taskId) timer = window.setInterval(() => void load(false), 3000);
}, { immediate: true });

onUnmounted(() => {
  window.clearInterval(timer);
  controller?.abort();
});

function reloadFirst() {
  current.value = 1;
  selected.value = [];
  void load();
}

async function showAttempts(target: Target) {
  activeAttempt.value = target;
  attemptPage.value = 1;
  attempts.value = [];
  attemptVisible.value = true;
  await loadAttempts();
}

async function loadAttempts() {
  const taskId = props.taskId;
  const target = activeAttempt.value?.id;
  attemptError.value = '';
  try {
    const { data } = await http.get<Page<Attempt>>(`${api}/${taskId}/attempts`, { params: { target, current: attemptPage.value, size: pageSize } });
    if (taskId !== props.taskId || target !== activeAttempt.value?.id) return;
    attempts.value = data.records;
    attemptTotal.value = data.total;
  } catch (failure) {
    attemptError.value = readApiErrorMessage(failure, '读取尝试记录失败');
  }
}

async function showRetry(row: Task, subset?: Target[]) {
  if (retryBusy.value) return;
  retryBusy.value = true;
  confirmForce.value = false;
  try {
    const { data } = await http.post(`${api}/${row.id}/retry-preview`, { targets: subset?.map((target) => target.id) });
    preview.value = data;
    retryKey = props.requestKey();
  } catch (failure) {
    ElMessage.error(readApiErrorMessage(failure, '无法预览重试'));
  } finally {
    retryBusy.value = false;
  }
}

async function confirmRetry() {
  const review = preview.value;
  if (!review || !picked.value.length || retryBusy.value || (review.task.force_apply && !confirmForce.value)) return;
  retryBusy.value = true;
  try {
    const { data } = await http.post(`${api}/${review.task.id}/retry`, {
      attempts: Object.fromEntries(picked.value.map((row) => [row.id, row.attempt_id])),
      confirmForce: confirmForce.value
    }, { headers: { 'Idempotency-Key': retryKey } });
    if (data.skipped.length) {
      ElMessage.warning(`受理 ${data.accepted} 台。` + data.skipped.map((row: { dtuCode: string; reason: string }) => row.dtuCode + '：' + row.reason).join('；'));
    } else {
      ElMessage.success(`已受理 ${data.accepted} 台的定向重试`);
    }
    preview.value = undefined;
    if (props.taskId !== review.task.id) await router.push(base + '/' + review.task.id);
    else await load();
  } catch (failure) {
    ElMessage.error(readApiErrorMessage(failure, '重试请求失败'));
  } finally {
    retryBusy.value = false;
  }
}

function evidence(attempt: Attempt) {
  if (!attempt.response_message_id || !attempt.response_evidence) return '暂无合法回包';
  return JSON.stringify(JSON.parse(attempt.response_evidence), null, 2);
}
</script>

<template>
  <el-alert v-if="error" :title="error" :closable="false" type="error" />
  <template v-if="!taskId">
    <div class="history-tools">
      <el-switch v-model="legacy" active-text="历史记录（不完整）" @change="reloadFirst" />
      <el-button @click="load()">刷新</el-button>
    </div>
    <template v-if="legacy">
      <el-alert title="旧记录可查阅已有下发事实。原始目标快照缺失，禁止按旧记录重试。" :closable="false" type="info" />
      <el-table :data="oldRows" v-loading="loading">
        <el-table-column prop="message_id" label="原始消息／指令编号" min-width="220" show-overflow-tooltip />
        <el-table-column prop="customer_id" label="租户" min-width="132" show-overflow-tooltip />
        <el-table-column prop="config_version" label="版本" min-width="120" show-overflow-tooltip />
        <el-table-column prop="dtu_code" label="设备" min-width="150" show-overflow-tooltip />
        <el-table-column prop="transport_status" label="原记录状态" width="156" show-overflow-tooltip />
        <el-table-column prop="created_at" label="记录时间" min-width="170" show-overflow-tooltip />
      </el-table>
    </template>
    <template v-else>
      <div class="history-tools">
        <el-input v-model="filters.customer" placeholder="租户 ID" clearable @keyup.enter="reloadFirst" />
        <el-input v-model="filters.version" placeholder="配置版本" clearable @keyup.enter="reloadFirst" />
        <el-input v-model="filters.dtuCode" placeholder="设备编号" clearable @keyup.enter="reloadFirst" />
        <el-select v-model="filters.scope" placeholder="下发范围" clearable>
          <el-option label="全部 DTU" value="ALL" /><el-option label="指定 DTU" value="SELECTED" />
        </el-select>
        <el-select v-model="filters.status" placeholder="任务状态" clearable>
          <el-option v-for="(label, value) in taskStates" :key="value" :label="label" :value="value" />
        </el-select>
        <el-date-picker v-model="dates" type="daterange" value-format="YYYY-MM-DD" start-placeholder="开始日期" end-placeholder="结束日期" />
        <el-button type="primary" @click="reloadFirst">查询</el-button>
      </div>
      <el-table :data="rows" v-loading="loading" empty-text="暂无配置任务">
        <el-table-column label="任务编号" min-width="190" show-overflow-tooltip><template #default="{ row }"><el-button link type="primary" @click="router.push(base + '/' + row.id)">{{ row.task_no }}</el-button></template></el-table-column>
        <el-table-column prop="customer_id" label="租户" min-width="100" show-overflow-tooltip />
        <el-table-column prop="config_version" label="配置版本" min-width="100" show-overflow-tooltip />
        <el-table-column label="范围" align="center" width="90"><template #default="{ row }">{{ row.scope === 'ALL' ? '全部' : '指定' }}</template></el-table-column>
        <el-table-column label="目标 / 成功 / 失败 / 未知 / 等待" min-width="215"><template #default="{ row }">{{ row.target_count }} / {{ row.success_count }} / {{ row.failed_count }} / {{ row.unknown_count }} / {{ row.waiting_count }}</template></el-table-column>
        <el-table-column label="状态" align="center" width="105"><template #default="{ row }">{{ taskStates[row.status] || row.status }}</template></el-table-column>
        <el-table-column prop="issued_by" label="操作人" width="100" show-overflow-tooltip />
        <el-table-column prop="created_at" label="创建时间" width="176" show-overflow-tooltip />
        <el-table-column prop="last_retry_at" label="最近重试" width="176" show-overflow-tooltip />
        <el-table-column label="操作" align="center" width="145"><template #default="{ row }"><el-tooltip v-if="hasRetry(row)" :content="retryClosed" placement="top"><span><el-button link type="primary" disabled>重试失败及未知</el-button></span></el-tooltip></template></el-table-column>
      </el-table>
    </template>
  </template>
  <template v-else>
    <div class="history-tools">
      <el-button @click="router.push(base)">返回历史</el-button>
      <el-button @click="load()">刷新</el-button>
    </div>
    <template v-if="task">
      <el-descriptions :title="task.task_no" :column="3" border>
        <el-descriptions-item label="租户">{{ task.customer_id }}</el-descriptions-item>
        <el-descriptions-item label="配置版本">{{ task.config_version }}</el-descriptions-item>
        <el-descriptions-item label="下发范围">{{ task.scope === 'ALL' ? '全部 DTU' : '指定 DTU' }}</el-descriptions-item>
        <el-descriptions-item label="任务状态">{{ taskStates[task.status] || task.status }}</el-descriptions-item>
        <el-descriptions-item label="操作人">{{ task.issued_by }}</el-descriptions-item>
        <el-descriptions-item label="创建时间">{{ task.created_at }}</el-descriptions-item>
        <el-descriptions-item label="首次开始">{{ task.started_at || '—' }}</el-descriptions-item>
        <el-descriptions-item label="本轮结束">{{ task.current_round_completed_at || '—' }}</el-descriptions-item>
        <el-descriptions-item label="最近重试">{{ task.last_retry_at || '—' }}</el-descriptions-item>
        <el-descriptions-item label="目标 / 成功 / 失败 / 未知 / 等待" :span="3">{{ task.target_count }} / {{ task.success_count }} / {{ task.failed_count }} / {{ task.unknown_count }} / {{ task.waiting_count }}</el-descriptions-item>
      </el-descriptions>
      <details :key="task.task_no" class="detail-fold"><summary>原始参数快照</summary>
        <pre>{{ JSON.stringify({ force_apply: task.force_apply, items: task.items }, null, 2) }}</pre>
      </details>
      <div class="history-tools">
        <el-select v-model="targetStatus" placeholder="设备状态" clearable @change="reloadFirst">
          <el-option v-for="(label, value) in targetStates" :key="value" :label="label" :value="value" />
        </el-select>
        <el-tooltip v-if="hasRetry(task)" :content="retryClosed" placement="top"><span><el-button type="primary" disabled>重试失败及未知</el-button></span></el-tooltip>
      </div>
      <el-table :data="targets" row-key="id" v-loading="loading">
        <el-table-column prop="dtu_code" label="设备编号" min-width="140" show-overflow-tooltip />
        <el-table-column prop="dtu_name" label="名称" min-width="160" show-overflow-tooltip />
        <el-table-column label="执行状态" align="center" min-width="110"><template #default="{ row }">{{ targetStates[row.status] }}</template></el-table-column>
        <el-table-column prop="attempt_no" label="尝试次数" align="center" width="100" />
        <el-table-column prop="actual_version" label="回包报告版本" min-width="125" show-overflow-tooltip />
        <el-table-column label="操作" align="center" width="150"><template #default="{ row }">
          <el-button link type="primary" @click="showAttempts(row)">尝试记录</el-button>
        </template></el-table-column>
      </el-table>
    </template>
  </template>
  <el-pagination v-model:current-page="current" :page-size="pageSize" :total="total" layout="total, prev, pager, next" @current-change="load()" />
  <el-dialog v-model="attemptVisible" :title="'尝试记录 · ' + (activeAttempt?.dtu_code || '')" width="min(960px, 96vw)">
    <el-alert v-if="attemptError" :title="attemptError" type="error" :closable="false" />
    <el-table :data="attempts" row-key="id">
      <el-table-column type="expand"><template #default="{ row }">
        <div class="attempt-details">
          <p>下发消息 ID {{ row.message_id }} · {{ row.command_no || '租户广播' }}</p>
          <p v-if="row.response_message_id">响应 {{ row.response_message_id }} · {{ row.response_topic }}</p>
          <pre>{{ evidence(row) }}</pre>
        </div>
      </template></el-table-column>
      <el-table-column prop="round_no" label="轮次" align="center" width="70" />
      <el-table-column prop="attempt_no" label="尝试" align="center" width="70" />
      <el-table-column label="执行状态" align="center" min-width="100"><template #default="{ row }">{{ targetStates[row.status] }}</template></el-table-column>
      <el-table-column prop="issued_by" label="操作人" width="100" show-overflow-tooltip />
      <el-table-column prop="published_at" label="发送时间" min-width="165" show-overflow-tooltip />
      <el-table-column prop="responded_at" label="响应时间" min-width="165" show-overflow-tooltip />
      <el-table-column prop="error_code" label="错误码" min-width="150" show-overflow-tooltip />
      <el-table-column prop="error_message" label="原因" min-width="210" show-overflow-tooltip />
    </el-table>
    <el-pagination v-model:current-page="attemptPage" :page-size="pageSize" :total="attemptTotal" layout="total, prev, pager, next" @current-change="loadAttempts" />
  </el-dialog>
  <el-dialog :model-value="Boolean(preview)" title="定向重新下发预览" width="min(780px, 96vw)" @close="preview = undefined">
    <template v-if="preview">
      <p>{{ preview.task.task_no }} · 版本 {{ preview.task.config_version }} · 可重试 {{ picked.length }} 台</p>
      <pre>{{ JSON.stringify(preview.task.items, null, 2) }}</pre>
      <el-table :data="preview.targets" max-height="320">
        <el-table-column prop="dtu_code" label="设备" min-width="150" show-overflow-tooltip />
        <el-table-column label="资格" min-width="230"><template #default="{ row }">{{ row.reason || '可定向重试' }}</template></el-table-column>
      </el-table>
      <el-checkbox v-if="preview.task.force_apply" v-model="confirmForce">确认原任务强制应用，相同配置版本也会重新应用</el-checkbox>
    </template>
    <template #footer>
      <el-button @click="preview = undefined">取消</el-button>
      <el-button type="primary" :loading="retryBusy" :disabled="!picked.length || (preview?.task.force_apply && !confirmForce)" @click="confirmRetry">确认重新下发</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.history-tools { display: flex; gap: 10px; flex-wrap: wrap; align-items: center; margin: 14px 0; }
.history-tools .el-input, .history-tools .el-select { width: 138px; }
.attempt-details { padding: 12px 24px; overflow-wrap: anywhere; }
pre { white-space: pre-wrap; margin: 0; }
</style>
