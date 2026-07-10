export type OtaUiStatus = 'idle' | 'pending' | 'upgrading' | 'done' | 'failed';

export type FirmwarePackageInfo = {
  firmwareVersion?: string;
  firmwareUrl?: string;
  fileSize?: number;
  checksum?: string;
  checksumType?: string;
  forceUpgrade?: boolean;
};

type FirmwareRow = {
  firmware_version?: string;
  firmwareVersion?: string;
  target_firmware_version?: string;
  targetFirmwareVersion?: string;
  otaStatus?: string;
  ota_status?: string;
};

export function otaUiStatus(row: FirmwareRow, uploaded?: FirmwarePackageInfo): OtaUiStatus {
  const otaStatus = String(row.otaStatus || row.ota_status || '').toUpperCase();
  if (['DOWNLOADING', 'VERIFYING', 'FLASHING'].includes(otaStatus)) {
    return 'upgrading';
  }
  if (otaStatus === 'FAILED') {
    return 'failed';
  }
  if (otaStatus === 'SUCCESS') {
    return 'done';
  }
  const currentVersion = String(row.firmware_version || row.firmwareVersion || '').trim();
  const targetVersion = String(uploaded?.firmwareVersion || row.target_firmware_version || row.targetFirmwareVersion || '').trim();
  if (!targetVersion) {
    return 'idle';
  }
  if (currentVersion && currentVersion === targetVersion) {
    return 'done';
  }
  return 'pending';
}

export function firmwareStats(rows: FirmwareRow[], uploaded?: FirmwarePackageInfo) {
  const stats = { total: rows.length, pending: 0, upgrading: 0, done: 0, failed: 0 };
  rows.forEach((row) => {
    const status = otaUiStatus(row, uploaded);
    if (status === 'pending') stats.pending += 1;
    if (status === 'upgrading') stats.upgrading += 1;
    if (status === 'done') stats.done += 1;
    if (status === 'failed') stats.failed += 1;
  });
  return stats;
}

export function formatFirmwareSize(value: unknown) {
  const bytes = Number(value || 0);
  if (!Number.isFinite(bytes) || bytes <= 0) {
    return '-';
  }
  if (bytes >= 1024 * 1024) {
    return `${(bytes / 1024 / 1024).toFixed(1)} MB`;
  }
  if (bytes >= 1024) {
    return `${(bytes / 1024).toFixed(1)} KB`;
  }
  return `${bytes} B`;
}

export function shortChecksum(value?: string) {
  const checksum = String(value || '');
  return checksum.length > 14 ? `${checksum.slice(0, 12)}...` : checksum || '-';
}
