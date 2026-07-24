import { describe, expect, it } from 'vitest';
import adminLayoutSource from '../layout/AdminLayout.vue?raw';
import firmwareUpgradeSource from '../pages/FirmwareUpgradePage.vue?raw';
import routerSource from '../router/index.ts?raw';
import { firmwareStats, formatFirmwareSize, otaErrorLabel, otaPhaseLabel, otaUiStatus } from './dtuFirmware';

describe('dtu firmware helpers', () => {
  it('normalizes ota status from current version and DTU reports', () => {
    expect(otaUiStatus({ firmware_version: 'v1.0.0' }, { firmwareVersion: 'v1.2.0' })).toBe('pending');
    expect(otaUiStatus({ firmware_version: 'v1.2.0' }, { firmwareVersion: 'v1.2.0' })).toBe('done');
    expect(otaUiStatus({ otaStatus: 'DOWNLOADING', firmware_version: 'v1.0.0' }, { firmwareVersion: 'v1.2.0' })).toBe('upgrading');
    expect(otaUiStatus({ otaStatus: 'FAILED', firmware_version: 'v1.0.0' }, { firmwareVersion: 'v1.2.0' })).toBe('failed');
    expect(otaUiStatus({ otaStatus: 'SUCCESS', firmware_version: 'v1.0.0' }, { firmwareVersion: 'v1.2.0' })).toBe('done');
    expect(otaUiStatus({ firmware_version: 'v1.0.0', target_firmware_version: 'v1.2.0' })).toBe('pending');
  });

  it('computes dashboard stats for firmware rollout', () => {
    const uploaded = { firmwareVersion: 'v2.0.0' };
    expect(firmwareStats([
      { firmware_version: 'v1.0.0' },
      { firmware_version: 'v2.0.0' },
      { firmware_version: 'v1.0.0', otaStatus: 'FLASHING' },
      { firmware_version: 'v1.0.0', otaStatus: 'FAILED' }
    ], uploaded)).toEqual({ total: 4, pending: 1, upgrading: 1, done: 1, failed: 1 });
  });

  it('formats firmware package sizes', () => {
    expect(formatFirmwareSize(1024)).toBe('1.0 KB');
    expect(formatFirmwareSize(1048576)).toBe('1.0 MB');
  });

  it('maps protocol OTA phases and error codes', () => {
    expect(otaPhaseLabel('VERIFYING')).toBe('校验中');
    expect(otaPhaseLabel('FLASHING')).toBe('写入中');
    expect(otaErrorLabel(1022)).toBe('1022 · 固件校验失败');
    expect(otaErrorLabel('1025', 'disk full')).toContain('存储空间不足');
  });

  it('adds a system firmware page backed by the monitor DTU identity source', () => {
    expect(adminLayoutSource).toContain("path: '/system/firmware-upgrade', label: '固件升级'");
    expect(routerSource).toContain("path: 'system/firmware-upgrade', component: FirmwareUpgradePage");
    expect(firmwareUpgradeSource).toContain("http.get('/ops-monitor/dtus')");
  });

  it('uses backend firmware upload and OTA APIs with administrator permission checks', () => {
    expect(firmwareUpgradeSource).toContain('/dtus/firmware/upload');
    expect(firmwareUpgradeSource).toContain('/ota-upgrade');
    expect(firmwareUpgradeSource).toContain('canOperate');
    expect(firmwareUpgradeSource).toContain("['SUPER_ADMIN', 'ADMIN']");
    expect(firmwareUpgradeSource).not.toContain('URL.createObjectURL');
    expect(firmwareUpgradeSource).not.toContain('blob:');
  });
});
