import { isPassivePanelType } from './panelModel';
import type {
  DeviceDetail,
  PortLink,
  PortLinkState,
  RackDevice as SnapshotDevice,
  RackPort,
  RackVisualizationSnapshot
} from '../types/rackVisualization';
import type { DevicePort, LinkMode, PortStatus, PortType, Rack, RackDevice, RackDeviceType, RackLink } from '../types/rackWorkbench';

import { deviceRearImageUrl } from './devicePanelImages';

export function toRackWorkbenchModel(snapshot: RackVisualizationSnapshot, roomName?: string): Rack {
  const deviceByPortId = new Map<number, NonNullable<DevicePort['plannedLinkedTo']>>();
  snapshot.deviceDetails.forEach((detail) => {
    detail.ports.forEach((port) => deviceByPortId.set(Number(port.id), {
      deviceId: detail.device.deviceId, portId: String(port.port_id ?? port.port_name)
    }));
  });
  const plannedPeerByPortId = linkPeerMap(snapshot.plannedLinks, deviceByPortId);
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
      return toWorkbenchDevice(device, detail, plannedPeerByPortId);
    })
  };
}

export function occupiedUnitNumbers(
  devices: Array<Pick<RackDevice, 'uStart' | 'uHeight'>>,
  capacityU: number
) {
  const capacity = Math.max(1, Number(capacityU || 1));
  const occupied = new Set<number>();
  devices.forEach((device) => {
    rackUnitRange(device.uStart, device.uHeight).forEach((unit) => {
      if (unit <= capacity) occupied.add(unit);
    });
  });
  return [...occupied].sort((a, b) => b - a);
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

export function mapPortStatus(state?: PortLinkState | string): PortStatus {
  switch ((state || 'IDLE').toUpperCase()) {
    case 'ILLEGAL_CONNECT': return 'illegal-connect';
    case 'ILLEGAL_DISCONNECT': return 'illegal-disconnect';
    case 'CORRECT':
    case 'NORMAL':
    case 'ACTIVE':
      return 'normal';
    case 'ERROR':
    case 'FAILED':
    case 'ABNORMAL':
      return 'error';
    case 'PASSIVE': return 'passive';
    case 'DIRECT': return 'direct';
    case 'UNKNOWN':
      return 'unknown';
    case 'PENDING':
      return 'pending';
    default:
      return 'idle';
  }
}

export function mapDeviceType(type?: string): RackDeviceType {
  const text = (type || '').toUpperCase();
  if (text === 'CABLE_MANAGER') return 'cableManager';
  if (text === 'ELECTRONIC_PATCH_PANEL' || isPassivePanelType(text)) return 'patchPanel';
  if (text === 'DTU') return 'dtu';
  if (text === 'SWITCH') return 'switch';
  return 'unsupported';
}

export function mapPortType(type?: string): PortType {
  if (type === 'CONSOLE') return 'Console';
  if (type === 'MGMT' || type === 'MANAGEMENT') return 'Mgmt';
  return type || 'UNKNOWN';
}

export function toRackLinks(snapshot: RackVisualizationSnapshot): RackLink[] {
  const panelStates = new Map(snapshot.portStatuses.map(port => [port.portId, port.rfid?.displayStatus]));
  return snapshot.plannedLinks.map((link) => ({
      id: `planned-${link.id}`,
      kind: 'planned' as const,
      status: mapPortStatus((link.port_b_id && panelStates.get(link.port_b_id)) || link.rfid?.displayStatus || link.verification_state || 'UNKNOWN'),
      raw: link
    }));
}

export function linkVisibleForMode(
  _link: PortLink,
  mode: LinkMode
) {
  return mode === 'all';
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
  }, { 'illegal-connect': 0, 'illegal-disconnect': 0, passive: 0, direct: 0, idle: 0, pending: 0, normal: 0, error: 0, unknown: 0 } as Record<PortStatus, number>);
}

function toWorkbenchDevice(
  device: SnapshotDevice,
  detail: DeviceDetail | undefined,
  plannedPeerByPortId: Map<number, DevicePort['plannedLinkedTo']>
): RackDevice {
  const ports = detail?.ports || [];
  const model = detail?.model as Record<string, unknown> | undefined;
  const frontImageUrl = String(model?.rackFrontImageUrl || model?.rack_front_image_url || model?.panel_image_url || model?.originalImageUrl || '');
  const originalWidth = finiteNumber(model?.standard_width, finiteNumber(ports[0]?.image_width, finiteNumber(ports[0]?.originalWidth, 1)));
  const originalHeight = finiteNumber(model?.standard_height, finiteNumber(ports[0]?.image_height, finiteNumber(ports[0]?.originalHeight, 1)));
  return {
    id: String(device.id),
    sourceId: device.id,
    deviceId: device.deviceId,
    typeCode: device.deviceType ?? undefined,
    model: device.model ?? undefined,
    frontImageUrl,
    rearImageUrl: deviceRearImageUrl(device.deviceType, detail?.model?.panel_rear_image_url || (model?.system_default === false ? frontImageUrl : undefined), device.uHeight),
    originalWidth,
    originalHeight,
    type: device.genericDevice && !isPassivePanelType(device.deviceType) ? 'generic' : mapDeviceType(device.deviceType ?? undefined),
    uStart: Number(device.startU || 1),
    uHeight: Number(device.uHeight || 1),
    status: device.status,
    ipAddress: device.ipAddress ?? undefined,
    ports: ports
      .slice()
      .sort((a, b) => Number(a.port_index || a.id) - Number(b.port_index || b.id))
      .map((port, index) => toWorkbenchPort(port, index, originalWidth, originalHeight, plannedPeerByPortId))
  };
}

function toWorkbenchPort(
  port: RackPort,
  index: number,
  originalWidth: number,
  originalHeight: number,
  plannedPeerByPortId: Map<number, DevicePort['plannedLinkedTo']>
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
    rfid: port.rfid,
    status: mapPortStatus(port.rfid?.displayStatus ?? port.link_state),
    x,
    y,
    width,
    height,
    xRatio,
    yRatio,
    widthRatio,
    heightRatio,
    resourceStatus: port.status,
    plannedLinkedTo: plannedPeerByPortId.get(Number(port.id))
  };
}

function linkPeerMap(links: PortLink[], local: Map<number, NonNullable<DevicePort['plannedLinkedTo']>>) {
  const result = new Map<number, DevicePort['plannedLinkedTo']>();
  for (const link of links) {
    if (link.port_b_id == null) continue;
    const a = Number(link.port_a_id);
    const b = Number(link.port_b_id);
    result.set(a, local.get(b) ?? {
      deviceId: link.panel_device_id || '配线架',
      portId: String(link.panel_port_id ?? link.panel_port_name ?? '端口未知')
    });
    result.set(b, local.get(a) ?? {
      deviceId: link.switch_device_id || '交换机',
      portId: String(link.switch_port_id ?? link.switch_port_name ?? '端口未知')
    });
  }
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
