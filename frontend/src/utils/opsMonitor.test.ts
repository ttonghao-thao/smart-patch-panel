import { describe, expect, it } from 'vitest';
import adminLayoutSource from '../layout/AdminLayout.vue?raw';
import routerSource from '../router/index.ts?raw';
import opsMonitorPageSource from '../pages/OpsMonitorPage.vue?raw';
import {
  alignEnd,
  formatDateTime,
  formatMonitorUptime,
  formatWindowLabel,
  normalizePercent,
  signalLevel,
  stepBackward,
  stepForward,
  stepMillis
} from './opsMonitor';

describe('operations monitor page contract', () => {
  it('uses DTU ID as the device identifier without SN wording', () => {
    expect(opsMonitorPageSource).toContain('device.deviceId || selectedDtu.code')
    expect(opsMonitorPageSource).toContain('查看设备台账');
    expect(opsMonitorPageSource).not.toContain('SN:');
    expect(opsMonitorPageSource).not.toContain('serial_no');
  });

  it('is exposed under the workbench menu as DTU监控大屏', () => {
    expect(routerSource).toContain("path: 'workbench/dtu-monitor'");
    expect(routerSource).toContain("title: 'DTU监控大屏'");
    expect(routerSource).toContain("path: 'system/ops-monitor', redirect: '/workbench/dtu-monitor'");
    expect(adminLayoutSource).toContain("path: '/workbench/dtu-monitor'");
    expect(adminLayoutSource).toContain("label: 'DTU监控大屏'");
  });

  it('uses real refresh API and guards command buttons by operator role', () => {
    expect(opsMonitorPageSource).toContain('/ops-monitor/dtus/${selectedDtuId.value}/refresh');
    expect(opsMonitorPageSource).toContain('statusCommand');
    expect(opsMonitorPageSource).toContain('envCommand');
    expect(opsMonitorPageSource).toContain('canOperate');
    expect(opsMonitorPageSource).toContain("['SUPER_ADMIN', 'ADMIN']");
  });

  it('refreshes the live snapshot every five seconds and the trend every minute', () => {
    expect(opsMonitorPageSource).toContain('const SNAPSHOT_REFRESH_INTERVAL_MS = 5000');
    expect(opsMonitorPageSource).toContain('const TREND_REFRESH_INTERVAL_MS = 60_000');
    expect(opsMonitorPageSource).toContain('void loadSnapshot();');
    expect(opsMonitorPageSource).toContain('void loadTrend();');
    expect(opsMonitorPageSource).toContain('await Promise.all([loadSnapshot(), loadTrend()])');
    expect(opsMonitorPageSource).toContain('async function changeRange(range: MonitorRange)');
    expect(opsMonitorPageSource).toContain('await loadTrend();');
  });

  it('provides tenant-scoped DTU discovery next to refresh', () => {
    expect(opsMonitorPageSource).toContain("http.get('/ops-monitor/customer-options'");
    expect(opsMonitorPageSource).toContain("http.post('/mqtt/broadcast/discover', { customerId: discoverCustomerId.value })");
    expect(opsMonitorPageSource).toContain('http.get(`/mqtt/broadcast/discover/${encodeURIComponent(requestId)}`)');
    expect(opsMonitorPageSource).toContain('DTU 发现已超时：没有设备返回 REGISTER');
    expect(opsMonitorPageSource).toContain('hasEnabledMqttConfig.value = enabledConfigs.length > 0');
    expect(opsMonitorPageSource).not.toContain('启用 MQTT 客户端并配置 customer_id');
    expect(opsMonitorPageSource).toContain('DTU发现');
    expect(opsMonitorPageSource).toContain('discovering');
  });

  it('keeps the DTU monitor read-only and uses MQTT synchronized identities', () => {
    expect(opsMonitorPageSource).not.toContain("http.post('/dtus', payload)");
    expect(opsMonitorPageSource).not.toContain('新增DTU');
    expect(opsMonitorPageSource).not.toContain('编辑DTU');
    expect(opsMonitorPageSource).not.toContain('删除DTU');
    expect(opsMonitorPageSource).not.toContain('数据来源');
    expect(opsMonitorPageSource).toContain(':label="item.code"');
  });

  it('formats DTU metrics for display', () => {
    expect(formatMonitorUptime(280000)).toBe('0天 0小时 4分钟 40秒');
    expect(formatMonitorUptime(280000000)).toBe('3天 5小时 46分钟 40秒');
    expect(formatMonitorUptime(1785773574000)).toBe('运行时间数据异常');
    expect(normalizePercent('35.50')).toBe(35.5);
    expect(signalLevel(-45)).toBe(5);
    expect(signalLevel(-85)).toBe(1);
  });
});

