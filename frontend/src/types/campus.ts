export type XY = [number, number];
export interface Segment { a: XY; b: XY; handle: string }
export interface Shape { label: string; points: XY[] }
export interface Binding { shape: Shape; buildingId: number | null }
export interface BuildingOption { id: number; name: string; code: string }
export interface Core { status: 'UNKNOWN' | 'USED' | 'FREE' | 'RESERVED'; aPort: string; zPort: string; remark: string }
export interface RouteQuery {
  a: number; z: number; tolerance: number; via: number[]; start: number | null; end: number | null;
}
export interface Cable { code: string; query: RouteQuery; segments: number[]; cores: Core[]; reviewed: boolean }
export interface CampusPath { points: XY[]; segments: number[]; gap: number; crossings: number; joins: XY[][] }
export interface CampusState { buildings: Binding[]; additions: Segment[]; cables: Cable[] }
export interface CampusSummary { id: number; name: string; publishedVersion: number | null }
export interface Campus extends CampusSummary {
  filename: string; version: number; state: CampusState; paths: CampusPath[];
  geometry: {
    bounds: [number, number, number, number]; background: XY[][]; outlines: Shape[]; wells: XY[];
    layer: string; layers: [string, number][]; segments: Segment[]; skipped: number; format: string;
  };
}
