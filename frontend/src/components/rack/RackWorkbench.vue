<script setup lang="ts">
import { computed, ref } from 'vue';
import type { DevicePort, LinkMode, RackDevice } from '../../types/rackWorkbench';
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
}>();

const emit = defineEmits<{
  rackClick: [];
  deviceClick: [device: RackDevice];
  deviceEdit: [device: RackDevice];
  portClick: [port: DevicePort];
  linkEndpointMove: [payload: { link: import('../../types/rackVisualization').PortLink; movingEnd: 'SWITCH' | 'PANEL'; targetPortId: number }];
  unitClick: [unit: number];
}>();

const linkMode = ref<LinkMode>('all');
const unitHeightPreset = ref<UnitHeightPreset>('normal');
const rack = computed(() => toRackWorkbenchModel(props.snapshot, props.roomName));
const selectedDevice = computed(() => rack.value.devices.find((device) => device.id === props.selectedDeviceId));
const selectedPort = computed(() => selectedDevice.value?.ports.find((port) => port.id === props.selectedPortId));
const actualUnitHeight = computed(() => UNIT_HEIGHT_PRESETS[unitHeightPreset.value]);
const linkCount = computed(() => props.snapshot.plannedLinks.length + props.snapshot.actualLinks.length);
const hasLinks = computed(() => linkCount.value > 0);
</script>

<template>
  <div class="rack-workbench-view">
    <div class="rack-view-toolbar">
      <el-radio-group v-model="linkMode" :disabled="!hasLinks">
        <el-radio-button value="none">不显示链路</el-radio-button>
        <el-radio-button value="selectedPort" :disabled="!selectedPortId">选中端口</el-radio-button>
        <el-radio-button value="selectedDevice" :disabled="!selectedDeviceId">选中设备</el-radio-button>
        <el-radio-button value="all">全部链路</el-radio-button>
      </el-radio-group>
      <span v-if="!hasLinks" class="link-mode-hint">当前机柜暂无规划链路和实际链路</span>
      <span v-else-if="linkMode === 'selectedPort' && !selectedPortId" class="link-mode-hint">请先选择端口</span>
      <span v-else-if="linkMode === 'selectedDevice' && !selectedDeviceId" class="link-mode-hint">请先选择设备</span>
      <span v-else class="link-style-legend"><i class="planned-line" />规划蓝线 <i class="actual-line" />实际链路</span>
      <div class="unit-height-actions">
        <el-radio-group v-model="unitHeightPreset">
          <el-radio-button value="normal">标准</el-radio-button>
          <el-radio-button value="large">放大</el-radio-button>
        </el-radio-group>
      </div>
    </div>

    <div class="rack-workbench-body">
      <div class="rack-left-panel">
        <RackCanvas
          :rack="rack"
          :snapshot="snapshot"
          :selected-device-id="selectedDeviceId"
          :selected-port-id="selectedPortId"
          :link-mode="linkMode"
          :unit-height="actualUnitHeight"
          :can-operate="canOperate"
          @rack-click="emit('rackClick')"
          @device-click="emit('deviceClick', $event)"
          @device-edit="emit('deviceEdit', $event)"
          @port-click="emit('portClick', $event)"
          @link-endpoint-move="emit('linkEndpointMove', $event)"
          @unit-click="emit('unitClick', $event)"
        />
      </div>
      <div class="rack-right-panel">
        <DeviceDetailPanel
          :rack="rack"
          :snapshot="snapshot"
          :selected-device="selectedDevice"
          :selected-port="selectedPort"
          @port-click="emit('portClick', $event)"
        >
          <template #device-actions>
            <slot name="device-actions"></slot>
          </template>
          <template #link-actions>
            <slot name="link-actions"></slot>
          </template>
          <template #planned-links>
            <slot name="planned-links"></slot>
          </template>
        </DeviceDetailPanel>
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
  height: calc(100vh - 260px);
  overflow: hidden;
}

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
