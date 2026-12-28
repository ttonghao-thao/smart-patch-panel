import { describe, expect, it } from 'vitest';
import pageSource from '../pages/PortOverviewPage.vue?raw';
import routerSource from '../router/index.ts?raw';
import resourceConfigSource from '../pages/resourceConfigs/base.ts?raw';
import { passiveWiringLabel, deviceTypeLabel, mappingSyncMeta, mappingVersionSuffix, peerLabel, portStateMeta, verificationReasonText } from './portOverview';

describe('port overview', () => {
  it('distinguishes ordinary panel planning from a confirmed connection', () => {
    expect(passiveWiringLabel({})).toBe('待绑定信息点');
    expect(passiveWiringLabel({ infoPointCode: 'P2' })).toBe('待人工确认');
    expect(passiveWiringLabel({ infoPointCode: 'P2', wiringConfirmedAt: '2026-12-29T00:00:00Z' })).toBe('已人工确认');
  });

  it('maps device and aggregate states for the front-panel view', () => {
    expect(deviceTypeLabel('ELECTRONIC_PATCH_PANEL')).toBe('配线架');
    expect(deviceTypeLabel('SWITCH')).toBe('交换机');
    expect(portStateMeta('CORRECT')).toMatchObject({ label: '正确连接', type: 'success' });
    expect(portStateMeta('ERROR')).toMatchObject({ label: '错误', type: 'danger' });
    expect(verificationReasonText('SWITCH_LINK_DOWN_UNCONFIRMED')).toContain('终端关机');
  });

  it('shows only the expected planned peer and never invents an actual peer', () => {
    expect(peerLabel({})).toBe('—');
    expect(peerLabel({ plannedPeerDeviceId: 'SW-01', plannedPeerBusinessPortId: 8, plannedPeerPortName: 'GE8' }))
      .toBe('SW-01 / GE8（8）');
  });

  describe('mapping sync status display', () => {
    it('shows 未配置 for never-configured ports instead of PENDING / 0', () => {
      // 后端出厂默认：mappingSyncStatus='PENDING', mappingVersion=0, 其余全 null
      const unconfigured = {
        mappingSyncStatus: 'PENDING',
        mappingVersion: 0,
        pendingMappingVersion: null,
        pendingExpectedJumperUid: null,
        appliedMappingVersion: null,
        expectedJumperUid: null
      };
      expect(mappingSyncMeta(unconfigured)).toMatchObject({ label: '未配置', type: 'info' });
      expect(mappingVersionSuffix(unconfigured)).toBe('');
      // 全 null/缺字段也应判为未配置
      expect(mappingSyncMeta({})).toMatchObject({ label: '未配置', type: 'info' });
      expect(mappingSyncMeta(null)).toMatchObject({ label: '未配置', type: 'info' });
    });

    it('maps real sync lifecycle states to business labels and versions', () => {
      // 真实 PENDING：已有 pending 版本（区别于出厂默认的 0）
      expect(mappingSyncMeta({ mappingSyncStatus: 'PENDING', pendingMappingVersion: 3 }))
        .toMatchObject({ label: '待下发', type: 'warning' });
      expect(mappingVersionSuffix({ mappingSyncStatus: 'PENDING', pendingMappingVersion: 3 })).toBe(' · v3');

      expect(mappingSyncMeta({ mappingSyncStatus: 'PUBLISHED', mappingVersion: 2 }))
        .toMatchObject({ label: '已发布待确认', type: 'primary' });
      expect(mappingSyncMeta({ mappingSyncStatus: 'APPLIED', appliedMappingVersion: 5, mappingVersion: 5 }))
        .toMatchObject({ label: '已确认', type: 'success' });
      expect(mappingSyncMeta({ mappingSyncStatus: 'FAILED', mappingVersion: 4 }))
        .toMatchObject({ label: '失败', type: 'danger' });
    });
  });

  it('replaces generic CRUD with the controlled instance purpose and LED actions', () => {
    expect(routerSource).toContain("{ path: 'ports', component: PortOverviewPage, meta: { title: '端口管理' } }");
    expect(resourceConfigSource).not.toContain("apiPath: '/ports'");
    expect(pageSource).toContain('v-if="canSetPurpose"');
    expect(pageSource).toContain('/port-overview/ports/${portId}/purpose');
    expect(pageSource).toContain('expectedVersion: port.purposeVersion');
    expect(pageSource).toContain('恢复型号默认');
    expect(pageSource).toContain("http.get('/port-overview/devices'");
    expect(pageSource).toContain('设备导航');
    expect(pageSource).toContain('navigationSections');
    expect(pageSource).toContain('plannedDtuSummary(device)');
    expect(pageSource).toContain("navigationType === 'SWITCH' ? '按机柜'");
    expect(pageSource).not.toContain('按规划关联 DTU');
    expect(pageSource).not.toContain('实时连接正常');
    expect(pageSource).not.toContain('最近变化：');
    expect(pageSource).not.toContain('刚刚更新');
    expect(pageSource).not.toContain('实时事件仅触发重新读取');
    expect(pageSource).toContain('.port-card > span');
    expect(pageSource).toContain('.port-card__title > span');
    expect(pageSource).toContain('.detail-title > div > span');
    expect(pageSource).not.toContain('.port-card span{');
    expect(pageSource).not.toContain('.detail-title span{');
    expect(pageSource).toContain('portOverviewEventUrl()');
    expect(pageSource).toContain('const portId = selectedPort.value?.id;');
    expect(pageSource).toContain('/port-overview/ports/${portId}/led');
    expect(pageSource).not.toContain('新增端口');
    expect(pageSource).not.toContain('删除端口');
    expect(pageSource).toContain('规划对端 {{ peerLabel(selectedPort) }}');
  });

  it('uses location cascade and device instance model filters without a template filter', () => {
    expect(pageSource).toContain('placeholder="楼栋"');
    expect(pageSource).toContain('placeholder="楼层"');
    expect(pageSource).toContain('placeholder="配线间"');
    expect(pageSource).toContain('placeholder="机柜"');
    expect(pageSource).toContain('placeholder="设备类型"');
    expect(pageSource).toContain('placeholder="设备型号"');
    expect(pageSource).not.toContain('placeholder="模板"');
  });
});
