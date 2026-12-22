<script setup lang="ts">
import OpsTime from './operations/OpsTime.vue';
import type { linkView } from '../utils/switchPort';

defineProps<{ view: ReturnType<typeof linkView>; time?: string }>();
</script>
<template>
  <section class="link-summary">
    <div><strong :class="view.tone">{{ view.link }}</strong><b>管理状态 · {{ view.management }}</b></div>
    <p>{{ view.note }}</p>
    <small>端口 SNMP 采集　<OpsTime v-if="time" :value="time" /><span v-else>暂无记录</span></small>
  </section>
</template>
<style scoped>
.link-summary { padding: 14px; background: var(--el-fill-color-light); border-radius: 8px; line-height: 1.6; }
div { display: flex; flex-wrap: wrap; justify-content: space-between; align-items: center; gap: 6px; }
strong { font-size: 19px; }
b { color: var(--el-color-primary); font-size: 13px; }
p { margin: 5px 0; font-size: 14px; }
small { color: var(--el-text-color-secondary); font-size: 13px; }
.success { color: #147553; }
.warning { color: #915709; }
</style>
