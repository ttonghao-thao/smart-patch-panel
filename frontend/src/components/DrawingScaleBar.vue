<script setup lang="ts">
import { computed } from 'vue';
import { scaleBar } from '../utils/drawingScale';
const props = defineProps<{ meters?: number; pixels: number }>();
const bar = computed(() => scaleBar(props.meters, props.pixels));
</script>
<template>
  <div v-if="bar" class="drawing-scale-bar" title="图上水平距离，供规划参考">
    <span>0</span><span>{{ bar.label }}</span>
    <i :style="{ width: bar.pixels + 'px' }" />
  </div>
</template>
<style scoped>
.drawing-scale-bar { display:grid; grid-template-columns:1fr auto; pointer-events:none; padding:4px 8px 6px;
  border-radius:4px; background:#fffffff2; color:#18344d; font:600 12px/1.4 system-ui; box-shadow:0 1px 4px #18344d25; }
i { grid-column:1/3; height:6px; border:2px solid currentColor; border-top:none; box-sizing:border-box; }
</style>
