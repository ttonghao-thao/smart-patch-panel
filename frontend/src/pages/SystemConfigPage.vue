<script setup lang="ts">
import { useAuthStore } from '../stores/auth';
import { ElMessage, ElMessageBox } from 'element-plus';
import { computed, ref } from 'vue';
import { useRoute } from 'vue-router';
import http from '../api/http';
import CrudPage from '../components/CrudPage.vue';
import { readApiErrorMessage } from '../utils/apiError';
import { resourceConfigs } from './resourceConfigs';

const auth = useAuthStore();

const route = useRoute();
const mode = computed(() => route.meta.resourceKey === 'notificationConfigs' ? 'mail' : 'mqtt');
const config = computed(() => mode.value === 'mail' ? resourceConfigs.notificationConfigs : resourceConfigs.mqttConfigs);
const testingId = ref<number>();

async function testConnection(row: Record<string, unknown>, reload: () => Promise<void>) {
  const id = Number(row.id);
  if (!id || testingId.value) return;
  const mail = mode.value === 'mail';
  let email: string | undefined;
  if (mail) {
    try {
      const result = await ElMessageBox.prompt('输入测试收件人。系统会通过此 SMTP 配置发送真实邮件。', '测试邮件', {
        confirmButtonText: '发送测试邮件',
        inputPattern: /^[^\s@]+@[^\s@]+\.[^\s@]+$/,
        inputErrorMessage: '请输入有效的收件邮箱'
      });
      email = result.value;
    } catch {
      return;
    }
  }
  testingId.value = id;
  try {
    if (mail) {
      const { data } = await http.post(`/system/mail/${id}/test`, { email });
      if (data.status === 'success') ElMessage.success('SMTP 服务已接受测试邮件');
      else ElMessage.error(data.error_message || '测试邮件发送失败');
    } else {
      const { data } = await http.post(`/system/mqtt-configs/${id}/test`, undefined, { timeout: 30000 });
      if (data.mqtt_status === 'NORMAL') ElMessage.success(data.message || 'MQTT 连接测试正常');
      else ElMessage.error(data.message || 'MQTT 连接测试失败');
    }
    await reload();
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, '测试失败'));
  } finally {
    testingId.value = undefined;
  }
}
</script>

<template>
  <section>
    <el-alert v-if="mode === 'mqtt'" title="启用的配置连接失败或断线后，每 30 秒重试，最多 10 次。点击“测试连接”可恢复启用配置的连接和订阅。停用配置仅测试连通性。" :closable="false" type="info" />
    <CrudPage :key="config.apiPath" :config="config" hide-page-heading>
      <template v-if="auth.canWrite" #row-actions="{ row, reload }">
        <el-button size="small" :loading="testingId === Number(row.id)" :disabled="Boolean(testingId)" @click="testConnection(row, reload)">
          {{ mode === 'mail' ? '测试邮件' : '测试连接' }}
        </el-button>
      </template>
    </CrudPage>
  </section>
</template>
