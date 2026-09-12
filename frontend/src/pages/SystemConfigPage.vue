<script setup lang="ts">
import { Connection } from '@element-plus/icons-vue';
import { ElMessage } from 'element-plus';
import { computed, onMounted, onUnmounted, reactive, ref, watch } from 'vue';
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
const broadcastCustomerIds = ref<string[]>([]);
type DtuOption = { id: number; code: string; name?: string; customerId: string; onlineStatus?: string };
const configDtus = ref<DtuOption[]>([]);
let broadcastTimer: number | undefined;
const canBroadcast = computed(() => ['SUPER_ADMIN', 'ADMIN'].includes(String(auth.user?.role || '').toUpperCase()));
const broadcastForm = reactive({
  customerId: '',
  scope: 'ALL' as 'ALL' | 'SELECTED',
  dtuIds: [] as number[],
  configVersion: '',
  heartbeatInterval: 60,
  pollIntervalMs: 500,
  modbusTimeoutMs: 1000,
  mqttKeepalive: 60,
  alarmEnabled: true,
  eventDebounceMs: 200,
  forceApply: false
});
const selectableDtus = computed(() => configDtus.value.filter(dtu => dtu.customerId === broadcastForm.customerId));
watch(() => broadcastForm.customerId, () => { broadcastForm.dtuIds = []; });

