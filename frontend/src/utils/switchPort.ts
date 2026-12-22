import { portStateMeta } from './portOverview';

export const adminLabels: Record<string, string> = {
  UP: '已启用', DOWN: '已禁用', TESTING: '测试中', UNKNOWN: '管理未知'
};
export const operLabels: Record<string, string> = {
  UP: '链路已建立', DOWN: '链路未建立', TESTING: '测试中', DORMANT: '等待激活',
  NOTPRESENT: '组件缺失', LOWERLAYERDOWN: '下层链路中断', UNKNOWN: '链路未知'
};

export function statusKey(value?: string) {
  return value?.replace(/_/g, '').toUpperCase() || 'UNKNOWN';
}

export function linkView(admin?: string, oper?: string, historical = false) {
  const a = statusKey(admin);
  const o = statusKey(oper);
  const management = adminLabels[a] || adminLabels.UNKNOWN;
  const link = operLabels[o] || operLabels.UNKNOWN;
  if (historical) return {
    management: '历史观测', link: '当前链路未知', tone: 'warning',
    note: `上次记录为${management}、${link}。请检查设备在线情况与采集时间。`
  };
  if (a === 'DOWN' && o === 'UP') return {
    management, link, tone: 'warning', note: '管理与运行状态不一致，请重新采集并复核配置。'
  };
  const note = a === 'DOWN' ? '端口配置为关闭，请确认是否计划停用。'
    : o === 'UP' ? '链路已建立，业务连通性仍需单独验证。'
    : o === 'DOWN' && a === 'UP' ? '端口允许工作。若预期有终端在线，请检查对端供电和跳线。'
    : '请核对接口状态与最近采集记录。';
  return { management, link, note, tone: o === 'UP' ? 'success' : o === 'DOWN' ? 'info' : 'warning' };
}

export function overviewLink(port: Record<string, any>) {
  return linkView(port.adminStatus, port.operStatus,
    port.telemetryKnown === false && ['UP', 'DOWN'].includes(port.operStatus));
}

export function panelPeer(port: Record<string, any>) {
  return port.plannedPeerDeviceType === 'ELECTRONIC_PATCH_PANEL' && !!port.plannedPeerPortId;
}

export function wiringLabel(port: Record<string, any>) {
  if (panelPeer(port)) {
    if (port.state === 'CORRECT') return 'RFID 匹配';
    if (port.state === 'PENDING') return '核验中';
    return '核验' + portStateMeta(port.state).label;
  }
  return port.state === 'DIRECT' ? '直连信息点' : portStateMeta(port.state).label;
}
