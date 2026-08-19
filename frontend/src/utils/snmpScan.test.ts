import { describe, expect, it } from 'vitest';
import adminLayoutSource from '../layout/AdminLayout.vue?raw';
import scanPageSource from '../pages/SnmpScanPage.vue?raw';
import routerSource from '../router/index.ts?raw';
import switchOpsSource from '../pages/NmsSwitchOpsPage.vue?raw';
import macMonitorSource from '../pages/NmsMacMonitorPage.vue?raw';
import vctSource from '../pages/NmsVctPage.vue?raw';

describe('SPP SNMP MAC scan', () => {
  it('uses real asynchronous scan APIs without mock discovery modes', () => {
    expect(scanPageSource).toContain("http.post('/scan-jobs'");
    expect(scanPageSource).toContain('`/scan-jobs/${selectedJob.value.id}`');
    expect(scanPageSource).toContain('`/scan-jobs/${selectedJob.value.id}/results`');
    expect(scanPageSource).toContain("['PENDING', 'RUNNING']");
    expect(scanPageSource).not.toContain('/scan-jobs/mock');
    expect(scanPageSource).not.toContain('Ping 扫描');
    expect(scanPageSource).not.toContain('ARP 扫描');
  });

  it('shows configured-switch scope, result evidence and write-role guard', () => {
    expect(scanPageSource).toContain('设备管理中处于启用状态');
    expect(scanPageSource).toContain('未配置设备和范围内不存在的 IP 不会探测或落库');
    expect(scanPageSource).toContain("['SUPER_ADMIN', 'ADMIN', 'OPERATOR']");
    expect(scanPageSource).toContain('prop="if_index"');
    expect(scanPageSource).toContain('prop="snmp_version"');
    expect(scanPageSource).toContain('scope.row.snapshot_time');
  });

  it('keeps only current SPP operations and redirects removed module URLs', () => {
    expect(adminLayoutSource).toContain("title: '运维闭环'");
    expect(adminLayoutSource).not.toContain("label: '运维健康'");
    expect(routerSource).not.toContain('NmsHealthPage');
    expect(routerSource).toContain("{ path: 'nms/health', redirect: '/nms/switch-ops' }");
    expect(adminLayoutSource).not.toContain('核心闭环');
    expect(adminLayoutSource).not.toContain('高级台账');
    expect(routerSource).toContain("{ path: 'nms/core', redirect: '/nms/switch-ops' }");
    expect(routerSource).toContain("{ path: 'phase3/inspections', redirect: '/phase3/work-orders' }");
    expect(routerSource).toContain("{ path: 'phase3/analysis', redirect: '/phase2/reports' }");
    expect(routerSource).toContain("{ path: 'phase3/gis', redirect: '/building-workbench' }");
  });

  it('guards all retained SPP write buttons with the shared operation roles', () => {
    [scanPageSource, switchOpsSource, macMonitorSource, vctSource].forEach((source) => {
      expect(source).toContain("['SUPER_ADMIN', 'ADMIN', 'OPERATOR']");
    });
    expect(switchOpsSource).toContain('v-if="canOperate" class="switch-list__actions"');
    expect(switchOpsSource).toContain('同时查看该设备的端口状态和 MAC 地址表');
    expect(switchOpsSource).toContain('端口状态');
    expect(switchOpsSource).toContain('MAC 地址表');
    expect(switchOpsSource).not.toContain('<el-tabs>');
    expect(macMonitorSource).toContain('v-if="canOperate" type="primary"');
    expect(vctSource).toContain('v-if="canOperate" type="primary"');
  });

  it('runs VCT through encrypted SSH CLI jobs without simulated results or numeric-id input', () => {
    expect(vctSource).toContain("http.get('/nms-vct/options')");
    expect(vctSource).toContain("http.post('/nms-vct/manual'");
    expect(vctSource).toContain('`/nms-vct/jobs/${jobId}`');
    expect(vctSource).toContain('probe-host-key');
    expect(vctSource).toContain('test-connection');
    expect(vctSource).toContain('CLI / SSH');
    expect(vctSource).toContain('可能短暂中断');
    expect(vctSource).not.toContain('交换机端口 ID');
    expect(vctSource).not.toContain('28.5');
    expect(vctSource).not.toContain('SNMP_OID');
    expect(vctSource).toContain('devicePortId: selectedPortId.value');
    expect(vctSource).toContain('selectedPort.value?.vct_ready');
    expect(vctSource).toContain('row.unavailable_reason');
  });

  it('keeps configured switch ports visible while SNMP observations remain optional', () => {
    expect(switchOpsSource).toContain('configuredPortCount');
    expect(switchOpsSource).toContain('boundPortCount');
    expect(switchOpsSource).toContain('nms_switch_port_id');
    expect(switchOpsSource).toContain('row.vct_ready');
    expect(macMonitorSource).toContain('devicePortId: policy.devicePortId');
    expect(macMonitorSource).toContain('row.device_port_id');
    expect(macMonitorSource).toContain("' · 未采集'");
  });

  it('exposes MAC freshness, event filters and close action', () => {
    expect(macMonitorSource).toContain("/nms-mac/timeline");
    expect(macMonitorSource).toContain('eventType: query.eventType || undefined');
    expect(macMonitorSource).toContain('status: query.status || undefined');
    expect(macMonitorSource).toContain("/nms-mac/events/${row.id}/close");
    expect(macMonitorSource).toContain('最近快照');
    expect(macMonitorSource).toContain('基线来自已生效的规划链路和信息点登记 MAC');
    expect(macMonitorSource).toContain("http.post('/nms-mac/policies'");
    expect(macMonitorSource).toContain('保存策略');
  });

  it('renders the six MAC summary metrics as responsive status cards', () => {
    expect(macMonitorSource).toContain('grid-template-columns: repeat(6, minmax(0, 1fr))');
    expect(macMonitorSource).toContain('class="metric-card tone-neutral"');
    expect(macMonitorSource).toContain('class="metric-card tone-danger"');
    expect(macMonitorSource).toContain('class="metric-card tone-warning"');
    expect(macMonitorSource).toContain('class="metric-card tone-success"');
    expect(macMonitorSource).toContain('class="metric-card tone-primary"');
    expect(macMonitorSource).toContain('.metric-card strong');
    expect(macMonitorSource).toContain('font-size: 30px');
    expect(macMonitorSource).toContain('grid-template-columns: repeat(3, minmax(0, 1fr))');
    expect(macMonitorSource).toContain('grid-template-columns: repeat(2, minmax(0, 1fr))');
  });
});
