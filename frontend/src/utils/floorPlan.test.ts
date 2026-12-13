import { describe, expect, it } from 'vitest';
import { activeMap, inPlan, normalizeInfoPoint, normalizeMarker, projectFeatures, rackLocations } from './floorPlan';

describe('published floor plan', () => {
  it('skips inactive, foreign and unbound CAD sheets while accepting formal manual images', () => {
    const asset = { floor_id: 3, id: 23, file_url: '/uploads/map.svg', source_type: 'CAD_IMPORT', asset_type: 'CAD_SVG' };
    const valid = { ...asset, source_sheet_id: 8, is_active: true };
    const invalid = [asset, { ...asset, source_sheet_id: 8 }, { ...valid, is_active: false }, { ...valid, floor_id: 2 }];
    expect(activeMap(invalid, 3)).toBeUndefined();
    expect(activeMap([...invalid, valid], 3)?.sourceSheetId).toBe(8);
    expect(activeMap([{ id: 22, floorId: 3, fileUrl: '/uploads/map.png', contentType: 'image/png' }], 3)?.id).toBe(22);
  });

  it('distinguishes a real edge position from missing or invalid coordinates', () => {
    expect(inPlan(0, 100)).toBe(true);
    expect(inPlan(normalizeMarker({ x_percent: null }).xPercent, 10)).toBe(false);
    expect(inPlan(0, normalizeInfoPoint({ yPercent: '' }).yPercent)).toBe(false);
    expect(inPlan(-1, 90)).toBe(false);
    expect(inPlan(101, 50)).toBe(false);
  });

  it('uses registered geometry exactly once and ignores ambiguous, unbound or off-plan cabinets', () => {
    const base = { id: 1, featureType: 'CABINET', sheetId: 5, targetId: 77, xPercent: 0, yPercent: 10 };
    const registration = { targetSheetKey: 'main', method: 'AFFINE', anchors: [
      { sourceX: 0, sourceY: 0, targetX: 15, targetY: 5 },
      { sourceX: 10, sourceY: 0, targetX: 25, targetY: 5 },
      { sourceX: 0, sourceY: 10, targetX: 15, targetY: 15 }
    ] };
    const projected = projectFeatures([
      base, { ...base, sheetId: 4, targetId: 78, targetSheetId: 5, registration },
      { ...base, sheetId: 4, targetId: 79 }, { ...base, targetId: 80, xPercent: -1 },
      { ...base, targetId: undefined }, { ...base, targetId: 81, featureType: 'DEVICE' },
      { ...base, targetId: 82, coordinateStatus: 'SOURCE_ONLY' },
      { ...base, targetId: 83 }, { ...base, targetId: 83, xPercent: 35 }
    ], 5);
    expect([...rackLocations(projected)]).toEqual([[77, [0, 10]], [78, [15, 15]]]);
  });
});
