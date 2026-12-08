<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue';
import type { DevicePort, LinkMode, RackDevice, RackWorkspaceMode } from '../../types/rackWorkbench';
import type { RackVisualizationSnapshot } from '../../types/rackVisualization';
import { fittedRackUnitHeight, UNIT_HEIGHT_PRESETS, type UnitHeightPreset } from '../../utils/rackGeometry';
import { toRackWorkbenchModel } from '../../utils/rackWorkbench';
import WorkbenchLayout from '../WorkbenchLayout.vue';
import DeviceDetailPanel from './DeviceDetailPanel.vue';
import RackCanvas from './RackCanvas.vue';

const props = defineProps<{
  snapshot?: RackVisualizationSnapshot;
  loading?: boolean;
  layoutView?: string;
  roomName?: string;
  selectedDeviceId?: string;
  selectedPortId?: string;
  canOperate?: boolean;
  workspaceMode: RackWorkspaceMode;
  planningFirstPortId?: number;
  selectedLinkId?: number;
}>();

const emit = defineEmits<{
  rackClick: [];
  deviceClick: [device: RackDevice];
  deviceEdit: [device: RackDevice];
  portClick: [port: DevicePort];
  linkEndpointMove: [payload: { link: import('../../types/rackVisualization').PortLink; movingEnd: 'SWITCH' | 'PANEL'; targetPortId: number }];
  linkSelect: [link: import('../../types/rackVisualization').PortLink];
  workspaceModeChange: [mode: RackWorkspaceMode];
  unitClick: [unit: number];
}>();

const linkMode = ref<LinkMode>('all');
const FACE_GAP = 12;
const FACE_LABEL_HEIGHT = 26;
const CANVAS_PADDING = 8;
const layoutPreset = ref<UnitHeightPreset>('normal');
const rackZoom = ref<{ unitHeight: number; wheel?: boolean }>();
const panning = ref(false);
let panStart: { pointerId: number; x: number; y: number; left: number; top: number } | undefined;
let suppressPanClick = false;
const inspectorTab = ref<'object' | 'links'>('object');
const canvas = ref<HTMLElement>();
const canvasSize = ref({ width: 0, height: 0 });
const rack = computed(() => props.snapshot ? toRackWorkbenchModel(props.snapshot, props.roomName) : undefined);
const selectedDevice = computed(() => rack.value?.devices.find((device) => device.id === props.selectedDeviceId));
const selectedPort = computed(() => selectedDevice.value?.ports.find((port) => port.id === props.selectedPortId));
const fitUnitHeight = computed(() => {
  const { width, height } = canvasSize.value;
  return rack.value && width > 0 && height > 0
    ? fittedRackUnitHeight(
      rack.value.capacityU,
      (width - FACE_GAP - 2 * CANVAS_PADDING) / 2,
      height - FACE_LABEL_HEIGHT - 2 * CANVAS_PADDING
    )
    : UNIT_HEIGHT_PRESETS.normal;
});
const actualUnitHeight = computed(() => props.workspaceMode === 'layout'
  ? UNIT_HEIGHT_PRESETS[layoutPreset.value]
  : Math.max(fitUnitHeight.value, rackZoom.value?.unitHeight ?? fitUnitHeight.value));
const unitHeightPreset = computed(() => {
  if (props.workspaceMode === 'layout') return layoutPreset.value;
  if (actualUnitHeight.value === fitUnitHeight.value) return 'fit';
  if (actualUnitHeight.value === UNIT_HEIGHT_PRESETS.normal) return 'normal';
  if (actualUnitHeight.value === UNIT_HEIGHT_PRESETS.large) return 'large';
  return undefined;
});
const linkCount = computed(() => props.snapshot?.plannedLinks.length ?? 0);
const hasLinks = computed(() => linkCount.value > 0);

watch(() => props.workspaceMode, () => {
  rackZoom.value = undefined;
  inspectorTab.value = 'object';
  if (canvas.value) canvas.value.scrollTo(0, 0);
});

function changeUnitHeightPreset(preset: string | number | boolean | undefined) {
  if (preset === 'fit') {
    rackZoom.value = undefined;
    canvas.value?.scrollTo(0, 0);
  } else if (preset === 'normal' || preset === 'large') {
    if (props.workspaceMode === 'layout') layoutPreset.value = preset;
    else rackZoom.value = { unitHeight: UNIT_HEIGHT_PRESETS[preset] };
  }
}

