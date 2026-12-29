<script setup lang="ts">
import { isPassivePanelType } from '../../utils/panelModel';
import { computed, onMounted, onUnmounted, ref, useId } from 'vue';
import type { LinkMode } from '../../types/rackWorkbench';
import type { RackVisualizationSnapshot, PortLink } from '../../types/rackVisualization';
import { linkVisibleForMode, toRackLinks } from '../../utils/rackWorkbench';
import { PORT_STATUS_COLOR } from './panelUtils';

const PLANNED_LINK_COLOR = '#3b82f6';

const props = withDefaults(defineProps<{
  snapshot: RackVisualizationSnapshot;
  portCenters: Record<string, { x: number; y: number }>;
  overlaySize: { width: number; height: number };
  linkMode: LinkMode;
  canOperate?: boolean;
  selectedLinkId?: number;
}>(), { canOperate: false });

const emit = defineEmits<{
  endpointMove: [payload: { link: PortLink; movingEnd: 'SWITCH' | 'PANEL'; targetPortId: number }];
  linkSelect: [link: PortLink];
}>();

// Leave the centre of each port clickable through both the cable and its halo.
const portClip = useId();
const cableArea = computed(() => {
  const { width, height } = props.overlaySize;
  return `M0 0H${width}V${height}H0Z` + Object.values(props.portCenters)
    .map(({x,y}) => `M${x-6} ${y-6}h12v12h-12Z`).join('');
});
const svgRef = ref<SVGSVGElement>();
const selectedPlannedLinkId = computed(() => props.selectedLinkId);
const dragState = ref<{
  link: PortLink;
  movingEnd: 'SWITCH' | 'PANEL';
  fixed: { x: number; y: number };
  pointer: { x: number; y: number };
  targetPortId?: number;
}>();

const visibleLinks = computed(() => toRackLinks(props.snapshot)
  .filter((link) => linkVisibleForMode(link.raw, props.linkMode))
  .sort((a, b) => Number(a.kind === 'planned') - Number(b.kind === 'planned')));

const paths = computed(() => visibleLinks.value
  .map((link, index) => {
    const from = portPoint(link.raw, 'a');
    const to = portPoint(link.raw, 'b');
    if (!from || !to) return undefined;
    return {
      id: link.id,
      kind: link.kind,
      status: link.status,
      raw: link.raw,
      from,
      to,
      label: linkLabel(link.raw, link.kind),
      d: cablePath(from, to, index)
    };
  })
  .filter((path): path is NonNullable<typeof path> => Boolean(path)));

const selectedPath = computed(() => paths.value.find((path) =>
  path.kind === 'planned' && Number(path.raw.id) === selectedPlannedLinkId.value
));

const unresolvedLinkCount = computed(() => visibleLinks.value
  .filter((link) => !portPoint(link.raw, 'a') || !portPoint(link.raw, 'b')).length);

function portPoint(link: PortLink, side: 'a' | 'b') {
  return props.portCenters[String(side === 'a' ? link.port_a_id : link.port_b_id)];
}

function cablePath(from: { x: number; y: number }, to: { x: number; y: number }, index: number) {
  const direction = to.y >= from.y ? 1 : -1;
  const vertical = Math.max(24, Math.min(86, Math.abs(to.y - from.y) * 0.45));
  const laneOffset = ((index % 5) - 2) * 10;
  return `M ${from.x} ${from.y} C ${from.x + laneOffset} ${from.y + direction * vertical}, ${to.x + laneOffset} ${to.y - direction * vertical}, ${to.x} ${to.y}`;
}

function linkLabel(link: PortLink, _kind: 'planned') {
  const source = link.source === 'STATIC' ? '静态导入规划（只读）' : '手动规划';
  const info = link.info_point_code ? ` · 信息点 ${link.info_point_code}` : ' · 未补充信息点';
  return `${source}：${link.device_a_id || link.switch_device_id || ''} ${link.port_a_name || link.switch_port_name || link.port_a_id} → ${link.device_b_id || link.panel_device_id || ''} ${link.port_b_name || link.panel_port_name || link.port_b_id}${info} · ${link.verification_reason_code || 'AWAITING_EVIDENCE'}`;
}

