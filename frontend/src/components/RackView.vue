<script setup lang="ts">
import { computed, ref } from 'vue';
import type {
  DeviceDetail,
  PortLink,
  PortLinkState,
  RackDevice,
  RackPort,
  RackVisualizationSnapshot
} from '../types/rackVisualization';
import { cablePath, normalizePortRect, type PortRect, type Rect } from '../utils/rackLayout';

const props = defineProps<{
  snapshot: RackVisualizationSnapshot;
  selectedPortId?: number;
  showCables?: boolean;
  displayMode?: 'all' | 'occupied';
}>();

const emit = defineEmits<{
  portClick: [port: RackPort];
  deviceClick: [device: RackDevice];
  unitClick: [unit: number];
}>();

const rackPanelWidth = 2172;
const rackUnitHeight = 34;
const rackX = 132;
const rackWidth = rackPanelWidth;
const svgWidth = rackX + rackWidth + 92;
const hoveredPortId = ref<number>();
const visibleUnits = computed(() => {
  if (props.displayMode !== 'occupied') {
    return Array.from({ length: props.snapshot.rack.capacityU }, (_, index) => props.snapshot.rack.capacityU - index);
  }
  const units = new Set<number>();
  props.snapshot.devices.forEach((device) => {
    const start = Number(device.startU || 1);
    const end = start + Number(device.uHeight || 1) - 1;
    for (let unit = start; unit <= end; unit++) {
      units.add(unit);
    }
  });
  return Array.from(units).sort((a, b) => b - a);
});
const rackHeight = computed(() => Math.max(1, visibleUnits.value.length) * rackUnitHeight);
const svgHeight = computed(() => rackHeight.value + 96);
const detailByDevice = computed(() => new Map(props.snapshot.deviceDetails.map((detail) => [detail.device.id, detail])));

interface RenderPort {
  port: RackPort;
  rect: PortRect;
  indicator?: {
    x: number;
    y: number;
    r: number;
  };
}

interface RenderDevice {
  device: RackDevice;
  detail?: DeviceDetail;
  rect: Rect;
  ports: RenderPort[];
}

const renderDevices = computed<RenderDevice[]>(() => props.snapshot.devices.map((device) => {
  const rect = displayDeviceRect(device);
  const detail = detailByDevice.value.get(device.id);
  return {
    device,
    detail,
    rect,
    ports: (detail?.ports || []).map((port) => ({
      port,
      rect: normalizePortRect(port, panelRect(rect)),
      indicator: indicatorPoint(port, panelRect(rect))
    }))
  };
}));

function panelRect(rect: Rect) {
  return {
    x: rect.x + 14,
    y: rect.y + 5,
    width: rect.width - 28,
    height: Math.max(10, rect.height - 10)
  };
}

function indicatorPoint(port: RackPort, panel: Rect) {
  if (port.indicator_x_percent === null || port.indicator_x_percent === undefined || port.indicator_y_percent === null || port.indicator_y_percent === undefined) {
    return undefined;
  }
  return {
    x: panel.x + panel.width * Number(port.indicator_x_percent) / 100,
    y: panel.y + panel.height * Number(port.indicator_y_percent) / 100,
    r: Math.max(3, panel.width * Number(port.indicator_size_percent || 1.35) / 200)
  };
}

const portCenters = computed(() => {
  const centers = new Map<number, { x: number; y: number; state: PortLinkState }>();
  renderDevices.value.forEach((device) => {
    device.ports.forEach(({ port, rect }) => {
      centers.set(port.id, {
        x: rect.centerX,
        y: rect.centerY,
        state: port.link_state || 'IDLE'
      });
    });
  });
  return centers;
});

const cables = computed(() => {
  if (!props.showCables && !hoveredPortId.value) {
    return [];
  }
  const plannedLinks = props.showCables
    ? props.snapshot.plannedLinks
    : props.snapshot.plannedLinks.filter(isHoveredLink);
  const actualLinks = props.showCables
    ? props.snapshot.actualLinks
    : props.snapshot.actualLinks.filter(isHoveredLink);
  const planned = plannedLinks.map((link) => cable(link, 'planned')).filter(Boolean);
  const actual = actualLinks.map((link) => cable(link, 'actual')).filter(Boolean);
  return [...planned, ...actual] as Array<{
    key: string;
    path: string;
    kind: 'planned' | 'actual';
    state: PortLinkState;
    link: PortLink;
  }>;
});

function isHoveredLink(link: PortLink) {
  return Number(link.port_a_id) === hoveredPortId.value || Number(link.port_b_id) === hoveredPortId.value;
}

function cable(link: PortLink, kind: 'planned' | 'actual') {
  const from = portCenters.value.get(Number(link.port_a_id));
  const to = portCenters.value.get(Number(link.port_b_id));
  if (!from || !to) {
    return null;
  }
  return {
    key: `${kind}-${link.id}`,
    path: cablePath(from, to),
    kind,
    state: kind === 'actual' && (from.state === 'ERROR' || to.state === 'ERROR') ? 'ERROR' as const : 'CORRECT' as const,
    link
  };
}

function portColor(state: PortLinkState | undefined) {
  return {
    IDLE: '#94a3b8',
    CORRECT: '#22c55e',
    ERROR: '#ef4444',
    UNKNOWN: '#eab308'
  }[state || 'IDLE'];
}

function unitY(unit: number) {
  return Math.max(0, visibleUnits.value.indexOf(unit)) * rackUnitHeight;
}

