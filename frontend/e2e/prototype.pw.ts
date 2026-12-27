import { expect, test, type Locator, type Page } from '@playwright/test';

let credentials: { token: string; user: object };
let rackUrl: string;
let portUrl: string;
let buildingUrl: string;

test.beforeAll(async ({ request }) => {
  const password = process.env.UI_E2E_PASSWORD;
  if (!password) throw new Error('Set UI_E2E_PASSWORD for the isolated review environment.');
  const login = await request.post('/api/auth/login', {
    data: { username: process.env.UI_E2E_USER || 'admin', password }
  });
  await expect(login).toBeOK();
  credentials = await login.json();
  const headers = { Authorization: `Bearer ${credentials.token}` };
  const [racks, maps, ports] = await Promise.all([
    request.get('/api/racks/overview', { headers }),
    request.get('/api/maps?current=1&size=200', { headers }),
    request.get('/api/port-overview/devices?deviceType=ELECTRONIC_PATCH_PANEL', { headers })
  ]);
  for (const response of [racks, maps, ports]) await expect(response).toBeOK();

  const rackResult = await racks.json();
  const rack = (rackResult.records || rackResult).find((item: { deviceCount?: number }) => item.deviceCount);
  const mapResult = await maps.json();
  const portResult = await ports.json();
  const rackId = process.env.UI_E2E_RACK_ID || rack?.id;
  const floorId = process.env.UI_E2E_FLOOR_ID || mapResult.records?.[0]?.floorId;
  const panelId = process.env.UI_E2E_PANEL_ID || portResult.devices?.[0]?.deviceDbId;
  expect(rackId, 'Select a rack with mounted devices.').toBeTruthy();
  expect(floorId, 'Select a floor with a plan and at least one marker.').toBeTruthy();
  expect(panelId, 'Select an installed patch panel with ports.').toBeTruthy();
  rackUrl = `/racks?rackId=${rackId}`;
  portUrl = `/ports?deviceId=${panelId}`;
  buildingUrl = `/building-workbench?floorId=${floorId}`;
});

test.beforeEach(async ({ page }) => {
  await page.addInitScript(({ token, user }) => {
    if (sessionStorage.getItem('ui-test-session')) return;
    localStorage.setItem('smart_patch_token', token);
    localStorage.setItem('smart_patch_user', JSON.stringify(user));
    sessionStorage.setItem('ui-test-session', '1');
  }, credentials);
});

async function expectNoPageOverflow(page: Page) {
  await expect.poll(async () => page.evaluate(() => {
    const main = document.querySelector<HTMLElement>('[data-scroll-region="workspace"]')!;
    return Math.max(document.documentElement.scrollWidth - window.innerWidth, main.scrollWidth - main.clientWidth);
  })).toBeLessThanOrEqual(1);
}

async function width(locator: Locator) {
  return (await locator.boundingBox())?.width || 0;
}

test('five pages fit the workspace and render data', async ({ page }) => {
  const errors: string[] = [];
  page.on('pageerror', (error) => errors.push(error.message));
  const screens = [
    { name: 'devices', path: '/devices', ready: '.asset-table:visible tbody tr', mask: [] },
    { name: 'racks', path: rackUrl, ready: '.rack-frame img', mask: [] },
    { name: 'ports', path: portUrl, ready: '.port-card', mask: ['.last-refreshed'] },
    { name: 'building', path: buildingUrl, ready: '.plan-image', mask: [] },
    { name: 'dtu', path: '/workbench/dtu-monitor', ready: '.trend-chart canvas', mask: [] }
  ];
  for (const screen of screens) {
    await test.step(screen.name, async () => {
      await page.goto(screen.path);
      await expect(page.locator(screen.ready).first()).toBeVisible();
      await expect(page.locator('.el-loading-mask:visible')).toHaveCount(0);
      await expectNoPageOverflow(page);
      if (screen.name === 'devices') {
        const actions = page.locator('.asset-table:visible .operation-cell').first();
        if (await actions.count()) {
          const overflow = await actions.evaluate((el) => el.scrollWidth - el.clientWidth);
          expect(overflow).toBeLessThanOrEqual(1);
        }
      }
      if (process.env.UI_VISUAL === '1') {
        await expect(page).toHaveScreenshot(`${screen.name}.png`, {
          mask: screen.mask.map((selector) => page.locator(selector))
        });
      }
    });
  }
  expect(errors).toEqual([]);
});

