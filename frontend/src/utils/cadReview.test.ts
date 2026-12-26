import { describe, expect, it } from 'vitest';
import type { CadPosition } from '../types/cadRecognition';
import { deletionImpact, eligibleForAssignment, groupByReason, groupSize, isWithdrawn, pointInRings } from './cadReview';

const square = (x: number, y: number, size: number): CadPosition[] =>
  [[x, y], [x + size, y], [x + size, y + size], [x, y + size], [x, y]];

describe('cadReview batch helpers', () => {
  it('treats skipped, merged and excluded rows as withdrawn but keeps new rows assignable', () => {
    expect(isWithdrawn({ selected: true, action: 'SKIP' })).toBe(true);
    expect(isWithdrawn({ selected: false, action: 'CREATE' })).toBe(true);
    expect(isWithdrawn({ selected: true, action: 'CREATE' })).toBe(false);
    expect(eligibleForAssignment({ selected: true, action: 'CREATE' })).toBe(true);
    expect(eligibleForAssignment({ selected: true, action: 'CREATE', mergedIntoId: 4 })).toBe(false);
    expect(eligibleForAssignment({ selected: true, action: 'SKIP' })).toBe(false);
    expect(eligibleForAssignment({ selected: false, action: 'CREATE' })).toBe(false);
  });

  it('finds points inside a room boundary and excludes holes', () => {
    const rings = [square(10, 10, 40), square(20, 20, 8)];
    expect(pointInRings([30, 45], rings)).toBe(true);
    expect(pointInRings([24, 24], rings)).toBe(false);
    expect(pointInRings([5, 30], rings)).toBe(false);
    expect(pointInRings([80, 80], rings)).toBe(false);
    // Points exactly on the lower or right edge count as outside, so neighbours never share a wall point.
    expect(pointInRings([25, 25], [square(0, 0, 50)])).toBe(true);
    expect(pointInRings([25, 50], [square(0, 0, 50)])).toBe(false);
    expect(pointInRings([1, 1], [])).toBe(false);
  });

  it('groups held-back candidates by code and keeps other floors apart', () => {
    const groups = groupByReason([
      { kind: 'POINT', id: 3, reason: '坐标尚未配准到主图', code: 'COORDINATE_UNREGISTERED' },
      { kind: 'ROOM', id: 2, reason: '坐标尚未配准到主图', code: 'COORDINATE_UNREGISTERED' },
      { kind: 'POINT', id: 90, reason: '坐标尚未配准到主图', code: 'COORDINATE_UNREGISTERED' },
      { kind: 'FLOOR', id: 1, reason: '楼层号缺失或为0', code: 'FLOOR_NUMBER_MISSING' },
      { kind: 'POINT', id: 4, reason: '旧接口没有代码' }
    ], new Set([2]), new Set([3, 4]));
    expect(groups.map(group => [group.code, groupSize(group)])).toEqual([
      ['COORDINATE_UNREGISTERED', 3], ['FLOOR_NUMBER_MISSING', 1], ['旧接口没有代码', 1]]);
    expect(groups[0]).toMatchObject({ rooms: [2], points: [3], elsewhere: 1 });
    expect(groups[2]?.points).toEqual([4]);
  });

  it('describes the side effects of a deletion', () => {
    expect(deletionImpact({ affectedPoints: 0, unmergedSources: 0 })).toBe('');
    expect(deletionImpact({ affectedPoints: 3, unmergedSources: 1 })).toBe('3 个信息点将失去房间归属并取消确认；1 个合并来源点将恢复为待复核的新建候选');
  });
});

it('excludes all outer edges, vertices and hole boundaries from suggested ownership', () => {
  const rings = [square(10, 10, 40), square(20, 20, 8)];
  for (const xy of [[10,10], [10,25], [50,25], [35,10], [35,50], [20,21], [23,28], [28,26], [22,20]] as CadPosition[]) {
    expect(pointInRings(xy, rings)).toBe(false);
  }
});
