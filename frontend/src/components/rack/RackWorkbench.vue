<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue';
import type { DevicePort, LinkMode, RackDevice, RackWorkspaceMode } from '../../types/rackWorkbench';
import type { RackVisualizationSnapshot } from '../../types/rackVisualization';
import { UNIT_HEIGHT_PRESETS, type UnitHeightPreset, toRackWorkbenchModel } from '../../utils/rackWorkbench';
import DeviceDetailPanel from './DeviceDetailPanel.vue';
import RackCanvas from './RackCanvas.vue';

const props = defineProps<{
  snapshot: RackVisualizationSnapshot;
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
const unitHeightPreset = ref<UnitHeightPreset>('overview');
const inspectorTab = ref<'object' | 'links'>('object');
const leftPanelRef = ref<HTMLElement>();
const overviewUnitHeight = ref<number>(UNIT_HEIGHT_PRESETS.overview);
const rack = computed(() => toRackWorkbenchModel(props.snapshot, props.roomName));
const selectedDevice = computed(() => rack.value.devices.find((device) => device.id === props.selectedDeviceId));
const selectedPort = computed(() => selectedDevice.value?.ports.find((port) => port.id === props.selectedPortId));
const actualUnitHeight = computed(() => unitHeightPreset.value === 'overview'
  ? overviewUnitHeight.value
  : UNIT_HEIGHT_PRESETS[unitHeightPreset.value]
);
const linkCount = computed(() => props.snapshot.plannedLinks.length);
const hasLinks = computed(() => linkCount.value > 0);
let overviewResizeObserver: ResizeObserver | undefined;

function updateOverviewUnitHeight() {
  const availableHeight = leftPanelRef.value?.clientHeight || 0;
  const capacityU = Math.max(1, Number(props.snapshot.rack.capacityU || 42));
  if (availableHeight > 0) {
    overviewUnitHeight.value = Math.max(12, Math.floor((availableHeight - 12) / capacityU));
  }
}

watch(() => props.workspaceMode, (mode) => {
  if (mode === 'planning') {
    inspectorTab.value = 'links';
    if (unitHeightPreset.value === 'overview') unitHeightPreset.value = 'normal';
  } else if (mode === 'placement') {
    inspectorTab.value = 'object';
    if (unitHeightPreset.value === 'overview') unitHeightPreset.value = 'normal';
  }
});

watch(() => props.snapshot.rack.capacityU, () => nextTick(updateOverviewUnitHeight));

onMounted(() => {
  nextTick(() => {
    updateOverviewUnitHeight();
    if (leftPanelRef.value) {
      overviewResizeObserver = new ResizeObserver(updateOverviewUnitHeight);
      overviewResizeObserver.observe(leftPanelRef.value);
    }
  });
});

onUnmounted(() => overviewResizeObserver?.disconnect());

function changeWorkspaceMode(mode: string | number | boolean | undefined) {
  if (['view', 'placement', 'planning'].includes(String(mode))) {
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
  <div class="rack-workbench-view">
    <div class="rack-view-toolbar">
      <div class="rack-task-modes">
        <span class="toolbar-label">操作模式</span>
        <el-radio-group :model-value="workspaceMode" @change="changeWorkspaceMode">
          <el-radio-button value="view">查看</el-radio-button>
          <el-radio-button v-if="canOperate" value="placement">设备布局</el-radio-button>
          <el-radio-button v-if="canOperate" value="planning">链路规划</el-radio-button>
        </el-radio-group>
      </div>
      <div class="rack-link-visibility">
        <span class="toolbar-label">链路显示</span>
        <el-select v-model="linkMode" :disabled="!hasLinks" class="link-mode-select">
          <el-option label="不显示链路" value="none" />
          <el-option label="选中端口" value="selectedPort" :disabled="!selectedPortId" />
          <el-option label="选中设备" value="selectedDevice" :disabled="!selectedDeviceId" />
          <el-option label="全部链路" value="all" />
        </el-select>
      </div>
      <span v-if="!hasLinks" class="link-mode-hint">当前机柜暂无规划链路</span>
      <span v-else class="link-style-legend"><i class="planned-line" />未选线路弱化，颜色表示联合核验状态</span>
      <div class="unit-height-actions">
        <span class="toolbar-label">视图比例</span>
        <el-radio-group v-model="unitHeightPreset">
          <el-radio-button value="overview">适应高度</el-radio-button>
          <el-radio-button value="normal">标准</el-radio-button>
          <el-radio-button value="large">放大</el-radio-button>
        </el-radio-group>
      </div>
    </div>

    <div class="rack-workbench-body">
      <div ref="leftPanelRef" class="rack-left-panel">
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
      <div class="rack-right-panel">
        <el-tabs v-model="inspectorTab" class="rack-inspector-tabs">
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
    </div>
  </div>
</template>

<style scoped>
.rack-workbench-view {
  display: grid;
  gap: 12px;
}

.rack-view-toolbar {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  align-items: center;
  justify-content: space-between;
}

.rack-task-modes,
.rack-link-visibility {
  display: inline-flex;
  align-items: center;
  gap: 8px;
}

.toolbar-label {
  color: #64748b;
  font-size: 12px;
  white-space: nowrap;
}

.link-mode-select { width: 132px; }

.unit-height-actions {
  display: inline-flex;
  gap: 8px;
  align-items: center;
  color: #64748b;
  font-size: 13px;
}

.link-mode-hint {
  color: #64748b;
  font-size: 13px;
}

.link-style-legend {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  color: #64748b;
  font-size: 12px;
}

.link-style-legend i {
  display: inline-block;
  width: 18px;
  border-top: 2px solid #64748b;
}

.link-style-legend .planned-line {
  border-top-color: #18b7f1;
  border-top-width: 3px;
}

.rack-workbench-body {
  display: grid;
  grid-template-columns: minmax(560px, 2fr) minmax(360px, 1fr);
  gap: 16px;
  height: calc(100vh - 214px);
  overflow: hidden;
}

.rack-inspector-tabs { min-width: 0; }

.rack-left-panel {
  min-width: 560px;
  overflow: auto;
  background: #edf3fb;
  border: 1px solid #e5e7eb;
  border-radius: 8px;
}

.rack-right-panel {
  min-width: 360px;
  max-width: 800px;
  overflow: auto;
  background: #fff;
  border: 1px solid #e5e7eb;
  border-radius: 8px;
  padding: 16px;
}

@media (max-width: 1180px) {
  .rack-workbench-body {
    overflow-x: auto;
  }
}
</style>
