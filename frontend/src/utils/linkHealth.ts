export const healthLabels = { FAULT: '故障', WARNING: '预警', UNKNOWN: '未知', NORMAL: '正常' };
export type Health = keyof typeof healthLabels;
export interface LinkFilter {
  linkId?: number;
  pointId?: number;
  devicePortId?: number;
  dtuId?: number;
  trapId?: number;
  macEventId?: number;
  alertId?: number;
}
export interface LinkResult {
  rfid?: import('../types/rackVisualization').RackRfid;
  planned_link_id: number;
  info_point_id?: number; registered_count?: number;
  location: string;
  rack_id: number; panel_rack_id?:number; port_b_id?:number; cross_rack?:boolean; switch_path?:string; panel_path?:string; link_domain?:string; controlling_dtu_id?:number;
  panel_type?: string | null;
  wiring_confirmed_at?: string | null;
  wiring_confirmed_by?: string | null;
  port_a_id: number;
  status: Health;
  computed_at?: string;
  evidence: {
    rfid?: string; management?: string; business?: string; terminal?: string; quality?: string;
    diagnosis?: string; panel_observed_at?: string; last_poll_time?: string; uid?: string;
    speed_mbps?: number; baseline_mbps?: number; crc_delta?: number; vct?: string; test_time?: string;
    candidate_names?: string[]; candidates?: number[]; expected_mac?: string; switch_port_id?: number; lost_event_id?: number;
  };
  timeline: {
    id: number; observed_at: string; diagnosis: string; fact_id?: number; trap_id?: number;
    mac_event_id?: number; port_check?: string; port_check_diagnostic?: string; checked_at?: string; candidates: number[]; uid?: string; mac?: string;
  }[];
}
export interface LinkPage {
  total: number;
  rows: LinkResult[];
  history?: { planned_link_id: number; plan_version: string; location: string; diagnosis: string; observed_at: string; port_check_diagnostic?: string }[];
  alerts: { id: number; title: string; lifecycle_status: string; parent_alert_id?: number; recovered_at?: string }[];
}
const labels: Record<string,string> = {
  NOT_APPLICABLE:'不适用',
  ...healthLabels, UP:'UP', DOWN:'DOWN', FAILED:'失败', ONLINE:'在线', OFFLINE:'离线', UNREACHABLE:'DTU 不可达',
  IDLE:'空闲', CORRECT:'正确连接', ERROR:'核验异常', MATCH:'符合登记', LOST:'未观测到登记 MAC', PENDING:'核验中',
  VCT_FAULT:'近期 VCT 检测异常', CONNECT:'跳线插入', DISCONNECT:'跳线拔出', MOVE:'跳线移动',
  ILLEGAL_CONNECT:'非法插入', ILLEGAL_DISCONNECT:'非法拔出',
  DEGRADED:'质量下降，建议检查接头并按需执行 VCT', AMBIGUOUS:'多个候选，无法确定改线端口',
  SUSPECTED_SWITCH_PORT_MOVE:'疑似交换机侧改线，请现场确认', DISCONNECTED_DOWN:'物理断开证据一致',
  DISCONNECTED_UP:'拔出后仍持续 UP，疑似接线与规划不符', CONNECTED_UP:'接通证据一致',
  UID_MISMATCH_UP:'UID 不匹配且业务接通，请检查违规接线', MANAGEMENT_ONLY:'管理通信异常，业务仍接通',
  TERMINAL_OR_CABLE:'UID 未变，请检查终端或线缆', UNCONFIRMED:'证据不足', TRAP_ONLY:'未匹配到插拔事件'
};
export function linkLabel(value?: string) {
  return value ? labels[value] || value : '未知';
}
