import { cadTransform } from './cadGeometryView';
import type { CadGeometry, CadPosition, CadRegistration } from '../types/cadRecognition';

export interface MapAsset {
  id: number;
  floorId: number;
  fileName: string;
  fileUrl: string;
  contentType?: string;
  assetType?: 'RASTER' | 'CAD_SVG' | 'CAD_RASTER';
  sourceType?: 'MANUAL_UPLOAD' | 'CAD_IMPORT';
  sourceSheetId?: number;
  versionNo?: number;
  active?: boolean;
}

export type MarkerType = 'INFO_POINT' | 'NORMAL_ROOM' | 'WIRING_ROOM';
export interface FloorMarker {
  id: number;
  floorId: number;
  markerType: MarkerType;
  label?: string;
  xPercent: number;
  yPercent: number;
  targetType?: string;
  targetId?: number;
  targetCode?: string;
  targetName?: string;
  targetNormalRoom?: boolean;
  targetWiringRoom?: boolean;
}

export interface InfoPointDetail {
  id?: number;
  floorId?: number;
  roomId?: number;
  mapAssetId?: number;
  code?: string;
  name?: string;
  hostName?: string;
  location?: string;
  department?: string;
  personName?: string;
  macAddress?: string;
  ipAddress?: string;
  phone?: string;
  importanceLevel?: string;
  serviceType?: string;
  status?: string;
  xPercent?: number;
  yPercent?: number;
  buildingName?: string;
  floorName?: string;
  floorNo?: number;
  roomName?: string;
  roomCode?: string;
  roomType?: string;
}

export type PublishedDrawingFeature = {
  id: number; sheetId: number; targetSheetId?: number; registration?: CadRegistration; featureType: string;
  geometry?: CadGeometry; plannedPath?: CadGeometry; xPercent?: number; yPercent?: number; label?: string;
  targetId?: number; coordinateStatus?: string;
  estimatedMeters?: number;
};

export function normalizeInfoPoint(value: unknown): InfoPointDetail {
  const item = record(value);
  return {
    id: numberValue(item.id),
    floorId: numberOrUndefined(item.floorId ?? item.floor_id),
    roomId: numberOrUndefined(item.roomId ?? item.room_id),
    mapAssetId: numberOrUndefined(item.mapAssetId ?? item.map_asset_id),
    code: stringValue(item.code),
    name: stringValue(item.name),
    hostName: stringValue(item.hostName ?? item.name),
    location: stringValue(item.location),
    department: stringValue(item.department),
    personName: stringValue(item.personName ?? item.person_name),
    macAddress: stringValue(item.macAddress ?? item.mac_address),
    ipAddress: stringValue(item.ipAddress ?? item.ip_address),
    phone: stringValue(item.phone),
    importanceLevel: stringValue(item.importanceLevel ?? item.importance_level),
    serviceType: stringValue(item.serviceType ?? item.service_type),
    status: stringValue(item.status),
    xPercent: numberOrUndefined(item.xPercent ?? item.x_percent),
    yPercent: numberOrUndefined(item.yPercent ?? item.y_percent),
    buildingName: stringValue(item.buildingName),
    floorName: stringValue(item.floorName),
    floorNo: numberOrUndefined(item.floorNo),
    roomName: stringValue(item.roomName),
    roomCode: stringValue(item.roomCode),
    roomType: stringValue(item.roomType)
  };
}

export function normalizeMapAsset(value: unknown): MapAsset {
  const item = record(value);
  return {
    id: numberValue(item.id),
    floorId: numberValue(item.floorId ?? item.floor_id),
    fileName: stringValue(item.fileName ?? item.file_name),
    fileUrl: stringValue(item.fileUrl ?? item.file_url),
    contentType: stringValue(item.contentType ?? item.content_type),
    assetType: stringValue(item.assetType ?? item.asset_type) as MapAsset['assetType'],
    sourceType: stringValue(item.sourceType ?? item.source_type) as MapAsset['sourceType'],
    sourceSheetId: numberOrUndefined(item.sourceSheetId ?? item.source_sheet_id),
    active: booleanValue(item.isActive ?? item.is_active ?? item.active ?? ((item.sourceType ?? item.source_type) !== 'CAD_IMPORT')),
    versionNo: numberValue(item.versionNo ?? item.version_no)
  };
}

