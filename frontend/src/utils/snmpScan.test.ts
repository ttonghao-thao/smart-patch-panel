import { describe, expect, it } from 'vitest';
import adminLayoutSource from '../layout/AdminLayout.vue?raw';
import scanPageSource from '../pages/SnmpScanPage.vue?raw';
import routerSource from '../router/index.ts?raw';
import switchOpsSource from '../pages/NmsSwitchOpsPage.vue?raw';
import macMonitorSource from '../pages/NmsMacMonitorPage.vue?raw';
import vctSource from '../pages/NmsVctPage.vue?raw';
import operationsSource from './operations.ts?raw';
import { activeTask, displayTime, queryId, readJson, vctPairRows, trapRejections } from './operations';

describe('SPP operations entry points', () => {
  it('keeps the four operations routes and legacy redirects', () => {
    expect(adminLayoutSource).toContain("title: '运维闭环'");
    expect(adminLayoutSource).not.toContain("label: '运维健康'");
    expect(routerSource).not.toContain('NmsHealthPage');
    for (const route of ["'nms/switch-ops'", "'phase2/snmp-scan'", "'nms/mac-monitor'", "'nms/vct'"]) {
      expect(routerSource).toContain(route);
    }
    expect(routerSource).toContain("{ path: 'nms/health', redirect: '/nms/switch-ops' }");
    expect(routerSource).toContain("{ path: 'nms/core', redirect: '/nms/switch-ops' }");
    expect(routerSource).toContain("{ path: 'phase3/inspections', redirect: '/phase3/work-orders' }");
    expect(routerSource).toContain("{ path: 'phase3/analysis', redirect: '/phase2/reports' }");
    expect(routerSource).toContain("{ path: 'phase3/gis', redirect: '/building-workbench' }");
  });

  it('uses real async APIs and the same role guard across pages', () => {
    for (const source of [scanPageSource, switchOpsSource, macMonitorSource, vctSource]) {
      expect(source).toContain('useOpsPermissions');
      expect(source).toContain('v-if="canOperate"');
    }
    expect(operationsSource).toContain("['SUPER_ADMIN', 'ADMIN', 'OPERATOR']");
    expect(scanPageSource).toContain("http.post('/scan-jobs/preview'");
    expect(scanPageSource).toContain("http.post('/scan-jobs', payload())");
    expect(scanPageSource).toContain("'/targets' : '/results'");
    expect(scanPageSource).toContain("'/retry'");
    expect(scanPageSource).not.toContain('/scan-jobs/mock');
    expect(vctSource).toContain("'/nms-vct/manual'");
    expect(vctSource).toContain('impactConfirmed:true');
    expect(vctSource).toContain(':indeterminate="true"');
  });

  it('keeps identities and MAC event queries distinct', () => {
    expect(switchOpsSource).toContain('configuredPortCount');
    expect(switchOpsSource).toContain('boundPortCount');
    expect(switchOpsSource).toContain('nms_switch_port_id');
    expect(switchOpsSource).toContain('/observed-ports');
    expect(switchOpsSource).toContain('/mac-snapshot');
    expect(macMonitorSource).toContain("http.get('/nms-mac/timeline'");
    expect(macMonitorSource).toContain("http.post('/nms-mac/policies'");
    expect(macMonitorSource).toContain("'/close'");
    expect(vctSource).toContain('{devicePortId}');
  });
});

describe('SPP operations values', () => {
  it('rejects malformed or non-scalar route IDs', () => {
    expect(queryId('8')).toBe(8);
    expect(queryId('0')).toBeUndefined();
    expect(queryId(['8'])).toBeUndefined();
    expect(queryId('8e3')).toBeUndefined();
  });

  it('treats only waiting and running as active and handles invalid JSON', () => {
    expect(activeTask('PENDING')).toBe(true);
    expect(activeTask('RUNNING')).toBe(true);
    expect(activeTask('UNKNOWN')).toBe(false);
    expect(readJson('{"A":{"state":"NORMAL"}}')).toEqual({ A: { state: 'NORMAL' } });
    expect(readJson('{invalid')).toEqual({});
    expect(readJson([])).toEqual({});
  });

  it('displays service wall time and converts zoned timestamps to Shanghai time', () => {
    expect(displayTime('2026-12-09T09:10:11.1234')).toBe('2026-12-09 09:10:11');
    expect(displayTime('2026-12-09T01:10:11Z')).toBe('2026-12-09 09:10:11');
  });
});

describe('H3C field results', () => {
  it('shows the overall cable once without fabricating four pairs', () => {
    const rows = vctPairRows({ type: 'jsonb', value: JSON.stringify({ overall: { state: 'NORMAL', lengthMeters: 1 } }) });
    expect(rows).toMatchObject([{ name: '整体', state: 'NORMAL', length: 1, distance: null }]);
  });

  it('shows all four fault distances and supports older letter keys', () => {
    const pairs = Object.fromEntries([6,7,11,7].map((lengthMeters,i) => ['pair' + 'ABCD'[i],{ state: 'OPEN', lengthMeters }]));
    const rows = vctPairRows(pairs);
    expect(rows.map(r => r.distance)).toEqual([6,7,11,7]);
    expect(rows.every(r => r.state === 'OPEN_CIRCUIT')).toBe(true);
    expect(vctPairRows({ B: { state: 'NORMAL', length_m: 3 } })).toMatchObject([{ name: 'B', length: 3 }]);
    expect(trapRejections['unmatched-management-ip']).toContain('源接口');
  });
});
