import { assignableMenus } from '../src/utils/menuAccess';
import { expect, test } from '@playwright/test';

test('offline assets, catalog names and MAC event location across the three portals', async ({ page }) => {
  const user = { menuPaths: assignableMenus.join(','), id: 7, role: 'ADMIN', name: '运维', username: 'ops', active: true };
  const dtu = { id: 1, deviceId: 'LAB-DTU', deviceType: 'DTU', runtimeStatus: 'ONLINE' };
  const panel = { id: 2, deviceDbId: 2, deviceId: 'LAB-PANEL', deviceType: 'ELECTRONIC_PATCH_PANEL',
    chainPosition: 2, modbusAddress: 3, panelPosition: 2, panelAddress: 3,
    runtimeStatus: 'OFFLINE', panelCommunication: 'OFFLINE', dtuCode: 'LAB-DTU', dtuId: 1, ports: [], portCount: 0 };
  const other = { id: 3, deviceDbId: 3, deviceId: 'LAB-CABLE', deviceType: 'CABLE_MANAGER', ports: [], portCount: 0 };
  const event = { id: 9, switch_name: 'LAB-SW', port_name: 'Gi1', info_point_code: 'LAB-IP', event_type: 'MAC_NEW' };
  let deleted = false;
  let attempts = 0;
  await page.addInitScript(profile => {
    localStorage.setItem('smart_patch_token', 'asset-test');
    localStorage.setItem('smart_patch_user', JSON.stringify(profile));
  }, user);
  await page.route(url => url.pathname.startsWith('/api/'), async route => {
    const path = new URL(route.request().url()).pathname;
    if (path === '/api/devices/2/offline' && route.request().method() === 'DELETE') {
      if (++attempts === 1) return route.fulfill({ status: 409, json: { message: '配线架归属已变化' } });
      deleted = true;
    }
    const panels = deleted ? [] : [
      { ...panel, id: 4, deviceDbId: 4, deviceId: 'LAB-A', chainPosition: 3, modbusAddress: 5 },
      { ...panel, chainPosition: 5 }
    ];
    const responses: Record<string, unknown> = {
      '/api/auth/me': user,
      '/api/system/device-types/options': [
        { code: 'CABLE_MANAGER', name: '水平理线器' }, { code: 'DTU', name: '控制单元' },
        { code: 'ELECTRONIC_PATCH_PANEL', name: '配线架' }, { code: 'SWITCH', name: '交换机' }
      ],
      '/api/devices/management-overview': { dtuGroups: [{ dtuControllerId: 1, dtu, panels, positionAbnormal: !deleted }], assets: [dtu, ...panels, other] },
      '/api/devices/2/offline': { deleted },
      '/api/port-overview/devices': { devices: [panel, other] },
      '/api/port-overview/devices/2': { device: panel },
      '/api/port-overview/devices/3': { device: other },
      '/api/nms-mac/timeline': { records: [event], total: 1 },
      '/api/nms-mac/events/9': event
    };
    await route.fulfill({ json: responses[path] ?? { records: [] } });
  });
  await page.goto('/ports?deviceId=1');
  await expect(page.getByText('DTU控制器')).toHaveCount(0);
  await expect(page.locator('.device-header')).toContainText('LAB-DTU');
  await expect(page.locator('.device-header')).toContainText('离线');
  await page.getByRole('button', { name: '其他设备 1', exact: true }).click();
  await expect(page.locator('.device-header')).toContainText('水平理线器');
  await expect(page.getByText('该设备暂无配置端口')).toBeVisible();
  await page.goto('/devices');
  await expect(page.getByRole('row').filter({ hasText: 'LAB-DTU' }).getByText('删除')).toHaveCount(0);
  const child = page.getByRole('row').filter({ hasText: 'LAB-PANEL' });
  await expect(child).toContainText('离线');
  await expect(page.getByText('位置数据异常')).toBeVisible();
  await expect(page.getByRole('row').filter({ hasText: 'LAB-A' })).toContainText('级联位置 3 · 地址 5');
  await expect(child).toContainText('级联位置 5 · 地址 3');
  await child.getByText('删除').click();
  await page.getByRole('button', { name: '确认删除' }).click();
  await expect(page.getByText('配线架归属已变化')).toBeVisible();
  await expect(child).toBeVisible();
  await child.getByText('删除').click();
  await page.getByRole('button', { name: '确认删除' }).click();
  await expect(child).toHaveCount(0);
  expect(deleted).toBe(true);
  await page.getByRole('tab', { name: '其他设备' }).click();
  await expect(page.getByRole('row').filter({ hasText: 'LAB-CABLE' })).toContainText('水平理线器');
  await page.goto('/nms/mac-monitor');
  const row = page.getByRole('row').filter({ hasText: 'LAB-SW' });
  await expect(row).toContainText('Gi1');
  await expect(row).toContainText('LAB-IP');
  await row.getByText('详情').click();
  await expect(page.locator('.ops-detail')).toContainText('LAB-IP');
});
