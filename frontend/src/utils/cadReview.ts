import type { CadPosition } from '../types/cadRecognition';

export type ReasonGroup = { code: string; reason: string; rooms: number[]; points: number[]; elsewhere: number };

type ReasonItem = { kind: 'FLOOR' | 'ROOM' | 'POINT'; id: number; reason: string; code?: string };
type ReviewRow = { selected: boolean; action: string; mergedIntoId?: number };

/** Candidates that will not be published: skipped, merged into another point, or excluded from the review. */
export function isWithdrawn(row: Pick<ReviewRow, 'selected' | 'action'>) {
  return !row.selected || row.action === 'SKIP';
}

/** Only new, included and unmerged points can be assigned to a room. */
export function eligibleForAssignment(row: ReviewRow) {
  return row.selected && row.action === 'CREATE' && !row.mergedIntoId;
}

/** Ray casting in sheet percentages. A point counts as inside the outer ring and outside every hole. */
export function pointInRings(point: CadPosition, rings: CadPosition[][]) {
  for (const ring of rings) {
    for (let i = 1; i < ring.length; i++) {
      const [x, y] = ring[i - 1], [u, v] = ring[i];
      const dx = u - x, dy = v - y;
      const t = Math.max(0, Math.min(1, ((point[0] - x) * dx + (point[1] - y) * dy) / (dx * dx + dy * dy || 1)));
      if (Math.hypot(point[0] - x - t * dx, point[1] - y - t * dy) <= 0.0001) return false;
    }
  }
  const inRing = (ring: CadPosition[]) => {
    let inside = false;
    for (let i = 0, j = ring.length - 1; i < ring.length; j = i++) {
      const [xi, yi] = ring[i];
      const [xj, yj] = ring[j];
      if ((yi > point[1]) !== (yj > point[1]) && point[0] < (xj - xi) * (point[1] - yi) / (yj - yi) + xi) inside = !inside;
    }
    return inside;
  };
  const outer = rings[0];
  if (!outer) return false;
  return inRing(outer) && !rings.slice(1).some(inRing);
}

/** Groups held-back candidates by the server's reason code. Only rows of the open floor can be selected. */
export function groupByReason(items: ReasonItem[], roomIds: Set<number>, pointIds: Set<number>): ReasonGroup[] {
  const groups = new Map<string, ReasonGroup>();
  for (const item of items) {
    const code = item.code || item.reason;
    const group = groups.get(code) ?? { code, reason: item.reason, rooms: [], points: [], elsewhere: 0 };
    if (item.kind === 'ROOM' && roomIds.has(item.id)) group.rooms.push(item.id);
    else if (item.kind === 'POINT' && pointIds.has(item.id)) group.points.push(item.id);
    else group.elsewhere++;
    groups.set(code, group);
  }
  const size = (group: ReasonGroup) => group.rooms.length + group.points.length + group.elsewhere;
  return [...groups.values()].sort((a, b) => size(b) - size(a));
}

export function groupSize(group: ReasonGroup) {
  return group.rooms.length + group.points.length + group.elsewhere;
}

export function deletionImpact(plan: { affectedPoints: number; unmergedSources: number }) {
  const parts: string[] = [];
  if (plan.affectedPoints) parts.push(`${plan.affectedPoints} 个信息点将失去房间归属并取消确认`);
  if (plan.unmergedSources) parts.push(`${plan.unmergedSources} 个合并来源点将恢复为待复核的新建候选`);
  return parts.join('；');
}
