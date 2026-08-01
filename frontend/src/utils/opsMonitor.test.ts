import { describe, expect, it } from 'vitest';
import adminLayoutSource from '../layout/AdminLayout.vue?raw';
import routerSource from '../router/index.ts?raw';
import opsMonitorPageSource from '../pages/OpsMonitorPage.vue?raw';
import { formatMonitorUptime, normalizePercent, signalLevel } from './opsMonitor';

describe('operations monitor page contract', () => {
  it('uses DTU ID as the device identifier without SN wording', () => {
    expect(opsMonitorPageSource).toContain('DTU ID');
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
    expect(opsMonitorPageSource).toContain("['SUPER_ADMIN', 'ADMIN', 'OPERATOR']");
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
    expect(opsMonitorPageSource).toContain("http.get('/system/mqtt-configs'");
    expect(opsMonitorPageSource).toContain("http.post('/mqtt/broadcast/discover', { customerId: discoverCustomerId.value })");
    expect(opsMonitorPageSource).toContain('http.get(`/mqtt/broadcast/discover/${encodeURIComponent(requestId)}`)');
    expect(opsMonitorPageSource).toContain('DTU 发现已超时：没有设备返回 REGISTER');
    expect(opsMonitorPageSource).toContain('hasEnabledMqttConfig.value = enabledConfigs.length > 0');
    expect(opsMonitorPageSource).not.toContain('启用 MQTT 客户端并配置 customer_id');
    expect(opsMonitorPageSource).toContain('DTU发现');
    expect(opsMonitorPageSource).toContain('discovering');
  });

  it('manages only custom DTUs and keeps 7.14 discovered DTUs read-only', () => {
    expect(opsMonitorPageSource).toContain("http.post('/dtus', payload)");
    expect(opsMonitorPageSource).toContain('http.put(`/dtus/${currentEditingId}`, payload)');
    expect(opsMonitorPageSource).toContain('http.delete(`/dtus/${target.id}`)');
    expect(opsMonitorPageSource).toContain("record_source?: 'CUSTOM' | 'DISCOVERED'");
    expect(opsMonitorPageSource).toContain("selectedDtu.value?.record_source === 'DISCOVERED'");
    expect(opsMonitorPageSource).toContain('通过 7.14 同步的 DTU 不允许编辑');
    expect(opsMonitorPageSource).toContain('通过 7.14 同步的 DTU 不允许删除');
    expect(opsMonitorPageSource).toContain('新增DTU');
    expect(opsMonitorPageSource).toContain('编辑DTU');
    expect(opsMonitorPageSource).toContain('删除DTU');
  });

  it('formats DTU metrics for display', () => {
    expect(formatMonitorUptime(280000)).toBe('4分钟');
    expect(formatMonitorUptime(280000000)).toBe('3天 5小时 46分钟');
    expect(normalizePercent('35.50')).toBe(35.5);
    expect(signalLevel(-45)).toBe(5);
    expect(signalLevel(-85)).toBe(1);
  });
});
