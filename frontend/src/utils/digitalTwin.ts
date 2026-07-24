import type { DigitalTwinRack } from '../types/operationsScreen';

export interface ScenePoint {
  x: number;
  z: number;
}

export function ratioPercent(value: number, total: number) {
  if (!Number.isFinite(value) || !Number.isFinite(total) || total <= 0) {
    return 0;
  }
  return Math.min(100, Math.max(0, Math.round((value / total) * 100)));
}

export function rackScenePositions(racks: DigitalTwinRack[]): ScenePoint[] {
  if (!racks.length) {
    return [];
  }
  const positioned = racks.filter((rack) => finite(rack.x) && finite(rack.z));
  if (positioned.length === racks.length) {
    const xs = positioned.map((rack) => Number(rack.x));
    const zs = positioned.map((rack) => Number(rack.z));
    const minX = Math.min(...xs);
    const maxX = Math.max(...xs);
    const minZ = Math.min(...zs);
    const maxZ = Math.max(...zs);
    return racks.map((rack) => ({
      x: normalize(Number(rack.x), minX, maxX, -2.7, 2.7),
      z: normalize(Number(rack.z), minZ, maxZ, -1.25, 1.25)
    }));
  }

  const columns = Math.min(5, Math.max(1, Math.ceil(Math.sqrt(racks.length))));
  const rows = Math.ceil(racks.length / columns);
  return racks.map((_, index) => {
    const column = index % columns;
    const row = Math.floor(index / columns);
    return {
      x: (column - (columns - 1) / 2) * 0.92,
      z: (row - (rows - 1) / 2) * 0.78
    };
  });
}

export function sceneSignature(value: unknown) {
  return JSON.stringify(value, (_, field) => field ?? null);
}

function finite(value: unknown) {
  return value !== null && value !== undefined && Number.isFinite(Number(value));
}

function normalize(value: number, min: number, max: number, targetMin: number, targetMax: number) {
  if (max === min) {
    return (targetMin + targetMax) / 2;
  }
  return targetMin + ((value - min) / (max - min)) * (targetMax - targetMin);
}