function selectPath(path: NonNullable<typeof paths.value[number]>) {
  if (path.kind !== 'planned') return;
  emit('linkSelect', path.raw);
}

function beginDrag(event: PointerEvent, link: PortLink, movingEnd: 'SWITCH' | 'PANEL') {
  if (!props.canOperate || link.source !== 'MANUAL') return;
  event.preventDefault();
  event.stopPropagation();
  const from = portPoint(link, 'a');
  const to = portPoint(link, 'b');
  if (!from || !to) return;
  const movingPoint = movingEnd === 'SWITCH' ? from : to;
  dragState.value = {
    link,
    movingEnd,
    fixed: movingEnd === 'SWITCH' ? to : from,
    pointer: movingPoint
  };
}

function onPointerMove(event: PointerEvent) {
  if (!dragState.value) return;
  const pointer = localPoint(event);
  if (!pointer) return;
  dragState.value.pointer = pointer;
  dragState.value.targetPortId = nearestValidPort(pointer, dragState.value.link, dragState.value.movingEnd);
  if (dragState.value.targetPortId) {
    dragState.value.pointer = props.portCenters[String(dragState.value.targetPortId)] || pointer;
  }
}

function onPointerUp() {
  const drag = dragState.value;
  dragState.value = undefined;
  if (!drag?.targetPortId) return;
  const currentPortId = Number(drag.movingEnd === 'SWITCH' ? drag.link.port_a_id : drag.link.port_b_id);
  if (drag.targetPortId === currentPortId) return;
  emit('endpointMove', {
    link: drag.link,
    movingEnd: drag.movingEnd,
    targetPortId: drag.targetPortId
  });
}

function localPoint(event: PointerEvent) {
  const svg = svgRef.value;
  if (!svg) return undefined;
  const rect = svg.getBoundingClientRect();
  return {
    x: (event.clientX - rect.left) * props.overlaySize.width / Math.max(1, rect.width),
    y: (event.clientY - rect.top) * props.overlaySize.height / Math.max(1, rect.height)
  };
}

function nearestValidPort(pointer: { x: number; y: number }, link: PortLink, movingEnd: 'SWITCH' | 'PANEL') {
  const occupied = new Set<number>();
  props.snapshot.plannedLinks.forEach((candidate) => {
    if (Number(candidate.id) === Number(link.id)) return;
    occupied.add(Number(candidate.port_a_id));
    occupied.add(Number(candidate.port_b_id));
  });
  let nearest: { id: number; distance: number } | undefined;
  props.snapshot.deviceDetails.forEach((detail) => {
    const type = String(detail.device.deviceType || '').toUpperCase();
    const correctType = movingEnd === 'SWITCH'
      ? type.includes('SWITCH')
      : (type === 'ELECTRONIC_PATCH_PANEL' || isPassivePanelType(type));
    if (!correctType) return;
    detail.ports.forEach((port) => {
      if (occupied.has(Number(port.id)) || ['INACTIVE', 'DISABLED'].includes(String(port.status || '').toUpperCase())) return;
      const center = props.portCenters[String(port.id)];
      if (!center) return;
      const distance = Math.hypot(pointer.x - center.x, pointer.y - center.y);
      if (distance <= 28 && (!nearest || distance < nearest.distance)) {
        nearest = { id: Number(port.id), distance };
      }
    });
  });
  return nearest?.id;
}

onMounted(() => {
  window.addEventListener('pointermove', onPointerMove);
  window.addEventListener('pointerup', onPointerUp);
});

onUnmounted(() => {
  window.removeEventListener('pointermove', onPointerMove);
  window.removeEventListener('pointerup', onPointerUp);
});
</script>

