export type NavigationDevice = Record<string, any>;
export type NavigationType = 'ALL' | 'PASSIVE_PATCH_PANEL' | 'ELECTRONIC_PATCH_PANEL' | 'SWITCH' | 'OTHER';

export type NavigationGroup = {
  key: string;
  label: string;
  deviceType: Exclude<NavigationType, 'ALL'>;
  devices: NavigationDevice[];
  abnormalCount: number;
};

export type NavigationSection = {
  key: string;
  label: string;
  deviceType: Exclude<NavigationType, 'ALL'>;
  groups: NavigationGroup[];
  deviceCount: number;
  abnormalCount: number;
};

export function navigationSectionKey(deviceType: string) {
  return `type:${deviceType}`;
}

export function navigationGroupKey(device: NavigationDevice) {
  if (device.deviceType === 'ELECTRONIC_PATCH_PANEL') {
    return `panel-dtu:${device.dtuId ?? 'orphan'}`;
  }
  if (device.deviceType === 'PASSIVE_PATCH_PANEL') return `passive-rack:${device.rackId ?? 'unplaced'}`;
  if (device.deviceType !== 'SWITCH') return `other-rack:${device.rackId ?? 'unplaced'}`;
  return `switch-rack:${device.rackId ?? 'unplaced'}`;
}

export function plannedDtuSummary(device: NavigationDevice) {
  const relations = Array.isArray(device.plannedDtuRelations) ? device.plannedDtuRelations : [];
  const labels = relations
    .map((relation: NavigationDevice) => relation.dtuCode)
    .filter(Boolean)
    .filter((value: string, index: number, values: string[]) => values.indexOf(value) === index);
  return labels.length ? `规划关联：${labels.join('、')}` : '未建立规划 DTU 关联';
}

export function buildNavigationSections(
  devices: NavigationDevice[],
  navigationType: NavigationType,
  rawKeyword: string
): NavigationSection[] {
  const keyword = rawKeyword.trim().toLowerCase();
  const visible = devices.filter((device) => {
    if (device.deviceType === 'DTU') return false;
    if (navigationType !== 'ALL' && navigationCategory(device) !== navigationType) return false;
    if (!keyword) return true;
    const plannedDtus = Array.isArray(device.plannedDtuRelations)
      ? device.plannedDtuRelations.flatMap((relation: NavigationDevice) => [relation.dtuCode, relation.customerId])
      : [];
    return [
      device.deviceId, device.dtuCode, device.customerId, device.rackCode, device.rackName,
      device.modelCode, device.buildingName, device.floorName, device.roomName, ...plannedDtus
    ]
      .filter(Boolean)
      .join(' ')
      .toLowerCase()
      .includes(keyword);
  });

  return (['ELECTRONIC_PATCH_PANEL', 'PASSIVE_PATCH_PANEL', 'SWITCH', 'OTHER'] as const)
    .filter((deviceType) => navigationType === 'ALL' || navigationType === deviceType)
    .map((deviceType) => buildSection(visible.filter((device) => navigationCategory(device) === deviceType), deviceType))
    .filter((section) => section.deviceCount > 0);
}

export function navigationCategory(device: NavigationDevice) {
  if (device.deviceType === 'ELECTRONIC_PATCH_PANEL' || device.deviceType === 'PASSIVE_PATCH_PANEL' || device.deviceType === 'SWITCH') return device.deviceType;
  return 'OTHER';
}

function buildSection(
  devices: NavigationDevice[],
  deviceType: Exclude<NavigationType, 'ALL'>
): NavigationSection {
  const grouped = new Map<string, NavigationDevice[]>();
  devices.forEach((device) => {
    const key = navigationGroupKey(device);
    const items = grouped.get(key) || [];
    items.push(device);
    grouped.set(key, items);
  });

  const groups = Array.from(grouped.entries()).map(([key, items]) => {
    const sorted = [...items].sort(deviceType === 'ELECTRONIC_PATCH_PANEL' ? comparePanels : compareSwitches);
    return {
      key,
      label: groupLabel(sorted[0], deviceType),
      deviceType,
      devices: sorted,
      abnormalCount: sorted.reduce((sum, device) => sum + deviceAbnormalCount(device), 0)
    };
  }).sort((left, right) => {
    const leftOrphan = left.key.endsWith(':orphan') || left.key.endsWith(':unplaced');
    const rightOrphan = right.key.endsWith(':orphan') || right.key.endsWith(':unplaced');
    if (leftOrphan !== rightOrphan) return leftOrphan ? 1 : -1;
    return left.label.localeCompare(right.label, 'zh-CN', { numeric: true });
  });

  return {
    key: navigationSectionKey(deviceType),
    label: deviceType === 'PASSIVE_PATCH_PANEL' ? '普通配线架' : deviceType === 'ELECTRONIC_PATCH_PANEL' ? '配线架' : deviceType === 'SWITCH' ? '交换机' : '其他设备',
    deviceType,
    groups,
    deviceCount: devices.length,
    abnormalCount: groups.reduce((sum, group) => sum + group.abnormalCount, 0)
  };
}

function groupLabel(device: NavigationDevice, deviceType: Exclude<NavigationType, 'ALL'>) {
  if (deviceType === 'ELECTRONIC_PATCH_PANEL') {
    return device.dtuId ? [device.dtuCode || `DTU ${device.dtuId}`, device.customerId].filter(Boolean).join(' · ') : '未归属有效 DTU';
  }
  if (!device.rackId) return deviceType === 'SWITCH' ? '未上架交换机' : '未上架设备';
  return [device.buildingName, device.floorName, device.roomName, device.rackCode || device.rackName]
    .filter(Boolean)
    .join(' / ');
}

function comparePanels(left: NavigationDevice, right: NavigationDevice) {
  return compareNumbers(left.panelPosition, right.panelPosition)
    || compareNumbers(left.panelAddress, right.panelAddress)
    || compareText(left.deviceId, right.deviceId);
}

function compareSwitches(left: NavigationDevice, right: NavigationDevice) {
  return compareNumbers(left.startU, right.startU) || compareText(left.deviceId, right.deviceId);
}

function compareNumbers(left: unknown, right: unknown) {
  const leftNumber = Number(left);
  const rightNumber = Number(right);
  const safeLeft = Number.isFinite(leftNumber) ? leftNumber : Number.MAX_SAFE_INTEGER;
  const safeRight = Number.isFinite(rightNumber) ? rightNumber : Number.MAX_SAFE_INTEGER;
  return safeLeft - safeRight;
}

function compareText(left: unknown, right: unknown) {
  return String(left || '').localeCompare(String(right || ''), 'zh-CN', { numeric: true });
}

function deviceAbnormalCount(device: NavigationDevice) {
  return Number(device.errorCount || 0) + Number(device.unknownCount || 0);
}
