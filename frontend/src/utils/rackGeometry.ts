import type { RackDevice } from '../types/rackWorkbench';
import type { Rect } from './rackLayout';

export const UNIT_HEIGHT_PRESETS = { normal: 60, large: 72 } as const;
export type UnitHeightPreset = keyof typeof UNIT_HEIGHT_PRESETS;
export const DEFAULT_UNIT_HEIGHT = UNIT_HEIGHT_PRESETS.normal;

// Millimetres on the dimensioned mounting face, measured across the outside of both rails.
const MOUNTING_FACE = {
  unitHeight: 44.45,
  width: 482.6,
  railWidth: 18,
  holeSize: 10,
  holePitch: 15
} as const;
const FIRST_HOLE_TOP = (MOUNTING_FACE.unitHeight - MOUNTING_FACE.holeSize - 2 * MOUNTING_FACE.holePitch) / 2;
const HOLE_OFFSETS = [FIRST_HOLE_TOP, FIRST_HOLE_TOP + MOUNTING_FACE.holePitch, FIRST_HOLE_TOP + 2 * MOUNTING_FACE.holePitch];

// Decorative cabinet and label dimensions at the standard zoom in CSS px.
const CABINET = {
  frameWidth: 60,
  capHeight: 18,
  perspectiveInset: 58,
  perspectiveDepth: 54,
  edgeWidth: 3,
  labelSize: 11
} as const;
const MIN_FRAME_WIDTH = 24;

export function fittedRackUnitHeight(capacityU: number, width: number, height: number) {
  const mountingWidth = MOUNTING_FACE.width * DEFAULT_UNIT_HEIGHT / MOUNTING_FACE.unitHeight;
  const fullWidth = mountingWidth + 2 * CABINET.frameWidth;
  const fullHeight = capacityU * DEFAULT_UNIT_HEIGHT + 2 * CABINET.capHeight;
  const scale = Math.min(1, width / fullWidth, (width - 2 * MIN_FRAME_WIDTH) / mountingWidth, height / fullHeight);
  return Math.max(1, DEFAULT_UNIT_HEIGHT * scale);
}

export function createRackGeometry(capacityU: number, unitHeight: number, compactUnits?: readonly number[]) {
  const scale = unitHeight / DEFAULT_UNIT_HEIGHT;
  const pixelsPerMm = unitHeight / MOUNTING_FACE.unitHeight;
  const frameWidth = Math.max(MIN_FRAME_WIDTH, CABINET.frameWidth * scale);
  const railWidth = MOUNTING_FACE.railWidth * pixelsPerMm;
  const capHeight = CABINET.capHeight * scale;
  const installationWidth = MOUNTING_FACE.width * pixelsPerMm;
  const unitNumbers = compactUnits ?? Array.from({ length: capacityU }, (_, index) => capacityU - index);
  const installationHeight = unitNumbers.length * unitHeight;
  const installation: Rect = { x: frameWidth, y: capHeight, width: installationWidth, height: installationHeight };
  const outerWidth = installationWidth + 2 * frameWidth;
  const outerHeight = installationHeight + 2 * capHeight;
  const holeSize = MOUNTING_FACE.holeSize * pixelsPerMm;
  const leftRailX = frameWidth;
  const rightRailX = outerWidth - frameWidth - railWidth;
  return {
    capacityU,
    compact: compactUnits !== undefined,
    unitHeight,
    outerWidth,
    outerHeight,
    installation,
    capHeight,
    railWidth,
    leftRailX,
    rightRailX,
    perspectiveInset: CABINET.perspectiveInset * scale,
    perspectiveDepth: Math.min(CABINET.perspectiveDepth * scale, installationHeight / 3),
    edgeWidth: CABINET.edgeWidth * scale,
    // Retain legibility in the full-rack view as the font shrinks with each U.
    labelSize: Math.min(unitHeight * 0.8, CABINET.labelSize * scale + 7 * Math.max(0, 1 - scale)),
    rows: unitNumbers.map((unit, index) => ({
      unit,
      top: index * unitHeight,
      folded: index > 0 && unitNumbers[index - 1] - unit > 1,
      holes: [leftRailX, rightRailX].map((railX) => HOLE_OFFSETS.map((offset) => ({
        x: railX + (railWidth - holeSize) / 2,
        y: capHeight + index * unitHeight + offset * pixelsPerMm,
        width: holeSize,
        height: holeSize
      })))
    }))
  };
}

export type RackGeometry = ReturnType<typeof createRackGeometry>;

export function getDeviceRect(geometry: RackGeometry, device: Pick<RackDevice, 'uStart' | 'uHeight'>): Rect {
  const start = Math.max(1, Number(device.uStart || 1));
  const height = Math.max(1, Number(device.uHeight || 1));
  const highestUnit = start + height - 1;
  const row = geometry.compact
    ? Math.max(0, geometry.rows.findIndex(({ unit }) => unit === highestUnit))
    : geometry.capacityU - highestUnit;
  return { x: 0, y: row * geometry.unitHeight, width: geometry.installation.width, height: height * geometry.unitHeight };
}

export function fittedPanelSize(width: number, height: number, imageWidth: number, imageHeight: number) {
  const scale = Math.min(width / imageWidth, height / imageHeight);
  return { width: imageWidth * scale, height: imageHeight * scale };
}
