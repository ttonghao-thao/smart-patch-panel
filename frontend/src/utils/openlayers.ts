import Feature from 'ol/Feature';
import type { FeatureLike } from 'ol/Feature';
import type { Coordinate } from 'ol/coordinate';
import LineString from 'ol/geom/LineString';
import Point from 'ol/geom/Point';
import Polygon from 'ol/geom/Polygon';
import type Geometry from 'ol/geom/Geometry';
import { fromLonLat } from 'ol/proj';
import VectorSource from 'ol/source/Vector';
import { Circle as CircleStyle, Fill, Stroke, Style, Text } from 'ol/style';

export const FLOOR_PERCENT_EXTENT: [number, number, number, number] = [0, 0, 100, 100];

export type GisProjectionMode = 'lonlat' | 'percent';

export interface GeoJsonGeometry {
  type: string;
  coordinates: unknown;
}

export interface GeoJsonFeature {
  id?: string | number;
  type: 'Feature';
  geometry?: GeoJsonGeometry | null;
  properties?: Record<string, unknown>;
  featureType?: string;
  label?: string;
}

export interface GeoJsonFeatureCollection {
  type: 'FeatureCollection';
  features: GeoJsonFeature[];
}

export interface GisLayerRecord {
  id?: number | string;
  layer_code?: string;
  layer_name?: string;
  layer_type?: string;
  geometry_type?: string;
  visible?: boolean;
  z_index?: number;
  style_json?: string | Record<string, unknown>;
}

export interface AddFeatureOptions {
  layerKey: string;
  layerName?: string;
  featureType?: string;
  projection?: GisProjectionMode;
  style?: Record<string, unknown>;
}

export function layerKey(layer: GisLayerRecord) {
  return layer.layer_code || `layer-${layer.id}`;
}

export function parseJson<T>(value: unknown, fallback: T): T {
  if (value === undefined || value === null || value === '') {
    return fallback;
  }
  if (typeof value === 'object') {
    return value as T;
  }
  try {
    return JSON.parse(String(value)) as T;
  } catch {
    return fallback;
  }
}

export function coordinateFromLngLat(lngValue: unknown, latValue: unknown): Coordinate | null {
  const lng = Number(lngValue);
  const lat = Number(latValue);
  if (!Number.isFinite(lng) || !Number.isFinite(lat)) {
    return null;
  }
  return fromLonLat([lng, lat]);
}

export function legacyLatLngPathToCoordinates(value: unknown): Coordinate[] {
  const points = parseJson<[unknown, unknown][]>(value, []);
  if (!Array.isArray(points)) {
    return [];
  }
  return points
    .map(([lat, lng]) => coordinateFromLngLat(lng, lat))
    .filter((point): point is Coordinate => Boolean(point));
}

export function featureCollectionFrom(value: unknown): GeoJsonFeatureCollection {
  const parsed = parseJson<GeoJsonFeatureCollection>(value, { type: 'FeatureCollection', features: [] });
  if (parsed?.type !== 'FeatureCollection' || !Array.isArray(parsed.features)) {
    return { type: 'FeatureCollection', features: [] };
  }
  return parsed;
}

export function addFeatureCollectionToSource(
  source: VectorSource<Feature<Geometry>>,
  collection: GeoJsonFeatureCollection,
  options: AddFeatureOptions
) {
  collection.features.forEach((item) => {
    const feature = geoJsonFeatureToOlFeature(item, options);
    if (feature) {
      source.addFeature(feature);
    }
  });
}

export function geoJsonFeatureToOlFeature(item: GeoJsonFeature, options: AddFeatureOptions) {
  const geometry = geometryToOl(item.geometry, options.projection || 'lonlat');
  if (!geometry) {
    return null;
  }
  const properties = item.properties || {};
  const label = String(item.label || properties.label || properties.name || properties.code || options.layerName || '');
  const feature = new Feature({ geometry });
  feature.setProperties({
    ...properties,
    id: item.id || properties.id,
    layerKey: options.layerKey,
    layerName: options.layerName,
    featureType: String(item.featureType || properties.featureType || properties.type || options.featureType || item.geometry?.type || 'feature'),
    label,
    style: options.style || parseJson<Record<string, unknown>>(properties.style_json, {})
  });
  return feature;
}

