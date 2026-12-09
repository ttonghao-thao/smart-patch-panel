<script setup lang="ts">
import { computed } from 'vue';
const props = defineProps<{ value?: string | null }>();
const names: Record<string, string> = {
  ONLINE: '在线', OFFLINE: '离线', UP: 'UP', DOWN: 'DOWN', ACTIVE: '启用', INACTIVE: '停用',
  UNCOLLECTED: '未采集', BOUND: '已绑定', UNBOUND: '未绑定', NON_PHYSICAL: '非物理接口', STALE: '历史',
  PENDING: '等待中', RUNNING: '执行中', SUCCESS: '成功', FAILED: '失败', PARTIAL_FAILED: '部分失败',
  UNKNOWN: '未知', COMPLETED: '已完成', OPEN: '待处理', CLOSED: '已关闭', RECOVERED: '已恢复',
  NORMAL: '正常', FAULT: '故障', SHORT: '短路', OPEN_CIRCUIT: '开路', BROKEN: '断线',
  CROSSTALK: '串扰', UNSUPPORTED: '不支持', ERROR: '失败'
};
const value = computed(() => (props.value || 'UNKNOWN').toUpperCase());
const type = computed(() => {
  if (['ONLINE','UP','ACTIVE','BOUND','SUCCESS','COMPLETED','RECOVERED','NORMAL'].includes(value.value)) return 'success';
  if (['OFFLINE','DOWN','FAILED','FAULT','SHORT','OPEN_CIRCUIT','BROKEN','CROSSTALK','ERROR'].includes(value.value)) return 'danger';
  if (['PENDING','RUNNING'].includes(value.value)) return 'primary';
  if (['PARTIAL_FAILED','UNBOUND','OPEN'].includes(value.value)) return 'warning';
  return 'info';
});
</script>
<template><el-tag effect="light" size="small" :type="type">{{ names[value] ?? value }}</el-tag></template>
