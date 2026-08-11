<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue';
import type { DevicePort, LinkMode, Rack, RackDevice } from '../../types/rackWorkbench';
import type { RackVisualizationSnapshot } from '../../types/rackVisualization';
import { DEFAULT_UNIT_HEIGHT, UNIT_HEIGHT_PRESETS, rackDeviceStyle } from '../../utils/rackWorkbench';
import LinkOverlay from './LinkOverlay.vue';
import RackDeviceItem from './RackDeviceItem.vue';

const props = withDefaults(defineProps<{
  rack: Rack;
  snapshot: RackVisualizationSnapshot;
  selectedDeviceId?: string;
  selectedPortId?: string;
  linkMode?: LinkMode;
  unitHeight?: number;
  canOperate?: boolean;
}>(), {
  linkMode: 'selectedPort',
  unitHeight: DEFAULT_UNIT_HEIGHT
});

const emit = defineEmits<{
  rackClick: [];
  deviceClick: [device: RackDevice];
  deviceEdit: [device: RackDevice];
  portClick: [port: DevicePort];
  linkEndpointMove: [payload: { link: import('../../types/rackVisualization').PortLink; movingEnd: 'SWITCH' | 'PANEL'; targetPortId: number }];
  unitClick: [unit: number];
}>();

const unitHeight = computed(() => {
  const height = Number(props.unitHeight || DEFAULT_UNIT_HEIGHT);
  return Math.max(UNIT_HEIGHT_PRESETS.normal, height);
});
const rackHeight = computed(() => unitHeight.value * props.rack.capacityU);
const rackFrameWidth = computed(() => Math.round(unitHeight.value * 1000 / 120));
const units = computed(() => Array.from({ length: props.rack.capacityU }, (_, index) => props.rack.capacityU - index));
const unitLines = computed(() => Array.from({ length: props.rack.capacityU + 1 }, (_, index) => index));
const frameRef = ref<HTMLElement>();
const portCenters = ref<Record<string, { x: number; y: number }>>({});
const overlaySize = ref({ width: 1, height: 1 });
let resizeObserver: ResizeObserver | undefined;
let geometryFrame = 0;

function deviceStyle(device: RackDevice) {
  const rect = rackDeviceStyle(device, props.rack.capacityU, unitHeight.value);
  return {
    top: `${rect.top}px`,
    height: `${rect.height}px`
  };
}

function schedulePortGeometryUpdate() {
  if (geometryFrame) {
    cancelAnimationFrame(geometryFrame);
  }
  geometryFrame = requestAnimationFrame(updatePortGeometry);
}

function updatePortGeometry() {
  geometryFrame = 0;
  const frame = frameRef.value;
  if (!frame) {
    portCenters.value = {};
    return;
  }
  const frameRect = frame.getBoundingClientRect();
  const centers: Record<string, { x: number; y: number }> = {};
  frame.querySelectorAll<HTMLElement>('[data-rack-port-id]').forEach((element) => {
    const portId = element.dataset.rackPortId;
    if (!portId) {
      return;
    }
    const rect = element.getBoundingClientRect();
    centers[portId] = {
      x: rect.left - frameRect.left + rect.width / 2,
      y: rect.top - frameRect.top + rect.height / 2
    };
  });
  portCenters.value = centers;
  overlaySize.value = {
    width: Math.max(1, frameRect.width),
    height: Math.max(1, frameRect.height)
  };
}

watch(
  () => [props.rack, props.selectedDeviceId, props.selectedPortId, props.linkMode, unitHeight.value],
  () => nextTick(schedulePortGeometryUpdate),
  { deep: true }
);

onMounted(() => {
  nextTick(() => {
    if (frameRef.value) {
      resizeObserver = new ResizeObserver(schedulePortGeometryUpdate);
      resizeObserver.observe(frameRef.value);
    }
    schedulePortGeometryUpdate();
  });
  window.addEventListener('resize', schedulePortGeometryUpdate);
});

onUnmounted(() => {
  resizeObserver?.disconnect();
  window.removeEventListener('resize', schedulePortGeometryUpdate);
  if (geometryFrame) {
    cancelAnimationFrame(geometryFrame);
  }
});
</script>

