const defaultRearImages: Readonly<Record<string, string>> = {
  ELECTRONIC_PATCH_PANEL: '/device-panels/panel-rear.png',
  CABLE_MANAGER: '/device-panels/panel-rear.png',
  DTU: '/device-panels/dtu.rear.png',
  SWITCH: '/device-panels/s-default-rear.png'
};

export function deviceRearImageUrl(deviceCategory?: string | null, customUrl?: string | null) {
  return customUrl || (deviceCategory ? defaultRearImages[deviceCategory] : undefined);
}
