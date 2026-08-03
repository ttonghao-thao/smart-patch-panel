import type {
  DeviceDetail,
  PortLink,
  PortLinkState,
  RackDevice as SnapshotDevice,
  RackPort,
  RackVisualizationSnapshot
} from '../types/rackVisualization';
import type { DevicePort, LinkMode, PortStatus, PortType, Rack, RackDevice, RackDeviceType, RackLink } from '../types/rackWorkbench';

export const UNIT_HEIGHT_PRESETS = {
  compact: 48,
  normal: 60,
  large: 72
} as const;

export type UnitHeightPreset = keyof typeof UNIT_HEIGHT_PRESETS;

export const DEFAULT_UNIT_HEIGHT = UNIT_HEIGHT_PRESETS.normal;

export function toRackWorkbenchModel(snapshot: RackVisualizationSnapshot, roomName?: string): Rack {
  const deviceByPortId = new Map<number, SnapshotDevice>();
  snapshot.deviceDetails.forEach((detail) => {
    detail.ports.forEach((port) => deviceByPortId.set(Number(port.id), detail.device));
  });
  const plannedPeerByPortId = linkPeerMap(snapshot.plannedLinks, deviceByPortId);
  const actualPeerByPortId = linkPeerMap(snapshot.actualLinks, deviceByPortId);
  const detailByDeviceId = new Map<number, DeviceDetail>(snapshot.deviceDetails.map((detail) => [detail.device.id, detail]));

  return {
    id: String(snapshot.rack.id),
    sourceId: snapshot.rack.id,
    code: snapshot.rack.code,
    name: snapshot.rack.name,
    capacityU: Number(snapshot.rack.capacityU || 42),
    roomName,
    devices: snapshot.devices.map((device) => {
      const detail = detailByDeviceId.get(device.id);
      return toWorkbenchDevice(device, detail, plannedPeerByPortId, actualPeerByPortId);
    })
  };
}

export function rackDeviceStyle(device: Pick<RackDevice, 'uStart' | 'uHeight'>, capacityU: number, unitHeight: number) {
  const uStart = Math.max(1, Number(device.uStart || 1));
  const uHeight = Math.max(1, Number(device.uHeight || 1));
  return {
    top: (capacityU - uStart - uHeight + 1) * unitHeight,
    height: uHeight * unitHeight
  };
}

export function isRackRangeAvailable(
  capacityU: number,
  devices: Array<Pick<RackDevice, 'id' | 'uStart' | 'uHeight'>>,
  startU: number,
  uHeight: number,
  excludedDeviceId?: string
) {
  const capacity = Math.max(1, Number(capacityU || 1));
  const start = Math.max(1, Number(startU || 1));
  const height = Math.max(1, Number(uHeight || 1));
  const end = start + height - 1;
  if (end > capacity) {
    return false;
  }
  return occupiedRackUnits(devices, start, height, excludedDeviceId).length === 0;
}

export function rackUnitRange(startU: number, uHeight: number) {
  const start = Math.max(1, Number(startU || 1));
  const height = Math.max(1, Number(uHeight || 1));
  return Array.from({ length: height }, (_, index) => start + index);
}

export function occupiedRackUnits(
  devices: Array<Pick<RackDevice, 'id' | 'uStart' | 'uHeight'>>,
  startU: number,
  uHeight: number,
  excludedDeviceId?: string
) {
  const requestedUnits = rackUnitRange(startU, uHeight);
  const occupied = new Set<number>();
  devices.forEach((device) => {
    if (excludedDeviceId && String(device.id) === String(excludedDeviceId)) {
      return;
    }
    const occupiedStart = Math.max(1, Number(device.uStart || 1));
    rackUnitRange(occupiedStart, device.uHeight).forEach((unit) => occupied.add(unit));
  });
  return requestedUnits.filter((unit) => occupied.has(unit));
}

export function fittedPanelRect(
  container: { x: number; y: number; width: number; height: number },
  imageWidth = 1,
  imageHeight = 1
) {
  const safeWidth = Math.max(1, Number(imageWidth) || 1);
  const safeHeight = Math.max(1, Number(imageHeight) || 1);
  const panelRatio = safeWidth / safeHeight;
  const containerRatio = container.width / Math.max(1, container.height);

  if (containerRatio > panelRatio) {
    const height = container.height;
    const width = height * panelRatio;
    return {
      x: container.x + (container.width - width) / 2,
      y: container.y,
      width,
      height
    };
  }

  const width = container.width;
  const height = width / panelRatio;
  return {
    x: container.x,
    y: container.y + (container.height - height) / 2,
    width,
    height
  };
}

