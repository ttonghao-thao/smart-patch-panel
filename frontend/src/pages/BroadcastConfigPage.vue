<script setup lang="ts">
import { ElMessage, ElMessageBox } from 'element-plus';
import { computed, onMounted, reactive, ref } from 'vue';
import http from '../api/http';
import { formatDateTime } from '../utils/opsMonitor';
import { readApiErrorMessage } from '../utils/apiError';

type Task = Record<string, any>;
const submitting = ref(false);
const task = ref<Task>();
const items = reactive({ heartbeat_interval: 60, poll_interval_ms: 500, modbus_timeout_ms: 1000, mqtt_keepalive: 60, alarm_enabled: true, event_debounce_ms: 200 });
const form = reactive({ customerId: '', configVersion: '', forceApply: false });
let timer: ReturnType<typeof setInterval> | undefined;

const terminal = computed(() => ['COMPLETED', 'PARTIAL', 'FAILED'].includes(String(task.value?.status)));
function defaultVersion() { return new Date().toISOString().replace(/[-:TZ.]/g, '').slice(0, 14); }
function requestBody() {
  return { customer_id: form.customerId.trim(), config_version: form.configVersion.trim() || defaultVersion(), force_apply: form.forceApply, items: { ...items } };
}
async function submit() {
  try {
    await ElMessageBox.confirm('此操作将向目标范围内全部在线或离线 DTU 发布 7.15 CONFIG。发布成功不代表每台已应用；请在任务回执中确认。', '确认批量配置广播', { type: 'warning', confirmButtonText: '确认发布' });
    submitting.value = true;
    const { data } = await http.post('/mqtt/broadcast/config', requestBody());
    task.value = data;
    form.configVersion = String(data.config_version || requestBody().config_version);
    ElMessage.success(`广播任务 ${data.request_id || data.requestId} 已发布，正在等待 DTU 响应`);
    startPolling();
  } catch (error) {
    if (String((error as any)?.message || '').includes('cancel')) return;
    ElMessage.error(readApiErrorMessage(error, '批量配置广播失败'));
  } finally { submitting.value = false; }
}
async function refresh() {
  const requestId = task.value?.request_id || task.value?.requestId;
  if (!requestId) return;
  const { data } = await http.get(`/mqtt/broadcast/config/${requestId}`);
  task.value = data;
  if (terminal.value) stopPolling();
}
function startPolling() { stopPolling(); timer = setInterval(() => void refresh(), 2000); }
function stopPolling() { if (timer) clearInterval(timer); timer = undefined; }
onMounted(() => { form.configVersion = defaultVersion(); });
</script>

<template>
  <section class="page-block broadcast-page">
    <div class="page-toolbar"><div><strong>DTU 批量配置广播</strong><p>正式运维入口：按当前运行 MQTT 配置确定 customer_id，记录每台 DTU 的 7.15 `BROADCAST_CONFIG` 回执。</p></div></div>
    <el-alert type="warning" :closable="false" title="发布前单台验证规则：本协议没有独立的“预校验”命令。请先通过【控制接口测试】对代表性 DTU 执行协议允许的查询命令并确认在线状态；本页不虚构额外 MQTT 命令。" />
    <el-form label-width="150px" class="broadcast-form">
      <el-form-item label="目标 customer_id"><el-input v-model="form.customerId" placeholder="留空时使用当前运行 MQTT 配置范围" /></el-form-item>
      <el-form-item label="配置版本"><el-input v-model="form.configVersion" /></el-form-item>
      <el-form-item label="强制重复应用"><el-switch v-model="form.forceApply" /><span class="form-note">同版本默认由 DTU 幂等确认；开启后要求重新应用。</span></el-form-item>
      <el-form-item label="心跳间隔（秒）"><el-input-number v-model="items.heartbeat_interval" :min="10" :max="3600" /></el-form-item>
      <el-form-item label="轮询间隔（毫秒）"><el-input-number v-model="items.poll_interval_ms" :min="100" :max="10000" /></el-form-item>
      <el-form-item label="Modbus 超时（毫秒）"><el-input-number v-model="items.modbus_timeout_ms" :min="200" :max="5000" /></el-form-item>
      <el-form-item label="MQTT keepalive（秒）"><el-input-number v-model="items.mqtt_keepalive" :min="10" :max="300" /></el-form-item>
      <el-form-item label="非法告警"><el-switch v-model="items.alarm_enabled" /></el-form-item>
      <el-form-item label="事件去抖（毫秒）"><el-input-number v-model="items.event_debounce_ms" :min="0" :max="5000" /></el-form-item>
      <el-form-item><el-button type="primary" :loading="submitting" @click="submit">风险确认后发布 CONFIG</el-button></el-form-item>
    </el-form>
    <section v-if="task" class="task-result"><h3>广播任务 {{ task.request_id || task.requestId }}</h3><p>版本 {{ task.config_version }} · 状态 {{ task.status }} · 目标 {{ task.target_count }} · 成功 {{ task.success_count }} · 失败 {{ task.failed_count }} · 超时 {{ task.timeout_count }}</p><p>发布时间：{{ formatDateTime(task.published_at) }}；响应窗口：{{ task.timeoutSeconds }} 秒</p><el-table :data="task.targets || []" size="small"><el-table-column prop="customer_id" label="customer_id" /><el-table-column prop="dtu_code" label="DTU" /><el-table-column prop="status" label="回执状态" /><el-table-column prop="applied_version" label="应用版本" /><el-table-column prop="error_code" label="错误码" /><el-table-column prop="error_message" label="说明" /><el-table-column label="响应时间"><template #default="scope">{{ formatDateTime(scope.row.responded_at) }}</template></el-table-column></el-table></section>
  </section>
</template>

<style scoped>
.broadcast-page,.broadcast-form{display:grid;gap:14px}.page-toolbar p,.form-note{margin:5px 0 0;color:var(--el-text-color-secondary);font-size:12px}.form-note{margin-left:10px}.task-result{padding:14px;border:1px solid var(--el-border-color);border-radius:8px}.task-result h3{margin:0}.task-result p{font-size:13px;color:var(--el-text-color-secondary)}
</style>
