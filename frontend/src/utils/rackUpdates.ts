import type { PortStatus, RackVisualizationSnapshot } from '../types/rackVisualization';

// REST snapshots are ordered JSON. Preserve reactive objects when their identity and fields haven't changed.
export function reconcileRack<T>(current: T, incoming: T): T {
  if (current === incoming) return current;
  if (Array.isArray(current) && Array.isArray(incoming)) {
    const byId = new Map(current.filter(row => row?.id != null).map(row => [row.id, row]));
    for (let i = 0; i < incoming.length; i++) {
      const prior = incoming[i]?.id != null ? byId.get(incoming[i].id) : current[i];
      const row = reconcileRack(prior, incoming[i]);
      if (current[i] !== row) current[i] = row;
    }
    if (current.length > incoming.length) current.splice(incoming.length);
    return current;
  }
  if (!current || !incoming || typeof current !== 'object' || typeof incoming !== 'object'
    || Array.isArray(current) !== Array.isArray(incoming)) return incoming;
  const before = current as Record<string, unknown>;
  const after = incoming as Record<string, unknown>;
  if (before.id !== after.id || before.portId !== after.portId) return incoming;
  for (const key of Object.keys(before)) if (!(key in after)) delete before[key];
  for (const key of Object.keys(after)) {
    const next = reconcileRack(before[key], after[key]);
    if (before[key] !== next) before[key] = next;
  }
  return current;
}

export function mergeRackStatuses(snapshot: RackVisualizationSnapshot, statuses: PortStatus[]) {
  const updates = new Map(statuses.map(s => [s.portId, s]));
  for (const existing of snapshot.portStatuses) {
    const next = updates.get(existing.portId);
    if (!next) continue;
    const prev = existing.rfid;
    if (prev?.sampledAt && next.rfid?.sampledAt && prev.controllingDtuId === next.rfid.controllingDtuId
      && prev.sampledAt > next.rfid.sampledAt) {
      updates.delete(existing.portId);
      continue;
    }
    if ('rfid' in next) next.rfid = reconcileRack(prev, next.rfid);
    Object.assign(existing, next);
  }
  for (const detail of snapshot.deviceDetails) {
    for (const port of detail.ports) {
      const next = updates.get(port.id);
      if (!next) continue;
      port.link_state = port.verification_state = next.state;
      if ('plannedPeerId' in next) port.planned_peer_id = next.plannedPeerId;
      if ('plannedLinkId' in next) port.planned_link_id = next.plannedLinkId;
      if ('rfid' in next) port.rfid = reconcileRack(port.rfid, next.rfid);
    }
  }
}

export interface DtuHeartbeat {
  dtuId: number;
  code: string;
  onlineStatus: string;
  heartbeatTime: string;
}

export interface RackEvent {
  type: string;
  rackId: number;
  data: unknown;
}
