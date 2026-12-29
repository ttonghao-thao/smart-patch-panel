import { assignableMenus } from '../src/utils/menuAccess';
import { expect, test } from '@playwright/test';

test('refreshes device runtime status every ten seconds and prioritizes a manual refresh', async ({ page }) => {
  let runtimeStatus = 'ONLINE';
  let holdNextOverview = false;
  let releaseSlowOverview!: () => void;
  const slowOverview = new Promise<void>((resolve) => { releaseSlowOverview = resolve; });
  const requests: URL[] = [];
  let referenceRequests = 0;
  const user = { menuPaths: assignableMenus.join(','), id: 1, username: 'admin', name: '管理员', role: 'ADMIN', active: true };
  await page.addInitScript((profile) => {
    localStorage.setItem('smart_patch_token', 'device-refresh-test');
    localStorage.setItem('smart_patch_user', JSON.stringify(profile));
  }, user);
  await page.route((url) => url.pathname.startsWith('/api/'), async (route) => {
    const url = new URL(route.request().url());
    if (new URL(route.request().url()).pathname === '/api/system/device-types/options') {
      return route.fulfill({ json: [{ code: 'SWITCH', name: '交换机', enabled: true }, { code: 'DTU', name: 'DTU', enabled: true }] });
    }
    if (url.pathname === '/api/devices/management-overview') {
      requests.push(url);
      const dtu = { id: 1, deviceId: 'test-dtu', deviceType: 'DTU', runtimeStatus };
      const panel = { id: 2, deviceId: 'test-panel', deviceType: 'ELECTRONIC_PATCH_PANEL', runtimeStatus };
      const data = { assets: [dtu, panel], dtuGroups: [{ dtuControllerId: 1, dtu, panels: [panel], activePanelCount: 1 }] };
      if (holdNextOverview) {
        holdNextOverview = false;
        await slowOverview;
        await route.fulfill({ json: data }).catch(() => {});
        return;
      }
      await route.fulfill({ json: data });
    } else if (url.pathname === '/api/auth/me') {
      await route.fulfill({ json: user });
    } else if (url.pathname === '/api/alerts/summary') {
      await route.fulfill({ json: { unhandled: 0 } });
    } else if (url.pathname === '/api/realtime/tickets') {
      await route.fulfill({ status: 503 });
    } else {
      if (['/api/phase2/device-models', '/api/system/device-brands', '/api/racks/overview'].includes(url.pathname)) {
        referenceRequests += 1;
      }
      await route.fulfill({ json: { records: [] } });
    }
  });

  await page.clock.install();
  try {
    await page.goto('/devices');
    const refresh = page.getByRole('button', { name: '刷新', exact: true });
    const dtuRow = page.getByRole('row').filter({ hasText: 'test-dtu' });
    const panel = page.getByRole('button', { name: 'test-panel' });
    const expand = dtuRow.locator('.el-table__expand-icon');
    const dtuStatus = dtuRow.locator('.el-tag__content').last();
    await expect(dtuStatus).toHaveText('在线');
    await expect(panel).toBeVisible();
    await expect(refresh).not.toHaveClass(/is-loading/);
    await expand.click();
    await expect(panel).toBeHidden();

    const search = page.getByPlaceholder('搜索设备ID / 型号 / 机柜');
    await search.fill('test');
    runtimeStatus = 'OFFLINE';
    expect(requests).toHaveLength(1);
    await page.clock.fastForward(10_000);
    await expect(dtuStatus).toHaveText('离线');
    await expect(panel).toBeHidden();
    expect(requests[1].searchParams.has('keyword')).toBe(false);
    expect(referenceRequests).toBe(3);

    holdNextOverview = true;
    await page.clock.fastForward(10_000);
    await expect.poll(() => requests.length).toBe(3);
    runtimeStatus = 'ONLINE';
    await refresh.click();
    await expect(dtuStatus).toHaveText('在线');
    expect(requests[3].searchParams.get('keyword')).toBe('test');
    releaseSlowOverview();
    await expand.click();
    await expect(panel).toBeVisible();
    await expect(page.getByRole('row').filter({ hasText: 'test-panel' }).locator('.el-tag__content').last()).toHaveText('在线');

    await page.getByRole('menuitem', { name: '基础资料' }).click();
    await expect(page).toHaveURL(/\/system\/basic-data\/device-brands$/);
    await page.clock.fastForward(20_000);
    expect(requests).toHaveLength(4);
  } finally {
    releaseSlowOverview();
  }
});

test('groups built-in and custom copper panels with other mounted devices', async ({ page }) => {
  const user = { menuPaths: assignableMenus.join(','), id: 1, username: 'admin', name: '管理员', role: 'ADMIN', active: true };
  await page.addInitScript(profile => {
    localStorage.setItem('smart_patch_token', 'device-test');
    localStorage.setItem('smart_patch_user', JSON.stringify(profile));
  }, user);
  const types = [
    { code: 'PASSIVE_PATCH_PANEL', name: '普通配线架' },
    { code: 'CAT6_PANEL', name: '六类非屏蔽配线架' },
    { code: 'CABLE_MANAGER', name: '理线架' }
  ];
  const assets = types.map(({ code }, i) => ({
    id: i + 1, deviceId: 'DEV-' + i, deviceType: code, portCount: [24, 3, 0][i],
    rackId: 1, rackName: '核心机柜', startU: 24 + i, uHeight: 1, profileStatus: 'READY'
  }));
  await page.route(url => url.pathname.startsWith('/api/'), route => {
    const path = new URL(route.request().url()).pathname;
    if (path.endsWith('/auth/me')) return route.fulfill({ json: user });
    if (path.endsWith('/management-overview')) return route.fulfill({ json: { assets, summary: { passivePanels: 1 } } });
    if (path.endsWith('/device-types/options')) return route.fulfill({ json: types.map(t => ({ ...t, enabled: true })) });
    if (path.endsWith('/realtime/tickets')) return route.fulfill({ status: 503 });
    return route.fulfill({ json: { records: [] } });
  });
  await page.goto('/devices');
  await expect(page.getByRole('tab', { name: '普通配线架' })).toHaveCount(0);
  await page.getByRole('tab', { name: '其他设备' }).click();
  await expect(page.locator('.ui-metric').filter({ hasText: '其他设备' })).toContainText('3');
  const table = page.getByRole('tabpanel', { name: '其他设备' });
  await expect(table.getByText('端口数')).toBeVisible();
  await expect(table.getByRole('row').filter({ hasText: '六类非屏蔽配线架' })).toContainText('U25');
  await expect(table.getByText('3', { exact: true })).toBeVisible();
  await table.locator('.el-select').click();
  await page.getByRole('option', { name: '普通配线架' }).click();
  await expect(table.getByText('DEV-0')).toBeVisible();
  await expect(table.getByText('DEV-1')).toHaveCount(0);
});
