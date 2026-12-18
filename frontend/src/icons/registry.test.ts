import { describe, expect, it } from 'vitest'
import { icons, defaults, resolveIcon, markerImage, searchIcons, ink } from './registry'
describe('offline icons', () => {
  it('resolves every built-in and separates device and point dictionaries', () => {
    for (const context of ['point','device'] as const) {
      for (const [code,key] of Object.entries(defaults[context])) expect(resolveIcon(context,{code}).key).toBe(key)
    }
    expect(resolveIcon('device',{code:'AP'}).key).toBe('mdi:devices')
    expect(resolveIcon('point',{code:'AP',iconKey:'unknown'}).key).toBe('mdi:access-point')
    expect(resolveIcon('point',{code:'ap'}).key).toBe('mdi:dots-horizontal-circle')
  })
  it('finds localized, alias and key matches', () => {
    expect(icons.length).toBe(73)
    for (const q of ['无线覆盖','WIFI','mdi:access-point']) expect(searchIcons('网络通信',q)[0].key).toBe('mdi:access-point')
    expect(searchIcons('通用','无线覆盖')).toEqual([])
  })
  it('renders trusted paths and separates status from catalog color', () => {
    const entry = {iconKey:'mdi:phone',color:'#abcdef'}
    expect(ink('url(x)')).toBe('#255db0')
    for (const state of [true,false]) {
      const svg = decodeURIComponent(markerImage(entry,state))
      expect(svg).toContain(resolveIcon('point',entry).path)
      expect(svg).toContain('#abcdef')
      expect(svg).toContain(state ? '#16804a' : '#df6b16')
    }
  })
})
