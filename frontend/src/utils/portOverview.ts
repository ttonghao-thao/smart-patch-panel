import type { TagProps } from 'element-plus';

export type PortState = 'ILLEGAL_CONNECT' | 'ILLEGAL_DISCONNECT' | 'PASSIVE' | 'DIRECT' | 'CORRECT' | 'ERROR' | 'UNKNOWN' | 'PENDING' | 'IDLE';

const STATE_META: Record<PortState, { label: string; type: TagProps['type'] }> = {
  ILLEGAL_CONNECT: { label: '非法插入', type: 'danger' },
  ILLEGAL_DISCONNECT: { label: '非法拔出', type: 'primary' },
  CORRECT: { label: '正确连接', type: 'success' },
  ERROR: { label: '错误', type: 'danger' },
  UNKNOWN: { label: '未知', type: 'warning' },
  PASSIVE: { label: '普通配线架 · 已规划', type: 'info' },
  DIRECT: { label: '直连信息点', type: 'info' },
  PENDING: { label: '核验中', type: 'info' },
  IDLE: { label: '空闲', type: 'info' }
};

export function portStateMeta(state: unknown) {
  return STATE_META[String(state || 'UNKNOWN').toUpperCase() as PortState] || STATE_META.UNKNOWN;
}

// 期望映射下发状态的展示语义。
// 后端 DB 默认值 mapping_sync_status='PENDING'、mapping_version=0，且各 expected/applied 字段为 null；
// 这些"出厂默认"在端口从未配置过期望映射时也如此，直接展示 "PENDING / 0" 会误导成"已有映射待下发"。
// 此处优先识别"未配置"（全空/0），再按 mapping_sync_status 给出业务文案。
export type MappingSyncStatus = 'PENDING' | 'PUBLISHED' | 'APPLIED' | 'FAILED';

const MAPPING_SYNC_META: Record<MappingSyncStatus, { label: string; type: TagProps['type'] }> = {
  PENDING: { label: '待下发', type: 'warning' },
  PUBLISHED: { label: '已发布待确认', type: 'primary' },
  APPLIED: { label: '已确认', type: 'success' },
  FAILED: { label: '失败', type: 'danger' }
};

// 判断端口是否从未配置过期望映射（所有版本/期望字段都为空或 0）。
function isMappingUnconfigured(port: Record<string, any>): boolean {
  const hasVersion = (v: unknown) => v != null && v !== 0 && v !== '';
  return (
    !hasVersion(port.appliedMappingVersion) &&
    !hasVersion(port.mappingVersion) &&
    !hasVersion(port.pendingMappingVersion) &&
    !port.pendingExpectedJumperUid &&
    !port.expectedJumperUid
  );
}

export function mappingSyncMeta(port: Record<string, any> | null | undefined) {
  const p = port || {};
  if (isMappingUnconfigured(p)) {
    return { label: '未配置', type: 'info' as TagProps['type'] };
  }
  const status = String(p.mappingSyncStatus || '').toUpperCase() as MappingSyncStatus;
  return MAPPING_SYNC_META[status] || { label: status || '未知', type: 'info' as TagProps['type'] };
}

// 版本后缀文案：未配置时不拼版本号；否则展示 " · v<pending|applied|mapping>"（取首个非零版本）。
export function mappingVersionSuffix(port: Record<string, any> | null | undefined) {
  const p = port || {};
  if (isMappingUnconfigured(p)) return '';
  const v = p.pendingMappingVersion ?? p.appliedMappingVersion ?? p.mappingVersion;
  return v != null && v !== 0 && v !== '' ? ` · v${v}` : '';
}

const VERIFICATION_REASON: Record<string, string> = {
  AWAITING_EVIDENCE: '等待配线架 RFID 观测',
  PANEL_UID_MATCH: '实测 UID 与平台期望一致',
  PANEL_UID_MISMATCH: '实测 UID 与平台期望不同',
  PANEL_EXPECTED_UID_MISSING: '已检测到跳线，待设置有效期望 UID',
  PANEL_QUERY_PORT_MISSING: '配线架回包缺少目标端口',
  PANEL_QUERY_STALE_REPLY: '配线架回包未提供本次查询的新读数',
  PANEL_QUERY_TIMEOUT: '等待配线架状态回包超时',
  DUAL_SIGNAL_ACTIVE: 'RFID 已连接且交换机端口 UP',
  PANEL_DISCONNECTED: '规划配线架端口未检测到跳线',
  PANEL_ILLEGAL: '配线架上报非法跳线',
  PANEL_EVIDENCE_MISSING: '缺少配线架端口状态',
  PANEL_OFFLINE: '配线架离线',
  PANEL_EVIDENCE_STALE: '配线架证据已过期',
  PANEL_STATUS_UNKNOWN: '配线架端口状态未知',
  PANEL_JUMPER_UID_MISSING: '配线架未提供有效跳线 UID',
  SWITCH_PORT_UNBOUND: 'SNMP 端口未绑定到规划交换机端口',
  SNMP_UNAVAILABLE: '交换机 SNMP 不可用',
  SNMP_EVIDENCE_STALE: '交换机 SNMP 证据已过期',
  SWITCH_ADMIN_DOWN: '规划交换机端口被管理关闭',
  SWITCH_LINK_DOWN_UNCONFIRMED: '交换机端口 DOWN，无法区分断线或终端关机',
  SWITCH_STATUS_UNKNOWN: '交换机端口状态未知',
  LINK_OR_ENDPOINT_MAPPING_INVALID: '规划链路或端点映射异常',
  SNMP_POLL_FAILED: '交换机 SNMP 采集失败'
};

export function verificationReasonText(reason: unknown) {
  const code = String(reason || '').toUpperCase();
  return VERIFICATION_REASON[code] || code || '—';
}

export function deviceTypeLabel(type: unknown) {
  if (type === 'PASSIVE_PATCH_PANEL') return '普通配线架';
  return String(type) === 'ELECTRONIC_PATCH_PANEL' ? '配线架' : String(type) === 'SWITCH' ? '交换机' : String(type || '-');
}

export function passiveWiringLabel(port: Record<string, any>) {
  if (!port.infoPointCode) return '待绑定信息点';
  return port.wiringConfirmedAt ? '已人工确认' : '待人工确认';
}

export function peerLabel(port: Record<string, any>) {
  if (port.state === 'DIRECT' && port.routeDeviceCode) {
    return `经 ${port.routeDeviceCode} · U${port.routeStartU} → ${port.infoPointCode || '信息点'}`;
  }
  if (port.state === 'DIRECT') return `直连 · ${port.infoPointCode || '信息点'}`;
  const device = port.plannedPeerDeviceId;
  const businessPort = port.plannedPeerBusinessPortId;
  const name = port.plannedPeerPortName;
  if (!device || !businessPort) return '—';
  return `${device} / ${name || `P${businessPort}`}（${businessPort}）`;
}

export const portPurposes = [
  { value: 'BUSINESS', label: '业务' }, { value: 'MANAGEMENT', label: '管理' },
  { value: 'CONSOLE', label: 'Console' }, { value: 'CONTROL', label: '控制' },
  { value: 'POWER', label: '电源' }, { value: 'OTHER', label: '其他' }, { value: 'UNKNOWN', label: '待核对' }
] as const;

export type SwitchPurposeRequest = {
  purpose: typeof portPurposes[number]['value'] | 'MODEL';
  expectedVersion: string;
};

export function portPurposeLabel(value?: string) {
  return portPurposes.find(option => option.value === value)?.label || '未关联';
}
