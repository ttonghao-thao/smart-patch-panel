<script setup lang="ts">
import { computed, ref, watch } from 'vue';

type PortStatus = 'IDLE' | 'CORRECT' | 'ERROR' | 'UNKNOWN' | string;

export interface DeviceImagePort {
  id?: number | string;
  port_order?: number;
  port_name?: string;
  name?: string;
  port?: string;
  x?: number;
  y?: number;
  width?: number;
  height?: number;
  center_x?: number;
  center_y?: number;
  xRatio?: number;
  yRatio?: number;
  widthRatio?: number;
  heightRatio?: number;
  indicator_center_x?: number | null;
  indicator_center_y?: number | null;
  indicator_size?: number | null;
  link_state?: PortStatus;
  status?: string;
}

const props = withDefaults(defineProps<{
  imageUrl?: string;
  imageWidth?: number;
  imageHeight?: number;
  ports?: DeviceImagePort[];
  selectedPortId?: number | string;
  highlightedPortIds?: Array<number | string>;
  showLabels?: boolean;
  emptyText?: string;
}>(), {
  ports: () => [],
  highlightedPortIds: () => [],
  emptyText: '请先上传设备样张'
});

const emit = defineEmits<{
  portClick: [port: DeviceImagePort, event: MouseEvent];
  portDblclick: [port: DeviceImagePort, event: MouseEvent];
  imageClick: [point: { x: number; y: number }, event: MouseEvent];
  portHover: [port?: DeviceImagePort];
  imageLoad: [size: { width: number; height: number }];
}>();

const naturalSize = ref<{ width: number; height: number }>();
const imageReady = computed(() => Boolean(naturalSize.value?.width && naturalSize.value?.height));
const imageWidth = computed(() => Math.max(1, Number(naturalSize.value?.width || props.imageWidth || 1)));
const imageHeight = computed(() => Math.max(1, Number(naturalSize.value?.height || props.imageHeight || 1)));
const viewBox = computed(() => `0 0 ${imageWidth.value} ${imageHeight.value}`);

watch(() => props.imageUrl, () => {
  naturalSize.value = undefined;
});

const normalizedPorts = computed(() => {
  if (!imageReady.value) {
    return [];
  }
  return props.ports.map((port, index) => {
    const width = numberValue(port.width, ratioValue(port.widthRatio, 0.024) * imageWidth.value);
    const height = numberValue(port.height, ratioValue(port.heightRatio, 0.18) * imageHeight.value);
    const x = ratioSupplied(port.xRatio)
      ? ratioValue(port.xRatio, 0) * imageWidth.value
      : numberValue(port.x, imageWidth.value / 2 - width / 2);
    const y = ratioSupplied(port.yRatio)
      ? ratioValue(port.yRatio, 0) * imageHeight.value
      : numberValue(port.y, imageHeight.value / 2 - height / 2);
    const centerX = numberValue(port.center_x, x + width / 2);
    const centerY = numberValue(port.center_y, y + height / 2);
    return {
      ...port,
      key: port.id ?? port.port_name ?? port.name ?? port.port ?? index,
      label: port.port_name || port.name || port.port || `P${index + 1}`,
      x,
      y,
      width,
      height,
      center_x: centerX,
      center_y: centerY,
      indicator_center_x: port.indicator_center_x ?? undefined,
      indicator_center_y: port.indicator_center_y ?? undefined
    };
  });
});

const highlightedSet = computed(() => new Set(props.highlightedPortIds.map(String)));

function numberValue(value: unknown, fallback: number) {
  const numeric = Number(value);
  return Number.isFinite(numeric) ? numeric : fallback;
}

function ratioSupplied(value: unknown) {
  const numeric = Number(value);
  return Number.isFinite(numeric);
}

function ratioValue(value: unknown, fallback: number) {
  const numeric = Number(value);
  const resolved = Number.isFinite(numeric) ? numeric : fallback;
  return Math.max(0, Math.min(1, resolved));
}

function isSelected(port: DeviceImagePort) {
  return props.selectedPortId !== undefined && String(port.id ?? port.port_order) === String(props.selectedPortId);
}

function isHighlighted(port: DeviceImagePort) {
  return highlightedSet.value.has(String(port.id ?? port.port_order));
}

function portClass(port: DeviceImagePort) {
  return {
    'is-selected': isSelected(port),
    'is-highlighted': isHighlighted(port),
    'is-error': port.link_state === 'ERROR',
    'is-correct': port.link_state === 'CORRECT'
  };
}

function colorFor(port: DeviceImagePort) {
  if (port.link_state === 'ERROR') {
    return '#dc2626';
  }
  if (port.link_state === 'CORRECT') {
    return '#16a34a';
  }
  if (port.link_state === 'UNKNOWN') {
    return '#ca8a04';
  }
  return '#2563eb';
}

