<script setup lang="ts">
import { computed, ref, watch } from 'vue';

type PortStatus = 'IDLE' | 'CORRECT' | 'ERROR' | 'UNKNOWN' | string;

export interface DeviceImagePort {
  key?: string;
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

export interface DeviceImageBox {
  x: number;
  y: number;
  width: number;
  height: number;
}

const props = withDefaults(defineProps<{
  imageUrl?: string;
  imageWidth?: number;
  imageHeight?: number;
  ports?: DeviceImagePort[];
  selectedPortKey?: string;
  highlightedPortIds?: Array<number | string>;
  showLabels?: boolean;
  drawing?: boolean;
  zoomed?: boolean;
  panelAspect?: number;
  emptyText?: string;
}>(), {
  ports: () => [],
  highlightedPortIds: () => [],
  emptyText: '请先上传设备样张'
});

const emit = defineEmits<{
  portClick: [port: DeviceImagePort, event: MouseEvent];
  portDblclick: [port: DeviceImagePort, event: MouseEvent];
  portDraw: [box: DeviceImageBox];
  portHover: [port?: DeviceImagePort];
  imageLoad: [size: { width: number; height: number }];
}>();

type Point = { x: number; y: number };
const drag = ref<{ pointerId: number; start: Point; current: Point; clientX: number; clientY: number }>();
const imageFailed = ref(false);
const naturalSize = ref<{ width: number; height: number }>();
const imageReady = computed(() => Boolean(naturalSize.value?.width && naturalSize.value?.height));
const imageWidth = computed(() => Math.max(1, Number(naturalSize.value?.width || props.imageWidth || 1)));
const imageHeight = computed(() => Math.max(1, Number(naturalSize.value?.height || props.imageHeight || 1)));
const viewBox = computed(() => `0 0 ${imageWidth.value} ${imageHeight.value}`);
const imageAspect = computed(() => imageWidth.value / imageHeight.value);
const frameAspect = computed(() => props.panelAspect || imageAspect.value);
const imageFitWidth = computed(() => Math.min(100, 100 * imageAspect.value / frameAspect.value));
const fontSize = computed(() => Math.max(10, imageWidth.value / 130));
const draftBox = computed(() => drag.value ? boxFromPoints(drag.value.start, drag.value.current) : undefined);

watch(() => props.imageUrl, () => {
  naturalSize.value = undefined;
  imageFailed.value = false;
  drag.value = undefined;
});
watch(() => props.drawing, () => { drag.value = undefined; });

const normalizedPorts = computed(() => {
  if (!imageReady.value) {
    return [];
  }
  return props.ports.map((port, index) => {
    const width = numberValue(port.width, ratioValue(port.widthRatio, 0.024) * imageWidth.value);
    const height = numberValue(port.height, ratioValue(port.heightRatio, 0.18) * imageHeight.value);
    const x = numberValue(port.x, ratioValue(port.xRatio, 0) * imageWidth.value);
    const y = numberValue(port.y, ratioValue(port.yRatio, 0) * imageHeight.value);
    const centerX = numberValue(port.center_x, x + width / 2);
    const centerY = numberValue(port.center_y, y + height / 2);
    return {
      ...port,
      key: port.key ?? String(port.id ?? port.port_order ?? index),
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
  return value != null && Number.isFinite(numeric) ? numeric : fallback;
}

function ratioValue(value: unknown, fallback: number) {
  const numeric = Number(value);
  const resolved = Number.isFinite(numeric) ? numeric : fallback;
  return Math.max(0, Math.min(1, resolved));
}

function isSelected(port: DeviceImagePort) {
  return props.selectedPortKey !== undefined && port.key === props.selectedPortKey;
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

function sourcePoint(event: PointerEvent) {
  const svg = event.currentTarget as SVGSVGElement;
  const point = svg.createSVGPoint();
  point.x = event.clientX;
  point.y = event.clientY;
  const matrix = svg.getScreenCTM();
  if (!matrix) {
    return;
  }
  const transformed = point.matrixTransform(matrix.inverse());
  return {
    x: Math.max(0, Math.min(imageWidth.value, Number(transformed.x.toFixed(2)))),
    y: Math.max(0, Math.min(imageHeight.value, Number(transformed.y.toFixed(2))))
  };
}

function boxFromPoints(start: Point, end: Point) {
  return {
    x: Math.min(start.x, end.x),
    y: Math.min(start.y, end.y),
    width: Number(Math.abs(end.x - start.x).toFixed(2)),
    height: Number(Math.abs(end.y - start.y).toFixed(2))
  };
}

function startDrawing(event: PointerEvent) {
  if (!props.drawing || !event.isPrimary || event.button !== 0 || drag.value) return;
  const point = sourcePoint(event);
  if (!point) return;
  (event.currentTarget as SVGSVGElement).setPointerCapture(event.pointerId);
  drag.value = { pointerId: event.pointerId, start: point, current: point, clientX: event.clientX, clientY: event.clientY };
}

function updateDrawing(event: PointerEvent) {
  if (event.pointerId !== drag.value?.pointerId) return;
  const point = sourcePoint(event);
  if (point) drag.value.current = point;
}

function endDrawing(event: PointerEvent) {
  const active = drag.value;
  if (event.pointerId !== active?.pointerId) return;
  drag.value = undefined;
  const point = sourcePoint(event);
  if (!point || Math.abs(event.clientX - active.clientX) < 3 || Math.abs(event.clientY - active.clientY) < 3) return;
  const box = boxFromPoints(active.start, point);
  if (box.width >= 1 && box.height >= 1) emit('portDraw', box);
}

function cancelDrawing(event: PointerEvent) {
  if (event.pointerId === drag.value?.pointerId) drag.value = undefined;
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
    <div v-if="imageUrl && !imageFailed" class="port-editor-preview-card">
      <div class="port-editor-scroll">
        <div class="port-editor-frame" :style="{ width: zoomed ? 'min(200%, 3200px)' : 'min(100%, 1600px)', aspectRatio: String(frameAspect) }">
          <div class="port-image-wrapper" :style="{ width: `${imageFitWidth}%`, aspectRatio: String(imageAspect) }">
            <img :key="imageUrl" :src="imageUrl" alt="设备正面样张" class="port-editor-image" draggable="false" @load="handleImageLoad" @error="imageFailed = true" />
            <svg
              v-if="imageReady"
              class="port-overlay"
              :viewBox="viewBox"
              preserveAspectRatio="none"
              width="100%"
              height="100%"
              :class="{ 'is-drawing': drawing }"
              @pointerdown="startDrawing"
              @pointermove="updateDrawing"
              @pointerup="endDrawing"
              @pointercancel="cancelDrawing"
              @lostpointercapture="cancelDrawing"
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
                  :y="Math.max(fontSize, port.y - fontSize * 0.25)"
                  :font-size="fontSize"
                  text-anchor="start"
                  class="device-port-image__label"
                >
                  {{ port.label }}
                </text>
                <title>{{ port.label }} · {{ port.link_state || port.status || 'UNKNOWN' }}</title>
              </g>
              <rect v-if="draftBox" v-bind="draftBox" class="port-draw-preview" />
            </svg>
          </div>
        </div>
      </div>
    </div>
    <div v-else class="device-port-image__empty">{{ imageFailed ? '样张加载失败，请重新选择或上传' : emptyText }}</div>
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
  line-height: 0;
}

.port-editor-frame {
  display: grid;
  place-items: center;
  background: #eef2f7;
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
}

.port-overlay.is-drawing {
  cursor: crosshair;
  touch-action: none;
}

.port-overlay.is-drawing .device-port-image__port rect {
  pointer-events: none;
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
  vector-effect: non-scaling-stroke;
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
  font-weight: 600;
  paint-order: stroke;
  stroke: #17233a;
  stroke-width: 2px;
  pointer-events: none;
}

.port-draw-preview {
  pointer-events: none;
  fill: #2563eb33;
  stroke: #2563eb;
  stroke-width: 2;
  stroke-dasharray: 4 3;
  vector-effect: non-scaling-stroke;
}
</style>
