<script setup lang="ts">
import { Download } from '@element-plus/icons-vue';
import { downloadBlob } from '../api/http';
import CrudPage from '../components/CrudPage.vue';
import { resourceConfigs } from './resourceConfigs';

</script>

<template>
  <section class="page-block">
    <div class="page-toolbar">
      <el-alert class="test-command-notice" title="仅用于控制接口测试与协议联调；生产指令查询请前往“服务中心 > 指令管理”。" type="warning" :closable="false" show-icon />
      <div class="toolbar-actions">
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
