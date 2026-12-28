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

export type RackDeviceType = 'switch' | 'patchPanel' | 'dtu' | 'cableManager' | 'generic' | 'unsupported';
export type PortType = string;
export type PortStatus = 'illegal-connect' | 'illegal-disconnect' | 'passive' | 'direct' | 'idle' | 'pending' | 'normal' | 'error' | 'unknown';
export type LinkMode = 'none' | 'all';
export type RackWorkspaceMode = 'layout' | 'rack';

export interface RackDevice {
  typeCode?: string;
  id: string;
  sourceId?: number;
  deviceId: string;
  model?: string;
  frontImageUrl?: string;
  rearImageUrl?: string;
  originalWidth: number;
  originalHeight: number;
  type: RackDeviceType;
  uStart: number;
  uHeight: number;
  status?: string;
  ipAddress?: string;
  ports: DevicePort[];
}

export interface DevicePort {
  rfid?: import('./rackVisualization').RackRfid | null;
  id: string;
  sourceId?: number;
  portId: number;
  portName: string;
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
  kind: 'planned';
  status: PortStatus;
  raw: PortLink;
}

export interface RackWorkbenchModel {
  rack: Rack;
  snapshot: RackVisualizationSnapshot;
}
