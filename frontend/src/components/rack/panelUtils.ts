import type { DevicePort, PortStatus } from '../../types/rackWorkbench';

export const PORT_STATUS_COLOR: Record<PortStatus, string> = {
  idle: '#94a3b8',
  normal: '#22c55e',
  error: '#ef4444',
  unknown: '#eab308'
};

export function portColor(port: DevicePort, selected = false) {
  return selected ? '#3b82f6' : PORT_STATUS_COLOR[port.status] || PORT_STATUS_COLOR.unknown;
}

export function statusLabel(status?: PortStatus) {
  return {
    idle: '空闲',
    normal: '正确',
    error: '错误',
    unknown: '未知'
  }[status || 'unknown'];
}

export function portTooltip(port: DevicePort) {
  const planned = port.plannedLinkedTo ? `${port.plannedLinkedTo.deviceId}/${port.plannedLinkedTo.portId}` : '无';
  const actual = port.linkedTo ? `${port.linkedTo.deviceId}/${port.linkedTo.portId}` : '无';
  return `${port.portName} · ${statusLabel(port.status)}\n规划连接：${planned}\n实际连接：${actual}`;
}

export function businessPorts(ports: DevicePort[]) {
  return ports.filter((port) => ['RJ45', 'SFP', 'SFP+'].includes(port.type));
}

export function auxPorts(ports: DevicePort[]) {
  return ports.filter((port) => !['RJ45', 'SFP', 'SFP+'].includes(port.type));
}
