<script setup lang="ts">
import { computed } from 'vue';
import type { DevicePort, RackDevice } from '../../types/rackWorkbench';
import { portTooltip } from './panelUtils';

const props = withDefaults(defineProps<{
  device: RackDevice;
  selectedDeviceId?: string;
  selectedPortId?: string;
  unitHeight?: number;
  planningMode?: boolean;
  planningTargetType?: 'switch' | 'patchPanel';
  allowEdit?: boolean;
}>(), {
  unitHeight: 60
});

const emit = defineEmits<{
  deviceClick: [device: RackDevice];
  deviceEdit: [device: RackDevice];
  portClick: [port: DevicePort];
}>();

const hasErrorPort = computed(() => props.device.ports.some((port) => port.status === 'error'));
const selected = computed(() => props.selectedDeviceId === props.device.id);
const frontWidth = computed(() => Math.max(1, Number(props.device.originalWidth || 1000)));
const frontHeight = computed(() => Math.max(1, Number(props.device.originalHeight || 120)));
const imageHeight = computed(() => props.device.uHeight * props.unitHeight);
const imageWidth = computed(() => imageHeight.value * (frontWidth.value / frontHeight.value));
const deviceVars = computed(() => ({
  '--device-height': `${imageHeight.value}px`,
  '--device-image-height': `${imageHeight.value}px`,
  '--device-image-width': `${imageWidth.value}px`
}));

function planningPortClass(port: DevicePort) {
  if (!props.planningMode) return '';
  if (props.planningTargetType && props.device.type !== props.planningTargetType) return 'planning-disabled';
  if (port.plannedLinkedTo || ['INACTIVE', 'DISABLED'].includes(String(port.resourceStatus || '').toUpperCase())) {
    return 'planning-disabled';
  }
  return ['switch', 'patchPanel'].includes(props.device.type) ? 'planning-eligible' : 'planning-disabled';
}

function hotspotTitle(port: DevicePort) {
  if (props.planningMode && port.plannedLinkedTo) return `${portTooltip(port)} · 已被活动规划占用`;
  if (props.planningMode && props.planningTargetType && props.device.type !== props.planningTargetType) {
    return `${portTooltip(port)} · 下一端必须选择${props.planningTargetType === 'switch' ? '交换机' : '配线架'}端口`;
  }
  return portTooltip(port);
}

function portStyle(port: DevicePort) {
  return {
    left: `${port.xRatio * 100}%`,
    top: `${port.yRatio * 100}%`,
    width: `${port.widthRatio * 100}%`,
    height: `${port.heightRatio * 100}%`
  };
}
</script>

<template>
  <div
    class="rack-device-item"
    :class="{ 'is-selected': selected, 'is-abnormal': hasErrorPort }"
    :style="deviceVars"
    role="button"
    tabindex="0"
    @click.stop="emit('deviceClick', device)"
    @dblclick.stop="allowEdit && emit('deviceEdit', device)"
    @keydown.enter.prevent.stop="emit('deviceClick', device)"
    @keydown.space.prevent.stop="emit('deviceClick', device)"
  >
    <div class="rack-device-image-box">
      <img
        v-if="device.frontImageUrl"
        class="rack-device-front-image"
        :src="device.frontImageUrl"
        :alt="device.deviceId"
        draggable="false"
      />
      <div v-else class="rack-device-front-image rack-device-front-fallback" aria-hidden="true">
        <span>{{ device.model || device.deviceId }}</span>
      </div>
      <div class="rack-device-port-overlay">
        <button
          v-for="port in device.ports"
          :key="port.id"
          type="button"
          class="rack-port-hotspot"
          :class="[port.status, planningPortClass(port), { selected: selectedPortId === port.id }]"
          :style="portStyle(port)"
          :data-rack-port-id="port.id"
          :title="hotspotTitle(port)"
          @click.stop="emit('portClick', port)"
        />
      </div>
    </div>
  </div>
</template>

<style scoped>
.rack-device-item {
  position: absolute;
  left: 0;
  right: 0;
  height: var(--device-height);
  display: flex;
  align-items: center;
  justify-content: flex-start;
  padding: 0;
  border: none;
  border-radius: 0;
  background: transparent;
  color: #e5e7eb;
  cursor: pointer;
  overflow: hidden;
  z-index: 2;
}

.rack-device-item.is-selected {
  outline: 2px solid rgba(59, 130, 246, 0.86);
  outline-offset: -2px;
}

.rack-device-item.is-abnormal {
  outline: 2px solid rgba(239, 68, 68, 0.9);
  outline-offset: -2px;
}

.rack-device-image-box {
  position: relative;
  height: var(--device-image-height);
  width: var(--device-image-width);
  max-width: 100%;
  overflow: hidden;
  flex: 0 0 auto;
}

.rack-device-front-image {
  display: block;
  width: 100%;
  height: 100%;
  object-fit: contain;
  object-position: left center;
  user-select: none;
  pointer-events: none;
}

.rack-device-front-fallback {
  display: flex;
  align-items: center;
  justify-content: center;
  background: linear-gradient(180deg, #1f2937, #111827);
  color: #94a3b8;
  font-size: 12px;
}

.rack-device-front-fallback span {
  overflow: hidden;
  max-width: 90%;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.rack-device-port-overlay {
  position: absolute;
  inset: 0;
  z-index: 3;
  pointer-events: none;
}

.rack-port-hotspot {
  position: absolute;
  box-sizing: border-box;
  padding: 0;
  border: 1px solid transparent;
  background: transparent;
  pointer-events: auto;
  cursor: pointer;
}

.rack-port-hotspot.idle {
  background: rgba(148, 163, 184, 0.25);
}

.rack-port-hotspot.normal {
  background: rgba(34, 197, 94, 0.45);
}

.rack-port-hotspot.error {
  background: rgba(239, 68, 68, 0.55);
}

.rack-port-hotspot.unknown {
  background: rgba(234, 179, 8, 0.55);
}

.rack-port-hotspot:hover,
.rack-port-hotspot.selected {
  outline: 2px solid #3b82f6;
  z-index: 4;
}

.rack-port-hotspot.planning-eligible {
  outline: 2px solid rgba(14, 165, 233, 0.9);
  outline-offset: 1px;
}

.rack-port-hotspot.planning-disabled {
  cursor: not-allowed;
  opacity: 0.28;
}

.rack-port-hotspot.planning-disabled.selected {
  cursor: pointer;
  opacity: 1;
}
</style>
