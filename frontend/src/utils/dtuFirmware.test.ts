import { describe, expect, it } from 'vitest';
import dtuManageSource from '../pages/DtuManagePage.vue?raw';
import { firmwareStats, formatFirmwareSize, otaUiStatus } from './dtuFirmware';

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

  it('uses backend firmware upload and OTA upgrade APIs instead of browser blob URLs', () => {
    expect(dtuManageSource).toContain('/dtus/firmware/upload');
    expect(dtuManageSource).toContain('/ota-upgrade');
    expect(dtuManageSource).toContain('canOperate');
    expect(dtuManageSource).toContain("['ADMIN', 'OPERATOR']");
    expect(dtuManageSource).not.toContain('URL.createObjectURL');
    expect(dtuManageSource).not.toContain('blob:');
  });
});