test('navigation is remembered per page and opens the device details', async ({ page }) => {
  await page.goto('/devices');
  const rail = page.locator('.sidebar');
  await expect.poll(() => width(rail)).toBe(208);
  await expect(page.locator('.topbar')).toHaveCSS('height', '48px');
  await page.getByRole('button', { name: '折叠主导航' }).click();
  await expect.poll(() => width(rail)).toBe(56);
  await page.reload();
  await expect.poll(() => width(rail)).toBe(56);
  await page.getByRole('menuitem', { name: '机柜管理' }).click();
  await expect.poll(() => width(rail)).toBe(208);
  await page.getByRole('menuitem', { name: '设备管理' }).click();
  await expect.poll(() => width(rail)).toBe(56);
  await page.locator('.asset-table:visible .asset-link').first().click();
  await expect(page.getByRole('dialog', { name: '设备详情' })).toBeVisible();
  await expect(page.getByText('安装位置', { exact: true }).last()).toBeVisible();
});

test('rack split panes preserve port geometry and remember the layout', async ({ page }) => {
  await page.goto(rackUrl);
  const navigator = page.locator('.workbench-navigation');
  const handle = page.getByRole('separator', { name: '调整资源导航宽度' });
  const firstPort = page.locator('.rack-frame [data-rack-port-id]').first();
  await expect(firstPort).toBeVisible();
  const geometry = () => firstPort.evaluate((port) => {
    const frame = port.closest('.rack-frame')!.getBoundingClientRect();
    const rect = port.getBoundingClientRect();
    return [rect.x - frame.x, rect.y - frame.y, rect.width, rect.height].map((value) => Math.round(value * 10));
  });
  // Pin the zoom to compare absolute port dimensions while the viewport changes.
  const canvas = page.locator('[data-scroll-region="rack-canvas"]');
  await expect(canvas.locator('.rack-stage')).toBeVisible();
  await canvas.dispatchEvent('wheel', { deltaY: -5000 });
  await expect.poll(() => canvas.evaluate(el => el.scrollHeight - el.clientHeight)).toBeGreaterThan(0);
  const initialGeometry = await geometry();
  const originalWidth = await width(navigator);
  const button = (await handle.boundingBox())!;
  await page.mouse.move(button.x + button.width / 2, button.y + button.height / 2);
  await page.mouse.down();
  await page.mouse.move(button.x + button.width / 2 + 37, button.y + button.height / 2, { steps: 5 });
  await page.mouse.up();
  await expect.poll(() => width(navigator)).toBe(originalWidth + 37);
  await handle.press('ArrowRight');
  await expect.poll(() => width(navigator)).toBe(originalWidth + 45);
  await page.getByRole('button', { name: '隐藏详情' }).click();
  await expect(page.locator('.workbench-inspector')).toBeHidden();
  await page.getByRole('button', { name: '全屏' }).click();
  await expect(navigator).toBeHidden();
  await expect(page.locator('.workbench-layout')).toHaveClass(/is-fullscreen/);
  expect(await geometry()).toEqual(initialGeometry);
  await page.keyboard.press('Escape');
  await expect(navigator).toBeVisible();
  await page.reload();
  await expect.poll(() => width(navigator)).toBe(originalWidth + 45);
  await expect(page.locator('.workbench-inspector')).toBeHidden();
  await page.getByRole('button', { name: '更多', exact: true }).click();
  await page.getByRole('menuitem', { name: '恢复布局' }).click();
  await expect.poll(() => width(navigator)).toBe(originalWidth);
  await expect(page.locator('.workbench-inspector')).toBeVisible();
  await page.getByText('显示机柜', { exact: true }).click();
  // The initial whole-rack view fits the viewport. Zoom in before checking vertical panning.
  await expect(canvas.locator('.rack-stage')).toBeVisible();
  await canvas.dispatchEvent('wheel', { deltaY: -5000 });
  await expect.poll(() => canvas.evaluate((el) => el.scrollHeight - el.clientHeight)).toBeGreaterThan(0);
  await expectNoPageOverflow(page);
});

