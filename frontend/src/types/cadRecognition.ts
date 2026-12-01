export type CadPosition = [number, number];
export type CadGeometry = { type: 'Polygon'; coordinates: CadPosition[][] } | { type: 'LineString'; coordinates: CadPosition[] };
export type CadShape = { key: string; geometry: CadGeometry; kind: 'room' | 'route' };
export type CadBounds = [number, number, number, number];
export type CadLayer = {
  id: number; layerName: string; category: string; visible: boolean; selected: boolean; evidence?: string; entityCount: number;
};
export type CadEvidence = {
  evidence?: Record<string, string>; sourceHandles?: string[]; warnings?: string[]; mergeSuggestions?: unknown[];
  sourceEntities?: { entityId: string; blockName?: string; layer: string }[];
};
export type CadProgress = {
  status: string; progress: number; queuePosition?: number; cancelRequested?: boolean;
  stage?: { stage?: string; message?: string; peakMemoryMb?: number }; heartbeatAt?: string;
};
export type AssetKind = 'CABINET' | 'DEVICE' | 'ROUTE' | 'TOPOLOGY';
export type CadDecision = {
  id: number; kind: AssetKind; action: string; floorCandidateId?: number; roomCandidateId?: number; targetId?: number;
  rackId?: number; modelId?: number; capacityU?: string; startU?: string; code?: string; name?: string;
};
export type CadAsset = {
  id: number; kind: AssetKind; category?: string; label?: string; code?: string; handle?: string; geometry?: CadGeometry;
  xPercent?: number; yPercent?: number; decision?: Omit<CadDecision, 'id' | 'kind'>;
  confidenceLevel?: string; evidence?: Record<string, string>; modelLabel?: string; rackLabel?: string;
  uPosition?: string; capacityU?: string; lengthState?: string; position?: CadPosition;
};
export type CadSymbol = {
  key: string; handle: string; category: string; serviceType: string; blockName?: string; layer: string;
  confidenceLevel?: string; xPercent: number; yPercent: number; geometry?: CadPosition[][];
};
export type CadRoomGeometry = { id: number; sheetId: number; spaceType?: string; geometry: Extract<CadGeometry, { type: 'Polygon' }> };
export type CadGeometryResult = { rooms: CadRoomGeometry[]; symbols: CadSymbol[] } & Record<AssetKind, CadAsset[]>;
export type CadTemplate = {
  templateId?: number; version?: number; templateName: string; buildingId?: number | null; sourceKind?: string;
  category: string; serviceType: string; portCount: number; blockAliases: string[]; layerAliases: string[];
  geometry: CadPosition[][]; allowRotation: boolean; allowScale: boolean; allowMirror: boolean;
};
export type CadLegend = Partial<CadTemplate> & { key: string; label: string; sheetKey: string; sourceHandles: string[]; xPercent?: number; yPercent?: number };
export type CadUnknownGroup = {
  key: string; count: number; geometry: CadPosition[][]; blockAliases: string[]; layerAliases: string[];
  members: { key: string; handle: string; layer: string; sheetKey: string; xPercent: number; yPercent: number }[];
};
export type CadRegistrationAnchor = { sourceX: number; sourceY: number; targetX: number; targetY: number };
export type CadRegistration = { targetSheetKey: string; method: string; residual?: number; anchors: CadRegistrationAnchor[] };
type CadRecognitionDiff = { counts: Record<string, number>; changes: { state: string; key: string; label: string; candidateIds: number[] }[] };
export type CadRun = {
  parseToken: string; status: string; local: boolean;
  report: {
    engineVersion?: string; sourceFormat?: string; legends?: CadLegend[];
    qualityReport?: { totals: Record<string, number>; confidenceLevels: Record<string, number>;
      issueCounts: Record<string, number>; stageElapsedMs: Record<string, number>; entityCoverage: number };
    performance?: { elapsedMs: number; peakMemoryMb: number; expandedEntityCount: number };
    candidateDiff?: Record<'rooms' | 'points', { newCount: number; existingCount: number; additions: { key: string; label: string }[] }>;
    reparseDiff?: { sheets: { sheetKey: string; state: string; rooms?: CadRecognitionDiff; points?: CadRecognitionDiff }[] };
  };
};