function geometryToOl(geometry: GeoJsonGeometry | null | undefined, projection: GisProjectionMode) {
  if (!geometry) {
    return null;
  }
  const type = String(geometry.type || '').toLowerCase();
  if (type === 'point') {
    const point = convertCoordinate(geometry.coordinates, projection);
    return point ? new Point(point) : null;
  }
  if (type === 'linestring') {
    const points = convertLineCoordinates(geometry.coordinates, projection);
    return points.length ? new LineString(points) : null;
  }
  if (type === 'polygon') {
    const rings = convertPolygonCoordinates(geometry.coordinates, projection);
    return rings.length ? new Polygon(rings) : null;
  }
  return null;
}

function convertCoordinate(value: unknown, projection: GisProjectionMode): Coordinate | null {
  if (!Array.isArray(value) || value.length < 2) {
    return null;
  }
  const x = Number(value[0]);
  const y = Number(value[1]);
  if (!Number.isFinite(x) || !Number.isFinite(y)) {
    return null;
  }
  return projection === 'lonlat' ? fromLonLat([x, y]) : [x, y];
}

function convertLineCoordinates(value: unknown, projection: GisProjectionMode) {
  if (!Array.isArray(value)) {
    return [];
  }
  return value.map((point) => convertCoordinate(point, projection)).filter((point): point is Coordinate => Boolean(point));
}

function convertPolygonCoordinates(value: unknown, projection: GisProjectionMode) {
  if (!Array.isArray(value)) {
    return [];
  }
  return value
    .map((ring) => convertLineCoordinates(ring, projection))
    .filter((ring) => ring.length >= 3);
}

export function styleForGisFeature(feature: FeatureLike) {
  const type = String(feature.get('featureType') || '').toLowerCase();
  const label = String(feature.get('label') || '');
  const style = parseJson<Record<string, unknown>>(feature.get('style'), {});
  const color = String(feature.get('color') || style.color || defaultColor(type));
  const strokeColor = String(style.strokeColor || '#ffffff');
  const isLine = type.includes('path') || type.includes('cable') || type.includes('line') || feature.getGeometry()?.getType() === 'LineString';
  const isPolygon = feature.getGeometry()?.getType() === 'Polygon';

  if (isLine) {
    return new Style({
      stroke: new Stroke({ color, width: Number(style.width || 4) }),
      text: textStyle(label, -14)
    });
  }
  if (isPolygon) {
    return new Style({
      stroke: new Stroke({ color, width: Number(style.width || 2) }),
      fill: new Fill({ color: String(style.fillColor || 'rgba(47, 111, 237, 0.16)') }),
      text: textStyle(label, -14)
    });
  }
  const active = Boolean(feature.get('active') || feature.get('locating'));
  return new Style({
    image: new CircleStyle({
      radius: active ? 10 : Number(style.radius || defaultRadius(type)),
      fill: new Fill({ color: active ? '#dc2626' : color }),
      stroke: new Stroke({ color: strokeColor, width: active ? 3 : 2 })
    }),
    text: textStyle(label, -18)
  });
}

function defaultColor(type: string) {
  if (type.includes('building')) {
    return '#2f6fed';
  }
  if (type.includes('duct')) {
    return '#14a06f';
  }
  if (type.includes('info')) {
    return '#c24168';
  }
  if (type.includes('cable') || type.includes('fiber')) {
    return '#d97706';
  }
  return '#5865f2';
}

function defaultRadius(type: string) {
  if (type.includes('building')) {
    return 10;
  }
  if (type.includes('duct')) {
    return 7;
  }
  return 8;
}

function textStyle(label: string, offsetY: number) {
  return new Text({
    text: label,
    offsetY,
    font: '12px sans-serif',
    fill: new Fill({ color: '#172033' }),
    stroke: new Stroke({ color: '#ffffff', width: 3 })
  });
}
