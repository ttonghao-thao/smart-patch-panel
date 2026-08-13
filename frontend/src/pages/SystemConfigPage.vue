<script setup lang="ts">
import { Connection } from '@element-plus/icons-vue';
import { ElMessage } from 'element-plus';
import { computed, onMounted, onUnmounted, reactive, ref } from 'vue';
import http from '../api/http';
import CrudPage from '../components/CrudPage.vue';
import { readApiErrorMessage } from '../utils/apiError';
import { useAuthStore } from '../stores/auth';
import { resourceConfigs } from './resourceConfigs';

type MqttTestResult = {
  mqtt_status: 'NORMAL' | 'ABNORMAL';
  message: string;
};

const testingId = ref<number>();
const auth = useAuthStore();
const broadcastSubmitting = ref(false);
const broadcastStatus = ref<Record<string, any>>();
const validationDtuId = ref<number>();
const validationDtus = ref<Record<string, any>[]>([]);
const validationSubmitting = ref(false);
const validationPassed = ref(false);
const validationVersion = ref('');
const validationCommandId = ref<number>();
let validationTimer: number | undefined;
let broadcastTimer: number | undefined;
const canBroadcast = computed(() => ['SUPER_ADMIN', 'ADMIN'].includes(String(auth.user?.role || '').toUpperCase()));
const broadcastForm = reactive({
  customerId: '',
  configVersion: '',
  heartbeatInterval: 60,
  pollIntervalMs: 500,
  modbusTimeoutMs: 1000,
  mqttKeepalive: 60,
  alarmEnabled: true,
  eventDebounceMs: 200
});

onMounted(async () => {
  if (!canBroadcast.value) return;
  try {
    const { data } = await http.get('/system/control-interface-test/options');
    validationDtus.value = data.dtus || [];
  } catch {
    validationDtus.value = [];
  }
});

async function testConnection(row: Record<string, unknown>, reload: () => Promise<void>) {
  const id = Number(row.id);
  if (!id || testingId.value) {
    return;
  }
  testingId.value = id;
  try {
    const { data } = await http.post<MqttTestResult>(`/system/mqtt-configs/${id}/test`);
    if (data.mqtt_status === 'NORMAL') {
      ElMessage.success(data.message || 'MQTT 连接正常');
    } else {
      ElMessage.error(data.message || 'MQTT 连接异常');
    }
    await reload();
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, 'MQTT 连接测试失败'));
  } finally {
    testingId.value = undefined;
  }
}

function stopBroadcastPolling() {
  if (broadcastTimer) window.clearInterval(broadcastTimer);
  broadcastTimer = undefined;
}

function stopValidationPolling() {
  if (validationTimer) window.clearInterval(validationTimer);
  validationTimer = undefined;
}

async function loadBroadcastStatus(messageId: string) {
  const { data } = await http.get(`/mqtt/broadcast/config/${encodeURIComponent(messageId)}`);
  broadcastStatus.value = data;
  if (['COMPLETED', 'TIMED_OUT', 'PARTIAL_TIMEOUT', 'FAILED'].includes(String(data.status))) stopBroadcastPolling();
}

async function publishBroadcastConfig() {
  if (!broadcastForm.customerId.trim() || !broadcastForm.configVersion.trim()) {
    ElMessage.warning('请填写目标 customer_id 和配置版本');
    return;
  }
  if (!validationPassed.value || validationVersion.value !== broadcastForm.configVersion.trim()) {
    ElMessage.warning('请先用当前配置版本完成单台 DTU 验证');
    return;
  }
  broadcastSubmitting.value = true;
  stopBroadcastPolling();
  try {
    const { data } = await http.post('/mqtt/broadcast/config', {
      customer_id: broadcastForm.customerId.trim(),
      config_version: broadcastForm.configVersion.trim(),
      force_apply: false,
      items: {
        heartbeat_interval: broadcastForm.heartbeatInterval,
        poll_interval_ms: broadcastForm.pollIntervalMs,
        modbus_timeout_ms: broadcastForm.modbusTimeoutMs,
        mqtt_keepalive: broadcastForm.mqttKeepalive,
        alarm_enabled: broadcastForm.alarmEnabled,
        event_debounce_ms: broadcastForm.eventDebounceMs
      }
    });
    ElMessage.success(`已发布批量配置：${data.msgId}`);
    await loadBroadcastStatus(data.msgId);
    broadcastTimer = window.setInterval(() => void loadBroadcastStatus(data.msgId), 2000);
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, '批量配置发布失败'));
  } finally {
    broadcastSubmitting.value = false;
  }
}

async function validateOnDtu() {
  if (!validationDtuId.value || !broadcastForm.configVersion.trim()) {
    ElMessage.warning('请先选择验证 DTU 并填写配置版本');
    return;
  }
  validationSubmitting.value = true;
  try {
    const { data } = await http.post(`/mqtt/broadcast/config/dtus/${validationDtuId.value}`, {
      config_version: broadcastForm.configVersion.trim(),
      force_apply: false,
      items: {
        heartbeat_interval: broadcastForm.heartbeatInterval,
        poll_interval_ms: broadcastForm.pollIntervalMs,
        modbus_timeout_ms: broadcastForm.modbusTimeoutMs,
        mqtt_keepalive: broadcastForm.mqttKeepalive,
        alarm_enabled: broadcastForm.alarmEnabled,
        event_debounce_ms: broadcastForm.eventDebounceMs
      }
    });
    ElMessage.success(`已向验证 DTU 发布 APPLY_DTU_CONFIG：${data.commandNo || data.commandId}`);
    validationPassed.value = false;
    validationVersion.value = broadcastForm.configVersion.trim();
    validationCommandId.value = Number(data.commandId);
    stopValidationPolling();
    const poll = async () => {
      if (!validationCommandId.value) return;
      const { data: status } = await http.get(`/system/control-interface-test/commands/${validationCommandId.value}`);
      if (!status.terminal) return;
      stopValidationPolling();
      validationPassed.value = status.status === 'success';
      if (validationPassed.value) ElMessage.success('单台 DTU 配置验证成功，可以执行广播');
      else ElMessage.error(status.errorMessage || status.resultMessage || '单台 DTU 配置验证失败');
    };
    await poll();
    validationTimer = window.setInterval(() => void poll(), 2000);
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, '单台 DTU 配置验证发布失败'));
  } finally {
    validationSubmitting.value = false;
  }
}

