import type { CadPosition } from '../types/cadRecognition';

export interface DrawingScale {
  method: 'AUTO' | 'UNIT' | 'TWO_POINT';
  originalUnit: string;
  unit: string;
  raster: boolean;
  canUseUnits: boolean;
  widthMeters?: number;
  heightMeters?: number;
  metersPerDrawingUnit?: number;
  calibration: { knownMeters?: number; reviewedAt?: string; reviewedBy?: string };
  revision?: number;
  versionNo?: number;
  active?: boolean;
}

export type Calibration = { method: DrawingScale['method']; unit?: string; knownMeters?: number;
  x1?: number; y1?: number; x2?: number; y2?: number; imageWidth?: number; imageHeight?: number };

export function distanceMeters(scale: DrawingScale, points: CadPosition[]) {
  const [a, b] = points;
  if (!a || !b || !scale.widthMeters || !scale.heightMeters) return;
  return Math.hypot((a[0] - b[0]) * scale.widthMeters, (a[1] - b[1]) * scale.heightMeters) / 100;
}

export function scaleBar(meters: number | undefined, pixels: number) {
  if (!meters || meters <= 0 || pixels <= 0) return;
  const limit = meters * Math.min(128, pixels * .75) / pixels;
  if (!Number.isFinite(limit) || limit <= 0) return;
  const base = 10 ** Math.floor(Math.log10(limit));
  const length = base * (limit >= 5 * base ? 5 : limit >= 2 * base ? 2 : 1);
  const label = length < 1 ? Number((length * 100).toPrecision(4)) + ' cm' : Number(length.toPrecision(4)) + ' m';
  return { label, pixels: length / meters * pixels };
}
