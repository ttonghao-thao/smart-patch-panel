import { describe, expect, it } from 'vitest';
import { createRackGeometry, fittedPanelSize, getDeviceRect, UNIT_HEIGHT_PRESETS } from './rackGeometry';
import { isRackRangeAvailable } from './rackWorkbench';

describe('rack rendering geometry', () => {
  it.each([22, 37, 42, 5])('builds %iU with three symmetric holes per rail per unit', (capacity) => {
    const rack = createRackGeometry(capacity, UNIT_HEIGHT_PRESETS.normal);
    expect(rack.installation.height).toBe(capacity * 60);
    expect(rack.outerHeight - rack.installation.height).toBe(36);
    expect(rack.rows.map(({ unit }) => unit)).toEqual(Array.from({ length: capacity }, (_, index) => capacity - index));
    expect(rack.rows.flatMap(({ holes }) => holes.flat()).length).toBe(capacity * 6);
    for (const { top, holes: [left, right] } of rack.rows) {
      expect(left).toHaveLength(3);
      expect(right).toHaveLength(3);
      expect(left.map(({ y }) => y - top - rack.installation.y)).toEqual([4, 23, 42]);
      left.forEach((hole, index) => {
        expect(right[index]).toEqual({ ...hole, x: rack.outerWidth - hole.x - hole.width });
        expect(hole.y + hole.height).toBeLessThan(rack.installation.y + top + 60);
      });
    }
  });

  it.each([UNIT_HEIGHT_PRESETS.normal, UNIT_HEIGHT_PRESETS.large])('fits the highest, lowest and multi-U panels at %ipx/U', (unitHeight) => {
    const rack = createRackGeometry(42, unitHeight);
    const top = getDeviceRect(rack, { uStart: 42, uHeight: 1 });
    const bottom = getDeviceRect(rack, { uStart: 1, uHeight: 1 });
    expect(top).toEqual({ x: 0, y: 0, width: 500 * (unitHeight / 60), height: unitHeight });
    expect(bottom.y + bottom.height).toBe(rack.installation.height);
    expect(getDeviceRect(rack, { uStart: 20, uHeight: 2 })).toMatchObject({ y: 21 * unitHeight, height: 2 * unitHeight });
    expect(getDeviceRect(rack, { uStart: 9, uHeight: 4 })).toMatchObject({ y: 30 * unitHeight, height: 4 * unitHeight });
  });

  it('scales the frame and holes with the panel', () => {
    const normal = createRackGeometry(42, UNIT_HEIGHT_PRESETS.normal);
    const large = createRackGeometry(42, UNIT_HEIGHT_PRESETS.large);
    expect(large.outerWidth).toBeCloseTo(normal.outerWidth * 1.2);
    expect(large.outerHeight).toBeCloseTo(normal.outerHeight * 1.2);
    expect(large.perspectiveDepth).toBeCloseTo(normal.perspectiveDepth * 1.2);
    const normalHole = normal.rows[3].holes[1][2];
    const largeHole = large.rows[3].holes[1][2];
    for (const key of ['x', 'y', 'width', 'height'] as const) {
      expect(largeHole[key]).toBeCloseTo(normalHole[key] * 1.2);
    }
  });

  it('keeps real labels, folded row boundaries and continuous multi-U devices in compact mode', () => {
    const rack = createRackGeometry(42, 60, [42, 41, 20, 19, 4]);
    expect(rack.installation.height).toBe(300);
    expect(rack.rows.map(({ unit, folded }) => [unit, folded])).toEqual([
      [42, false], [41, false], [20, true], [19, false], [4, true]
    ]);
    expect(getDeviceRect(rack, { uStart: 19, uHeight: 2 })).toMatchObject({ y: 120, height: 120 });
    expect(createRackGeometry(42, 60, []).rows).toEqual([]);
  });

  it('fits wide and narrow image content without distorting the port coordinate box', () => {
    expect(fittedPanelSize(500, 60, 1000, 120)).toEqual({ width: 500, height: 60 });
    expect(fittedPanelSize(500, 180, 1000, 240)).toEqual({ width: 500, height: 120 });
    expect(fittedPanelSize(500, 120, 200, 120)).toEqual({ width: 200, height: 120 });
  });

  it('retains the placement validation for overflow and overlapping devices', () => {
    expect(isRackRangeAvailable(42, [], 42, 2)).toBe(false);
    expect(isRackRangeAvailable(42, [{ id: '21', uStart: 20, uHeight: 2 }], 21, 1)).toBe(false);
  });
});
