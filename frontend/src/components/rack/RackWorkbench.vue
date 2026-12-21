<script setup lang="ts">
import { useRackViewport, zoomAt } from '../../composables/useRackViewport';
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
const FACE_GAP = 60;
const FACE_LABEL_HEIGHT = 26;
const CANVAS_PADDING = 8;
const layoutPreset = ref<UnitHeightPreset>('normal');
const rackZoom = ref<{ unitHeight: number; wheel?: boolean }>();
const face = ref<'front' | 'rear' | 'both'>('both');
const canvas = ref<HTMLElement>();
const { panning, handlers } = useRackViewport(canvas, () => props.workspaceMode === 'rack');
const canvasSize = ref({ width: 0, height: 0 });
const rack = computed(() => props.snapshot ? toRackWorkbenchModel(props.snapshot, props.roomName) : undefined);
const selectedDevice = computed(() => rack.value?.devices.find((device) => device.id === props.selectedDeviceId));
const selectedPort = computed(() => selectedDevice.value?.ports.find((port) => port.id === props.selectedPortId));
const fitUnitHeight = computed(() => {
  const { width, height } = canvasSize.value;
  return rack.value && width > 0 && height > 0
    ? fittedRackUnitHeight(
      rack.value.capacityU,
      (width - 2 * CANVAS_PADDING - (face.value === 'both' ? FACE_GAP : 0)) / (face.value === 'both' ? 2 : 1),
      height - FACE_LABEL_HEIGHT - 2 * CANVAS_PADDING
    )
    : UNIT_HEIGHT_PRESETS.normal;
});
const actualUnitHeight = computed(() => props.workspaceMode === 'layout'
  ? UNIT_HEIGHT_PRESETS[layoutPreset.value]
  : (rackZoom.value?.unitHeight ?? fitUnitHeight.value));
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
  const stage = front && rear
    ? (event.clientX >= (front.getBoundingClientRect().right + rear.getBoundingClientRect().left) / 2 ? rear : front)
    : front || rear;
  if (stage) await zoomAt(event, viewport, stage, actualUnitHeight.value, fitUnitHeight.value,
    UNIT_HEIGHT_PRESETS.large, unitHeight => {
      rackZoom.value = unitHeight === fitUnitHeight.value ? undefined : { unitHeight, wheel: true };
    });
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

async function locatePort(id: number) {
  if (face.value === 'rear') face.value = 'front';
  await nextTick();
  canvas.value?.querySelector(`[data-rack-port-id="${id}"]`)?.scrollIntoView({ block: 'nearest', inline: 'nearest' });
}
defineExpose({ locatePort });

function selectPort(port: DevicePort) {
  emit('portClick', port);
}

function selectLink(link: import('../../types/rackVisualization').PortLink) {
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
        <el-radio-group v-if="workspaceMode === 'rack'" v-model="face" size="small">
          <el-radio-button value="front">正面</el-radio-button>
          <el-radio-button value="rear">背面</el-radio-button>
          <el-radio-button value="both">双面</el-radio-button>
        </el-radio-group>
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
        v-on="handlers"
      >
        <RackCanvas
          :face="workspaceMode === 'rack' && face !== 'both' ? face : undefined"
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
        <h3>当前对象</h3>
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
      </div>
    </template>
  </WorkbenchLayout>
  <section v-if="snapshot && $slots['planned-links']" class="rack-ledger" aria-label="链路台账">
    <slot name="planned-links" />
  </section>
</template>

<style scoped>
.rack-view-toolbar {
  gap: 6px 10px;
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


@media (max-width: 1600px) {
  .toolbar-label { display: none; }
  .rack-view-toolbar :deep(.el-radio-button__inner) { padding-inline: 8px; }
}
</style>
