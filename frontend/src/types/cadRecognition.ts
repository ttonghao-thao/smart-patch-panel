export type CadPosition = [number, number];
export type CadGeometry = { type: 'Polygon'; coordinates: CadPosition[][] } | { type: 'LineString'; coordinates: CadPosition[] };
export type CadShape = { key: string; geometry: CadGeometry; kind: 'room' | 'route'; wiring?: boolean; uncertain?: boolean };
export type CadBounds = [number, number, number, number];
export type CadLayer = {
  id: number; layerName: string; category: string; visible: boolean; selected: boolean; evidence?: string; entityCount: number;
};
export type CadEvidence = {
  evidence?: Record<string, unknown> & { areaAnnotation?: { text: string; sourceHandle: string; explicit: boolean }; anchorName?: string; alternativeNames?: string[]; anchorDistanceMm?: number; wallCrossings?: number; identifierConflict?: boolean; identifierEvidence?: CadIdentifierEvidence[] };
  sourceHandles?: string[]; warnings?: string[]; mergeSuggestions?: unknown[];
  sourceEntities?: { entityId: string; blockName?: string; layer: string }[];
};
export type CadIdentifierEvidence = {
  method: string; sourceHandle: string; leaderHandle?: string; attributeTag?: string;
  values: { identifier: string; serviceType: string; rule: string }[];
};
export type CadProgress = {
  status: string; progress: number; queuePosition?: number; cancelRequested?: boolean;
  parseToken?: string;
  storedFloors?: number; errorMessage?: string;
  stage?: { totalFloors?: number; completedFloors?: number; currentFloor?: string; completed?: { elapsedMs?: number; processPeakMb?: number; warnings?: number; title: string; index: number; floor: string; points: number; rooms: number; reused: boolean }[]; stage?: string; message?: string; peakMemoryMb?: number }; heartbeatAt?: string;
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
export type CadDiffChoice = { sheetKey: string; key: string; kind: 'SHEET' | 'ROOM' | 'POINT'; decision: 'ADD' | 'UPDATE' | 'REMOVE' | 'KEEP' };
export type CadAssistanceOperation = 'MATCH_FLOORS' | 'MATCH_ROOMS' | 'ASSIGN_ROOM' | 'CONFIRM_ROOMS' | 'CONFIRM_POINTS' | 'CONFIRM_ALL' | 'CONFIRM_SPACE' | 'CONFIRM_FLOOR' | 'NUMBER_POINTS';
export type CadAssistanceItem = {
  kind: 'FLOOR' | 'ROOM' | 'POINT'; id: number; label: string; reason: string;
  /** Stable server code so every candidate held back for the same reason can be selected together. */
  code?: string; values?: Record<string, unknown>;
  /** Confirmations below the highest evidence level are suggestions that the reviewer should spot-check. */
  tier?: 'HIGH' | 'SUGGESTED';
};
export type CadAssistanceResult = {
  reviewVersion: number; operation: CadAssistanceOperation; changes: CadAssistanceItem[]; skipped: CadAssistanceItem[];
  unchanged: number; suggested?: number;
};
export type CadBatchDeleteRow = { kind: 'ROOM' | 'POINT'; id: number; code: string; label: string; dependents: number };
export type CadBatchDeletePlan = {
  reviewVersion: number; deletable: CadBatchDeleteRow[];
  blocked: { kind: 'ROOM' | 'POINT'; id: number; label: string; reason: string }[];
  affectedPoints: number; unmergedSources: number;
};
export type CadRun = {
  parseToken: string; status: string; local: boolean;
  report: {
    engineVersion?: string; sourceFormat?: string; legends?: CadLegend[];
    qualityReport?: { totals: Record<string, number>; confidenceLevels: Record<string, number>;
      issueCounts: Record<string, number>; stageElapsedMs: Record<string, number>; entityCoverage: number };
    performance?: { elapsedMs: number; peakMemoryMb: number; expandedEntityCount: number; reusedSheets?: number; indexReused?: boolean };
    candidateDiff?: Record<'rooms' | 'points', { newCount: number; existingCount: number; additions: { key: string; label: string }[] }>;
    reparseDiff?: { sheets: { sheetKey: string; state: string; rooms?: CadRecognitionDiff; points?: CadRecognitionDiff }[] };
    adoptions?: CadDiffChoice[];
    selectionGeometry?: { state: 'READY' | 'EMPTY' | 'TOO_COMPLEX'; geometry?: CadPosition[][]; message?: string };
  };
};
