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

// Six independent lanes per side leave a central area for the link button.
export const CROSS_RACK_PAGE_SIZE = 6;
export function crossRackGap(count: number, withLabels: boolean) {
  if (!count) return 18;
  return 2 * (8 + (count - 1) * 5) + (withLabels ? 52 : 10);
}
export const CROSS_RACK_BRIDGE_HEIGHT = 52;

export interface RackEndpoint {
  x: number;
  y: number;
  top: number;
  bottom: number;
  rack: number;
}

export interface RackSpan {
  left: number;
  right: number;
  top: number;
  bottom: number;
}

export function routeRackLinks(
  pairs: { id: number; from: RackEndpoint; to: RackEndpoint }[],
  spans: RackSpan[]
) {
  const exits = new Map<number, number[]>();
  const slots = new Map<number, number>();
  function exit(port: RackEndpoint, side: number) {
    const key = port.rack * 2 + side;
    const used = exits.get(key) ?? [];
    exits.set(key, used);
    const above = port.y - port.top <= port.bottom - port.y;
    const rack = spans[port.rack];
    for (let i = 0; i < CROSS_RACK_PAGE_SIZE; i++) {
      for (const up of [above, !above]) {
        const y = up ? port.top - 2 - i * 4 : port.bottom + 2 + i * 4;
        if (y < rack.top - 3 || y > rack.bottom + 3 || used.some(v => Math.abs(v - y) < 3)) continue;
        used.push(y);
        return y;
      }
    }
    return port.y;
  }
  return pairs.map(({ id, from, to }) => from.rack < to.rack
    ? { id, a: from, b: to } : { id, a: to, b: from })
    .sort((p,q) => p.a.y - q.a.y || p.b.y - q.b.y || p.id - q.id)
    .map(({ id, a, b }, lane, ordered) => {
      const left = spans[a.rack], right = spans[b.rack];
      const y1 = exit(a, 1), y2 = exit(b, 0);
      const x1 = left.right + 8 + lane * 5;
      const x2 = right.left - 8 - lane * 5;
      const adjacent = b.rack === a.rack + 1;
      let y = left.top - 9 - lane * 7;
      if (adjacent) {
        // Reserve enough space below this label even when all exits share one U.
        const remaining = ordered.slice(lane + 1).filter(p => p.a.rack === a.rack && p.b.rack === b.rack).length;
        const floor = Math.max(left.bottom, right.bottom, left.top + CROSS_RACK_PAGE_SIZE * 22);
        const min = slots.get(a.rack) ?? left.top + 11;
        y = Math.min(floor - 11 - remaining * 22, Math.max(min, (y1 + y2) / 2));
        slots.set(a.rack, y + 22);
      }
      const trunk = `M${x1},${y1} V${y} H${x2} V${y2}`;
      return {
        id, trunk, badge: adjacent ? { x: (left.right + right.left) / 2, y } : undefined,
        d: `M${a.x},${a.y} V${y1} H${x1} V${y} H${x2} V${y2} H${b.x} V${b.y}`
      };
    });
}
