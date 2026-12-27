<script setup lang="ts">
import { ref } from 'vue';
import { formatDateTime } from '../utils/opsMonitor';
import http from '../api/http';
import CrudPage from '../components/CrudPage.vue';
import { readApiErrorMessage } from '../utils/apiError';
import { resourceConfigs } from './resourceConfigs';

const commands = { ...resourceConfigs.commands, apiPath: '/system/test-commands' };
const logs = { ...resourceConfigs.commandLogs, apiPath: '/system/test-command-logs' };
const responses = ref<{ topic: string; payloadText: string }[]>([]);
const command = ref('');

const failure = ref('');
const loading = ref(false);
const respondedAt = ref('');
let request = 0;
async function readResponses(row: Record<string, unknown>) {
  const current = ++request;
  loading.value = true;
  failure.value = '';
  command.value = String(row.command_no);
  responses.value = [];
  respondedAt.value = '';
  try {
    const { data } = await http.get(`/system/control-interface-test/commands/${row.id}`);
    if (request !== current) return;
    responses.value = data.responses || [];
    respondedAt.value = data.respondedAt;
  } catch (error) {
    if (request === current) failure.value = readApiErrorMessage(error, '读取测试响应失败');
  } finally {
    if (request === current) loading.value = false;
  }
}
</script>

<template>
  <CrudPage :config="commands" hide-page-heading>
    <template #row-actions="{ row }"><el-button size="small" @click="readResponses(row)">查看响应</el-button></template>
  </CrudPage>
  <CrudPage :config="logs" />
  <el-drawer :model-value="Boolean(command)" :title="'设备响应 · ' + command" size="min(560px, 100vw)" destroy-on-close @close="command = ''">
    <p v-if="loading">正在读取响应…</p>
    <el-alert v-else-if="failure" :title="failure" :closable="false" type="error" />
    <p v-else-if="!respondedAt && !responses.length">暂无设备响应</p>
    <p v-else>已收到响应 · {{ formatDateTime(respondedAt) }}</p>
    <details v-for="(response, index) in responses" :key="index" class="detail-fold">
      <summary>{{ response.topic }}</summary>
      <pre class="test-response">{{ response.payloadText }}</pre>
    </details>
  </el-drawer>
</template>

<style scoped>
.test-response { white-space: pre-wrap; overflow-wrap: anywhere; }
</style>
