<script setup lang="ts">
import { portStateMeta } from '../../utils/portOverview';
import { mapPortStatus } from '../../utils/rackWorkbench';
import { PORT_STATUS_COLOR } from './panelUtils';

defineProps<{ state?: string }>();
</script>

<template>
  <span v-if="state === 'NOT_APPLICABLE'">不适用</span>
  <span v-else class="rfid-status">
    <i v-if="state !== 'PENDING'" class="port-dot" :style="{ background: PORT_STATUS_COLOR[mapPortStatus(state || 'UNKNOWN')] }"></i>
    {{ portStateMeta(state).label }}
  </span>
</template>

<style scoped>
.rfid-status { display: inline-flex; align-items: center; gap: 5px; }
</style>
