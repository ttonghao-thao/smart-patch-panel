<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import { ElMessage, ElMessageBox } from 'element-plus';
import http from '../api/http';
import { readApiErrorMessage } from '../utils/apiError';
import DtuConfigHistory from './DtuConfigHistory.vue';

const route = useRoute();
const router = useRouter();
const base = '/system/config/dtu';
const history = computed(() => route.path.startsWith(base + '/history'));
const options = ref<{ customerIds: string[]; dtus: { id: number; code: string; name?: string; customerId: string; onlineStatus?: string }[] }>();
const failed = ref(false);
const submitting = ref(false);
const customer = ref('');
const scope = ref<'ALL' | 'SELECTED'>('ALL');
const selected = ref<number[]>([]);
const version = ref('');
const force = ref(false);
const numberFields = [
  { key: 'heartbeat_interval', label: '心跳间隔（秒）', min: 10, max: 3600 },
  { key: 'poll_interval_ms', label: '轮询间隔（毫秒）', min: 100, max: 10000 },
  { key: 'modbus_timeout_ms', label: 'Modbus 超时（毫秒）', min: 200, max: 5000 },
  { key: 'mqtt_keepalive', label: 'MQTT 保活（秒）', min: 10, max: 300 },
  { key: 'event_debounce_ms', label: '事件防抖（毫秒）', min: 0, max: 5000 }
] as const;
const items = ref({
  heartbeat_interval: 60, poll_interval_ms: 500, modbus_timeout_ms: 1000,
  mqtt_keepalive: 60, event_debounce_ms: 200, alarm_enabled: true
});
const devices = computed(() => options.value?.dtus.filter((dtu) => dtu.customerId === customer.value) || []);
const count = computed(() => scope.value === 'ALL' ? devices.value.length : selected.value.length);
let pending: { body: string; key: string } | undefined;

watch(customer, () => { selected.value = []; });

async function loadOptions() {
  try {
    options.value = (await http.get('/mqtt/broadcast/config/options')).data;
    failed.value = false;
  } catch (error) {
    failed.value = true;
    ElMessage.error(readApiErrorMessage(error, '读取真实 DTU 目标失败'));
  }
}

onMounted(() => { if (!history.value) void loadOptions(); });
watch(history, (isHistory) => { if (!isHistory) void loadOptions(); });

async function submit() {
  if (submitting.value) return;
  if (!customer.value || !version.value.trim() || count.value === 0) {
    ElMessage.warning('请选择租户、有效设备并填写配置版本');
    return;
  }
  const invalid = numberFields.find(({ key, min, max }) => {
    const value = items.value[key];
    return !Number.isInteger(value) || value < min || value > max;
  });
  if (invalid) {
    ElMessage.warning(invalid.label + '超出允许范围');
    return;
  }
  const snapshot = {
    customer_id: customer.value,
    scope: scope.value,
    dtu_ids: scope.value === 'SELECTED' ? [...selected.value] : undefined,
    config_version: version.value.trim(),
    force_apply: force.value,
    items: { ...items.value }
  };
  const lines = numberFields.map(({ key, label }) => label + ' ' + snapshot.items[key]).join('，');
  submitting.value = true;
  try {
    const target = snapshot.scope === 'ALL' ? '租户广播，当前目标快照预计 ' + count.value + ' 台'
      : devices.value.filter((dtu) => selected.value.includes(dtu.id)).map((dtu) => dtu.code).join('、');
    try {
      await ElMessageBox.confirm(
        `租户 ${snapshot.customer_id}，版本 ${snapshot.config_version}。目标为 ${target}。参数为 ${lines}，告警${snapshot.items.alarm_enabled ? '启用' : '禁用'}。${snapshot.force_apply ? '已启用强制应用，相同版本也会重新应用。' : ''}`,
        '确认 DTU 参数下发', { type: 'warning', confirmButtonText: '确认下发' }
      );
    } catch { return; }
    const body = JSON.stringify(snapshot);
    if (pending?.body !== body) pending = { body, key: requestKey() };
    const { data } = await http.post('/dtu-config/tasks', snapshot, { headers: { 'Idempotency-Key': pending.key } });
    pending = undefined;
    ElMessage.success(`任务 ${data.task_no} 已受理`);
    await router.push(base + '/history/' + data.id);
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, '下发任务请求失败'));
  } finally {
    submitting.value = false;
  }
}

