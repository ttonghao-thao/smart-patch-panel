<script setup lang="ts">
import { computed, ref } from 'vue';
import CableSvgLayer from './CableSvgLayer.vue';
import type { DeviceDetail, PortLink, RackDevice, RackPort, RackVisualizationSnapshot } from '../types/rackVisualization';

interface CableLine {
  id: number | string;
  from: { x: number; y: number };
  to: { x: number; y: number };
  status?: string;
  cableNo?: string;
}

const props = defineProps<{
  snapshot: RackVisualizationSnapshot;
  selectedDeviceId?: number;
  selectedPortId?: number;
}>();

const emit = defineEmits<{
  deviceClick: [device: RackDevice];
  portClick: [port: RackPort];
}>();

const panelWidth = 2172;
const panelHeight = 724;
const gap = 180;
const viewHeight = panelHeight * 2 + gap;
const hoveredLine = ref<CableLine>();
const showAllForDevice = ref<number>();

const detailByDevice = computed(() => new Map(props.snapshot.deviceDetails.map((detail) => [detail.device.id, detail])));
const portById = computed(() => {
  const result = new Map<number, { port: RackPort; detail: DeviceDetail }>();
  props.snapshot.deviceDetails.forEach((detail) => {
    detail.ports.forEach((port) => result.set(Number(port.id), { port, detail }));
  });
  return result;
});

const selectedDeviceDetail = computed(() => {
  const selected = props.selectedDeviceId ? detailByDevice.value.get(props.selectedDeviceId) : undefined;
  if (selected && isPanelOrSwitch(selected.device)) {
    return selected;
  }
  return props.snapshot.deviceDetails.find((detail) => isPatch(detail.device))
    || props.snapshot.deviceDetails.find((detail) => isSwitch(detail.device));
});

const peerDetail = computed(() => {
  const selected = selectedDeviceDetail.value;
  if (!selected) {
    return undefined;
  }
  const linkedDeviceIds = linksForDevice(selected.device.id)
    .map((link) => otherDeviceId(link, selected.device.id))
    .filter((id): id is number => Boolean(id));
  return linkedDeviceIds
    .map((id) => detailByDevice.value.get(id))
    .find((detail) => detail && isPanelOrSwitch(detail.device) && detail.device.id !== selected.device.id);
});

const topDetail = computed(() => {
  if (!selectedDeviceDetail.value || !peerDetail.value) {
    return selectedDeviceDetail.value;
  }
  return isPatch(selectedDeviceDetail.value.device) ? selectedDeviceDetail.value : peerDetail.value;
});

const bottomDetail = computed(() => {
  if (!selectedDeviceDetail.value || !peerDetail.value) {
    return undefined;
  }
  return topDetail.value?.device.id === selectedDeviceDetail.value.device.id ? peerDetail.value : selectedDeviceDetail.value;
});

const visibleLines = computed<CableLine[]>(() => {
  const top = topDetail.value;
  const bottom = bottomDetail.value;
  if (!top || !bottom) {
    return [];
  }
  return props.snapshot.plannedLinks
    .filter((link) => belongsToPair(link, top.device.id, bottom.device.id))
    .filter((link) => shouldShow(link))
    .map((link) => toCableLine(link, top.device.id))
    .filter((line): line is CableLine => Boolean(line));
});

const highlightedPorts = computed(() => {
  const ids = new Set<number | string>();
  if (props.selectedPortId) {
    ids.add(props.selectedPortId);
  }
  if (hoveredLine.value) {
    ids.add(String(hoveredLine.value.id).split(':')[1] || '');
  }
  visibleLines.value.forEach((line) => {
    if (hoveredLine.value?.id === line.id) {
      ids.add(line.id);
    }
  });
  return Array.from(ids);
});

function linksForDevice(deviceId: number) {
  return props.snapshot.plannedLinks.filter((link) => {
    const portA = portById.value.get(Number(link.port_a_id));
    const portB = portById.value.get(Number(link.port_b_id));
    return portA?.detail.device.id === deviceId || portB?.detail.device.id === deviceId;
  });
}

function otherDeviceId(link: PortLink, deviceId: number) {
  const portA = portById.value.get(Number(link.port_a_id));
  const portB = portById.value.get(Number(link.port_b_id));
  if (portA?.detail.device.id === deviceId) {
    return portB?.detail.device.id;
  }
  if (portB?.detail.device.id === deviceId) {
    return portA?.detail.device.id;
  }
  return undefined;
}

function belongsToPair(link: PortLink, deviceA: number, deviceB: number) {
  const portA = portById.value.get(Number(link.port_a_id));
  const portB = portById.value.get(Number(link.port_b_id));
  const first = portA?.detail.device.id;
  const second = portB?.detail.device.id;
  return (first === deviceA && second === deviceB) || (first === deviceB && second === deviceA);
}

function shouldShow(link: PortLink) {
  if (props.selectedPortId && Number(link.port_a_id) !== props.selectedPortId && Number(link.port_b_id) !== props.selectedPortId) {
    return false;
  }
  if (showAllForDevice.value || props.selectedPortId) {
    return true;
  }
  return linkStatus(link) !== 'normal';
}