test('port detail and filter survive a refresh on the connected page', async ({ page }) => {
  await page.goto(portUrl);
  await expect(page.getByText('实时同步', { exact: true })).toBeVisible();
  const filter = page.getByPlaceholder('设备ID / 端口 / 信息点');
  const device = (await page.locator('.device-identity strong').innerText()).split(' · ').at(-1)!;
  await filter.fill(device);
  await page.getByRole('button', { name: '查询', exact: true }).click();
  await expect(page.locator('.el-loading-mask:visible')).toHaveCount(0);
  const port = page.locator('.port-card').first();
  await port.click();
  const detail = page.locator('.port-detail');
  await expect(detail).toBeVisible();
  await expect(port).toHaveAttribute('aria-pressed', 'true');
  const name = await detail.locator('.port-detail-heading h3').innerText();
  await page.getByRole('button', { name: '刷新数据' }).click();
  await expect(page.locator('.el-loading-mask:visible')).toHaveCount(0);
  await expect(filter).toHaveValue(device);
  await expect(detail.locator('.port-detail-heading h3')).toHaveText(name);
  await expect(port).toHaveAttribute('aria-pressed', 'true');
  await expectNoPageOverflow(page);
});

test('floor plan zoom and pane changes retain normalized marker positions', async ({ page }) => {
  await page.goto(buildingUrl);
  const map = page.locator('.plan-image');
  await expect(map).toBeVisible();
  const marker = page.locator('.floor-marker').first();
  const relative = () => marker.evaluate((el) => {
    const image = el.parentElement!.querySelector('img')!.getBoundingClientRect();
    const rect = el.getBoundingClientRect();
    return [
      Math.round(((rect.left + rect.width / 2 - image.left) / image.width) * 1000),
      Math.round(((rect.top + rect.height / 2 - image.top) / image.height) * 1000)
    ];
  });
  const initialPosition = await relative();
  await marker.click();
  await expect(marker).toHaveClass(/selected/);
  await page.getByRole('button', { name: '放大', exact: true }).click();
  await expect(page.locator('.plan-zoom-label')).toHaveText('125%');
  expect(await relative()).toEqual(initialPosition);
  await page.getByRole('button', { name: '隐藏资源导航' }).click();
  expect(await relative()).toEqual(initialPosition);
  await expect(marker).toHaveClass(/selected/);
  await expectNoPageOverflow(page);
});

test('DTU trend remains in the historical window during snapshot polling', async ({ page }) => {
  await page.goto('/workbench/dtu-monitor');
  await expect(page.locator('.trend-chart canvas')).toBeVisible();
  const windowLabel = page.locator('.trend-window-label');
  await page.getByRole('button', { name: '后退' }).click();
  await expect(windowLabel).not.toHaveText('最近 1 小时');
  const historical = await windowLabel.innerText();
  const poll = await page.waitForResponse((response) => response.url().includes('/snapshot') && response.ok());
  expect(poll.ok()).toBeTruthy();
  await expect(windowLabel).toHaveText(historical);
  await page.getByRole('button', { name: '回到最新' }).click();
  await expect(windowLabel).toHaveText('最近 1 小时');
});
