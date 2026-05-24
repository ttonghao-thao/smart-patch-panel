<script setup lang="ts">
import { computed } from 'vue';

interface RackDevice {
  id: number;
  name: string;
  deviceType?: string;
  startU: number;
  uHeight: number;
  status?: string;
}

const props = defineProps<{
  capacity?: number;
  devices: RackDevice[];
}>();

const capacity = computed(() => props.capacity || 42);
const units = computed(() => Array.from({ length: capacity.value }, (_, index) => capacity.value - index));

function gridRow(device: RackDevice) {
  const height = device.uHeight || 1;
  const topUnit = (device.startU || 1) + height - 1;
  const start = capacity.value - topUnit + 1;
  return `${Math.max(1, start)} / span ${height}`;
}
</script>

<template>
  <div class="rack-view" :style="{ '--rack-rows': capacity }">
    <template v-for="(unit, index) in units" :key="unit">
      <div class="rack-unit-label" :style="{ gridRow: index + 1 }">U{{ unit }}</div>
      <div class="rack-unit-slot" :style="{ gridRow: index + 1 }"></div>
    </template>
    <div
      v-for="device in devices"
      :key="device.id"
      class="rack-device"
      :style="{ gridRow: gridRow(device) }"
    >
      <strong>{{ device.name }}</strong>
      <span>{{ device.deviceType || 'Device' }} · {{ device.uHeight || 1 }}U</span>
    </div>
  </div>
</template>
