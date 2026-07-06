<script setup lang="ts">
import { Promotion } from '@element-plus/icons-vue';
import { ElMessage } from 'element-plus';
import { reactive, ref } from 'vue';
import http from '../api/http';
import CrudPage from '../components/CrudPage.vue';
import { resourceConfigs } from './resourceConfigs';

const loading = ref(false);
const form = reactive({ webhookId: 1 });

async function testWebhook() {
  loading.value = true;
  try {
    const { data } = await http.post(`/webhooks/${form.webhookId}/test`);
    ElMessage.success(`测试发送记录：${data.status}`);
  } finally {
    loading.value = false;
  }
}
</script>

<template>
  <section class="page-block">
    <div class="page-toolbar">
      <div>
        <h2>系统集成</h2>
        <p>Webhook 配置、第三方告警推送、CMDB / ITSM / LDAP 接口预留</p>
      </div>
      <div class="toolbar-actions">
        <el-input-number v-model="form.webhookId" :min="1" />
        <el-button type="primary" :icon="Promotion" :loading="loading" @click="testWebhook">测试推送</el-button>
      </div>
    </div>
  </section>

  <CrudPage :config="resourceConfigs.webhooks" />
  <CrudPage :config="resourceConfigs.webhookDeliveries" />
  <CrudPage :config="resourceConfigs.integrationConfigs" />
</template>
