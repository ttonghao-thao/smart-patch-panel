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

export function otaPhaseLabel(value?: string) {
  const status = String(value || '').toUpperCase();
  return {
    IDLE: '空闲',
    DOWNLOADING: '下载中',
    VERIFYING: '校验中',
    FLASHING: '写入中',
    SUCCESS: '升级成功',
    FAILED: '升级失败'
  }[status] || '等待升级';
}

export function otaErrorLabel(value?: string | number, message?: string) {
  const code = String(value ?? '').trim();
  const labels: Record<string, string> = {
    '0': '指令响应成功',
    '1021': '已是目标版本',
    '1022': '固件校验失败',
    '1023': '固件下载失败',
    '1024': '固件写入失败',
    '1025': '存储空间不足'
  };
  const label = labels[code];
  if (!code && !message) {
    return '-';
  }
  if (label && message) {
    return `${code} · ${label}（${message}）`;
  }
  if (label) {
    return `${code} · ${label}`;
  }
  return message || `错误码 ${code}`;
}
