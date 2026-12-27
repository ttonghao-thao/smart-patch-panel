<script setup lang="ts">
import { computed, ref } from 'vue';
import CrudPage from '../components/CrudPage.vue';
import { resourceConfigs } from './resourceConfigs';

const status = ref('');
const dates = ref<[string, string]>();
const extra = computed(() => ({ status: status.value, from: dates.value?.[0], to: dates.value?.[1] }));
</script>

<template>
  <section>
    <div class="toolbar-actions">
      <el-select v-model="status" clearable placeholder="全部状态" style="width: 160px">
        <el-option label="待发送" value="pending" />
        <el-option label="SMTP 已接受" value="success" />
        <el-option label="失败" value="failed" />
        <el-option label="已跳过" value="skipped" />
      </el-select>
      <el-date-picker v-model="dates" type="daterange" value-format="YYYY-MM-DD" start-placeholder="开始日期" end-placeholder="结束日期" />
    </div>
    <CrudPage :key="JSON.stringify(extra)" :config="resourceConfigs.notificationEvents" :extra-params="extra" hide-page-heading>
      <template #expanded="{ row }">
        <p>{{ row.title }} · {{ row.event_type }} · {{ row.issued_by || '—' }}</p>
        <p v-if="row.alert_id">关联告警 #{{ row.alert_id }}</p>
        <pre style="white-space: pre-wrap; overflow-wrap: anywhere">{{ row.content || '无正文' }}</pre>
      </template>
    </CrudPage>
  </section>
</template>
