export type PortLinkState = 'PASSIVE' | 'DIRECT' | 'IDLE' | 'PENDING' | 'CORRECT' | 'ERROR' | 'UNKNOWN';
export type RackViewMode = '2d' | '3d';

export interface RackRecord {
  id: number;
  roomId?: number | null;
  roomName?: string | null;
  roomCode?: string | null;
  floorId?: number | null;
  floorName?: string | null;
  buildingId?: number | null;
  buildingName?: string | null;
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
  routeEligible?: boolean;
  genericDevice?: boolean;
  id: number;
  rackId?: number | null;
  deviceId: string;
  deviceType?: string | null;
  sourceType?: 'MANUAL' | 'MQTT';
  customerId?: string | null;
  vendor?: string | null;
  model?: string | null;
  modelId?: number | null;
  ipAddress?: string | null;
  snmpVersion?: string | null;
  snmpCommunity?: string | null;
  startU: number;
  uHeight: number;
  depthMm?: number | null;
  status?: string;
  controllingDtuId?: number | null;
  dtuControllerId?: number | null;
  dtuCode?: string | null;
}

export type RfidDisplay = 'CORRECT' | 'ILLEGAL_CONNECT' | 'ILLEGAL_DISCONNECT' | 'IDLE' | 'UNKNOWN';

export interface RackRfid {
  uid?: string | null;
  expectedUid?: string | null;
  sampledAt?: number | null;
  displayStatus: RfidDisplay;
  physicalStatus?: string;
  abnormalReason?: string;
  evidenceFresh: boolean;
  appliedUid?: string | null;
  pendingUid?: string | null;
  syncStatus?: string;
  complianceStatus?: string;
  alarmType?: string;
  controllingDtuId?: number;
  warning?: string | null;
}

export interface RackPort {
  rfid?: RackRfid | null;
  port_purpose?: string;
  planned_link_id?: number | null;
  id: number;
  device_id?: number | null;
  port_id: number;
  port_name: string;
  port_type?: string | null;
  speed?: string | null;
  status?: string;
  link_state?: PortLinkState;
  planned_peer_id?: number | null;
  verification_state?: PortLinkState;
  in_static_link?: boolean;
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
  system_default?: boolean;
  panel_rear_image_url?: string | null;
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
  route_device_id?: number | null;
  route_device_code?: string | null;
  route_start_u?: number | null;
  rfid?: RackRfid | null;
  switchRackId?: number;
  panelRackId?: number | null;
  switchRackName?: string;
  panelRackName?: string | null;
  crossRack?: boolean;
  controllingDtuId?: number | null;
  switchDomain?: string;
  defaultManagementDomainId?: number | null;
  id: number;
  rack_id: number;
  port_a_id: number;
  port_b_id: number | null;
  port_a_name?: string | null;
  port_b_name?: string | null;
  device_a_id?: string | null;
  device_b_id?: string | null;
  switch_device_id?: string | null;
  switch_start_u?: number | null;
  switch_u_height?: number | null;
  switch_port_id?: number | null;
  switch_port_name?: string | null;
  panel_type?: string | null;
  wiring_confirmed_at?: string | null;
  wiring_confirmed_by?: string | null;
  panel_device_id?: string | null;
  panel_start_u?: number | null;
  panel_u_height?: number | null;
  panel_port_id?: number | null;
  panel_port_name?: string | null;
  info_point_id?: number | null;
  info_point_code?: string | null;
  info_point_building_name?: string | null;
  info_point_floor_name?: string | null;
  info_point_room_name?: string | null;
  source?: 'MANUAL' | 'STATIC';
  link_label?: string;
  verification_state?: PortLinkState;
  verification_reason_code?: string;
  verification_level?: 'NONE' | 'PANEL_ONLY' | 'SWITCH_ONLY' | 'DUAL_SIGNAL';
  panel_status?: string | null;
  panel_jumper_uid?: string | null;
  panel_observed_at?: string | null;
  switch_admin_status?: string | null;
  switch_oper_status?: string | null;
  switch_observed_at?: string | null;
  switch_diagnostic_status?: 'UNBOUND' | 'OFFLINE' | 'STALE' | 'OBSERVED';
  previous_admin_status?: string | null;
  previous_oper_status?: string | null;
  changed_admin_status?: string | null;
  changed_oper_status?: string | null;
  switch_changed_at?: string | null;
  raw_dtu_status?: string | null;
  active_alarm_type?: string | null;
  alarm_active?: boolean | null;
  verified_at?: string | null;
  status?: string;
  version?: number;
  dtu_id?: number | null;
  dtu_code?: string | null;
  dtu_panel_id?: string | null;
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
  rfid?: RackRfid | null;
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
