import { describe, expect, it } from 'vitest';
import { cablePath, deviceRect, normalizePortRect } from './rackLayout';

describe('rack layout', () => {
  it('places a device from bottom-based U coordinates into the SVG rack', () => {
    expect(deviceRect({ startU: 40, uHeight: 2 }, 42, 20, 100, 500)).toEqual({
      x: 100,
      y: 20,
      width: 500,
      height: 40
    });
  });

  it('normalizes percentage port geometry inside a device panel', () => {
    expect(normalizePortRect({
      x_percent: 50,
      y_percent: 40,
      width_percent: 4,
      height_percent: 20
    }, { x: 100, y: 20, width: 500, height: 40 })).toEqual({
      x: 340,
      y: 32,
      width: 20,
      height: 8,
      centerX: 350,
      centerY: 36
    });
  });

  it('creates a curved cable path between two port centers', () => {
    expect(cablePath({ x: 10, y: 20 }, { x: 110, y: 80 })).toBe(
      'M 10 20 C 60 20, 60 80, 110 80'
    );
  });
});
