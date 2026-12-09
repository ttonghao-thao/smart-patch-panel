import type { RackDevice } from '../types/rackWorkbench';
import type { Rect } from './rackLayout';

export const UNIT_HEIGHT_PRESETS = { normal: 60, large: 72 } as const;
export type UnitHeightPreset = keyof typeof UNIT_HEIGHT_PRESETS;
export const DEFAULT_UNIT_HEIGHT = UNIT_HEIGHT_PRESETS.normal;

// Standard-mode dimensions in CSS px. The portrait frame and the rack opening
// are scaled together; the front panel width includes its edges over the rails.
const STANDARD = {
  installationWidth: 500,
  frameWidth: 60,
  railWidth: 24,
  railOverlap: 10,
  capHeight: 18,
  perspectiveInset: 58,
  perspectiveDepth: 54,
  holeWidth: 9,
  holeHeight: 14,
  holeOffsets: [4, 23, 42],
  edgeWidth: 3,
  labelSize: 11
} as const;
const MIN_FRAME_WIDTH = 24;

export function fittedRackUnitHeight(capacityU: number, width: number, height: number) {
  const openingWidth = STANDARD.installationWidth + 2 * (STANDARD.railWidth - STANDARD.railOverlap);
  const fullWidth = openingWidth + 2 * STANDARD.frameWidth;
  const fullHeight = capacityU * DEFAULT_UNIT_HEIGHT + 2 * STANDARD.capHeight;
  const scale = Math.min(1, width / fullWidth, (width - 2 * MIN_FRAME_WIDTH) / openingWidth, height / fullHeight);
  return Math.max(1, DEFAULT_UNIT_HEIGHT * scale);
}

export function createRackGeometry(capacityU: number, unitHeight: number, compactUnits?: readonly number[]) {
  const scale = unitHeight / DEFAULT_UNIT_HEIGHT;
  const frameWidth = Math.max(MIN_FRAME_WIDTH, STANDARD.frameWidth * scale);
  const railWidth = STANDARD.railWidth * scale;
  const capHeight = STANDARD.capHeight * scale;
  const installationX = frameWidth + railWidth - STANDARD.railOverlap * scale;
  const installationWidth = STANDARD.installationWidth * scale;
  const unitNumbers = compactUnits ?? Array.from({ length: capacityU }, (_, index) => capacityU - index);
  const installationHeight = unitNumbers.length * unitHeight;
  const installation: Rect = { x: installationX, y: capHeight, width: installationWidth, height: installationHeight };
  const outerWidth = installationWidth + 2 * installationX;
  const outerHeight = installationHeight + 2 * capHeight;
  const holeWidth = STANDARD.holeWidth * scale;
  const holeHeight = STANDARD.holeHeight * scale;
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
    perspectiveInset: STANDARD.perspectiveInset * scale,
    perspectiveDepth: Math.min(STANDARD.perspectiveDepth * scale, installationHeight / 3),
    edgeWidth: STANDARD.edgeWidth * scale,
    // Retain legibility in the full-rack view as the font shrinks with each U.
    labelSize: Math.min(unitHeight * 0.8, STANDARD.labelSize * scale + 7 * Math.max(0, 1 - scale)),
    rows: unitNumbers.map((unit, index) => ({
      unit,
      top: index * unitHeight,
      folded: index > 0 && unitNumbers[index - 1] - unit > 1,
      holes: [leftRailX, rightRailX].map((railX) => STANDARD.holeOffsets.map((offset) => ({
        x: railX + (railWidth - holeWidth) / 2,
        y: capHeight + index * unitHeight + offset * scale,
        width: holeWidth,
        height: holeHeight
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
