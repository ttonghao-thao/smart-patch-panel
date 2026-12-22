<script setup lang="ts">
import { computed } from 'vue';
import type { RackPort, RfidDisplay } from '../../types/rackVisualization';
import RfidStatus from './RfidStatus.vue';

const props = defineProps<{ ports: RackPort[] }>();
const counts = computed(() => {
  const result: Record<RfidDisplay, number> = {
    CORRECT: 0, ILLEGAL_CONNECT: 0, ILLEGAL_DISCONNECT: 0, IDLE: 0, UNKNOWN: 0
  };
  for (const port of props.ports) {
    if (port.rfid) result[port.rfid.displayStatus]++;
  }
  return result;
});
</script>

<template>
  <span class="rfid-summary">RFID
    <span v-for="(count, state) in counts" :key="state"><RfidStatus :state="state" /> {{ count }}</span>
  </span>
</template>

<style scoped>
.rfid-summary { display: inline-flex; flex-shrink: 0; gap: 4px 12px; align-items: center; }
.rfid-summary > span { white-space: nowrap; }
</style>
