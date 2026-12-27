import type { Cable, XY } from '../types/campus';

export function newCable(): Cable {
  return {
    code: '', query: { a: -1, z: -1, start: null, end: null, tolerance: 4, via: [] },
    reviewed: false, segments: [],
    cores: Array.from({ length: 12 }, () => ({ status: 'UNKNOWN', aPort: '', zPort: '', remark: '' }))
  };
}

export function pathD(points: XY[]) {
  return points.length ? 'M' + points.map(([x, y]) => x + ',' + y).join(' ') : '';
}

export function distance(points: XY[]) {
  return points.slice(1).reduce((sum, p, i) => sum + Math.hypot(p[0] - points[i][0], p[1] - points[i][1]), 0);
}

export function center(points: XY[]): XY {
  const xs = points.map(p => p[0]), ys = points.map(p => p[1]);
  return [(Math.min(...xs) + Math.max(...xs)) / 2, (Math.min(...ys) + Math.max(...ys)) / 2];
}

export function touches(cable: Cable, index: number) {
  return cable.query.a === index || cable.query.z === index;
}