export function normalizeMarker(value: unknown): FloorMarker {
  const item = record(value);
  return {
    id: numberValue(item.id),
    floorId: numberValue(item.floorId ?? item.floor_id),
    markerType: stringValue(item.markerType ?? item.marker_type) as MarkerType,
    label: stringValue(item.label),
    xPercent: numberOrUndefined(item.xPercent ?? item.x_percent) ?? NaN,
    yPercent: numberOrUndefined(item.yPercent ?? item.y_percent) ?? NaN,
    targetType: stringValue(item.targetType ?? item.target_type),
    targetId: numberOrUndefined(item.targetId ?? item.target_id),
    targetCode: stringValue(item.targetCode ?? item.target_code),
    targetName: stringValue(item.targetName ?? item.target_name),
    targetNormalRoom: booleanValue(item.targetNormalRoom ?? item.target_normal_room),
    targetWiringRoom: booleanValue(item.targetWiringRoom ?? item.target_wiring_room)
  };
}

export function numberValue(value: unknown) {
  if (typeof value === 'number') {
    return value;
  }
  if (value === null || value === undefined || value === '') {
    return 0;
  }
  return Number(value);
}

export function numberOrUndefined(value: unknown) {
  if (typeof value !== 'number' && (typeof value !== 'string' || !value.trim())) {
    return undefined;
  }
  const number = Number(value);
  return Number.isFinite(number) ? number : undefined;
}

export function stringValue(value: unknown) {
  return value === null || value === undefined ? '' : String(value);
}

export function booleanValue(value: unknown) {
  if (typeof value === 'boolean') {
    return value;
  }
  if (typeof value === 'string') {
    return value === 'true' || value === '1';
  }
  return Boolean(value);
}

export function record(value: unknown): Record<string, unknown> {
  return (value || {}) as Record<string, unknown>;
}

export function projectFeatures(features: PublishedDrawingFeature[], sheet?: number) {
  if (!sheet) return [];
  return features.flatMap(feature => {
    const transform = feature.sheetId !== sheet && feature.targetSheetId === sheet && feature.registration?.anchors
      ? cadTransform(feature.registration) : undefined;
    if (feature.sheetId !== sheet && !transform) return [];
    const apply = transform?.apply || ((point: CadPosition) => point);
    const geometry = feature.plannedPath || feature.geometry;
    const asPath = (points: CadPosition[]) => points.map(apply).map(([x, y]) => `${x},${y}`).join(' L ');
    const symbol = feature.featureType === 'CABINET' || feature.featureType === 'DEVICE';
    return [{
      ...feature,
      path: geometry?.type === 'LineString' ? `M ${asPath(geometry.coordinates)}`
        : geometry?.type === 'Polygon' ? geometry.coordinates.map(ring => `M ${asPath(ring)} Z`).join(' ') : undefined,
      position: symbol && feature.xPercent != null && feature.yPercent != null
        ? apply([feature.xPercent, feature.yPercent]) : undefined
    }];
  });
}

export function inPlan(x?: number, y?: number) {
  return [x, y].every(value => typeof value === 'number' && value >= 0 && value <= 100);
}

export function activeMap(records: unknown[], floorId: number) {
  // /maps 按 id 倒序。只接受正式上传和发布事务写入的活动主图。
  return records.map(normalizeMapAsset).find(map =>
    map.id > 0 && map.floorId === floorId && map.active && map.fileUrl &&
    (map.sourceType === 'CAD_IMPORT' ? !!map.sourceSheetId && ['CAD_SVG', 'CAD_RASTER'].includes(map.assetType || '')
      : (!map.sourceType || map.sourceType === 'MANUAL_UPLOAD') && (!map.assetType || map.assetType === 'RASTER')
        && /^(image\/png|image\/jpeg)$/i.test(map.contentType || ''))
  );
}

export type ProjectedFeature = ReturnType<typeof projectFeatures>[number];

export function rackLocations(features: ProjectedFeature[]) {
  const locations = new Map<number, CadPosition>();
  const ambiguous = new Set<number>();
  for (const { featureType, targetId, position, coordinateStatus } of features) {
    if (featureType !== 'CABINET' || !targetId || coordinateStatus === 'SOURCE_ONLY' || !position
      || !inPlan(...position)) continue;
    const previous = locations.get(targetId);
    if (previous && (previous[0] !== position[0] || previous[1] !== position[1])) ambiguous.add(targetId);
    locations.set(targetId, position);
  }
  for (const id of ambiguous) locations.delete(id);
  return locations;
}
