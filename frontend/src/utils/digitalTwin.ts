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

export function planSize(ratio: number, width: number, depth: number) {
  return { width: Math.min(width, depth * ratio), depth: Math.min(depth, width / ratio) };
}

export function rackScenePosition([x, y]: [number, number], size: { width: number; depth: number }): ScenePoint {
  return { x: (x / 100 - .5) * size.width, z: (y / 100 - .5) * size.depth };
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

function clamp(value: number, min: number, max: number) {
  return Math.min(max, Math.max(min, value));
}
