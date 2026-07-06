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
}>();

const emit = defineEmits<{
  rackClick: [];
  deviceClick: [device: RackDevice];
  deviceEdit: [device: RackDevice];
  portClick: [port: DevicePort];
  unitClick: [unit: number];
}>();

const linkMode = ref<LinkMode>('selectedPort');
const unitHeightPreset = ref<UnitHeightPreset>('normal');
const rack = computed(() => toRackWorkbenchModel(props.snapshot, props.roomName));
const selectedDevice = computed(() => rack.value.devices.find((device) => device.id === props.selectedDeviceId));
const selectedPort = computed(() => selectedDevice.value?.ports.find((port) => port.id === props.selectedPortId));
const actualUnitHeight = computed(() => UNIT_HEIGHT_PRESETS[unitHeightPreset.value]);
</script>

<template>
  <div class="rack-workbench-view">
    <div class="rack-view-toolbar">
      <el-radio-group v-model="linkMode">
        <el-radio-button value="none">不显示链路</el-radio-button>
        <el-radio-button value="selectedPort">选中端口</el-radio-button>
        <el-radio-button value="selectedDevice">选中设备</el-radio-button>
        <el-radio-button value="all">全部链路</el-radio-button>
      </el-radio-group>
      <div class="unit-height-actions">
        <el-radio-group v-model="unitHeightPreset">
          <el-radio-button value="compact">紧凑</el-radio-button>
          <el-radio-button value="normal">标准</el-radio-button>
          <el-radio-button value="large">放大</el-radio-button>
        </el-radio-group>
        <span>1U {{ Math.round(actualUnitHeight) }}px</span>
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
          @rack-click="emit('rackClick')"
          @device-click="emit('deviceClick', $event)"
          @device-edit="emit('deviceEdit', $event)"
          @port-click="emit('portClick', $event)"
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
