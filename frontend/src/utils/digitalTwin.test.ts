import { describe, expect, it } from 'vitest';
import type { DigitalTwinRack, DigitalTwinSceneData } from '../types/operationsScreen';
import { rackSceneDimensions, rackScenePositions, ratioPercent, sceneSignature } from './digitalTwin';

describe('digital twin scene helpers', () => {
  it('calculates bounded percentages and handles empty totals', () => {
    expect(ratioPercent(45, 60)).toBe(75);
    expect(ratioPercent(3, 0)).toBeNull();
    expect(ratioPercent(0, 48)).toBe(0);
    expect(ratioPercent(9, 48)).toBe(18.8);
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

  it('changes the scene signature for geometry without rebuilding it for timestamps or operating status', () => {
    const scene: DigitalTwinSceneData = {
      building: { id: 1, name: '研发楼' },
      floors: [{
        id: 3, floor_no: 1, name: '一层', room_count: 1, rack_count: 1, device_count: 1,
        dtu_total: 1, dtu_online: 1, alert_count: 0, rooms: [],
        racks: [{ id: 4, code: 'R1', name: '机柜', x: null, width: 0.8 }]
      }],
      generatedAt: '2026-11-30T01:00:00Z'
    };
    const signature = sceneSignature(scene);
    scene.generatedAt = '2026-11-30T01:00:30Z';
    scene.floors[0].dtu_online = 0;
    scene.floors[0].alert_count = 1;
    scene.floors[0].racks[0].alert_count = 1;
    expect(sceneSignature(scene)).toBe(signature);
    scene.floors[0].racks[0].width = 1.1;
    expect(sceneSignature(scene)).not.toBe(signature);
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
