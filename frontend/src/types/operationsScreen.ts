export interface ScreenAssetSummary {
  buildings: number;
  floors: number;
  racks: number;
  devices: number;
  dtus: number;
  patchPanels: number;
  switches: number;
  infoPoints: number;
}

export interface ScreenUsageSummary {
  online?: number;
  used?: number;
  free?: number;
  abnormal?: number;
  total: number;
}

export interface ScreenInfoPointSummary {
  normal: number;
  important: number;
}

export interface ScreenActiveAlert {
  id: number;
  alert_no?: string;
  severity?: string;
  title?: string;
  lifecycle_status?: string;
  source_type?: string;
  last_seen_at?: string;
}

export interface ScreenBuildingOption {
  id: number;
  code?: string;
  name: string;
  floor_count?: number;
  rack_count?: number;
}

export interface ScreenEvent {
  event_key: string;
  category: 'LINK' | 'MAC' | 'DEVICE' | string;
  event_type?: string;
  title?: string;
  status?: string;
  event_time?: string;
}

export interface ScreenOverview {
  assets: ScreenAssetSummary;
  dtuUsage: ScreenUsageSummary;
  patchPanelPortUsage: ScreenUsageSummary;
  infoPointSummary: ScreenInfoPointSummary;
  activeAlerts: ScreenActiveAlert[];
  buildings: ScreenBuildingOption[];
  latestEvents: ScreenEvent[];
  todayChanges: number;
  generatedAt?: string;
}

export interface DigitalTwinRoom {
  id: number;
  code?: string;
  name: string;
  wiring_room?: boolean;
  normal_room?: boolean;
  rack_count?: number;
}

export interface DigitalTwinRack {
  id: number;
  code: string;
  name: string;
  status?: string;
  room_id?: number;
  room_name?: string;
  x?: number | null;
  y?: number | null;
  z?: number | null;
  rotation_y?: number | null;
  width?: number | null;
  depth?: number | null;
  height?: number | null;
  device_count?: number;
  dtu_total?: number;
  dtu_online?: number;
  alert_count?: number;
}

export interface DigitalTwinFloor {
  id: number;
  floor_no: number;
  name: string;
  room_count: number;
  rack_count: number;
  device_count: number;
  dtu_total: number;
  dtu_online: number;
  alert_count: number;
  rooms: DigitalTwinRoom[];
  racks: DigitalTwinRack[];
}

export interface DigitalTwinSceneData {
  building: Partial<ScreenBuildingOption>;
  floors: DigitalTwinFloor[];
  generatedAt?: string;
}