async function zoomRack(event: WheelEvent) {
  const viewport = canvas.value;
  if (!viewport || props.workspaceMode !== 'rack' || !event.deltaY) return;
  const front = viewport.querySelector<HTMLElement>('.rack-stage');
  const rear = viewport.querySelector<HTMLElement>('.rack-rear-stage');
  if (!front || !rear) return;
  event.preventDefault();
  const frontRect = front.getBoundingClientRect();
  const rearRect = rear.getBoundingClientRect();
  const isRear = event.clientX >= (frontRect.right + rearRect.left) / 2;
  const stage = isRear ? rear : front;
  const rect = isRear ? rearRect : frontRect;
  const x = (event.clientX - rect.left) / rect.width;
  const y = (event.clientY - rect.top) / rect.height;
  const delta = event.deltaY * (event.deltaMode === 1 ? 16 : event.deltaMode === 2 ? viewport.clientHeight : 1);
  const nextHeight = Math.min(UNIT_HEIGHT_PRESETS.large, Math.max(
    fitUnitHeight.value, actualUnitHeight.value * Math.exp(-delta * 0.002)
  ));
  if (nextHeight === actualUnitHeight.value) return;
  rackZoom.value = nextHeight === fitUnitHeight.value ? undefined : { unitHeight: nextHeight, wheel: true };
  await nextTick();
  const nextRect = stage.getBoundingClientRect();
  viewport.scrollBy(nextRect.left + x * nextRect.width - event.clientX, nextRect.top + y * nextRect.height - event.clientY);
}

function startPan(event: PointerEvent) {
  suppressPanClick = false;
  const viewport = canvas.value;
  if (!viewport || props.workspaceMode !== 'rack' || (event.button !== 0 && event.button !== 1)) return;
  if (viewport.scrollWidth <= viewport.clientWidth && viewport.scrollHeight <= viewport.clientHeight) return;
  const target = event.target as Element;
  const control = target.closest('button, [role="button"], .link-path, .link-halo, .drag-handle');
  if (event.button === 0 && control && !control.classList.contains('rack-unit-hit')) return;
  if (event.button === 1) event.preventDefault();
  panStart = { pointerId: event.pointerId, x: event.clientX, y: event.clientY, left: viewport.scrollLeft, top: viewport.scrollTop };
}

function movePan(event: PointerEvent) {
  const viewport = canvas.value;
  if (!viewport || panStart?.pointerId !== event.pointerId) return;
  const dx = event.clientX - panStart.x;
  const dy = event.clientY - panStart.y;
  if (!panning.value && Math.hypot(dx, dy) < 4) return;
  if (!panning.value) {
    viewport.setPointerCapture(event.pointerId);
    panning.value = true;
    suppressPanClick = true;
  }
  viewport.scrollTo(panStart.left - dx, panStart.top - dy);
}

function endPan(event: PointerEvent) {
  if (panStart?.pointerId !== event.pointerId) return;
  panStart = undefined;
  panning.value = false;
}

function preventPanClick(event: MouseEvent) {
  if (!suppressPanClick || !event.detail) return;
  suppressPanClick = false;
  event.stopPropagation();
  event.preventDefault();
}

watch(canvas, (element, _, onCleanup) => {
  if (!element) return;
  const updateSize = () => { canvasSize.value = { width: element.clientWidth, height: element.clientHeight }; };
  const observer = new ResizeObserver(updateSize);
  observer.observe(element);
  updateSize();
  onCleanup(() => observer.disconnect());
});

function changeWorkspaceMode(mode: string | number | boolean | undefined) {
  if (mode === 'layout' || mode === 'rack') emit('workspaceModeChange', mode);
}

function selectPort(port: DevicePort) {
  inspectorTab.value = 'object';
  emit('portClick', port);
}

function selectLink(link: import('../../types/rackVisualization').PortLink) {
  inspectorTab.value = 'links';
  emit('linkSelect', link);
}
</script>

