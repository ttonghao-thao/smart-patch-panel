<script setup lang="ts">
import { Connection } from '@element-plus/icons-vue';
import { ElMessage } from 'element-plus';
import { ref } from 'vue';
import http from '../api/http';
import CrudPage from '../components/CrudPage.vue';
import { readApiErrorMessage } from '../utils/apiError';
import { resourceConfigs } from './resourceConfigs';

type MqttTestResult = {
  mqtt_status: 'NORMAL' | 'ABNORMAL';
  message: string;
};

const testingId = ref<number>();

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
</script>

<template>
  <section class="page-block system-config-intro">
    <el-alert
      type="info"
      show-icon
      :closable="false"
      title="APP_MQTT_* 环境变量在后端启动时同步；MQTT Gateway 始终加载，同时只能启用一条运行配置。"
    />
  </section>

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
  </section>
</template>

<style scoped>
.system-config-intro {
  display: grid;
  gap: 12px;
}

.system-config-intro h2 {
  margin: 0 0 6px;
}

.system-config-intro p {
  margin: 0;
  color: var(--el-text-color-secondary);
}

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
</style>