onUnmounted(() => {
  stopBroadcastPolling();
  stopValidationPolling();
});
</script>

<template>
  <section class="system-config-steps">
    <div class="step-heading">
      <span>配置</span>
      <strong>MQTT 客户端配置</strong>
    </div>
    <CrudPage :config="resourceConfigs.mqttConfigs">
      <template #row-actions="{ row, reload }">
        <el-button
          size="small"
          :icon="Connection"
          :loading="testingId === Number(row.id)"
          :disabled="Boolean(testingId)"
          @click="testConnection(row, reload)"
        >
          测试
        </el-button>
      </template>
    </CrudPage>
    <section v-if="canBroadcast" class="broadcast-config-panel">
      <div class="step-heading"><span>控制</span><strong>DTU 批量配置广播</strong></div>
      <p class="broadcast-note">发布后按 DTU 返回的 7.11 `BROADCAST_CONFIG` 响应统计结果；发布成功不等于所有 DTU 已应用。</p>
      <el-form inline label-position="top">
        <el-form-item label="单台验证 DTU"><el-select v-model="validationDtuId" clearable placeholder="先选 DTU 验证"><el-option v-for="dtu in validationDtus" :key="dtu.id" :label="`${dtu.customer_id || '-'} / ${dtu.dtu_id || dtu.code}`" :value="Number(dtu.id)" /></el-select></el-form-item>
        <el-form-item label="目标 customer_id"><el-input v-model="broadcastForm.customerId" placeholder="留空不允许全局广播" /></el-form-item>
        <el-form-item label="配置版本"><el-input v-model="broadcastForm.configVersion" placeholder="例如 202608132300" /></el-form-item>
        <el-form-item label="心跳间隔(s)"><el-input-number v-model="broadcastForm.heartbeatInterval" :min="10" :max="3600" /></el-form-item>
        <el-form-item label="轮询间隔(ms)"><el-input-number v-model="broadcastForm.pollIntervalMs" :min="100" :max="10000" /></el-form-item>
        <el-form-item label="Modbus 超时(ms)"><el-input-number v-model="broadcastForm.modbusTimeoutMs" :min="200" :max="5000" /></el-form-item>
        <el-form-item label="MQTT keepalive(s)"><el-input-number v-model="broadcastForm.mqttKeepalive" :min="10" :max="300" /></el-form-item>
        <el-form-item label="事件去抖(ms)"><el-input-number v-model="broadcastForm.eventDebounceMs" :min="0" :max="5000" /></el-form-item>
        <el-form-item label="非法告警"><el-switch v-model="broadcastForm.alarmEnabled" /></el-form-item>
      </el-form>
      <el-button :loading="validationSubmitting" @click="validateOnDtu">先验证单台 DTU</el-button>
      <el-button type="warning" :loading="broadcastSubmitting" :disabled="!validationPassed" @click="publishBroadcastConfig">发布批量配置</el-button>
      <el-descriptions v-if="broadcastStatus" class="broadcast-result" :column="4" border>
        <el-descriptions-item label="消息 ID">{{ broadcastStatus.message_id }}</el-descriptions-item>
        <el-descriptions-item label="状态">{{ broadcastStatus.status }}</el-descriptions-item>
        <el-descriptions-item label="响应数">{{ broadcastStatus.response_count }} / {{ broadcastStatus.expected_count }}</el-descriptions-item>
        <el-descriptions-item label="结果"><el-button link type="primary" @click="loadBroadcastStatus(broadcastStatus.message_id)">刷新结果</el-button></el-descriptions-item>
      </el-descriptions>
      <el-table v-if="broadcastStatus?.responses?.length" :data="broadcastStatus.responses" size="small" border>
        <el-table-column prop="customer_id" label="customer_id" width="140" />
        <el-table-column prop="dtu_code" label="DTU" width="150" />
        <el-table-column label="结果" width="100"><template #default="scope"><el-tag :type="scope.row.success ? 'success' : 'danger'">{{ scope.row.success ? '成功' : '失败' }}</el-tag></template></el-table-column>
        <el-table-column prop="error_code" label="错误码" width="100" />
        <el-table-column prop="error_message" label="错误信息" min-width="220" />
        <el-table-column prop="received_at" label="响应时间" min-width="170" />
      </el-table>
    </section>
  </section>
</template>

<style scoped>
.system-config-steps {
  display: grid;
  gap: 12px;
}

.step-heading {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 0 4px;
}

.step-heading span {
  border: 1px solid var(--el-color-primary);
  color: var(--el-color-primary);
  border-radius: 4px;
  padding: 2px 8px;
  font-size: 12px;
}

.step-heading strong {
  font-size: 16px;
}

.broadcast-config-panel {
  display: grid;
  gap: 10px;
  padding: 16px;
  border: 1px solid var(--el-border-color-light);
  border-radius: 8px;
}

.broadcast-note {
  margin: 0;
  color: var(--el-text-color-secondary);
}

.broadcast-result {
  margin-top: 4px;
}
</style>
