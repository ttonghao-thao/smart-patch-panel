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
  // cellular is the protocol v3 value; 4g and 5g stay labelled for DTUs that predate it.
  if (value === 'cellular') return '蜂窝网络';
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

const MINUTE = 60_000;
const HOUR = 3_600_000;
const DAY = 86_400_000;

// 将后端 ISO-8601（UTC，如 2026-08-09T00:38:01.658Z）格式化为浏览器本地时区的
// YYYY-MM-DD HH:mm:ss，避免直接显示 UTC 导致与系统时间相差数小时。
export function formatDateTime(value: unknown): string {
  if (value === null || value === undefined || value === '') return '-';
  const date = new Date(String(value));
  if (Number.isNaN(date.getTime())) return String(value);
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`;
}

// 1 小时窗口每步后退/前进 30 分钟；24 小时每步 24 小时；7 天不支持滚动。
export function stepMillis(range: MonitorRange): number | null {
  if (range === '1h') return 30 * MINUTE;
  if (range === '24h') return DAY;
  return null;
}

// 窗口结束时刻对齐到桶边界：1 小时对齐到分钟，24 小时对齐到整点。
export function alignEnd(range: MonitorRange, ts: number): number {
  const step = range === '1h' ? MINUTE : HOUR;
  return Math.floor(ts / step) * step;
}

// 左边界不早于 7 天前（数据库仅保留 7 天）。
export function clampEndForBackward(range: MonitorRange, end: number): number {
  const step = stepMillis(range);
  if (step === null) return end;
  const sevenDaysAgo = Date.now() - 7 * DAY;
  const windowSize = range === '1h' ? HOUR : DAY;
  // 左端 = end - step - windowSize；若早于 7 天前则夹紧 end
  const minEnd = sevenDaysAgo + step + windowSize;
  return Math.max(end, minEnd);
}

// ◀ 后退一步：end 减去步进，并夹紧不早于 7 天前。
export function stepBackward(range: MonitorRange, end: number): number {
  const step = stepMillis(range);
  if (step === null) return end;
  return clampEndForBackward(range, end - step);
}

// ▶ 前进一步：end 加步进；若超过“现在”则返回 null（表示已回到最新）。
export function stepForward(range: MonitorRange, end: number): number | null {
  const step = stepMillis(range);
  if (step === null) return null;
  const next = alignEnd(range, end + step);
  return next >= alignEnd(range, Date.now()) ? null : next;
}

function pad(value: number): string {
  return String(value).padStart(2, '0');
}

// 窗口标签：1 小时显示 HH:MM — HH:MM；24 小时显示 MM-DD HH:00 ~ MM-DD HH:00。
export function formatWindowLabel(range: MonitorRange, end: number | null | undefined): string {
  if (range === '7d') return '最近 7 天 · 小时桶';
  if (end === null || end === undefined) return range === '1h' ? '最近 1 小时' : '最近 24 小时';
  const endDate = new Date(end);
  const windowMs = range === '1h' ? HOUR : DAY;
  const startDate = new Date(end - windowMs + 1);
  if (range === '1h') {
    return `${pad(startDate.getHours())}:${pad(startDate.getMinutes())} — ${pad(endDate.getHours())}:${pad(endDate.getMinutes())}`;
  }
  return `${pad(startDate.getMonth() + 1)}-${pad(startDate.getDate())} ${pad(startDate.getHours())}:00 ~ ${pad(endDate.getMonth() + 1)}-${pad(endDate.getDate())} ${pad(endDate.getHours())}:00`;
}
