<script setup lang="ts">
import { ref } from 'vue';
import { ElMessage } from 'element-plus';
import http from '../api/http';
import CrudPage from '../components/CrudPage.vue';
import { readApiErrorMessage } from '../utils/apiError';
import { resourceConfigs } from './resourceConfigs';

const commands = { ...resourceConfigs.commands, apiPath: '/system/test-commands' };
const logs = { ...resourceConfigs.commandLogs, apiPath: '/system/test-command-logs' };
const responses = ref<{ topic: string; payloadText: string }[]>([]);
const command = ref('');

async function readResponses(row: Record<string, unknown>) {
  try {
    const { data } = await http.get(`/system/control-interface-test/commands/${row.id}`);
    responses.value = data.responses || [];
    command.value = String(row.command_no);
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, '读取测试响应失败'));
  }
}
</script>

<template>
  <el-alert title="这里显示控制接口测试产生的指令。正式配置和设备操作可在服务中心的指令管理中查询。" type="info" :closable="false" />
  <CrudPage :config="commands" hide-page-heading>
    <template #row-actions="{ row }"><el-button size="small" @click="readResponses(row)">查看响应</el-button></template>
  </CrudPage>
  <CrudPage :config="logs" />
  <el-dialog :model-value="Boolean(command)" :title="'设备响应 · ' + command" @close="command = ''">
    <el-empty v-if="!responses.length" description="暂无设备响应" />
    <section v-for="(response, index) in responses" :key="index">
      <p>{{ response.topic }}</p>
      <pre class="test-response">{{ response.payloadText }}</pre>
    </section>
  </el-dialog>
</template>

<style scoped>
.test-response { white-space: pre-wrap; overflow-wrap: anywhere; }
</style>
