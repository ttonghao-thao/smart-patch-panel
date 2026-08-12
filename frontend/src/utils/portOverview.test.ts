import { describe, expect, it } from 'vitest';
import pageSource from '../pages/PortOverviewPage.vue?raw';
import routerSource from '../router/index.ts?raw';
import resourceConfigSource from '../pages/resourceConfigs/base.ts?raw';
import { deviceTypeLabel, peerLabel, portStateMeta, verificationReasonText } from './portOverview';

describe('port overview', () => {
  it('maps device and aggregate states for the front-panel view', () => {
    expect(deviceTypeLabel('ELECTRONIC_PATCH_PANEL')).toBe('配线架');
    expect(deviceTypeLabel('SWITCH')).toBe('交换机');
    expect(portStateMeta('CORRECT')).toMatchObject({ label: '核验通过', type: 'success' });
    expect(portStateMeta('ERROR')).toMatchObject({ label: '错误', type: 'danger' });
    expect(verificationReasonText('SWITCH_LINK_DOWN_UNCONFIRMED')).toContain('终端关机');
  });

  it('shows only the expected planned peer and never invents an actual peer', () => {
    expect(peerLabel({})).toBe('—');
    expect(peerLabel({ plannedPeerDeviceId: 'SW-01', plannedPeerBusinessPortId: 8, plannedPeerPortName: 'GE8' }))
      .toBe('SW-01 / GE8（8）');
  });

  it('replaces generic CRUD with the read-only overview and controlled LED action', () => {
    expect(routerSource).toContain("{ path: 'ports', component: PortOverviewPage, meta: { title: '端口管理' } }");
    expect(resourceConfigSource).not.toContain("apiPath: '/ports'");
    expect(pageSource).toContain('数据只读 · LED 定位受控');
    expect(pageSource).toContain("http.get('/port-overview/devices'");
    expect(pageSource).toContain('设备导航');
    expect(pageSource).not.toContain('实时连接正常');
    expect(pageSource).not.toContain('最近变化：');
    expect(pageSource).not.toContain('刚刚更新');
    expect(pageSource).not.toContain('实时事件仅触发重新读取');
    expect(pageSource).toContain('.port-card>span,.port-card__title>span');
    expect(pageSource).toContain('.detail-title>div>span');
    expect(pageSource).not.toContain('.port-card span{');
    expect(pageSource).not.toContain('.detail-title span{');
    expect(pageSource).toContain('portOverviewEventUrl()');
    expect(pageSource).toContain('/port-overview/ports/${selectedPort.value.id}/led');
    expect(pageSource).not.toContain('新增端口');
    expect(pageSource).not.toContain('删除端口');
    expect(pageSource).toContain('不能视为精确实际链路');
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