<template>
  <WorkbenchLayout
    :view="layoutView || 'racks'"
    :navigation-width="218"
    :inspector-width="302"
    :inspector-available="Boolean(snapshot)"
  >
    <template #navigation><slot name="navigation" /></template>
    <template #tools>
      <div v-if="snapshot" class="rack-view-toolbar ui-action-row">
        <div class="rack-task-modes">
          <span class="toolbar-label">操作模式</span>
          <el-radio-group :model-value="workspaceMode" @change="changeWorkspaceMode">
            <el-radio-button value="layout">设备布局</el-radio-button>
            <el-radio-button value="rack">显示机柜</el-radio-button>
          </el-radio-group>
        </div>
        <div class="rack-link-visibility">
          <span class="toolbar-label">链路显示</span>
          <el-select v-if="hasLinks" v-model="linkMode" class="link-mode-select">
            <el-option label="不显示链路" value="none" />
            <el-option label="全部链路" value="all" />
          </el-select>
          <span v-else class="toolbar-label">当前机柜暂无规划链路</span>
        </div>
        <div class="unit-height-actions">
          <span class="toolbar-label">视图比例</span>
          <el-radio-group :model-value="unitHeightPreset" @change="changeUnitHeightPreset">
            <el-radio-button v-if="workspaceMode === 'rack'" value="fit">全柜</el-radio-button>
            <el-radio-button value="normal">标准</el-radio-button>
            <el-radio-button value="large">放大</el-radio-button>
          </el-radio-group>
        </div>
      </div>
    </template>

    <div v-loading="loading" class="rack-canvas-pane">
      <slot name="status" />
      <div
        v-if="rack && snapshot"
        ref="canvas"
        class="rack-left-panel"
        :class="{ 'rack-left-panel--panning': panning }"
        :style="{
          '--rack-face-gap': `${FACE_GAP}px`,
          '--rack-face-label-height': `${FACE_LABEL_HEIGHT}px`,
          '--rack-canvas-padding': `${CANVAS_PADDING}px`,
          '--rack-pan-inline': `${rackZoom?.wheel ? canvasSize.width / 2 : 0}px`,
          '--rack-pan-block': `${rackZoom?.wheel ? canvasSize.height / 2 : 0}px`
        }"
        data-scroll-region="rack-canvas"
        @wheel="zoomRack"
        @pointerdown="startPan"
        @pointermove="movePan"
        @pointerup="endPan"
        @pointercancel="endPan"
        @lostpointercapture="endPan"
        @pointerleave="(event) => { if (!panning) endPan(event); }"
        @click.capture="preventPanClick"
      >
        <RackCanvas
          :rack="rack"
          :snapshot="snapshot"
          :selected-device-id="selectedDeviceId"
          :selected-port-id="selectedPortId"
          :link-mode="linkMode"
          :unit-height="actualUnitHeight"
          :can-operate="canOperate"
          :workspace-mode="workspaceMode"
          :planning-first-port-id="planningFirstPortId"
          :selected-link-id="selectedLinkId"
          @rack-click="emit('rackClick')"
          @device-click="emit('deviceClick', $event)"
          @device-edit="emit('deviceEdit', $event)"
          @port-click="selectPort"
          @link-select="selectLink"
          @link-endpoint-move="emit('linkEndpointMove', $event)"
          @unit-click="emit('unitClick', $event)"
        />
      </div>
      <slot v-else name="empty" />
    </div>

    <template #inspector>
      <div v-if="rack && snapshot" class="rack-right-panel">
        <el-tabs v-model="inspectorTab" class="rack-inspector-tabs" stretch>
          <el-tab-pane label="当前对象" name="object">
            <DeviceDetailPanel
              :rack="rack"
              :snapshot="snapshot"
              :selected-device="selectedDevice"
              :selected-port="selectedPort"
              @port-click="selectPort"
            >
              <template #device-actions><slot name="device-actions"></slot></template>
              <template #link-actions><slot name="link-actions"></slot></template>
            </DeviceDetailPanel>
          </el-tab-pane>
          <el-tab-pane :label="`链路台账 ${linkCount}`" name="links">
            <slot name="planned-links"></slot>
          </el-tab-pane>
        </el-tabs>
      </div>
    </template>
  </WorkbenchLayout>
</template>

<style scoped>
.rack-view-toolbar {
  gap: 6px 12px;
}

.rack-task-modes,
.rack-link-visibility,
.unit-height-actions {
  display: inline-flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
}

.toolbar-label {
  color: var(--spp-text-muted);
  font-size: var(--spp-caption-size);
  white-space: nowrap;
}

.link-mode-select {
  width: 118px;
}

.rack-canvas-pane {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 264px;
}

.rack-left-panel {
  flex: 1;
  min-height: 0;
  overflow: auto;
  overflow-anchor: none;
  background: var(--spp-canvas);
}

.rack-left-panel--panning {
  cursor: grabbing;
  user-select: none;
}

.rack-right-panel {
  min-width: 0;
  padding: 0 10px 12px;
}

.rack-inspector-tabs {
  min-width: 0;
}
</style>
