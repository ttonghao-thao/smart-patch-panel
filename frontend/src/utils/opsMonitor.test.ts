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

  it('formats DTU metrics for display', () => {
    expect(formatMonitorUptime(280000)).toBe('4分钟');
    expect(formatMonitorUptime(280000000)).toBe('3天 5小时 46分钟');
    expect(normalizePercent('35.50')).toBe(35.5);
    expect(signalLevel(-45)).toBe(5);
    expect(signalLevel(-85)).toBe(1);
  });
});
