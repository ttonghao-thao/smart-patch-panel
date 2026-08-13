<script setup lang="ts">
import { Download, VideoPlay } from '@element-plus/icons-vue';
import { ElMessage } from 'element-plus';
import { reactive, ref } from 'vue';
import http, { downloadBlob } from '../api/http';
import CrudPage from '../components/CrudPage.vue';
import { resourceConfigs } from './resourceConfigs';

const loading = ref(false);
const actionForm = reactive({ id: 1, action: 'run' });

async function executeCommandAction() {
  loading.value = true;
  try {
    await http.post(`/commands/${actionForm.id}/${actionForm.action}`);
    ElMessage.success(actionForm.action === 'run' ? '指令已执行' : '指令已取消');
  } finally {
    loading.value = false;
  }
}
</script>

<template>
  <section class="page-block">
    <div class="page-toolbar">
      <el-alert class="test-command-notice" title="仅用于控制接口测试与协议联调；生产指令查询请前往“服务中心 > 指令管理”。" type="warning" :closable="false" show-icon />
      <div class="toolbar-actions">
        <el-input-number v-model="actionForm.id" :min="1" />
        <el-select v-model="actionForm.action" class="map-select">
          <el-option label="执行" value="run" />
          <el-option label="取消" value="cancel" />
        </el-select>
        <el-button type="primary" :icon="VideoPlay" :loading="loading" @click="executeCommandAction">提交动作</el-button>
        <el-button :icon="Download" @click="downloadBlob('/exports/commands', 'commands-export.csv')">导出</el-button>
      </div>
    </div>
  </section>

  <CrudPage :config="resourceConfigs.commands" />
  <CrudPage :config="resourceConfigs.commandLogs" />
</template>

<style scoped>
.test-command-notice { flex: 1; max-width: 620px; }
</style>
