import type { DigitalTwinRack, DigitalTwinSceneData } from '../types/operationsScreen';

export interface ScenePoint {
  x: number;
  z: number;
}

export interface SceneRackDimensions {
  width: number;
  depth: number;
  height: number;
}

export function ratioPercent(value: number, total: number) {
  if (!Number.isFinite(value) || !Number.isFinite(total) || total <= 0) {
    return null;
  }
  return Math.min(100, Math.max(0, Math.round((value / total) * 1000) / 10));
}

export function rackScenePositions(racks: DigitalTwinRack[]): ScenePoint[] {
  if (!racks.length) {
    return [];
  }
  const positioned = racks.filter(hasRackCoordinates);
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

export function sceneSignature(data: DigitalTwinSceneData) {
  return JSON.stringify([
    data.building.id,
    data.floors.map((floor) => [
      floor.id,
      floor.floor_no,
      floor.racks.map((rack) => [rack.id, rack.x, rack.z, rack.rotation_y, rack.width, rack.depth, rack.height])
    ])
  ]);
}

export function hasRackCoordinates(rack: DigitalTwinRack) {
  return finite(rack.x) && finite(rack.z);
}

export function rackSceneDimensions(rack: DigitalTwinRack, floorHeight = 1.42): SceneRackDimensions {
  const realWidth = clamp(Number(rack.width) || 0.8, 0.35, 1.6);
  const realDepth = clamp(Number(rack.depth) || 1.1, 0.45, 2);
  const realHeight = clamp(Number(rack.height) || 2.1, 1, 2.8);
  return {
    width: clamp(realWidth * 0.56, 0.25, 0.78),
    depth: clamp(realDepth * 0.48, 0.3, 0.88),
    height: clamp(realHeight * 0.48, 0.62, floorHeight - 0.22)
  };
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

function clamp(value: number, min: number, max: number) {
  return Math.min(max, Math.max(min, value));
}
