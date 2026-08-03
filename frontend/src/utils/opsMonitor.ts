export type MonitorRange = '1h' | '24h' | '7d';

export function formatMonitorUptime(value: unknown) {
  const ms = Number(value || 0);
  if (!Number.isFinite(ms) || ms < 0 || ms >= 1_000_000_000_000) {
    return '运行时间数据异常';
  }
  const totalSeconds = Math.floor(ms / 1000);
  const days = Math.floor(totalSeconds / 86400);
  const hours = Math.floor((totalSeconds % 86400) / 3600);
  const minutes = Math.floor((totalSeconds % 3600) / 60);
  const seconds = totalSeconds % 60;
  return `${days}天 ${hours}小时 ${minutes}分钟 ${seconds}秒`;
}

export function normalizePercent(value: unknown) {
  const numeric = Number(value);
  if (!Number.isFinite(numeric)) {
    return 0;
  }
  return Math.max(0, Math.min(100, Math.round(numeric * 10) / 10));
}

export function normalizeMetric(value: unknown) {
  const numeric = Number(value);
  return Number.isFinite(numeric) ? Math.round(numeric * 10) / 10 : 0;
}

export function signalLevel(value: unknown) {
  const signal = Number(value);
  if (!Number.isFinite(signal)) {
    return 0;
  }
  if (signal > -50) return 5;
  if (signal > -60) return 4;
  if (signal > -70) return 3;
  if (signal > -80) return 2;
  return 1;
}

export function networkLabel(type?: string) {
  const value = String(type || '').toLowerCase();
  if (value === 'wifi') return 'WiFi';
  if (value === '4g') return '4G';
  if (value === '5g') return '5G';
  if (value === 'ethernet') return '以太网';
  return value || '-';
}

export function statusLabel(status?: string) {
  const value = String(status || '').toLowerCase();
  if (value === 'online' || value === 'normal') return '在线';
  if (value === 'weak') return '信号弱';
  if (value === 'offline') return '离线';
  return status || '-';
}

export function rs485Label(status?: string) {
  const value = String(status || '').toLowerCase();
  if (value === 'normal') return '正常';
  if (value === 'busy') return '繁忙';
  if (value === 'error') return '错误';
  return status || '-';
}

export function rangeLabel(range: MonitorRange) {
  return range === '1h' ? '1小时' : range === '24h' ? '24小时' : '7天';
}
