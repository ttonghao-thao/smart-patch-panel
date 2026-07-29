import { describe, expect, it } from 'vitest';
import type { DigitalTwinRack } from '../types/operationsScreen';
import { rackSceneDimensions, rackScenePositions, ratioPercent, sceneSignature } from './digitalTwin';

describe('digital twin scene helpers', () => {
  it('calculates bounded percentages and handles empty totals', () => {
    expect(ratioPercent(45, 60)).toBe(75);
    expect(ratioPercent(3, 0)).toBe(0);
    expect(ratioPercent(120, 100)).toBe(100);
    expect(ratioPercent(-10, 100)).toBe(0);
  });

  it('normalizes explicit rack layout coordinates into the scene', () => {
    const racks = [
      { id: 1, code: 'R1', name: 'R1', x: 10, z: 20 },
      { id: 2, code: 'R2', name: 'R2', x: 30, z: 40 }
    ] satisfies DigitalTwinRack[];
    expect(rackScenePositions(racks)).toEqual([
      { x: -2.7, z: -1.25 },
      { x: 2.7, z: 1.25 }
    ]);
  });

  it('uses a stable centered grid when no rack layout coordinates exist', () => {
    const racks = Array.from({ length: 4 }, (_, index) => ({
      id: index + 1,
      code: `R${index + 1}`,
      name: `机柜 ${index + 1}`
    })) satisfies DigitalTwinRack[];
    expect(rackScenePositions(racks)).toEqual([
      { x: -0.46, z: -0.39 },
      { x: 0.46, z: -0.39 },
      { x: -0.46, z: 0.39 },
      { x: 0.46, z: 0.39 }
    ]);
  });

  it('creates a serializable signature for nullable scene values', () => {
    expect(sceneSignature({ floor: 1, rack: undefined })).toBe('{"floor":1,"rack":null}');
  });

  it('maps real rack dimensions into bounded floor geometry', () => {
    expect(rackSceneDimensions({
      id: 1,
      code: 'R1',
      name: '标准机柜',
      width: 0.8,
      depth: 1.1,
      height: 2.1
    })).toEqual({
      width: 0.44800000000000006,
      depth: 0.528,
      height: 1.008
    });
    expect(rackSceneDimensions({
      id: 2,
      code: 'R2',
      name: '越界尺寸',
      width: 10,
      depth: 10,
      height: 10
    })).toEqual({
      width: 0.78,
      depth: 0.88,
      height: 1.2
    });
  });
});
