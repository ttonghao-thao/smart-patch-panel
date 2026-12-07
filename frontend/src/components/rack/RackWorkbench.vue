<script setup lang="ts">
import { computed, ref, watch } from 'vue';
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
const unitHeightPreset = ref<UnitHeightPreset | 'fit'>(props.workspaceMode === 'rack' ? 'fit' : 'normal');
const inspectorTab = ref<'object' | 'links'>('object');
const canvas = ref<HTMLElement>();
const canvasSize = ref({ width: 0, height: 0 });
const rack = computed(() => props.snapshot ? toRackWorkbenchModel(props.snapshot, props.roomName) : undefined);
const selectedDevice = computed(() => rack.value?.devices.find((device) => device.id === props.selectedDeviceId));
const selectedPort = computed(() => selectedDevice.value?.ports.find((port) => port.id === props.selectedPortId));
const actualUnitHeight = computed(() => {
  if (unitHeightPreset.value !== 'fit') return UNIT_HEIGHT_PRESETS[unitHeightPreset.value];
  const { width, height } = canvasSize.value;
  return rack.value && width > 0 && height > 16
    ? fittedRackUnitHeight(rack.value.capacityU, width, height - 16)
    : UNIT_HEIGHT_PRESETS.normal;
});
const linkCount = computed(() => props.snapshot?.plannedLinks.length ?? 0);
const hasLinks = computed(() => linkCount.value > 0);

watch(() => props.workspaceMode, (mode) => {
  if (mode === 'rack') unitHeightPreset.value = 'fit';
  else if (unitHeightPreset.value === 'fit') unitHeightPreset.value = 'normal';
  if (mode === 'planning') {
    inspectorTab.value = 'links';
  } else {
    inspectorTab.value = 'object';
  }
});

watch(canvas, (element, _, onCleanup) => {
  if (!element) return;
  const updateSize = () => { canvasSize.value = { width: element.clientWidth, height: element.clientHeight }; };
  const observer = new ResizeObserver(updateSize);
  observer.observe(element);
  updateSize();
  onCleanup(() => observer.disconnect());
});

function changeWorkspaceMode(mode: string | number | boolean | undefined) {
  if (['layout', 'rack', 'planning'].includes(String(mode))) {
    emit('workspaceModeChange', String(mode) as RackWorkspaceMode);
  }
}

function selectPort(port: DevicePort) {
  if (props.workspaceMode !== 'planning') inspectorTab.value = 'object';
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
    :inspector-width="workspaceMode === 'planning' ? 408 : 302"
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
            <el-radio-button v-if="canOperate" value="planning">链路规划</el-radio-button>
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
          <el-radio-group v-model="unitHeightPreset">
            <el-radio-button v-if="workspaceMode === 'rack'" value="fit">全柜</el-radio-button>
            <el-radio-button value="normal">标准</el-radio-button>
            <el-radio-button value="large">放大</el-radio-button>
          </el-radio-group>
        </div>
      </div>
    </template>

    <div v-loading="loading" class="rack-canvas-pane">
      <slot name="status" />
      <div v-if="rack && snapshot" ref="canvas" class="rack-left-panel" data-scroll-region="rack-canvas">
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
  background: var(--spp-canvas);
}

.rack-right-panel {
  min-width: 0;
  padding: 0 10px 12px;
}

.rack-inspector-tabs {
  min-width: 0;
}
</style>