function requestKey() {
  const bytes = crypto.getRandomValues(new Uint8Array(16));
  bytes[6] = (bytes[6] & 15) | 64;
  bytes[8] = (bytes[8] & 63) | 128;
  const value = [...bytes].map((byte) => byte.toString(16).padStart(2, '0')).join('');
  return [value.slice(0, 8), value.slice(8, 12), value.slice(12, 16), value.slice(16, 20), value.slice(20)].join('-');
}
</script>

<template>
  <section class="page-block">
    <div class="toolbar-actions dtu-tabs" aria-label="DTU 参数配置">
      <el-button :type="history ? 'default' : 'primary'" @click="router.push(base)">配置下发</el-button>
      <el-button :type="history ? 'primary' : 'default'" @click="router.push(base + '/history')">下发历史</el-button>
    </div>
    <DtuConfigHistory v-if="history" :task-id="route.params.id ? Number(route.params.id) : undefined" :request-key="requestKey" />
    <el-form v-else label-position="top" :disabled="submitting" @submit.prevent="submit">
      <el-alert v-if="failed" title="DTU 目标加载失败" :closable="false" type="error">
        <el-button link @click="loadOptions">重新读取</el-button>
      </el-alert>
      <h3>下发对象</h3>
      <div class="dtu-fields">
        <el-form-item label="租户 ID" required>
          <el-select v-model="customer" filterable placeholder="请选择已注册租户">
            <el-option v-for="id in options?.customerIds" :key="id" :label="id" :value="id" />
          </el-select>
        </el-form-item>
        <el-form-item label="下发范围">
          <el-radio-group v-model="scope"><el-radio value="ALL">全部 DTU</el-radio><el-radio value="SELECTED">指定 DTU</el-radio></el-radio-group>
        </el-form-item>
        <el-form-item v-if="scope === 'SELECTED'" label="目标 DTU" required>
          <el-select v-model="selected" multiple filterable collapse-tags :disabled="!customer" placeholder="请选择目标">
            <el-option v-for="device in devices" :key="device.id" :label="[device.code, device.name, device.onlineStatus].filter(Boolean).join(' · ')" :value="device.id" />
          </el-select>
        </el-form-item>
      </div>
      <p v-if="customer">预计 {{ count }} 台。{{ scope === 'ALL' ? '租户广播，统计以提交时设备快照为准。' : '' }}</p>
      <h3>配置参数</h3>
      <div class="dtu-fields">
        <el-form-item label="配置版本" required><el-input v-model="version" maxlength="128" /></el-form-item>
        <el-form-item v-for="field in numberFields" :key="field.key" :label="field.label">
          <el-input-number v-model="items[field.key]" :min="field.min" :max="field.max" :precision="0" />
        </el-form-item>
        <el-form-item label="启用告警"><el-switch v-model="items.alarm_enabled" /></el-form-item>
        <el-form-item label="强制应用"><el-switch v-model="force" /></el-form-item>
      </div>
      <h3>下发确认</h3>
      <el-button type="primary" native-type="submit" :loading="submitting" :disabled="!count || !version.trim()">预览并下发</el-button>
    </el-form>
  </section>
</template>

<style scoped>
.dtu-tabs { justify-content: flex-start; margin-bottom: 16px; }
.dtu-fields { display: grid; grid-template-columns: repeat(auto-fit, minmax(205px, 1fr)); gap: 0 16px; }
</style>
