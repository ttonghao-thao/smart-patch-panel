<script setup lang="ts">
import TypeIcon from "../../icons/TypeIcon.vue"
import { computed } from 'vue';
import type { DevicePort, RackDevice } from '../../types/rackWorkbench';
import { portColor, portTooltip } from './panelUtils';

const props = withDefaults(defineProps<{
  device: RackDevice;
  mode?: 'compact' | 'detail';
  fit?: 'fill' | 'contain';
  selectedPortId?: string;
}>(), {
  mode: 'compact',
  fit: 'fill'
});

const emit = defineEmits<{
  portClick: [port: DevicePort];
}>();

const panelWidth = computed(() => Number(props.device.originalWidth || 2172));
const panelHeight = computed(() => Number(props.device.originalHeight || 724));
const viewBox = computed(() => `0 0 ${panelWidth.value} ${panelHeight.value}`);
const preserveAspectRatio = computed(() => props.fit === 'contain' ? 'xMidYMid meet' : 'none');

function portRect(port: DevicePort) {
  return {
    x: port.xRatio * panelWidth.value,
    y: port.yRatio * panelHeight.value,
    width: port.widthRatio * panelWidth.value,
    height: port.heightRatio * panelHeight.value
  };
}
</script>

<template>
  <div
    class="device-template-panel"
    :class="[`is-${mode}`, `fit-${fit}`]"
  >
    <svg
      class="device-template-panel__surface"
      :viewBox="viewBox"
      :preserveAspectRatio="preserveAspectRatio"
      role="img"
      :aria-label="device.deviceId"
    >
      <image
        v-if="device.frontImageUrl"
        :href="device.frontImageUrl"
        x="0"
        y="0"
        :width="panelWidth"
        :height="panelHeight"
        :preserveAspectRatio="preserveAspectRatio"
      />
      <foreignObject v-else x="0" y="0" :width="panelWidth" :height="panelHeight">
        <div class="device-template-panel__fallback">
          <TypeIcon :code="device.typeCode" />
          <strong>{{ device.deviceId }}</strong>
          <span>{{ device.type }}</span>
        </div>
      </foreignObject>
      <g
        v-for="port in device.ports"
        :key="port.id"
        class="device-port"
        :class="{ 'is-selected': selectedPortId === port.id }"
        @click.stop="emit('portClick', port)"
      >
        <rect
          :x="portRect(port).x"
          :y="portRect(port).y"
          :width="portRect(port).width"
          :height="portRect(port).height"
          rx="7"
          :fill="portColor(port)"
          :stroke="selectedPortId === port.id ? '#0f172a' : portColor(port)"
        />
        <text
          v-if="mode === 'detail'"
          :x="portRect(port).x + portRect(port).width / 2"
          :y="portRect(port).y + portRect(port).height / 2 + 5"
          text-anchor="middle"
        >
          {{ port.portId }}
        </text>
        <title>{{ portTooltip(port) }}</title>
      </g>
    </svg>
  </div>
</template>

<style scoped>
.device-template-panel {
  position: relative;
  display: flex;
  align-items: center;
  justify-content: center;
  width: 100%;
  height: 100%;
  min-height: 34px;
  max-width: 100%;
  overflow: hidden;
  background: #0f172a;
  contain: layout;
}

.device-template-panel__surface {
  width: 100%;
  height: 100%;
  max-width: 100%;
  max-height: 100%;
}

.device-template-panel__fallback {
  display: grid;
  width: 100%;
  height: 100%;
  place-items: center;
  background: #0f172a;
  color: #e5e7eb;
}

.device-template-panel__fallback span {
  color: #94a3b8;
  font-size: 12px;
}

.device-port {
  opacity: 0.82;
  cursor: pointer;
}

.device-port rect {
  stroke-width: 4;
  transition: fill-opacity 0.15s ease, stroke-width 0.15s ease;
}

.device-port:hover,
.device-port:hover rect {
  opacity: 1;
}

.device-port.is-selected {
  opacity: 1;
}

.device-port.is-selected rect {
  paint-order: stroke fill;
  stroke-width: 10;
}

.device-port text {
  color: #ffffff;
  fill: #ffffff;
  font-size: 10px;
  font-weight: 600;
  pointer-events: none;
}
</style>
