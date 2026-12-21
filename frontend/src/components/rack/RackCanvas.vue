<script setup lang="ts">
import TypeIcon from "../../icons/TypeIcon.vue"
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue';
import type { DevicePort, LinkMode, Rack, RackDevice, RackWorkspaceMode } from '../../types/rackWorkbench';
import type { RackVisualizationSnapshot } from '../../types/rackVisualization';
import { createRackGeometry, DEFAULT_UNIT_HEIGHT, getDeviceRect } from '../../utils/rackGeometry';
import { occupiedUnitNumbers } from '../../utils/rackWorkbench';
import LinkOverlay from './LinkOverlay.vue';
import RackDeviceItem from './RackDeviceItem.vue';
import RackFrame from './RackFrame.vue';

const props = withDefaults(defineProps<{
  face?: 'front' | 'rear';
  rack: Rack;
  snapshot: RackVisualizationSnapshot;
  selectedDeviceId?: string;
  selectedPortId?: string;
  linkMode?: LinkMode;
  unitHeight?: number;
  canOperate?: boolean;
  workspaceMode: RackWorkspaceMode;
  planningFirstPortId?: number;
  remoteTargetType?: 'switch' | 'patchPanel';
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

const compactLayout = computed(() => props.workspaceMode === 'layout');
const capacity = computed(() => props.rack.capacityU);
const occupiedUnits = computed<number[]>((previous) => {
  const units = occupiedUnitNumbers(props.rack.devices, capacity.value);
  return previous?.length === units.length && previous.every((unit, index) => unit === units[index]) ? previous : units;
});
const geometry = computed(() => createRackGeometry(
  capacity.value, props.unitHeight, compactLayout.value ? occupiedUnits.value : undefined
));
const stageStyle = computed(() => ({
  width: `${geometry.value.outerWidth}px`,
  height: `${geometry.value.outerHeight}px`
}));
const frameStyle = computed(() => ({
  left: `${geometry.value.installation.x}px`,
  top: `${geometry.value.installation.y}px`,
  width: `${geometry.value.installation.width}px`,
  height: `${geometry.value.installation.height}px`
}));
const installedDevices = computed(() => props.rack.devices.map((device) => ({
  device, rect: getDeviceRect(geometry.value, device)
})));
const emptyRows = computed(() => {
  if (!(props.canOperate && props.workspaceMode === 'rack')) return [];
  const occupied = new Set(occupiedUnits.value);
  return geometry.value.rows.filter(({ unit }) => !occupied.has(unit));
});
const portLayoutKey = computed(() => JSON.stringify(installedDevices.value.map(({ device, rect }) => [
  device.id, rect.y, rect.height, device.frontImageUrl, device.originalWidth, device.originalHeight,
  device.ports.map(({ id, xRatio, yRatio, widthRatio, heightRatio }) => [id, xRatio, yRatio, widthRatio, heightRatio])
])));
const frameRef = ref<HTMLElement>();
const portCenters = ref<Record<string, { x: number; y: number }>>({});
const overlaySize = ref({ width: 1, height: 1 });
const planningTargetType = computed(() => {
  if (!props.planningFirstPortId) return undefined;
  const device = props.rack.devices.find((item) => item.ports.some((port) => Number(port.id) === props.planningFirstPortId));
  if (device?.type === 'switch') return 'patchPanel';
  if (device?.type === 'patchPanel') return 'switch';
  return props.remoteTargetType;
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

function schedulePortGeometryUpdate() {
  if (!geometryFrame) geometryFrame = requestAnimationFrame(updatePortGeometry);
}

function updatePortGeometry() {
  geometryFrame = 0;
  const frame = frameRef.value;
  if (!frame) {
    portCenters.value = {};
    return;
  }
  const frameRect = frame.getBoundingClientRect();
  const scale = Math.min(1, props.unitHeight / DEFAULT_UNIT_HEIGHT);
  const centers: Record<string, { x: number; y: number }> = {};
  frame.querySelectorAll<HTMLElement>('[data-rack-port-id]').forEach((element) => {
    const portId = element.dataset.rackPortId;
    if (!portId) {
      return;
    }
    const rect = element.getBoundingClientRect();
    centers[portId] = {
      x: (rect.left - frameRect.left + rect.width / 2) / scale,
      y: (rect.top - frameRect.top + rect.height / 2) / scale
    };
  });
  portCenters.value = centers;
  overlaySize.value = {
    width: Math.max(1, frameRect.width / scale),
    height: Math.max(1, frameRect.height / scale)
  };
}

function editDevice(device: RackDevice) {
  if (props.canOperate) emit('deviceEdit', device);
}

watch([geometry, portLayoutKey], schedulePortGeometryUpdate, { flush: 'post' });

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
  <div class="rack-visual-container" :class="{ 'rack-visual-container--dual': !compactLayout }" @click="emit('rackClick')">
    <div v-if="compactLayout && !geometry.rows.length" class="rack-occupied-empty">
      当前机柜暂无已上架设备
    </div>
    <template v-else>
      <div v-if="face !== 'rear'" class="rack-face">
        <h3 v-if="!compactLayout" class="rack-face-label">正面</h3>
        <div class="rack-stage" :style="stageStyle">
          <RackFrame :geometry="geometry" />
          <div ref="frameRef" class="rack-frame" :style="frameStyle">
            <button
              v-for="{ unit, top } in emptyRows"
              :key="unit"
              type="button"
              class="rack-unit-hit"
              :style="{ top: `${top}px`, height: `${geometry.unitHeight}px` }"
              :aria-label="`新增设备到 U${unit}`"
              @click.stop="emit('unitClick', unit)"
            />
            <LinkOverlay
              :snapshot="snapshot"
              :port-centers="portCenters"
              :overlay-size="overlaySize"
              :link-mode="linkMode"
              :can-operate="canOperate"
              :selected-link-id="selectedLinkId"
              @endpoint-move="emit('linkEndpointMove', $event)"
              @link-select="emit('linkSelect', $event)"
            />
            <RackDeviceItem
              v-for="{ device, rect } in installedDevices"
              :key="device.id"
              :style="{ top: `${rect.y}px` }"
              :width="rect.width"
              :height="rect.height"
              fill-mounting-width
              :device="device" :data-rack-device-id="device.id"
              :selected-device-id="selectedDeviceId"
              :selected-port-id="selectedPortId"
              :planning-mode="Boolean(planningFirstPortId)"
              :planning-target-type="planningTargetType"
              :allow-edit="canOperate"
              @image-load="schedulePortGeometryUpdate"
              @device-click="emit('deviceClick', $event)"
              @device-edit="editDevice"
              @port-click="emit('portClick', $event)"
            />
          </div>
        </div>
      </div>
      <div v-if="!compactLayout && face !== 'front'" class="rack-face rack-rear-face" @click.stop>
        <h3 class="rack-face-label">背面</h3>
        <div class="rack-rear-stage" :style="stageStyle">
          <RackFrame :geometry="geometry" />
          <div class="rack-rear-frame" :style="frameStyle">
            <div
              v-for="{ device, rect } in installedDevices"
              :key="device.id"
              class="rack-rear-device"
              :style="{ top: `${rect.y}px`, height: `${rect.height}px` }"
            >
              <img v-if="device.rearImageUrl" :src="device.rearImageUrl" :alt="`${device.deviceId} 背面`" draggable="false" />
              <span v-else><TypeIcon :code="device.typeCode" /> {{ device.deviceId }}</span>
            </div>
          </div>
        </div>
      </div>
    </template>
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
  margin-inline: auto;
}

.rack-visual-container--dual {
  display: flex;
  align-items: flex-start;
  justify-content: center;
  gap: var(--rack-face-gap);
  width: max-content;
  min-width: 100%;
  height: auto;
  min-height: 100%;
  /* Keep room to pan around the pointer even when the pair initially fits. */
  padding:
    calc(var(--rack-canvas-padding) + var(--rack-pan-block))
    calc(var(--rack-canvas-padding) + var(--rack-pan-inline));
}

.rack-face-label {
  height: var(--rack-face-label-height);
  margin: 0;
  color: var(--spp-text-muted);
  font-size: var(--spp-caption-size);
  text-align: center;
}

.rack-rear-stage {
  position: relative;
}

.rack-rear-device {
  position: absolute;
  inset-inline: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  overflow: hidden;
  background: #34363a;
  color: #e5e7eb;
}

.rack-rear-device img {
  display: block;
  width: 100%;
  max-height: 100%;
  object-fit: fill;
}

.rack-frame,
.rack-rear-frame {
  position: absolute;
  overflow: hidden;
}

.rack-unit-hit {
  position: absolute;
  left: 0;
  right: 0;
  z-index: 1;
  padding: 0;
  border: 0;
  background: transparent;
  cursor: pointer;
}

.rack-unit-hit:hover,
.rack-unit-hit:focus-visible {
  background: rgba(59, 130, 246, 0.08);
}
</style>