export function mapPortStatus(state?: PortLinkState | string): PortStatus {
  switch ((state || 'IDLE').toUpperCase()) {
    case 'CORRECT':
    case 'NORMAL':
    case 'ACTIVE':
      return 'normal';
    case 'ERROR':
    case 'FAILED':
    case 'ABNORMAL':
      return 'error';
    case 'UNKNOWN':
      return 'unknown';
    default:
      return 'idle';
  }
}

export function mapDeviceType(type?: string): RackDeviceType {
  const text = (type || '').toUpperCase();
  if (text.includes('PATCH') || text.includes('PANEL') || text.includes('配线')) {
    return 'patchPanel';
  }
  if (text.includes('DTU')) {
    return 'dtu';
  }
  if (text.includes('SWITCH') || text.includes('交换')) {
    return 'switch';
  }
  if (text.includes('ROUTER')) {
    return 'router';
  }
  if (text.includes('SERVER')) {
    return 'server';
  }
  return 'other';
}

export function mapPortType(type?: string): PortType {
  const text = (type || '').toUpperCase();
  if (text.includes('SFP+')) {
    return 'SFP+';
  }
  if (text.includes('SFP')) {
    return 'SFP';
  }
  if (text.includes('CONSOLE')) {
    return 'Console';
  }
  if (text.includes('MGMT') || text.includes('MANAGEMENT')) {
    return 'Mgmt';
  }
  if (text.includes('RS485')) {
    return 'RS485';
  }
  return 'RJ45';
}

export function toRackLinks(snapshot: RackVisualizationSnapshot): RackLink[] {
  return [
    ...snapshot.plannedLinks.map((link) => ({
      id: `planned-${link.id}`,
      kind: 'planned' as const,
      status: mapLinkStatus(link, snapshot),
      raw: link
    })),
    ...snapshot.actualLinks.map((link) => ({
      id: `actual-${link.id}`,
      kind: 'actual' as const,
      status: mapLinkStatus(link, snapshot),
      raw: link
    }))
  ];
}

export function linkVisibleForMode(
  link: PortLink,
  mode: LinkMode,
  selectedPortId: string | undefined,
  selectedDeviceId: string | undefined,
  snapshot: RackVisualizationSnapshot
) {
  if (mode === 'none') {
    return false;
  }
  if (mode === 'all') {
    return true;
  }
  if (mode === 'selectedPort') {
    return selectedPortId ? [link.port_a_id, link.port_b_id].map(String).includes(selectedPortId) : false;
  }
  if (!selectedDeviceId) {
    return false;
  }
  const deviceIds = deviceIdsForLink(link, snapshot).map(String);
  return deviceIds.includes(selectedDeviceId);
}

export function linksForPort(portId: string | undefined, links: PortLink[]) {
  if (!portId) {
    return [];
  }
  return links.filter((link) => String(link.port_a_id) === portId || String(link.port_b_id) === portId);
}

export function portSummary(ports: DevicePort[]) {
  return ports.reduce((summary, port) => {
    summary[port.status] += 1;
    return summary;
  }, { idle: 0, normal: 0, error: 0, unknown: 0 } as Record<PortStatus, number>);
}

function toWorkbenchDevice(
  device: SnapshotDevice,
  detail: DeviceDetail | undefined,
  plannedPeerByPortId: Map<number, DevicePort['plannedLinkedTo']>,
  actualPeerByPortId: Map<number, DevicePort['linkedTo']>
): RackDevice {
  const ports = detail?.ports || [];
  const model = detail?.model as Record<string, unknown> | undefined;
  const originalWidth = finiteNumber(model?.standard_width, finiteNumber(ports[0]?.image_width, finiteNumber(ports[0]?.originalWidth, 1)));
  const originalHeight = finiteNumber(model?.standard_height, finiteNumber(ports[0]?.image_height, finiteNumber(ports[0]?.originalHeight, 1)));
  return {
    id: String(device.id),
    sourceId: device.id,
    deviceId: device.deviceId,
    model: device.model,
    frontImageUrl: String(model?.rackFrontImageUrl || model?.rack_front_image_url || model?.panel_image_url || model?.originalImageUrl || ''),
    originalWidth,
    originalHeight,
    type: mapDeviceType(device.deviceType),
    uStart: Number(device.startU || 1),
    uHeight: Number(device.uHeight || 1),
    status: device.status,
    ipAddress: device.ipAddress,
    ports: ports
      .slice()
      .sort((a, b) => Number(a.port_index || a.id) - Number(b.port_index || b.id))
      .map((port, index) => toWorkbenchPort(port, index, originalWidth, originalHeight, plannedPeerByPortId, actualPeerByPortId))
  };
}

