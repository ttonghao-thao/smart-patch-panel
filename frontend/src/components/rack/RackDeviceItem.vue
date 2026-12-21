<script setup lang="ts">
import TypeIcon from "../../icons/TypeIcon.vue"
import { computed, shallowRef } from 'vue';
import type { DevicePort, RackDevice } from '../../types/rackWorkbench';
import { fittedPanelSize } from '../../utils/rackGeometry';
import { portTooltip } from './panelUtils';

const props = defineProps<{
  device: RackDevice;
  selectedDeviceId?: string;
  selectedPortId?: string;
  width: number;
  height: number;
  fillMountingWidth?: boolean;
  planningMode?: boolean;
  planningTargetType?: 'switch' | 'patchPanel';
  allowEdit?: boolean;
}>();

const emit = defineEmits<{
  imageLoad: [];
  deviceClick: [device: RackDevice];
  deviceEdit: [device: RackDevice];
  portClick: [port: DevicePort];
}>();

const hasErrorPort = computed(() => props.device.ports.some((port) => port.status === 'error'));
const selected = computed(() => props.selectedDeviceId === props.device.id);
const loadedImage = shallowRef<{ url: string; width: number; height: number }>();
const imageSize = computed(() => {
  if (!props.device.frontImageUrl) return { width: props.width, height: props.height };
  const loaded = loadedImage.value;
  const source = loaded?.url === props.device.frontImageUrl ? loaded : {
    width: Math.max(1, Number(props.device.originalWidth) || 1),
    height: Math.max(1, Number(props.device.originalHeight) || 1)
  };
  const fitted = fittedPanelSize(props.width, props.height, source.width, source.height);
  return props.fillMountingWidth ? { width: props.width, height: fitted.height } : fitted;
});

function measureImage(event: Event) {
  const image = event.currentTarget as HTMLImageElement;
  if (!image.naturalWidth || !image.naturalHeight) return;
  loadedImage.value = {
    url: image.getAttribute('src') || '',
    width: image.naturalWidth,
    height: image.naturalHeight
  };
  emit('imageLoad');
}

function planningPortClass(port: DevicePort) {
  if (!props.planningMode) return '';
  if (props.planningTargetType && props.device.type !== props.planningTargetType) return 'planning-disabled';
  if (port.status === 'direct' || port.plannedLinkedTo || ['INACTIVE', 'DISABLED'].includes(String(port.resourceStatus || '').toUpperCase())) {
    return 'planning-disabled';
  }
  return ['switch', 'patchPanel'].includes(props.device.type) ? 'planning-eligible' : 'planning-disabled';
}

function hotspotTitle(port: DevicePort) {
  if (props.planningMode && (port.status === 'direct' || port.plannedLinkedTo)) return `${portTooltip(port)} · 已被活动规划占用`;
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
    height: `${port.heightRatio * 100}%`,
    clipPath: port.widthRatio * imageSize.value.width < 3 ? 'inset(-1px 10%)' : undefined
  };
}
</script>

<template>
  <div
    class="rack-device-item"
    :class="{ 'rack-device-item--installed': fillMountingWidth, 'is-selected': selected, 'is-abnormal': hasErrorPort }"
    :style="{ height: `${height}px`, backgroundSize: `100% ${imageSize.height}px` }"
    role="button"
    tabindex="0"
    @click.stop="emit('deviceClick', device)"
    @dblclick.stop="allowEdit && emit('deviceEdit', device)"
    @keydown.enter.prevent.stop="emit('deviceClick', device)"
    @keydown.space.prevent.stop="emit('deviceClick', device)"
  >
    <div class="rack-device-image-box" :style="{ width: `${imageSize.width}px`, height: `${imageSize.height}px` }">
      <img
        v-if="device.frontImageUrl"
        class="rack-device-front-image"
        :src="device.frontImageUrl"
        :alt="device.deviceId"
        draggable="false"
        @load="measureImage"
      />
      <div v-else class="rack-device-front-image rack-device-front-fallback" aria-hidden="true">
        <TypeIcon :code="device.typeCode" /> <span>{{ device.model || device.deviceId }}</span>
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
          @dblclick.stop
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
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 0;
  border: none;
  border-radius: 0;
  background: linear-gradient(#3b3d41, #2a2c30) center / 100% 100% no-repeat;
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
  overflow: hidden;
  flex: 0 0 auto;
}

.rack-device-front-image {
  display: block;
  width: 100%;
  height: 100%;
  object-fit: contain;
  user-select: none;
  pointer-events: none;
}

.rack-device-item--installed .rack-device-front-image {
  object-fit: fill;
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
  border: 0;
  background: transparent;
  pointer-events: auto;
  cursor: pointer;
}

/* Retain a hit area for subpixel-height rows without moving port centres. */
.rack-port-hotspot::before {
  content: '';
  position: absolute;
  inset: 50% 0 auto;
  transform: translateY(-50%);
  height: 100%;
  min-height: 2px;
}

.rack-port-hotspot.idle {
  background: rgba(148, 163, 184, 0.25);
}

.rack-port-hotspot.direct {
  background: rgba(13, 148, 136, 0.5);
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
