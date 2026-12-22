import { expect, it } from 'vitest';
import { mergeRackStatuses, reconcileRack } from './rackUpdates';
import type { RackVisualizationSnapshot, RackRfid } from '../types/rackVisualization';

it('reuses rack entities by id on reorder without retaining obsolete fields', () => {
  const a = { id: 1, note: 'old' };
  const b = { id: 2 };
  const original = [a, b];
  const result = reconcileRack(original, [{ id: 2 }, { id: 1 }]);
  expect(result).toBe(original);
  expect(result[0]).toBe(b);
  expect(result[1]).toBe(a);
  expect(result[1]).not.toHaveProperty('note');
});

it('ignores stale samples and preserves the RFID projection during partial planning events', () => {
  const rfid: RackRfid = { sampledAt: 9, displayStatus: 'ILLEGAL_CONNECT', evidenceFresh: true };
  const port = { id: 1, rfid, planned_link_id: 5 };
  const snapshot = { portStatuses: [{ portId: 1, state: 'IDLE', rfid }], deviceDetails: [{ ports: [port] }] } as unknown as RackVisualizationSnapshot;
  mergeRackStatuses(snapshot, [{ portId: 1, state: 'IDLE', rfid: { ...rfid, sampledAt: 8, displayStatus: 'IDLE' } }]);
  expect(port.rfid.displayStatus).toBe('ILLEGAL_CONNECT');
  mergeRackStatuses(snapshot, [{ portId: 1, state: 'PENDING' }]);
  expect(port.rfid).toBe(rfid);
  expect(port.planned_link_id).toBe(5);
  mergeRackStatuses(snapshot, [{ portId: 1, state: 'IDLE', rfid: null, plannedLinkId: null }]);
  expect(port.rfid).toBeNull();
  expect(port.planned_link_id).toBeNull();
});