function toWorkbenchPort(
  port: RackPort,
  index: number,
  originalWidth: number,
  originalHeight: number,
  plannedPeerByPortId: Map<number, DevicePort['plannedLinkedTo']>,
  actualPeerByPortId: Map<number, DevicePort['linkedTo']>
): DevicePort {
  const safeWidth = Math.max(1, originalWidth);
  const safeHeight = Math.max(1, originalHeight);
  const xRatio = clampRatio(finiteNumber(port.xRatio, finiteNumber(port.x, 0) / safeWidth));
  const yRatio = clampRatio(finiteNumber(port.yRatio, finiteNumber(port.y, 0) / safeHeight));
  const widthRatio = clampRatio(finiteNumber(port.widthRatio, finiteNumber(port.width, safeWidth * 0.024) / safeWidth));
  const heightRatio = clampRatio(finiteNumber(port.heightRatio, finiteNumber(port.height, safeHeight * 0.18) / safeHeight));
  const x = finiteNumber(port.x, xRatio * safeWidth);
  const y = finiteNumber(port.y, yRatio * safeHeight);
  const width = finiteNumber(port.width, widthRatio * safeWidth);
  const height = finiteNumber(port.height, heightRatio * safeHeight);
  return {
    id: String(port.id),
    sourceId: port.id,
    portId: Number(port.port_id || port.port_index || index + 1),
    portName: port.port_name,
    type: mapPortType(port.port_type || port.visual_role),
    status: mapPortStatus(port.link_state),
    x,
    y,
    width,
    height,
    xRatio,
    yRatio,
    widthRatio,
    heightRatio,
    resourceStatus: port.status,
    plannedLinkedTo: plannedPeerByPortId.get(Number(port.id)),
    linkedTo: actualPeerByPortId.get(Number(port.id))
  };
}

function linkPeerMap(links: PortLink[], deviceByPortId: Map<number, SnapshotDevice>) {
  const result = new Map<number, DevicePort['linkedTo']>();
  links.forEach((link) => {
    const portA = Number(link.port_a_id);
    const portB = Number(link.port_b_id);
    const deviceA = deviceByPortId.get(portA);
    const deviceB = deviceByPortId.get(portB);
    if (deviceB) {
      result.set(portA, { deviceId: String(deviceB.id), portId: String(portB) });
    }
    if (deviceA) {
      result.set(portB, { deviceId: String(deviceA.id), portId: String(portA) });
    }
  });
  return result;
}

function finiteNumber(value: unknown, fallback: number) {
  const number = Number(value);
  return Number.isFinite(number) ? number : fallback;
}

function clampRatio(value: number) {
  if (!Number.isFinite(value)) {
    return 0;
  }
  return Math.max(0, Math.min(1, value));
}

function mapLinkStatus(link: PortLink, snapshot: RackVisualizationSnapshot): PortStatus {
  if ((link.status || '').toUpperCase().includes('ERROR')) {
    return 'error';
  }
  const ports = snapshot.deviceDetails.flatMap((detail) => detail.ports);
  const a = ports.find((port) => Number(port.id) === Number(link.port_a_id));
  const b = ports.find((port) => Number(port.id) === Number(link.port_b_id));
  if (a?.link_state === 'ERROR' || b?.link_state === 'ERROR') {
    return 'error';
  }
  if (a?.link_state === 'UNKNOWN' || b?.link_state === 'UNKNOWN') {
    return 'unknown';
  }
  return 'normal';
}

function deviceIdsForLink(link: PortLink, snapshot: RackVisualizationSnapshot) {
  const result: number[] = [];
  snapshot.deviceDetails.forEach((detail) => {
    if (detail.ports.some((port) => Number(port.id) === Number(link.port_a_id) || Number(port.id) === Number(link.port_b_id))) {
      result.push(detail.device.id);
    }
  });
  return result;
}