<template>
  <div class="rack-visual-container" @click="emit('rackClick')" @scroll="schedulePortGeometryUpdate">
    <div
      class="rack-stage"
      :style="{
        height: `${rackHeight}px`,
        '--unit-height': `${unitHeight}px`,
        '--rack-frame-width': `${rackFrameWidth}px`,
        '--rack-stage-min-width': `${rackFrameWidth + 64}px`
      }"
    >
      <div
        v-for="unit in units"
        :key="unit"
        class="rack-u-label"
        :style="{ top: `${(rack.capacityU - unit) * unitHeight}px`, height: `${unitHeight}px` }"
      >
        <span class="rack-u-label-badge">{{ unit }}</span>
      </div>

      <div ref="frameRef" class="rack-frame">
        <button
          v-for="unit in units"
          :key="`hit-${unit}`"
          type="button"
          class="rack-unit-hit"
          :style="{ top: `${(rack.capacityU - unit) * unitHeight}px`, height: `${unitHeight}px` }"
          :aria-label="`新增设备到 U${unit}`"
          @click.stop="emit('unitClick', unit)"
        />
        <div
          v-for="line in unitLines"
          :key="line"
          class="rack-u-line"
          :style="{ top: `${line * unitHeight}px` }"
        />
        <LinkOverlay
          :rack="rack"
          :snapshot="snapshot"
          :port-centers="portCenters"
          :overlay-size="overlaySize"
          :unit-height="unitHeight"
          :link-mode="linkMode"
          :selected-device-id="selectedDeviceId"
          :selected-port-id="selectedPortId"
          :can-operate="canOperate"
          @endpoint-move="emit('linkEndpointMove', $event)"
        />
        <RackDeviceItem
          v-for="device in rack.devices"
          :key="device.id"
          class="rack-device-position"
          :style="deviceStyle(device)"
          :device="device"
          :selected-device-id="selectedDeviceId"
          :selected-port-id="selectedPortId"
          :unit-height="unitHeight"
          @device-click="emit('deviceClick', $event)"
          @device-edit="emit('deviceEdit', $event)"
          @port-click="emit('portClick', $event)"
        />
      </div>
    </div>
  </div>
</template>

<style scoped>
.rack-visual-container {
  height: 100%;
  overflow: visible;
  background: transparent;
}

.rack-stage {
  position: relative;
  width: 100%;
  min-width: var(--rack-stage-min-width);
}

.rack-frame {
  position: absolute;
  top: 0;
  bottom: 0;
  left: 48px;
  width: var(--rack-frame-width);
  overflow: hidden;
  background: #020617;
  border-left: 8px solid #111827;
  border-right: 8px solid #111827;
  box-shadow: inset 12px 0 20px rgba(0, 0, 0, 0.52), inset -12px 0 20px rgba(0, 0, 0, 0.52);
}

.rack-u-label {
  position: absolute;
  left: 0;
  width: 40px;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 0;
  border: 0;
  background: transparent;
  pointer-events: none;
  z-index: 6;
}

.rack-u-label-badge {
  display: inline-flex;
  width: 32px;
  height: 32px;
  align-items: center;
  justify-content: center;
  border-radius: 999px;
  background: #2dd4bf;
  color: #fff;
  font-size: 13px;
  font-weight: 700;
  line-height: 1;
}

.rack-u-line {
  position: absolute;
  left: 0;
  right: 0;
  height: 1px;
  background: linear-gradient(to right, #475569, #cbd5e1, #475569);
  opacity: 0.78;
  z-index: 2;
  pointer-events: none;
}

.rack-unit-hit {
  position: absolute;
  left: 0;
  right: 0;
  z-index: 1;
  display: block;
  padding: 0;
  border: 0;
  background: transparent;
  cursor: pointer;
}

.rack-unit-hit:hover {
  background: rgba(59, 130, 246, 0.08);
}

.rack-device-position {
  position: absolute;
  z-index: 4;
  left: 0;
  right: 0;
}
</style>
