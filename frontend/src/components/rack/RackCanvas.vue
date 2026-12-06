<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue';
import type { DevicePort, LinkMode, Rack, RackDevice, RackWorkspaceMode } from '../../types/rackWorkbench';
import type { RackVisualizationSnapshot } from '../../types/rackVisualization';
import {
  DEFAULT_UNIT_HEIGHT,
  compactRackDeviceStyle,
  occupiedUnitNumbers,
  rackDeviceStyle
} from '../../utils/rackWorkbench';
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
  workspaceMode: RackWorkspaceMode;
  planningFirstPortId?: number;
  selectedLinkId?: number;
}>(), {
  linkMode: 'all',
  unitHeight: DEFAULT_UNIT_HEIGHT
});

const emit = defineEmits<{
  rackClick: [];
  deviceClick: [device: RackDevice];
  deviceEdit: [device: RackDevice];
  portClick: [port: DevicePort];
  linkEndpointMove: [payload: { link: import('../../types/rackVisualization').PortLink; movingEnd: 'SWITCH' | 'PANEL'; targetPortId: number }];
  linkSelect: [link: import('../../types/rackVisualization').PortLink];
  unitClick: [unit: number];
}>();

const unitHeight = computed(() => {
  const height = Number(props.unitHeight || DEFAULT_UNIT_HEIGHT);
  return Math.max(1, height);
});
const compactLayout = computed(() => props.workspaceMode === 'layout');
const units = computed(() => compactLayout.value
  ? occupiedUnitNumbers(props.rack.devices, props.rack.capacityU)
  : Array.from({ length: props.rack.capacityU }, (_, index) => props.rack.capacityU - index)
);
const rackHeight = computed(() => unitHeight.value * units.value.length);
const rackFrameWidth = computed(() => Math.round(unitHeight.value * 1000 / 120));
const unitLines = computed(() => Array.from({ length: units.value.length + 1 }, (_, index) => index));
const frameRef = ref<HTMLElement>();
const portCenters = ref<Record<string, { x: number; y: number }>>({});
const overlaySize = ref({ width: 1, height: 1 });
const planningTargetType = computed(() => {
  if (!props.planningFirstPortId) return undefined;
  const device = props.rack.devices.find((item) => item.ports.some((port) => Number(port.id) === props.planningFirstPortId));
  if (device?.type === 'switch') return 'patchPanel';
  if (device?.type === 'patchPanel') return 'switch';
  return undefined;
});
let resizeObserver: ResizeObserver | undefined;
let geometryFrame = 0;

watch(frameRef, (frame, previous) => {
  if (previous) resizeObserver?.unobserve(previous);
  if (frame) {
    resizeObserver?.observe(frame);
    nextTick(schedulePortGeometryUpdate);
  }
});

function deviceStyle(device: RackDevice) {
  const rect = compactLayout.value
    ? compactRackDeviceStyle(device, units.value, unitHeight.value)
    : rackDeviceStyle(device, props.rack.capacityU, unitHeight.value);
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

function editDevice(device: RackDevice) {
  if (props.canOperate && props.workspaceMode !== 'planning') emit('deviceEdit', device);
}

watch(
  () => [props.rack, props.selectedDeviceId, props.selectedPortId, props.linkMode, props.workspaceMode, unitHeight.value],
  () => nextTick(schedulePortGeometryUpdate),
  { deep: true }
);

onMounted(() => {
  nextTick(() => {
    resizeObserver = new ResizeObserver(schedulePortGeometryUpdate);
    if (frameRef.value) resizeObserver.observe(frameRef.value);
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
    <div v-if="compactLayout && !units.length" class="rack-occupied-empty">
      当前机柜暂无已上架设备
    </div>
    <div
      v-else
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
        :style="{ top: `${units.indexOf(unit) * unitHeight}px`, height: `${unitHeight}px` }"
      >
        <span class="rack-u-label-badge">{{ unit }}</span>
      </div>

      <div ref="frameRef" class="rack-frame">
        <button
          v-for="unit in units"
          :key="`hit-${unit}`"
          type="button"
          class="rack-unit-hit"
          :class="{ 'is-enabled': canOperate && workspaceMode === 'rack' }"
          :disabled="!canOperate || workspaceMode !== 'rack'"
          :style="{ top: `${units.indexOf(unit) * unitHeight}px`, height: `${unitHeight}px` }"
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
          :can-operate="canOperate && workspaceMode === 'planning'"
          :selected-link-id="selectedLinkId"
          @endpoint-move="emit('linkEndpointMove', $event)"
          @link-select="emit('linkSelect', $event)"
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
          :planning-mode="workspaceMode === 'planning'"
          :planning-target-type="planningTargetType"
          :allow-edit="canOperate && workspaceMode !== 'planning'"
          @device-click="emit('deviceClick', $event)"
          @device-edit="editDevice"
          @port-click="emit('portClick', $event)"
        />
      </div>
    </div>
  </div>
</template>

<style scoped>
.rack-visual-container {
  height: 100%;
  padding-top: 8px;
  overflow: visible;
  background: transparent;
}

.rack-occupied-empty {
  min-height: 180px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: #64748b;
  font-size: 14px;
}

.rack-stage {
  position: relative;
  width: var(--rack-stage-min-width);
  min-width: var(--rack-stage-min-width);
  margin-inline: auto;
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
  background: var(--spp-surface);
  color: var(--spp-text-secondary);
  border: 1px solid var(--spp-border);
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
  cursor: default;
}

.rack-unit-hit.is-enabled {
  cursor: pointer;
}

.rack-unit-hit.is-enabled:hover {
  background: rgba(59, 130, 246, 0.08);
}

.rack-device-position {
  position: absolute;
  z-index: 4;
  left: 0;
  right: 0;
}
</style>
