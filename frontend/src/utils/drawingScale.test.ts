import { describe, expect, it } from 'vitest';
import { distanceMeters, scaleBar, type DrawingScale } from './drawingScale';

describe('图纸比例', () => {
  const scale: DrawingScale = { method: 'AUTO', originalUnit: 'UNKNOWN', unit: 'UNKNOWN', raster: false,
    canUseUnits: true, calibration: {} };
  it('缺少比例或终点时不显示估算值', () => {
    expect(distanceMeters(scale, [[0, 0], [100, 100]])).toBeUndefined();
    expect(distanceMeters({ ...scale, widthMeters: 6, heightMeters: 4 }, [[0, 0]])).toBeUndefined();
    expect(scaleBar(undefined, 600)).toBeUndefined();
    expect(scaleBar(6, 0)).toBeUndefined();
  });
  it('按实际宽高独立换算百分比坐标', () => {
    expect(distanceMeters({ ...scale, widthMeters: 6, heightMeters: 4 }, [[25, 0], [75, 100]])).toBe(5);
  });
  it('放大后更新标尺并支持厘米', () => {
    expect(scaleBar(10, 1000)).toEqual({ label: '1 m', pixels: 100 });
    expect(scaleBar(10, 2000)).toEqual({ label: '50 cm', pixels: 100 });
  });
});
