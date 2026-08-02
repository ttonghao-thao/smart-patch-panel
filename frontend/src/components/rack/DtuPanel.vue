<script setup lang="ts">
import { computed } from 'vue';
import type { RackDevice, DevicePort } from '../../types/rackWorkbench';
import { portColor, portTooltip } from './panelUtils';

const props = withDefaults(defineProps<{
  device: RackDevice;
  mode?: 'compact' | 'detail';
  selectedPortId?: string;
}>(), {
  mode: 'compact'
});

const emit = defineEmits<{
  portClick: [port: DevicePort];
}>();

const width = 1200;
const height = computed(() => (props.mode === 'detail' ? 210 : 104));
const ports = computed(() => props.device.ports);
const showLabels = computed(() => props.mode === 'detail');
</script>

<template>
  <svg class="device-svg-panel dtu-panel" :viewBox="`0 0 ${width} ${height}`" preserveAspectRatio="none">
    <rect x="4" y="4" :width="width - 8" :height="height - 8" rx="10" class="panel-body" />
    <text x="42" :y="mode === 'detail' ? 64 : 48" class="panel-title">DTU 管理单元</text>
    <text v-if="mode === 'detail'" x="42" y="94" class="panel-sub-text">{{ device.model || device.deviceId }}</text>
    <rect x="560" :y="mode === 'detail' ? 48 : 28" width="170" :height="mode === 'detail' ? 92 : 56" rx="8" class="lcd" />
    <text x="585" :y="mode === 'detail' ? 82 : 52" class="lcd-text">ONLINE</text>
    <text x="585" :y="mode === 'detail' ? 112 : 78" class="lcd-text small">{{ device.ipAddress || '未配置 IP' }}</text>

    <g v-for="(port, index) in ports" :key="port.id" class="panel-port" @click.stop="emit('portClick', port)">
      <rect
        :x="260 + index * 58"
        :y="mode === 'detail' ? 88 : 52"
        width="42"
        :height="mode === 'detail' ? 34 : 24"
        rx="4"
        class="port-face"
        :fill="portColor(port)"
        :stroke="selectedPortId === port.id ? '#3b82f6' : portColor(port)"
        :stroke-width="selectedPortId === port.id ? 4 : 1.6"
      />
      <text v-if="showLabels" :x="281 + index * 58" y="74" text-anchor="middle" class="port-label">{{ port.portName }}</text>
      <title>{{ portTooltip(port) }}</title>
    </g>
  </svg>
</template>

<style scoped>
.device-svg-panel {
  display: block;
  width: 100%;
  height: 100%;
}

.panel-body {
  fill: #1f2937;
  stroke: #334155;
  stroke-width: 3;
}

.panel-title {
  fill: #e5e7eb;
  font-size: 26px;
  font-weight: 800;
}

.panel-sub-text {
  fill: #94a3b8;
  font-size: 16px;
}

.lcd {
  fill: #020617;
  stroke: #0ea5e9;
  stroke-opacity: 0.45;
}

.lcd-text {
  fill: #38bdf8;
  font-size: 24px;
  font-weight: 800;
}

.lcd-text.small {
  font-size: 16px;
}

.port-face {
  fill-opacity: 0.85;
  cursor: pointer;
}

.panel-port:hover .port-face {
  stroke: #60a5fa;
  stroke-width: 4;
}

.port-label {
  fill: #dbeafe;
  font-size: 14px;
  font-weight: 700;
}
</style>