describe('trend window navigation', () => {
  it('uses 30-minute steps for 1h and 24-hour steps for 24h; 7d has no step', () => {
    expect(stepMillis('1h')).toBe(30 * 60_000);
    expect(stepMillis('24h')).toBe(86_400_000);
    expect(stepMillis('7d')).toBeNull();
  });

  it('aligns end to minute bucket for 1h and hour bucket for 24h', () => {
    const messy = new Date('2026-08-07T10:30:45.999Z').getTime();
    const aligned1h = alignEnd('1h', messy);
    expect(new Date(aligned1h).getUTCSeconds()).toBe(0);
    expect(new Date(aligned1h).getUTCMilliseconds()).toBe(0);
    const aligned24h = alignEnd('24h', messy);
    expect(new Date(aligned24h).getUTCMinutes()).toBe(0);
    expect(new Date(aligned24h).getUTCSeconds()).toBe(0);
  });

  it('clamps backward navigation so the window never starts earlier than 7 days ago', () => {
    // 模拟“现在”接近 7 天边界：构造一个 end，使其左端会早于 7 天前
    const now = Date.now();
    const sevenDaysAgo = now - 7 * 86_400_000;
    // end 取 6 天 23 小时前，再后退 30 分钟（1h），左端应被夹紧到不早于 7 天前
    const end = sevenDaysAgo + 23 * 3_600_000;
    const clamped = stepBackward('1h', end);
    const windowLeft = clamped - 3_600_000 + 1;
    expect(windowLeft).toBeGreaterThanOrEqual(sevenDaysAgo);
  });

  it('returns null when forward step reaches the latest window', () => {
    const now = Date.now();
    const alignedNow = alignEnd('1h', now);
    // 从“现在”再前进 30 分钟应返回 null（已最新）
    expect(stepForward('1h', alignedNow)).toBeNull();
    // 从 1 小时前前进一步应回到现在附近（非 null）
    expect(stepForward('1h', alignedNow - 60 * 60_000)).not.toBeNull();
  });

  it('formats window labels per range', () => {
    const end = new Date('2026-08-07T11:30:00.000Z').getTime();
    expect(formatWindowLabel('1h', end)).toMatch(/^\d{2}:\d{2} — \d{2}:\d{2}$/);
    expect(formatWindowLabel('24h', end)).toMatch(/^\d{2}-\d{2} \d{2}:00 ~ \d{2}-\d{2} \d{2}:00$/);
    expect(formatWindowLabel('7d', end)).toBe('最近 7 天 · 小时桶');
    expect(formatWindowLabel('1h', null)).toBe('最近 1 小时');
    expect(formatWindowLabel('24h', undefined)).toBe('最近 24 小时');
  });

  it('page wires navigation controls and sends end param to trend API', () => {
    expect(opsMonitorPageSource).toContain('stepBackward');
    expect(opsMonitorPageSource).toContain('stepForward');
    expect(opsMonitorPageSource).toContain('formatWindowLabel');
    expect(opsMonitorPageSource).toContain('params: { range: currentRange.value, end: trendEnd.value }');
  });
});

describe('formatDateTime local timezone', () => {
  it('returns "-" for empty values and echoes invalid strings', () => {
    expect(formatDateTime(null)).toBe('-');
    expect(formatDateTime(undefined)).toBe('-');
    expect(formatDateTime('')).toBe('-');
    expect(formatDateTime('not-a-date')).toBe('not-a-date');
  });

  it('formats an ISO timestamp in local timezone as YYYY-MM-DD HH:mm:ss', () => {
    const iso = '2026-08-09T00:38:01.658Z';
    const date = new Date(iso);
    const pad = (n: number) => String(n).padStart(2, '0');
    const expected = `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`;
    expect(formatDateTime(iso)).toBe(expected);
    // 关键：UTC 输入不得原样以 Z 结尾返回，必须转换为本地时区
    expect(formatDateTime(iso)).not.toMatch(/Z$/);
    expect(formatDateTime(iso)).toMatch(/^\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}$/);
  });

  it('page formats heartbeat time through formatDateTime instead of raw ISO', () => {
    expect(opsMonitorPageSource).toContain("最后心跳：{{ formatDateTime(device.heartbeatTime) }}");
    expect(opsMonitorPageSource).not.toContain("{{ device.heartbeatTime || '-' }}");
  });
});
