import type { PortLink, RackVisualizationSnapshot } from './rackVisualization';

export interface Rack {
  id: string;
  sourceId?: number;
  code: string;
  name: string;
  capacityU: number;
  roomName?: string;
  devices: RackDevice[];
}

export type RackDeviceType = 'switch' | 'patchPanel' | 'dtu' | 'router' | 'server' | 'other';
export type PortType = 'RJ45' | 'SFP' | 'SFP+' | 'Console' | 'Mgmt' | 'RS485';
export type PortStatus = 'idle' | 'normal' | 'error' | 'unknown';
export type LinkMode = 'none' | 'selectedPort' | 'selectedDevice' | 'all';

export interface RackDevice {
  id: string;
  sourceId?: number;
  name: string;
  model?: string;
  frontImageUrl?: string;
  originalWidth: number;
  originalHeight: number;
  type: RackDeviceType;
  uStart: number;
  uHeight: number;
  status?: string;
  ipAddress?: string;
  assetNo?: string;
  ports: DevicePort[];
}

export interface DevicePort {
  id: string;
  sourceId?: number;
  name: string;
  index: number;
  type: PortType;
  status: PortStatus;
  x: number;
  y: number;
  width: number;
  height: number;
  xRatio: number;
  yRatio: number;
  widthRatio: number;
  heightRatio: number;
  resourceStatus?: string;
  linkedTo?: {
    deviceId: string;
    portId: string;
  };
  plannedLinkedTo?: {
    deviceId: string;
    portId: string;
  };
}

export interface RackLink {
  id: string;
  kind: 'planned' | 'actual';
  status: PortStatus;
  raw: PortLink;
}

export interface RackWorkbenchModel {
  rack: Rack;
  snapshot: RackVisualizationSnapshot;
}