onMounted(async () => {
  if (!canBroadcast.value) return;
  try {
    const { data } = await http.get('/mqtt/broadcast/config/options');
    broadcastCustomerIds.value = Array.isArray(data.customerIds)
      ? data.customerIds.map((value: unknown) => String(value).trim()).filter(Boolean)
      : [];
    configDtus.value = Array.isArray(data.dtus) ? data.dtus.map((row: Record<string, unknown>) => ({
      id: Number(row.id), code: String(row.code || ''), name: row.name ? String(row.name) : undefined,
      customerId: String(row.customerId || ''), onlineStatus: row.onlineStatus ? String(row.onlineStatus) : undefined
    })).filter((row: DtuOption) => row.id > 0 && row.code && row.customerId) : [];
  } catch {
    broadcastCustomerIds.value = [];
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

async function loadBroadcastStatus(messageId: string) {
  const { data } = await http.get(`/mqtt/broadcast/config/${encodeURIComponent(messageId)}`);
  broadcastStatus.value = data;
  if (['COMPLETED', 'TIMED_OUT', 'PARTIAL_TIMEOUT', 'FAILED'].includes(String(data.status))) stopBroadcastPolling();
}

async function publishBroadcastConfig() {
  if (!broadcastForm.customerId.trim() || !broadcastForm.configVersion.trim()) {
    ElMessage.warning('请选择租户ID并填写配置版本');
    return;
  }
  if (broadcastForm.scope === 'SELECTED' && !broadcastForm.dtuIds.length) {
    ElMessage.warning('请选择至少一个 DTU');
    return;
  }
  broadcastSubmitting.value = true;
  stopBroadcastPolling();
  try {
    const { data } = await http.post('/mqtt/broadcast/config', {
      customer_id: broadcastForm.customerId.trim(),
      scope: broadcastForm.scope,
      dtu_ids: broadcastForm.scope === 'SELECTED' ? broadcastForm.dtuIds : undefined,
      config_version: broadcastForm.configVersion.trim(),
      force_apply: broadcastForm.forceApply,
      items: {
        heartbeat_interval: broadcastForm.heartbeatInterval,
        poll_interval_ms: broadcastForm.pollIntervalMs,
        modbus_timeout_ms: broadcastForm.modbusTimeoutMs,
        mqtt_keepalive: broadcastForm.mqttKeepalive,
        alarm_enabled: broadcastForm.alarmEnabled,
        event_debounce_ms: broadcastForm.eventDebounceMs
      }
    });
    if (broadcastForm.scope === 'ALL') {
      ElMessage.success(`已向当前租户全部 DTU 发布配置：${data.msgId}`);
      await loadBroadcastStatus(data.msgId);
      broadcastTimer = window.setInterval(() => void loadBroadcastStatus(data.msgId), 2000);
    } else {
      broadcastStatus.value = data;
      if (data.status === 'PUBLISHED') {
        ElMessage.success(`已向 ${data.publishedCount} 台所选 DTU 发布配置`);
      } else if (data.status === 'PARTIAL_FAILED') {
        ElMessage.warning(`仅 ${data.publishedCount} / ${data.expectedCount} 台 DTU 发布成功，请查看逐台结果`);
      } else {
        ElMessage.error('所选 DTU 均未发布成功，请查看逐台错误');
      }
    }
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, '批量配置发布失败'));
  } finally {
    broadcastSubmitting.value = false;
  }
}

onUnmounted(() => {
  stopBroadcastPolling();
});
</script>

<template>
  <section class="system-config-steps">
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
      <div class="step-heading"><strong>DTU运行参数配置</strong></div>
      <el-form inline label-position="top">
        <el-form-item label="租户ID" class="broadcast-customer-field">
          <el-select
            v-model="broadcastForm.customerId"
            class="broadcast-customer-select"
            filterable
            placeholder="请选择已注册 DTU 的租户ID"
            :disabled="!broadcastCustomerIds.length"
          >
            <el-option v-for="customerId in broadcastCustomerIds" :key="customerId" :label="customerId" :value="customerId" />
          </el-select>
        </el-form-item>
        <el-form-item label="下发范围">
          <el-radio-group v-model="broadcastForm.scope">
            <el-radio-button value="ALL">当前租户全部</el-radio-button>
            <el-radio-button value="SELECTED">指定 DTU</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item v-if="broadcastForm.scope === 'SELECTED'" label="目标 DTU" class="broadcast-dtu-field">
          <el-select v-model="broadcastForm.dtuIds" multiple collapse-tags collapse-tags-tooltip filterable placeholder="选择一个或多个 DTU">
            <el-option v-for="dtu in selectableDtus" :key="dtu.id" :label="`${dtu.code}${dtu.name ? ` · ${dtu.name}` : ''}${dtu.onlineStatus ? `（${dtu.onlineStatus}）` : ''}`" :value="dtu.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="配置版本"><el-input v-model="broadcastForm.configVersion" placeholder="例如 202608132300" /></el-form-item>
        <el-form-item label="心跳间隔(s)"><el-input-number v-model="broadcastForm.heartbeatInterval" :min="10" :max="3600" /></el-form-item>
        <el-form-item label="轮询间隔(ms)"><el-input-number v-model="broadcastForm.pollIntervalMs" :min="100" :max="10000" /></el-form-item>
        <el-form-item label="Modbus 超时(ms)"><el-input-number v-model="broadcastForm.modbusTimeoutMs" :min="200" :max="5000" /></el-form-item>
        <el-form-item label="MQTT keepalive(s)"><el-input-number v-model="broadcastForm.mqttKeepalive" :min="10" :max="300" /></el-form-item>
        <el-form-item label="事件去抖(ms)"><el-input-number v-model="broadcastForm.eventDebounceMs" :min="0" :max="5000" /></el-form-item>
        <el-form-item label="非法告警"><el-switch v-model="broadcastForm.alarmEnabled" /></el-form-item>
        <el-form-item label="强制应用"><el-switch v-model="broadcastForm.forceApply" /></el-form-item>
      </el-form>
      <el-button type="warning" :loading="broadcastSubmitting" :disabled="!broadcastCustomerIds.length || !broadcastForm.customerId || !broadcastForm.configVersion.trim() || (broadcastForm.scope === 'SELECTED' && !broadcastForm.dtuIds.length)" @click="publishBroadcastConfig">下发配置</el-button>
      <el-descriptions v-if="broadcastStatus" class="broadcast-result" :column="4" border>
        <el-descriptions-item label="下发范围">{{ broadcastStatus.scope === 'SELECTED' ? '指定 DTU' : '当前租户全部' }}</el-descriptions-item>
        <el-descriptions-item label="消息 ID">{{ broadcastStatus.message_id || '-' }}</el-descriptions-item>
        <el-descriptions-item label="状态">{{ broadcastStatus.status }}</el-descriptions-item>
        <el-descriptions-item label="响应/发布数">{{ broadcastStatus.scope === 'SELECTED' ? `${broadcastStatus.publishedCount} / ${broadcastStatus.expectedCount}` : `${broadcastStatus.response_count} / ${broadcastStatus.expected_count}` }}</el-descriptions-item>
        <el-descriptions-item label="结果"><el-button v-if="broadcastStatus.message_id" link type="primary" @click="loadBroadcastStatus(broadcastStatus.message_id)">刷新结果</el-button></el-descriptions-item>
      </el-descriptions>
      <el-table v-if="broadcastStatus?.responses?.length" :data="broadcastStatus.responses" size="small" border>
        <el-table-column prop="customer_id" label="租户ID" width="140" />
        <el-table-column prop="dtu_code" label="DTU" width="150" />
        <el-table-column label="结果" width="100"><template #default="scope"><el-tag :type="scope.row.success ? 'success' : 'danger'">{{ scope.row.success ? '成功' : '失败' }}</el-tag></template></el-table-column>
        <el-table-column prop="error_code" label="错误码" width="100" />
        <el-table-column prop="error_message" label="错误信息" min-width="220" />
        <el-table-column prop="received_at" label="响应时间" min-width="170" />
      </el-table>
      <el-table v-if="broadcastStatus?.commands?.length" :data="broadcastStatus.commands" size="small" border>
        <el-table-column prop="dtuId" label="DTU ID" width="110" />
        <el-table-column prop="commandNo" label="命令号" min-width="220" />
        <el-table-column label="下发结果" width="110"><template #default="scope"><el-tag :type="scope.row.success ? 'success' : 'danger'">{{ scope.row.success ? '已发布' : '失败' }}</el-tag></template></el-table-column>
        <el-table-column prop="error" label="错误信息" min-width="260" />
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

.broadcast-customer-field {
  flex: 0 0 240px;
  width: 240px;
}

.broadcast-customer-select {
  width: 100%;
}

.broadcast-dtu-field {
  flex: 0 0 420px;
  width: 420px;
}

.broadcast-dtu-field :deep(.el-select) {
  width: 100%;
}

.broadcast-result {
  margin-top: 4px;
}
</style>
