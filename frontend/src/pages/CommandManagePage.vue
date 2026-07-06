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
      <div>
        <h2>指令动作</h2>
        <p>支持连接、断开、同步状态、扫描端口等指令记录和导出</p>
      </div>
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
