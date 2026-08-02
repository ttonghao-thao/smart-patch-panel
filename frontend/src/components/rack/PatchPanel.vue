<script setup lang="ts">
import { computed } from 'vue';
import type { RackDevice, DevicePort } from '../../types/rackWorkbench';
import { auxPorts, businessPorts, portColor, portTooltip } from './panelUtils';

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
const mainPorts = computed(() => businessPorts(props.device.ports));
const mgmtPorts = computed(() => auxPorts(props.device.ports));
const showLabels = computed(() => props.mode === 'detail');

const renderedPorts = computed(() => {
  const ports = mainPorts.value;
  const columns = ports.length > 24 ? 24 : 24;
  const portWidth = props.mode === 'detail' ? 34 : 31;
  const portHeight = props.mode === 'detail' ? 30 : 22;
  const gap = props.mode === 'detail' ? 8 : 6;
  const startX = 180;
  const topY = props.mode === 'detail' ? 82 : 44;
  const rowGap = props.mode === 'detail' ? 46 : 28;
  return ports.map((port, index) => ({
    port,
    x: startX + (index % columns) * (portWidth + gap),
    y: topY + Math.floor(index / columns) * rowGap,
    width: portWidth,
    height: portHeight
  }));
});
</script>

<template>
  <svg class="device-svg-panel patch-panel" :viewBox="`0 0 ${width} ${height}`" preserveAspectRatio="none">
    <rect x="4" y="4" :width="width - 8" :height="height - 8" rx="8" class="panel-body" />
    <text x="34" :y="mode === 'detail' ? 66 : 50" class="panel-title">智能电子配线架</text>
    <text v-if="mode === 'detail'" x="34" y="96" class="panel-sub-text">{{ device.model || device.deviceId }}</text>

    <g v-for="item in renderedPorts" :key="item.port.id" class="panel-port" @click.stop="emit('portClick', item.port)">
      <circle :cx="item.x + item.width / 2 - 10" :cy="item.y - 8" r="4" :fill="portColor(item.port)" class="indicator" />
      <circle :cx="item.x + item.width / 2 + 10" :cy="item.y - 8" r="4" fill="#facc15" class="indicator" />
      <rect
        :x="item.x"
        :y="item.y"
        :width="item.width"
        :height="item.height"
        rx="3"
        class="port-face"
        :fill="portColor(item.port)"
        :stroke="selectedPortId === item.port.id ? '#3b82f6' : portColor(item.port)"
        :stroke-width="selectedPortId === item.port.id ? 4 : 1.6"
      />
      <text v-if="showLabels" :x="item.x + item.width / 2" :y="item.y - 18" class="port-label" text-anchor="middle">
        {{ item.port.portId }}
      </text>
      <title>{{ portTooltip(item.port) }}</title>
    </g>

    <g v-for="(port, index) in mgmtPorts" :key="`mgmt-${port.id}`" class="panel-port" @click.stop="emit('portClick', port)">
      <rect
        :x="1070"
        :y="34 + index * 34"
        width="38"
        height="24"
        rx="4"
        :fill="portColor(port)"
        :stroke="selectedPortId === port.id ? '#3b82f6' : portColor(port)"
        :stroke-width="selectedPortId === port.id ? 4 : 1.4"
      />
      <text v-if="showLabels" x="1130" :y="51 + index * 34" class="port-label">{{ port.type }}</text>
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
  fill: #0f172a;
  stroke: #334155;
  stroke-width: 3;
}

.panel-title {
  fill: #e5e7eb;
  font-size: 24px;
  font-weight: 800;
}

.panel-sub-text {
  fill: #94a3b8;
  font-size: 16px;
}

.indicator {
  stroke: #111827;
  stroke-width: 1;
}

.port-face {
  fill-opacity: 0.84;
  cursor: pointer;
}

.panel-port:hover .port-face {
  stroke: #60a5fa;
  stroke-width: 4;
}

.port-label {
  fill: #dbeafe;
  font-size: 13px;
  font-weight: 700;
}
</style>
