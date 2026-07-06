import type { RackDevice, RackPort } from '../types/rackVisualization';

export interface Rect {
  x: number;
  y: number;
  width: number;
  height: number;
}

export interface PortRect extends Rect {
  centerX: number;
  centerY: number;
}

export function deviceRect(
  device: Pick<RackDevice, 'startU' | 'uHeight'>,
  capacityU: number,
  unitHeight: number,
  x: number,
  width: number
): Rect {
  const startU = Math.max(1, Number(device.startU || 1));
  const uHeight = Math.max(1, Number(device.uHeight || 1));
  const topU = Math.min(capacityU, startU + uHeight - 1);
  return {
    x,
    y: (capacityU - topU) * unitHeight,
    width,
    height: uHeight * unitHeight
  };
}

export function normalizePortRect(port: Partial<RackPort>, panel: Rect): PortRect {
  const width = panel.width * Number(port.width_percent ?? 2.4) / 100;
  const height = panel.height * Number(port.height_percent ?? 18) / 100;
  const centerX = panel.x + panel.width * Number(port.x_percent ?? 50) / 100;
  const centerY = panel.y + panel.height * Number(port.y_percent ?? 50) / 100;
  return {
    x: centerX - width / 2,
    y: centerY - height / 2,
    width,
    height,
    centerX,
    centerY
  };
}

export function cablePath(from: { x: number; y: number }, to: { x: number; y: number }) {
  const middleX = (from.x + to.x) / 2;
  return `M ${from.x} ${from.y} C ${middleX} ${from.y}, ${middleX} ${to.y}, ${to.x} ${to.y}`;
}

