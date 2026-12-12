const defaultRearImages: Readonly<Record<string, string>> = {
  ELECTRONIC_PATCH_PANEL: '/device-panels/default-panel-1u-24-rear.png',
  CABLE_MANAGER: '/device-panels/default-cable-1u-rear.png',
  DTU: '/device-panels/default-dtu-1u-rear.png',
  SWITCH: '/device-panels/default-sw-1u-24-rear.png'
};

export function deviceRearImageUrl(deviceCategory?: string | null, customUrl?: string | null, uHeight?: number | null) {
  if (customUrl) return customUrl;
  if (deviceCategory === 'SWITCH' && uHeight === 2) return '/device-panels/default-sw-2u-48-rear.png';
  return deviceCategory ? defaultRearImages[deviceCategory] : undefined;
}
