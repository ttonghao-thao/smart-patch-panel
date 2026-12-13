import { describe, expect, it } from 'vitest';
import { buildNavigationSections, navigationGroupKey, plannedDtuSummary } from './portNavigation';

const devices = [
  { deviceDbId: 1, deviceId: 'PANEL_dtu_001_2', deviceType: 'ELECTRONIC_PATCH_PANEL', dtuId: 11, dtuCode: 'dtu_001', customerId: 'customer001', panelPosition: 2 },
  { deviceDbId: 2, deviceId: 'PANEL_dtu_001_1', deviceType: 'ELECTRONIC_PATCH_PANEL', dtuId: 11, dtuCode: 'dtu_001', customerId: 'customer001', panelPosition: 1, errorCount: 1 },
  { deviceDbId: 3, deviceId: 'SW-1U', deviceType: 'SWITCH', rackId: 7, rackCode: '001', buildingName: '科技楼', floorName: '二层', roomName: '弱电间', startU: 37, plannedDtuRelations: [{ dtuCode: 'dtu_001', customerId: 'customer001' }] },
  { deviceDbId: 4, deviceId: 'SW-UNPLACED', deviceType: 'SWITCH', plannedDtuRelations: [] }
];

describe('port navigation hierarchy', () => {
  it('groups panels by their real DTU ownership and keeps deterministic panel order', () => {
    const sections = buildNavigationSections(devices, 'ELECTRONIC_PATCH_PANEL', '');

    expect(sections).toHaveLength(1);
    expect(sections[0].groups[0]).toMatchObject({ label: 'dtu_001 · customer001', abnormalCount: 1 });
    expect(sections[0].groups[0].devices.map((device) => device.deviceId)).toEqual(['PANEL_dtu_001_1', 'PANEL_dtu_001_2']);
  });

  it('uses only rack groups for switches while exposing planned DTU text on device leaves', () => {
    const sections = buildNavigationSections(devices, 'SWITCH', '');

    expect(sections[0].groups.map((group) => group.label)).toEqual(['科技楼 / 二层 / 弱电间 / 001', '未上架交换机']);
    expect(navigationGroupKey(devices[2])).toBe('switch-rack:7');
    expect(plannedDtuSummary(devices[2])).toBe('规划关联：dtu_001');
    expect(plannedDtuSummary(devices[3])).toBe('未建立规划 DTU 关联');
  });

  it('searches through ancestors and planned DTU relations', () => {
    expect(buildNavigationSections(devices, 'ALL', '弱电间')[0].deviceCount).toBe(1);
    const matchedByRelation = buildNavigationSections(devices, 'SWITCH', 'customer001');
    expect(matchedByRelation[0].groups[0].devices[0].deviceId).toBe('SW-1U');
  });
});

it('keeps DTU controllers out of custom and zero-port assets', () => {
  const other = [{ deviceType: 'CABLE_MANAGER', portCount: 0 }, { deviceType: 'UPS' }];
  const rows = [...devices, { deviceType: 'DTU' }, ...other];
  expect(buildNavigationSections(rows, 'OTHER', '')[0].deviceCount).toBe(2);
  expect(buildNavigationSections(rows, 'ALL', '').map(section => section.deviceCount)).toEqual([2, 2, 2]);
});
