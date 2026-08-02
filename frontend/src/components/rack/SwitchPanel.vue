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
const height = computed(() => (props.mode === 'detail' ? 230 : 112));
const mainPorts = computed(() => businessPorts(props.device.ports));
const auxiliaryPorts = computed(() => auxPorts(props.device.ports));
const showLabels = computed(() => props.mode === 'detail');

const renderedPorts = computed(() => {
  const ports = mainPorts.value;
  const rj45 = ports.filter((port) => port.type === 'RJ45');
  const optic = ports.filter((port) => port.type !== 'RJ45');
  const columns = rj45.length > 24 ? 24 : 12;
  const portWidth = rj45.length > 24 ? 28 : 42;
  const portHeight = props.mode === 'detail' ? 30 : 22;
  const gap = rj45.length > 24 ? 8 : 12;
  const startX = 170;
  const topY = props.mode === 'detail' ? 76 : 42;
  const rowGap = props.mode === 'detail' ? 42 : 28;
  const items = rj45.map((port, index) => ({
    port,
    x: startX + (index % columns) * (portWidth + gap),
    y: topY + Math.floor(index / columns) * rowGap,
    width: portWidth,
    height: portHeight
  }));
  const opticStartX = Math.min(1060, startX + columns * (portWidth + gap) + 34);
  optic.forEach((port, index) => {
    items.push({
      port,
      x: opticStartX + (index % 2) * 46,
      y: topY + Math.floor(index / 2) * rowGap,
      width: 36,
      height: portHeight
    });
  });
  return items;
});
</script>

<template>
  <svg class="device-svg-panel switch-panel" :viewBox="`0 0 ${width} ${height}`" preserveAspectRatio="none">
    <rect x="4" y="4" :width="width - 8" :height="height - 8" rx="10" class="panel-body" />
    <rect x="18" y="18" width="110" :height="height - 36" rx="8" class="panel-brand" />
    <text x="34" :y="mode === 'detail' ? 58 : 46" class="panel-brand-text">SWITCH</text>
    <text v-if="mode === 'detail'" x="34" y="88" class="panel-sub-text">{{ device.model || device.deviceId }}</text>

    <g
      v-for="item in renderedPorts"
      :key="item.port.id"
      class="panel-port"
      @click.stop="emit('portClick', item.port)"
    >
      <rect
        :x="item.x"
        :y="item.y"
        :width="item.width"
        :height="item.height"
        rx="4"
        class="port-face"
        :fill="portColor(item.port)"
        :stroke="selectedPortId === item.port.id ? '#3b82f6' : portColor(item.port)"
        :stroke-width="selectedPortId === item.port.id ? 4 : 1.6"
      />
      <text v-if="showLabels" :x="item.x + item.width / 2" :y="item.y - 8" class="port-label" text-anchor="middle">
        {{ item.port.portName }}
      </text>
      <title>{{ portTooltip(item.port) }}</title>
    </g>

    <g v-for="(port, index) in auxiliaryPorts" :key="`aux-${port.id}`" class="panel-port" @click.stop="emit('portClick', port)">
      <rect
        :x="34 + index * 44"
        :y="height - 42"
        width="32"
        height="22"
        rx="4"
        :fill="portColor(port)"
        :stroke="selectedPortId === port.id ? '#3b82f6' : portColor(port)"
        :stroke-width="selectedPortId === port.id ? 4 : 1.4"
      />
      <text v-if="showLabels" :x="50 + index * 44" :y="height - 48" class="port-label" text-anchor="middle">{{ port.type }}</text>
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
  fill: #111827;
  stroke: #334155;
  stroke-width: 3;
}

.panel-brand {
  fill: #1f2937;
  stroke: #475569;
}

.panel-brand-text {
  fill: #e5e7eb;
  font-size: 28px;
  font-weight: 800;
}

.panel-sub-text {
  fill: #94a3b8;
  font-size: 16px;
}

.port-face {
  fill-opacity: 0.82;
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
