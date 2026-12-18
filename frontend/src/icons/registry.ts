import icons from './mdi.json'

export { icons }
export type Context = 'point' | 'device'
export type Entry = { code?: string; iconKey?: string | null; color?: string | null }
const index = new Map(icons.map(icon => [icon.key, icon]))
export const defaults: Record<Context, Record<string, string>> = {
  point: {
    DATA: 'mdi:ethernet', VOICE: 'mdi:phone', ACCESS_CONTROL: 'mdi:door-closed-lock',
    SURVEILLANCE: 'mdi:cctv', AP: 'mdi:access-point', PRINTER: 'mdi:printer', OTHER: 'mdi:devices'
  },
  device: {
    DTU: 'mdi:chip', ELECTRONIC_PATCH_PANEL: 'mdi:view-grid',
    SWITCH: 'mdi:server-network-outline', CABLE_MANAGER: 'mdi:cable-data'
  }
}
const warned = new Set<string>()
export function resolveIcon(context: Context, entry?: Entry) {
  const key = entry?.iconKey
  if (key && index.has(key)) return index.get(key)!
  if (key && !warned.has(key)) {
    warned.add(key)
    console.warn('类型图标不可用，已使用默认图标', entry?.code)
  }
  return index.get(defaults[context][entry?.code ?? '']) ??
    index.get(context === 'point' ? 'mdi:dots-horizontal-circle' : 'mdi:devices')!
}
export function ink(color?: string | null) {
  return color && /^#[0-9a-f]{6}$/i.test(color) ? color : '#255db0'
}
export function background(color?: string | null) {
  const hex = ink(color)
  const [r,g,b] = [1,3,5].map(i => parseInt(hex.slice(i,i+2),16))
  return r*299 + g*587 + b*114 > 155000 ? '#182941' : '#ffffff'
}
export function searchIcons(category: string, text: string) {
  const term = text.trim().toLowerCase()
  return icons.filter(i => (!category || i.category === category) &&
    [i.key,i.label,...i.keywords].join(' ').toLowerCase().includes(term))
}
const images = new Map<string,string>()
export function markerImage(entry: Entry, confirmed: boolean) {
  const icon = resolveIcon('point',entry)
  const color = ink(entry.color)
  const id = icon.key+color+confirmed
  if (!images.has(id)) {
    const svg = `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 32 32" width="64" height="64"><circle cx="16" cy="16" r="14" fill="${background(color)}" stroke="${confirmed?'#16804a':'#df6b16'}" stroke-width="3"/><path transform="translate(7 7) scale(.75)" fill="${color}" d="${icon.path}"/></svg>`
    images.set(id,'data:image/svg+xml;charset=utf-8,'+encodeURIComponent(svg))
  }
  return images.get(id)!
}