function handleImageClick(event: MouseEvent) {
  if (!imageReady.value) {
    return;
  }
  const svg = event.currentTarget as SVGSVGElement;
  const point = svg.createSVGPoint();
  point.x = event.clientX;
  point.y = event.clientY;
  const matrix = svg.getScreenCTM();
  if (!matrix) {
    return;
  }
  const transformed = point.matrixTransform(matrix.inverse());
  emit('imageClick', {
    x: Math.max(0, Math.min(imageWidth.value, Number(transformed.x.toFixed(2)))),
    y: Math.max(0, Math.min(imageHeight.value, Number(transformed.y.toFixed(2))))
  }, event);
}

function handleImageLoad(event: Event) {
  const image = event.currentTarget as HTMLImageElement;
  naturalSize.value = {
    width: image.naturalWidth,
    height: image.naturalHeight
  };
  emit('imageLoad', {
    width: image.naturalWidth,
    height: image.naturalHeight
  });
}
</script>

<template>
  <div class="device-port-image">
    <div v-if="imageUrl" class="port-editor-preview-card">
      <div class="port-editor-scroll">
        <div class="port-image-wrapper" :style="{ width: `${imageWidth}px`, height: `${imageHeight}px` }">
          <img :key="imageUrl" :src="imageUrl" alt="" class="port-editor-image" draggable="false" @load="handleImageLoad" />
          <svg
            v-if="imageReady"
            class="port-overlay"
            :viewBox="viewBox"
            preserveAspectRatio="none"
            width="100%"
            height="100%"
            @click="handleImageClick"
          >
            <g
              v-for="port in normalizedPorts"
              :key="port.key"
              class="device-port-image__port"
              :class="portClass(port)"
              @click.stop="emit('portClick', port, $event)"
              @dblclick.stop="emit('portDblclick', port, $event)"
              @mouseenter="emit('portHover', port)"
              @mouseleave="emit('portHover', undefined)"
            >
              <rect
                :x="port.x"
                :y="port.y"
                :width="port.width"
                :height="port.height"
                rx="3"
                :fill="colorFor(port)"
                :stroke="colorFor(port)"
              />
              <circle
                v-if="port.indicator_center_x !== undefined && port.indicator_center_y !== undefined"
                :cx="port.indicator_center_x"
                :cy="port.indicator_center_y"
                :r="Math.max(3, Math.min(5, Number(port.indicator_size || 4)))"
                :fill="colorFor(port)"
                class="device-port-image__indicator"
              />
              <text
                v-if="showLabels"
                :x="port.x + 2"
                :y="Math.max(10, port.y - 4)"
                text-anchor="start"
                class="device-port-image__label"
              >
                {{ port.label }}
              </text>
              <title>{{ port.label }} · {{ port.link_state || port.status || 'UNKNOWN' }}</title>
            </g>
          </svg>
        </div>
      </div>
    </div>
    <div v-else class="device-port-image__empty">{{ emptyText }}</div>
  </div>
</template>

<style scoped>
.device-port-image {
  position: relative;
  width: 100%;
}

.port-editor-preview-card {
  width: 100%;
  padding: 8px;
  border: 1px solid #d8e0ea;
  border-radius: 6px;
  background: #f8fafc;
  box-sizing: border-box;
}

.port-editor-scroll {
  width: 100%;
  overflow-x: auto;
  overflow-y: hidden;
}

.port-image-wrapper {
  position: relative;
  display: inline-block;
  line-height: 0;
  vertical-align: top;
}

.port-editor-image {
  width: 100%;
  height: 100%;
  display: block;
  object-fit: contain;
  user-select: none;
  pointer-events: none;
}

.port-overlay {
  position: absolute;
  inset: 0;
  z-index: 2;
  width: 100%;
  height: 100%;
  cursor: crosshair;
}

.device-port-image__empty {
  display: grid;
  place-items: center;
  width: 100%;
  min-height: 136px;
  border: 1px solid #d8e0ea;
  border-radius: 6px;
  background: #f8fafc;
  color: #64748b;
  font-size: 14px;
}

.device-port-image__port rect {
  fill-opacity: 0.18;
  stroke-width: 2;
  cursor: pointer;
  pointer-events: auto;
  transition: fill-opacity 0.15s ease, stroke-width 0.15s ease;
}

.device-port-image__port:hover rect,
.device-port-image__port.is-highlighted rect {
  fill-opacity: 0.28;
  stroke-width: 3;
}

.device-port-image__port.is-selected rect {
  fill-opacity: 0.36;
  stroke-width: 3;
}

.device-port-image__indicator {
  stroke: #ffffff;
  stroke-width: 1;
  pointer-events: none;
}

.device-port-image__label {
  fill: #ffffff;
  font-size: 10px;
  font-weight: 600;
  pointer-events: none;
}
</style>
