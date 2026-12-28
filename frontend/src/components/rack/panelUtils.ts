import type { DevicePort, PortStatus } from '../../types/rackWorkbench';

export const PORT_STATUS_COLOR: Record<PortStatus, string> = {
  passive: '#0284c7',
  direct: '#0d9488',
  idle: '#94a3b8',
  pending: '#64748b',
  'illegal-connect': '#ef4444',
  'illegal-disconnect': '#3b82f6',
  normal: '#22c55e',
  error: '#ef4444',
  unknown: '#eab308'
};

export function portColor(port: DevicePort) {
  return PORT_STATUS_COLOR[port.status] || PORT_STATUS_COLOR.unknown;
}

export function statusLabel(status?: PortStatus) {
  return {
    passive: '普通配线架 · 已规划',
    direct: '直连信息点',
    idle: '空闲',
    pending: '核验中',
    normal: '正确连接',
    'illegal-connect': '非法插入',
    'illegal-disconnect': '非法拔出',
    error: '错误',
    unknown: '未知'
  }[status || 'unknown'];
}

export function portTooltip(port: DevicePort) {
  const planned = port.status === 'direct' ? '直连信息点' : port.plannedLinkedTo ? `${port.plannedLinkedTo.deviceId}/${port.plannedLinkedTo.portId}` : '无';
  const evidence = port.rfid ? ` · ${port.rfid.warning || 'RFID'} · 实测 ${port.rfid.uid || '—'} · 期望 ${port.rfid.expectedUid || '—'}` : '';
  return `${port.portName}${evidence} · ${statusLabel(port.status)}\n规划连接：${planned}`;
}

export function businessPorts(ports: DevicePort[]) {
  return ports.filter((port) => ['RJ45', 'SFP', 'SFP+'].includes(port.type));
}

export function auxPorts(ports: DevicePort[]) {
  return ports.filter((port) => !['RJ45', 'SFP', 'SFP+'].includes(port.type));
}
