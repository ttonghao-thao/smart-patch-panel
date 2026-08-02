<script setup lang="ts">
import { computed } from 'vue';
import type { LinkMode, Rack } from '../../types/rackWorkbench';
import type { RackVisualizationSnapshot, PortLink } from '../../types/rackVisualization';
import { linkVisibleForMode, toRackLinks } from '../../utils/rackWorkbench';
import { PORT_STATUS_COLOR } from './panelUtils';

const props = defineProps<{
  rack: Rack;
  snapshot: RackVisualizationSnapshot;
  portCenters: Record<string, { x: number; y: number }>;
  overlaySize: { width: number; height: number };
  unitHeight: number;
  linkMode: LinkMode;
  selectedPortId?: string;
  selectedDeviceId?: string;
}>();

const paths = computed(() => toRackLinks(props.snapshot)
  .filter((link) => linkVisibleForMode(link.raw, props.linkMode, props.selectedPortId, props.selectedDeviceId, props.snapshot))
  .map((link) => {
    const from = portPoint(link.raw, 'a');
    const to = portPoint(link.raw, 'b');
    if (!from || !to) {
      return undefined;
    }
    const controlX = Math.max(from.x, to.x, props.overlaySize.width - 44);
    return {
      id: link.id,
      status: link.status,
      label: `${link.raw.device_a_id || link.raw.switch_device_id || ''} ${link.raw.port_a_name || link.raw.switch_port_name || link.raw.port_a_id} → ${link.raw.device_b_id || link.raw.panel_device_id || ''} ${link.raw.port_b_name || link.raw.panel_port_name || link.raw.port_b_id}`,
      d: `M ${from.x} ${from.y} C ${controlX} ${from.y}, ${controlX} ${to.y}, ${to.x} ${to.y}`
    };
  })
  .filter((path): path is { id: string; status: keyof typeof PORT_STATUS_COLOR; label: string; d: string } => Boolean(path)));

function portPoint(link: PortLink, side: 'a' | 'b') {
  const portId = String(side === 'a' ? link.port_a_id : link.port_b_id);
  return props.portCenters[portId];
}
</script>

<template>
  <svg class="link-overlay" :viewBox="`0 0 ${overlaySize.width} ${overlaySize.height}`" preserveAspectRatio="none">
    <path
      v-for="path in paths"
      :key="path.id"
      :d="path.d"
      fill="none"
      :stroke="PORT_STATUS_COLOR[path.status]"
      :stroke-width="path.status === 'error' ? 3 : 2"
      :stroke-dasharray="path.status === 'unknown' ? '8 6' : undefined"
      class="link-path"
    >
      <title>{{ path.label }}</title>
    </path>
  </svg>
</template>

<style scoped>
.link-overlay {
  position: absolute;
  inset: 0;
  z-index: 3;
  width: 100%;
  height: 100%;
  pointer-events: none;
}

.link-path {
  opacity: 0.82;
  filter: drop-shadow(0 1px 2px rgba(15, 23, 42, 0.2));
}
</style>
