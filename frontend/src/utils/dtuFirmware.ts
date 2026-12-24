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
  ota_error_code?: string | number;
  ota_restart_required?: string | boolean;
  ota_response_success?: string | boolean;
};

export function otaUiStatus(row: FirmwareRow, uploaded?: FirmwarePackageInfo): OtaUiStatus {
  const otaStatus = String(row.otaStatus || row.ota_status || '').toUpperCase();
  const currentVersion = String(row.firmware_version || row.firmwareVersion || '').trim();
  const targetVersion = String(uploaded?.firmwareVersion || row.target_firmware_version || row.targetFirmwareVersion || '').trim();
  const errorCode = String(row.ota_error_code ?? '').trim();
  if (targetVersion && currentVersion === targetVersion) {
    return 'done';
  }
  if (['1021', '1022', '1023', '1024', '1025'].includes(errorCode)) {
    return 'failed';
  }
  if (['DOWNLOADING', 'VERIFYING', 'FLASHING'].includes(otaStatus)) {
    return 'upgrading';
  }
  if (otaStatus === 'FAILED') {
    return 'failed';
  }
  if (otaStatus === 'SUCCESS') {
    return targetVersion ? 'upgrading' : 'idle';
  }
  if (targetVersion && (String(row.ota_restart_required).toLowerCase() === 'true'
      || String(row.ota_response_success).toLowerCase() === 'true')) {
    return 'upgrading';
  }
  if (!targetVersion) {
    return 'idle';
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
    SUCCESS: '写入成功，待重启确认',
    FAILED: '升级失败'
  }[status] || '等待升级';
}

export function otaErrorLabel(value?: string | number, message?: string, otaStatus?: string) {
  const code = String(value ?? '').trim();
  const labels: Record<string, string> = {
    '0': '任务已接收或处理完成，等待 REGISTER 确认版本',
    '1021': '已是目标版本，无需重复升级',
    '1022': '固件校验失败，请核对 checksum 后重新打包',
    '1023': '固件下载失败，请检查下载地址和 DTU 网络',
    '1024': '固件写入失败，设备保持原版本',
    '1025': '存储空间不足，请清理设备空间后重试',
    // Protocol v3 4.9 reports unexpected device side failures with the generic code 9999.
    '9999': '设备内部错误，请查看 DTU 日志后重试'
  };
  const label = labels[code];
  if (!code && !message && String(otaStatus || '').toUpperCase() === 'SUCCESS') {
    return '固件写入完成，等待重启后 REGISTER 确认版本';
  }
  if (!code && !message && String(otaStatus || '').toUpperCase() === 'FAILED') {
    return 'DTU 上报升级失败，但未提供错误码';
  }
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
