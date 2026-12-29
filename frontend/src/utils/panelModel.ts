export function isPanelModel(category?: string) {
  return category === 'ELECTRONIC_PATCH_PANEL' || category === 'PASSIVE_PATCH_PANEL';
}

export function panelModelLabel(category?: string, medium?: string) {
  if (!isPanelModel(category)) return '';
  const kind = category === 'ELECTRONIC_PATCH_PANEL' ? '电子' : '普通';
  return kind + (medium === 'FIBER' ? '光纤' : '铜缆') + '配线架';
}
