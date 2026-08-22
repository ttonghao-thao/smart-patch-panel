export type PortLinkState = 'IDLE' | 'PENDING' | 'CORRECT' | 'ERROR' | 'UNKNOWN';
export type RackViewMode = '2d' | '3d';

export interface RackRecord {
  id: number;
  roomId?: number;
  roomName?: string;
  roomCode?: string;
  floorId?: number;
  floorName?: string;
  buildingId?: number;
  buildingName?: string;
  code: string;
  name: string;
  capacityU: number;
  status?: string;
  widthMm?: number;
  depthMm?: number;
  heightMm?: number;
  remark?: string;
  deviceCount?: number;
  occupiedU?: number;
  plannedLinkCount?: number;
  errorLinkCount?: number;
  unknownLinkCount?: number;
  pendingLinkCount?: number;
}

export interface RackDevice {
  id: number;
  rackId?: number;
  deviceId: string;
  deviceType?: string;
  sourceType?: 'MANUAL' | 'MQTT';
  customerId?: string;
  vendor?: string;
  model?: string;
  modelId?: number;
  ipAddress?: string;
  snmpVersion?: string;
  snmpCommunity?: string;
  startU: number;
  uHeight: number;
  depthMm?: number;
  status?: string;
  dtuControllerId?: number;
  dtuCode?: string;
}

export interface RackPort {
  id: number;
  device_id?: number;
  port_id: number;
  port_name: string;
  port_type?: string;
  speed?: string;
  status?: string;
  link_state?: PortLinkState;
  planned_peer_id?: number | null;
  verification_state?: PortLinkState;
  in_static_link?: boolean;
  in_dynamic_link?: boolean;
  alert_count?: number;
  port_index?: number;
  row_no?: number;
  col_no?: number;
  x?: number;
  y?: number;
  width?: number;
  height?: number;
  center_x?: number;
  center_y?: number;
  image_width?: number;
  image_height?: number;
  originalWidth?: number;
  originalHeight?: number;
  xRatio?: number;
  yRatio?: number;
  widthRatio?: number;
  heightRatio?: number;
  x_percent?: number;
  y_percent?: number;
  width_percent?: number;
  height_percent?: number;
  indicator_center_x?: number | null;
  indicator_center_y?: number | null;
  indicator_size?: number | null;
  indicator_x_percent?: number | null;
  indicator_y_percent?: number | null;
  indicator_size_percent?: number | null;
  visual_role?: string;
}

export interface DeviceModel {
  id?: number;
  name?: string;
  panel_image_url?: string;
  standard_width?: number;
  standard_height?: number;
}

export interface DeviceDetail {
  device: RackDevice;
  ports: RackPort[];
  modelPorts: Record<string, unknown>[];
  model?: DeviceModel;
}

export interface PortLink {
  id: number;
  rack_id: number;
  port_a_id: number;
  port_b_id: number;
  port_a_name?: string;
  port_b_name?: string;
  device_a_id?: string;
  device_b_id?: string;
  switch_device_id?: string;
  switch_start_u?: number;
  switch_u_height?: number;
  switch_port_id?: number;
  switch_port_name?: string;
  panel_device_id?: string;
  panel_start_u?: number;
  panel_u_height?: number;
  panel_port_id?: number;
  panel_port_name?: string;
  info_point_id?: number;
  info_point_code?: string;
  info_point_building_name?: string;
  info_point_floor_name?: string;
  info_point_room_name?: string;
  source?: 'MANUAL' | 'STATIC';
  link_label?: string;
  verification_state?: PortLinkState;
  verification_reason_code?: string;
  verification_level?: 'NONE' | 'PANEL_ONLY' | 'SWITCH_ONLY' | 'DUAL_SIGNAL';
  panel_status?: string;
  panel_jumper_uid?: string;
  panel_observed_at?: string;
  switch_admin_status?: string;
  switch_oper_status?: string;
  switch_observed_at?: string;
  verified_at?: string;
  status?: string;
  version?: number;
  dtu_id?: number;
  dtu_code?: string;
  dtu_panel_id?: string;
  mapping_actual_jumper_uid?: string | null;
  mapping_expected_jumper_uid?: string | null;
  mapping_pending_jumper_uid?: string | null;
  mapping_applied_jumper_uid?: string | null;
  mapping_sync_status?: 'PENDING' | 'PUBLISHED' | 'APPLIED' | 'FAILED' | string;
  mapping_version?: number | null;
  pending_mapping_version?: number | null;
  applied_mapping_version?: number | null;
  mapping_last_published_at?: string | null;
  mapping_applied_at?: string | null;
  mapping_last_error_code?: number | null;
  mapping_last_error_message?: string | null;
}

export interface PortStatus {
  portId: number;
  plannedLinkId?: number | null;
  plannedPeerId?: number | null;
  state: PortLinkState;
  reasonCode?: string | null;
}

export interface RackVisualizationSnapshot {
  rack: RackRecord;
  devices: RackDevice[];
  deviceDetails: DeviceDetail[];
  plannedLinks: PortLink[];
  portStatuses: PortStatus[];
  alerts: Record<string, unknown>[];
}