function displayDeviceRect(device: RackDevice): Rect {
  const start = Math.max(1, Number(device.startU || 1));
  const end = start + Math.max(1, Number(device.uHeight || 1)) - 1;
  const indexes = visibleUnits.value
    .map((unit, index) => ({ unit, index }))
    .filter((entry) => entry.unit >= start && entry.unit <= end)
    .map((entry) => entry.index);
  if (!indexes.length) {
    return { x: rackX, y: 0, width: rackWidth, height: rackUnitHeight };
  }
  const top = Math.min(...indexes);
  return {
    x: rackX,
    y: top * rackUnitHeight,
    width: rackWidth,
    height: indexes.length * rackUnitHeight
  };
}

function portVisualColor(port: RackPort) {
  return portColor(port.planned_peer_id ? 'CORRECT' : port.link_state);
}
</script>

<template>
  <div class="rack-svg-shell">
    <svg
      class="rack-svg"
      :viewBox="`0 0 ${svgWidth} ${svgHeight}`"
      role="img"
      :aria-label="`${snapshot.rack.name} ${snapshot.rack.capacityU}U 机柜视图`"
    >
      <defs>
        <filter id="rack-device-shadow" x="-10%" y="-30%" width="120%" height="160%">
          <feDropShadow dx="0" dy="2" stdDeviation="2" flood-opacity="0.24" />
        </filter>
      </defs>

      <rect :x="rackX - 8" y="0" :width="rackWidth + 16" :height="rackHeight" rx="4" class="rack-svg-frame" />

      <g v-for="unit in visibleUnits" :key="unit" class="rack-svg-unit" @click="emit('unitClick', unit)">
        <rect
          :x="rackX"
          :y="unitY(unit)"
          :width="rackWidth"
          :height="rackUnitHeight"
          class="rack-svg-unit-hit"
        />
        <line
          :x1="rackX"
          :x2="rackX + rackWidth"
          :y1="unitY(unit) + rackUnitHeight"
          :y2="unitY(unit) + rackUnitHeight"
          class="rack-svg-unit-line"
        />
      </g>

      <g v-for="unit in visibleUnits" :key="`label-${unit}`">
        <text :x="rackX - 42" :y="unitY(unit) + rackUnitHeight / 2 + 7" text-anchor="end" class="rack-svg-unit-label">U{{ unit }}</text>
      </g>

      <g v-for="item in renderDevices" :key="item.device.id" class="rack-svg-device" @click="emit('deviceClick', item.device)">
        <rect
          :x="item.rect.x + 3"
          :y="item.rect.y + 2"
          :width="item.rect.width - 6"
          :height="Math.max(16, item.rect.height - 4)"
          rx="4"
          :class="{ 'is-offline': item.device.status === 'OFFLINE', 'is-abnormal': item.device.status === 'ABNORMAL' }"
          filter="url(#rack-device-shadow)"
        />
        <image
          v-if="item.detail?.model?.panel_image_url"
          :href="item.detail.model.panel_image_url"
          :x="item.rect.x + 8"
          :y="item.rect.y + 5"
          :width="item.rect.width - 16"
          :height="Math.max(10, item.rect.height - 10)"
          preserveAspectRatio="none"
          class="rack-svg-panel-image"
        />
        <text :x="item.rect.x + 14" :y="item.rect.y + 16" class="rack-svg-device-name">
          {{ item.device.deviceAlias || item.device.name }}
        </text>

        <g
          v-for="{ port, rect } in item.ports"
          :key="port.id"
          class="rack-svg-port"
          :class="{ 'is-selected': selectedPortId === port.id }"
          @click.stop="emit('portClick', port)"
          @mouseenter="hoveredPortId = port.id"
          @mouseleave="hoveredPortId = undefined"
        >
          <rect
            :x="rect.x"
            :y="rect.y"
            :width="Math.max(5, rect.width)"
            :height="Math.max(5, rect.height)"
            rx="1.5"
            :fill="portVisualColor(port)"
            :fill-opacity="port.indicator_x_percent == null ? 0.82 : 0.18"
            :stroke="portVisualColor(port)"
            stroke-width="1.4"
          />
          <title>
            {{ port.name }} · {{ port.link_state || 'IDLE' }} · 资源状态 {{ port.status || 'FREE' }}
          </title>
        </g>
        <circle
          v-for="{ port, indicator } in item.ports.filter((entry) => entry.indicator)"
          :key="`indicator-${port.id}`"
          :cx="indicator!.x"
          :cy="indicator!.y"
          :r="indicator!.r"
          :fill="portVisualColor(port)"
          class="rack-svg-port-indicator"
          @click.stop="emit('portClick', port)"
          @mouseenter="hoveredPortId = port.id"
          @mouseleave="hoveredPortId = undefined"
        >
          <title>{{ port.name }} 状态灯 · {{ port.link_state || 'IDLE' }}</title>
        </circle>
      </g>

      <g class="rack-svg-cables">
        <path
          v-for="item in cables"
          :key="item.key"
          :d="item.path"
          fill="none"
          :class="[
            'rack-svg-cable',
            `is-${item.kind}`,
            { 'is-error': item.state === 'ERROR' }
          ]"
        >
          <title>{{ item.link.device_a_name }} {{ item.link.port_a_name }} → {{ item.link.device_b_name }} {{ item.link.port_b_name }}</title>
        </path>
      </g>
    </svg>
  </div>
</template>
