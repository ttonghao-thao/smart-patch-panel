<script setup lang="ts">
import { ElMessage } from 'element-plus';
import { displayTime } from '../../utils/operations';
defineProps<{ value?: string | null }>();
async function copy(value: string) {
  try {
    await navigator.clipboard.writeText(value);
    ElMessage.success('已复制原始时间');
  } catch {
    ElMessage.error('无法访问剪贴板');
  }
}
</script>
<template>
  <button v-if="value" type="button" class="ops-time" :title="value + (/(?:Z|[+-]\d\d:?\d\d)$/i.test(value) ? ' · 显示时区 Asia/Shanghai' : ' · 服务端时区') + ' · 点击复制原始时间'" @click.stop="copy(value)">
    {{ displayTime(value) }}
  </button>
  <span v-else>—</span>
</template>