function toCableLine(link: PortLink, topDeviceId: number): CableLine | undefined {
  const portA = portById.value.get(Number(link.port_a_id));
  const portB = portById.value.get(Number(link.port_b_id));
  if (!portA || !portB) {
    return undefined;
  }
  const from = portA.detail.device.id === topDeviceId ? portA.port : portB.port;
  const to = portA.detail.device.id === topDeviceId ? portB.port : portA.port;
  return {
    id: link.id,
    from: { x: centerX(from), y: centerY(from) },
    to: { x: centerX(to), y: panelHeight + gap + centerY(to) },
    status: linkStatus(link),
    cableNo: link.link_label
  };
}

function centerX(port: RackPort) {
  return Number(port.center_x ?? Number(port.x ?? 0) + Number(port.width ?? 0) / 2);
}

function centerY(port: RackPort) {
  return Number(port.center_y ?? Number(port.y ?? 0) + Number(port.height ?? 0) / 2);
}

function portRect(port: RackPort, offsetY = 0) {
  const width = Number(port.width ?? Number(port.width_percent ?? 2.4) * panelWidth / 100);
  const height = Number(port.height ?? Number(port.height_percent ?? 18) * panelHeight / 100);
  const x = Number(port.x ?? centerX(port) - width / 2);
  const y = Number(port.y ?? centerY(port) - height / 2) + offsetY;
  return { x, y, width, height };
}

function linkStatus(link: PortLink) {
  const error = props.snapshot.portStatuses.some((status) =>
    (status.portId === Number(link.port_a_id) || status.portId === Number(link.port_b_id)) && status.state === 'ERROR'
  );
  return error || link.status === 'ERROR' ? 'wrong' : 'normal';
}

function isPanelOrSwitch(device: RackDevice) {
  return isPatch(device) || isSwitch(device);
}

function isPatch(device: RackDevice) {
  return String(device.deviceType || '').toUpperCase().includes('PATCH') || String(device.deviceType || '').includes('配线');
}

function isSwitch(device: RackDevice) {
  return String(device.deviceType || '').toUpperCase().includes('SWITCH') || String(device.deviceType || '').includes('交换');
}

function imageUrl(detail?: DeviceDetail) {
  return detail?.model?.panel_image_url || '';
}

function clickDevice(detail?: DeviceDetail) {
  if (!detail) {
    return;
  }
  showAllForDevice.value = detail.device.id;
  emit('deviceClick', detail.device);
}

function clickPort(port: RackPort) {
  emit('portClick', port);
}
</script>

<template>
  <div class="rack-connection-view">
    <div class="rack-connection-view__header">
      <strong>双设备连接关系</strong>
      <span>默认显示异常连接；点击设备显示全部，点击端口聚焦端口链路</span>
    </div>
    <div v-if="topDetail && bottomDetail" class="rack-connection-view__canvas">
      <svg :viewBox="`0 0 ${panelWidth} ${viewHeight}`" preserveAspectRatio="xMidYMid meet" width="100%" height="100%">
        <image :href="imageUrl(topDetail)" x="0" y="0" :width="panelWidth" :height="panelHeight" preserveAspectRatio="xMidYMid meet" @click="clickDevice(topDetail)" />
        <image :href="imageUrl(bottomDetail)" x="0" :y="panelHeight + gap" :width="panelWidth" :height="panelHeight" preserveAspectRatio="xMidYMid meet" @click="clickDevice(bottomDetail)" />
        <CableSvgLayer :lines="visibleLines" @cable-hover="hoveredLine = $event" />
        <g v-for="detail in [topDetail, bottomDetail]" :key="detail.device.id">
          <rect
            v-for="port in detail.ports"
            :key="`${detail.device.id}-${port.id}`"
            v-bind="portRect(port, detail.device.id === bottomDetail.device.id ? panelHeight + gap : 0)"
            rx="8"
            class="rack-connection-view__port"
            :class="{ 'is-selected': selectedPortId === port.id }"
            @click.stop="clickPort(port)"
          >
            <title>{{ detail.device.deviceAlias || detail.device.name }} · {{ port.name }}</title>
          </rect>
        </g>
      </svg>
    </div>
    <el-empty v-else description="请选择一个配线架或交换机，且该设备需要存在规划链路对端" :image-size="80" />
  </div>
</template>

<style scoped>
.rack-connection-view {
  border: 1px solid #dbe4f0;
  border-radius: 8px;
  background: #ffffff;
  padding: 12px;
}

.rack-connection-view__header {
  display: flex;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 10px;
  color: #475569;
  font-size: 13px;
}

.rack-connection-view__header strong {
  color: #0f172a;
  font-size: 15px;
}

.rack-connection-view__canvas {
  width: 100%;
  aspect-ratio: 2172 / 1628;
  background: #f8fafc;
  border-radius: 6px;
  overflow: hidden;
}

.rack-connection-view__port {
  fill: rgba(37, 99, 235, 0.14);
  stroke: #2563eb;
  stroke-width: 4;
  cursor: pointer;
}

.rack-connection-view__port:hover,
.rack-connection-view__port.is-selected {
  fill: rgba(37, 99, 235, 0.34);
  stroke-width: 8;
}
</style>
