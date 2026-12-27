import { assignableMenus } from '../src/utils/menuAccess';
import { expect, test } from '@playwright/test';

test('交换机规划、链路和配线架证据分离，运维定位并保护只读操作', async ({ page }) => {
  const errors: string[] = [];
  page.on('pageerror', error => errors.push(error.message));
  const user = { menuPaths: assignableMenus.join(','), id: 1, username: 'review', role: 'VIEWER', active: true };
  await page.addInitScript(profile => {
    localStorage.setItem('smart_patch_token', 'review');
    localStorage.setItem('smart_patch_user', JSON.stringify(profile));
  }, user);
  const port = {
    id: 71, deviceDbId: 7, businessPortId: 14, deviceType: 'SWITCH', deviceId: 'SW2', portName: 'P14',
    state: 'CORRECT', plannedPeerDeviceType: 'ELECTRONIC_PATCH_PANEL', plannedPeerPortId: 82,
    plannedPeerBusinessPortId: 7, plannedPeerDeviceId: 'PANEL-8', peerRackId: 3,
    adminStatus: 'UP', operStatus: 'DOWN', telemetryKnown: true, infoPointCode: 'TP1'
  };
  const device = { ...port, portCount: 1, ports: [port] };
  const row = {
    id: 71, device_port_id: 71, port_name: 'P14', nms_switch_port_id: 14, if_name: 'GigabitEthernet1/0/14',
    admin_status: 'UP', oper_status: 'DOWN', collection_status: 'BOUND', mac_count: 0, vct_ready: true
  };
  const responses: Record<string, unknown> = {
    '/auth/me': user, '/system/device-types/options': [{ code: 'SWITCH', name: '交换机', enabled: true }],
    '/port-overview/devices': { devices: [device] }, '/port-overview/devices/7': { device },
    '/port-overview/ports/71': port,
    '/port-overview/ports/82': { id: 82, deviceType: 'ELECTRONIC_PATCH_PANEL', plannedPeerPortId: 71,
      expectedJumperUid: 'ABC', jumperUid: 'ABC', physicalSample: 1760000000000 },
    '/switches/assets/7': { id: 2, device_id: 7, switch_name: 'SW2', online_status: 'ONLINE' },
    '/switches/2/ports': { records: [row] }, '/switches/device-ports/71/context': { links: [{ id: 1, info_point_id: 11, info_point_code: 'TP1' }] },
    '/nms/observations': { health: [], receiver: { state: 'DISABLED' } },
    '/nms/observations/trend': [], '/link-health': { rows: [], alerts: [] },
    '/nms/mib/port': [{ device_port_id: 71, attributes: '{"pvid":1}' }]
  };
  await page.route(url => url.pathname.startsWith('/api/'), route => route.fulfill({
    json: responses[new URL(route.request().url()).pathname.slice(4)] ?? { records: [] }
  }));
  await page.goto('/ports?deviceId=7');
  const card = page.locator('.port-card').first();
  await expect(card).toContainText('链路未建立');
  await card.click();
  const detail = page.locator('.port-detail');
  await expect(detail).toContainText('RFID 匹配');
  await expect(detail).not.toContainText(/MQTT|合规状态|保存用途/);
  await detail.getByText('配线架核验证据').click();
  await expect(detail).toContainText('实测 UID　ABC');
  await expect(detail).toContainText('16:53:20');
  await detail.getByText('查看交换机运维').click();
  const drawer = page.getByRole('dialog');
  await expect(drawer).toContainText('SW2 / P14');
  await expect(drawer).toContainText('链路未建立');
  await expect(drawer).toContainText('RFID 匹配');
  await expect(drawer.getByText('默认 VLAN', { exact: false }).first()).toBeVisible();
  await drawer.getByText('VLAN 与 MIB 观测').click();
  await expect(drawer.getByText('默认 VLAN · 1', { exact: true })).toBeVisible();
  await expect(drawer).not.toContainText('前往 VCT 检测');
  await expect(drawer.getByText('UP / DOWN')).toBeHidden();
  await drawer.getByText('接口绑定与 SNMP 原值').click();
  await expect(drawer.getByText('UP / DOWN')).toBeVisible();
  expect(await drawer.evaluate(el => el.scrollWidth <= el.clientWidth)).toBe(true);
  await drawer.getByText('查看此端口的 MAC').click();
  await expect(drawer).toBeHidden();
  await expect(page.getByText('观测接口 #14')).toBeVisible();
  expect(errors).toEqual([]);
});

test('电子配线架保留 MQTT 时间线和 LED 定位，直连交换机只显示台账用途与链路', async ({ page }) => {
  const user = { menuPaths: assignableMenus.join(','), id: 1, username: 'review', role: 'ADMIN', active: true };
  await page.addInitScript(profile => {
    localStorage.setItem('smart_patch_token', 'review');
    localStorage.setItem('smart_patch_user', JSON.stringify(profile));
  }, user);
  const panel = { deviceDbId: 8, deviceId: 'PANEL-8', deviceType: 'ELECTRONIC_PATCH_PANEL', portCount: 1 };
  const sw = { deviceDbId: 7, deviceId: 'SW2', deviceType: 'SWITCH', portCount: 1 };
  const panelPort = { ...panel, id: 82, businessPortId: 7, portName: 'P7', state: 'IDLE', mqttStatus: 'DISCONNECTED' };
  const direct = { ...sw, id: 71, businessPortId: 14, portName: 'P14', state: 'DIRECT', infoPointCode: 'TP1',
    telemetryKnown: false, adminStatus: 'UP', operStatus: 'UP' };
  const api: Record<string, unknown> = {
    '/auth/me': user, '/system/device-types/options': [], '/port-overview/options': {},
    '/port-overview/devices': { devices: [panel, sw] },
    '/port-overview/devices/8': { device: { ...panel, ports: [panelPort] } },
    '/port-overview/devices/7': { device: { ...sw, ports: [direct] } },
    '/port-overview/ports/82': panelPort, '/port-overview/ports/71': direct
  };
  await page.route(url => url.pathname.startsWith('/api/'), route =>
    route.fulfill({ json: api[new URL(route.request().url()).pathname.slice(4)] ?? {} }));
  await page.goto('/ports?deviceId=8');
  const detail = page.locator('.port-detail');
  await page.locator('.port-card').first().click();
  await expect(detail).toContainText('真实 MQTT 事件时间线');
  await expect(detail).toContainText('LED 定位');
  await expect(detail).not.toContainText('SNMP admin');
  await page.goto('/ports?deviceId=7');
  await page.locator('.port-card').first().click();
  await expect(detail).toContainText('直连信息点 TP1');
  await expect(detail).toContainText('当前链路未知');
  await expect(detail.getByText('保存用途')).toBeHidden();
  await detail.getByText('编辑用途').click();
  await expect(detail.getByText('保存用途')).toBeVisible();
  await expect(detail).toContainText('保存用途');
  await expect(detail).not.toContainText(/MQTT|LED 定位|配线架核验证据/);
  await page.keyboard.press('Escape');
  await expect(detail).toHaveCount(0);
  await expect(page.locator('.port-card').first()).toBeFocused();

  await page.setViewportSize({ width: 390, height: 844 });
  await page.goto('/ports?deviceId=8');
  await page.locator('.port-card').first().click();
  await expect(detail.locator('h3').first()).toBeInViewport({ ratio: 1 });
});