<template>
  <svg ref="svgRef" class="link-overlay" :viewBox="`0 0 ${overlaySize.width} ${overlaySize.height}`" preserveAspectRatio="none">
    <defs>
      <clipPath :id="portClip"><path clip-rule="evenodd" :d="cableArea" /></clipPath>
    </defs>
    <g :clip-path="`url(#${portClip})`">
      <g
        v-for="path in paths"
        :key="path.id"
        class="link-group"
        :class="{ 'is-muted': selectedLinkId && Number(path.raw.id) !== selectedLinkId }"
      >
        <path
          v-if="path.kind === 'planned'"
          :d="path.d"
          fill="none"
          stroke="rgba(255,255,255,.9)"
          stroke-width="7"
          class="link-halo"
          @click.stop="selectPath(path)"
        />
        <path
          :d="path.d"
          fill="none"
          :stroke="PORT_STATUS_COLOR[path.status]"
          stroke-width="3.5"
          :stroke-dasharray="path.status === 'unknown' || path.status === 'pending' ? '8 6' : undefined"
          class="link-path"
          :class="{
            selectable: path.kind === 'planned',
            editable: canOperate && path.kind === 'planned' && path.raw.source === 'MANUAL',
            selected: path.kind === 'planned' && Number(path.raw.id) === selectedPlannedLinkId
          }"
          @click.stop="selectPath(path)"
        >
          <title>{{ path.label }}</title>
        </path>
        <template v-if="path.kind === 'planned'">
          <circle :cx="path.from.x" :cy="path.from.y" r="4.5" :fill="PORT_STATUS_COLOR[path.status]" class="link-endpoint" />
          <circle :cx="path.to.x" :cy="path.to.y" r="4.5" :fill="PORT_STATUS_COLOR[path.status]" class="link-endpoint" />
        </template>
      </g>
    </g>
    <template v-if="selectedPath && canOperate && selectedPath.raw.source === 'MANUAL'">
      <circle
        :cx="selectedPath.from.x"
        :cy="selectedPath.from.y"
        r="9"
        class="drag-handle"
        @click.stop
        @pointerdown="beginDrag($event, selectedPath.raw, 'SWITCH')"
      />
      <circle
        :cx="selectedPath.to.x"
        :cy="selectedPath.to.y"
        r="9"
        class="drag-handle"
        @click.stop
        @pointerdown="beginDrag($event, selectedPath.raw, 'PANEL')"
      />
    </template>

    <path
      v-if="dragState"
      :d="cablePath(dragState.fixed, dragState.pointer, 0)"
      fill="none"
      :stroke="PLANNED_LINK_COLOR"
      stroke-width="4"
      stroke-dasharray="6 4"
      class="drag-preview"
    />
    <circle
      v-if="dragState?.targetPortId"
      :cx="dragState.pointer.x"
      :cy="dragState.pointer.y"
      r="10"
      class="drag-target"
    />
    <text v-if="unresolvedLinkCount" x="12" y="22" class="link-diagnostic">{{ unresolvedLinkCount }} 条链路端点无法定位</text>
  </svg>
</template>

<style scoped>
.link-overlay {
  position: absolute;
  inset: 0;
  z-index: 6;
  width: 100%;
  height: 100%;
  pointer-events: none;
}

.link-path {
  opacity: 0.94;
  filter: drop-shadow(0 1px 2px rgba(15, 23, 42, 0.35));
  pointer-events: none;
}

.link-path.selectable {
  cursor: pointer;
  pointer-events: stroke;
}

.link-path.editable { cursor: grab; }

.link-path.selected {
  stroke-width: 4.5;
}

.link-group.is-muted {
  opacity: 0.2;
}

.link-halo {
  cursor: pointer;
  pointer-events: stroke;
}

.link-endpoint {
  pointer-events: none;
}

.drag-handle {
  fill: #fff;
  stroke: #18b7f1;
  stroke-width: 4;
  cursor: grab;
  pointer-events: all;
}

.drag-preview,
.drag-target {
  pointer-events: none;
}

.drag-target {
  fill: rgba(24, 183, 241, 0.2);
  stroke: #18b7f1;
  stroke-width: 3;
}

.link-diagnostic {
  fill: #b45309;
  font-size: 12px;
  font-weight: 600;
}
</style>
