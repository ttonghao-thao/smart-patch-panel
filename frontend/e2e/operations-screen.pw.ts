import { expect, test, type Page, type TestInfo } from '@playwright/test';
import { resolve } from 'node:path';

const state = process.env.UI_E2E_SCREEN_STATE;
const baseline = process.env.UI_E2E_BASELINE_URL;
const populated = state === 'populated' || state === 'baseline';
const screenshotDir = resolve('../build/operations-screen-ci');

test.skip(state !== 'empty' && !populated, 'Runs against the isolated Compose screen fixtures.');

let session: { token: string; user: object };

test.beforeAll(async ({ request }) => {
  const password = process.env.UI_E2E_PASSWORD;
  if (!password) throw new Error('Set UI_E2E_PASSWORD for the isolated deployment.');
  const login = await request.post('/api/auth/login', {
    data: { username: process.env.UI_E2E_USER || 'admin', password }
  });
  await expect(login).toBeOK();
  session = await login.json();
  if (populated) {
    // The offline DTU in the fixture raises a real alert on the next 30 s monitor cycle.
    test.setTimeout(60_000);
    await expect.poll(async () => {
      const response = await request.get('/api/screen/overview', {
        headers: { Authorization: 'Bearer ' + session.token }
      });
      await expect(response).toBeOK();
      const { activeAlerts } = await response.json();
      return activeAlerts.filter((alert: { alert_type: string; title: string }) =>
        alert.alert_type === 'DTU_OFFLINE' && alert.title === 'CI-SCREEN-OFFLINE 离线'
      ).length;
    }, { timeout: 45_000, intervals: [1000, 2000] }).toBe(1);
  }
});

test.beforeEach(async ({ page }) => {
  await page.addInitScript(({ token, user }) => {
    localStorage.setItem('smart_patch_token', token);
    localStorage.setItem('smart_patch_user', JSON.stringify(user));
  }, session);
});

function screenshot(page: Page, info: TestInfo, name: string) {
  return page.screenshot({ path: resolve(screenshotDir, name + '-' + info.project.name + '.png'), animations: 'disabled' });
}

async function expectScreenFits(page: Page) {
  await expect.poll(() => page.evaluate(() => ({
    horizontal: document.documentElement.scrollWidth - innerWidth,
    vertical: document.documentElement.scrollHeight - innerHeight
  }))).toEqual({ horizontal: 0, vertical: 0 });
}

test('empty deployment distinguishes no data from zero and keeps the screen in view', async ({ page }, info) => {
  test.skip(populated);
  await page.goto('/screen');
  await expect(page.getByRole('status').filter({ hasText: '更新于' })).toBeVisible();
  const scene = page.getByRole('region', { name: '楼宇数字孪生' });
  await expect(scene.getByText('尚未建立楼栋')).toBeVisible();
  await expect(page.getByRole('link', { name: /DTU 在线率/ }).locator('strong')).toHaveText('—');
  await expect(page.getByRole('link', { name: /异常配线架端口/ }).locator('strong')).toHaveText('0');
  await expectScreenFits(page);
  await screenshot(page, info, 'after-empty');
});

if (state === 'baseline') {
  test('reference frontend @baseline', async ({ page }, info) => {
    if (!baseline) throw new Error('Set UI_E2E_BASELINE_URL for the reference frontend.');
    const start = Date.now();
    const log = (message: string) => console.log(info.project.name, Date.now() - start, message);
    const errors: string[] = [];
    page.on('pageerror', error => {
      errors.push(error.message);
      log(error.message);
    });
    page.on('console', message => {
      if (['warning', 'error'].includes(message.type())) log(message.text());
    });
    page.on('requestfailed', request => log(new URL(request.url()).pathname + ' ' + request.failure()?.errorText));
    page.on('response', response => {
      const path = new URL(response.url()).pathname;
      if (path.startsWith('/api/') || !response.ok()) log(response.status() + ' ' + path);
    });

    // The legacy Vue component creates its WebGL host only after floors arrive.
    const screen = new URL('/screen', baseline).href;
    const [overview, twin] = await Promise.all([
      page.waitForResponse(response => new URL(response.url()).pathname === '/api/screen/overview'),
      page.waitForResponse(response => new URL(response.url()).pathname === '/api/screen/digital-twin'),
      page.goto(screen)
    ]);
    expect(overview.status()).toBe(200);
    expect(twin.status()).toBe(200);
    await expect(page).toHaveURL(screen);
    await expect(page.getByRole('navigation', { name: '楼层导航' }).getByRole('button')).toHaveCount(2);
    await expect(page.locator('.digital-twin-canvas')).toBeVisible();
    await expect(page.getByText('演示办公楼', { exact: true }).first()).toBeVisible();
    log('canvas ready');
    await screenshot(page, info, 'before');
    expect(errors).toEqual([]);
  });
}

test.describe('screen with spatial data', () => {
  test.skip(!populated);

  test('shows real totals, data categories and an unclipped first screen', async ({ page, request }, info) => {
    const headers = { Authorization: 'Bearer ' + session.token };
    const response = await request.get('/api/screen/overview', { headers });
    await expect(response).toBeOK();
    const data = await response.json();
    expect(data.alertSummary).toEqual({ total: 13, bySeverity: { CRITICAL: 2, WARNING: 11 } });
    expect(data.activeAlerts).toHaveLength(10);
    expect(data.activeAlerts[0]).toMatchObject({ alert_type: 'DTU_OFFLINE', source_type: 'DTU' });
    expect(data.activeAlerts[1]).toMatchObject({ alert_no: 'CI-SCREEN-CRITICAL', rack_name: '演示机柜' });
    expect(data.activeAlerts[2]).toMatchObject({ alert_no: 'CI-SCREEN-WARN-1', rack_id: null });
    expect(data.dtuUsage).toEqual({ online: 1, total: 2 });
    expect(data.buildings.find((item: { code: string }) => item.code === 'CI-SCREEN-A')).toMatchObject({
      dtu_total: 2, dtu_online: 1, alert_count: 1
    });
    const alertPage = await request.get('/api/alerts?active=true&size=2', { headers });
    await expect(alertPage).toBeOK();
    expect((await alertPage.json()).total).toBe(13);

    await page.goto('/screen');
    await expect(page.getByRole('region', { name: '全局核心指标' }).getByRole('link')).toHaveCount(6);
    await expect(page.getByRole('link', { name: /活跃告警/ }).locator('strong')).toHaveText('13');
    const onlineRate = page.getByRole('link', { name: /DTU 在线率/ }).locator('strong');
    await expect(onlineRate).toHaveText('50%');
    await expect(onlineRate).toHaveClass('tone-warning');
    await expect(page.getByRole('link', { name: /配线架端口使用率/ }).locator('strong')).toHaveText('4.2%');
    await expect(page.locator('.digital-twin-canvas')).toBeVisible();
    const alert = page.getByRole('button', { name: /演示严重端口告警/ });
    await expect(alert).toBeInViewport({ ratio: 1 });
    const events = page.getByRole('region', { name: '最新运营事件' });
    await expect(events.getByText('端口', { exact: true })).toBeVisible();
    await expect(events.getByText('MAC', { exact: true })).toBeVisible();
    await expect(events.getByText('设备指令', { exact: true })).toBeVisible();
    const columns = () => page.locator('.screen-layout').evaluate((element) =>
      getComputedStyle(element).gridTemplateColumns.split(' ').length
    );
    expect(await columns()).toBe(3);
    await expectScreenFits(page);
    await screenshot(page, info, 'after');
    await page.getByRole('button', { name: '全屏', exact: true }).click();
    await expect(page.getByRole('button', { name: '退出全屏' })).toBeVisible();
    await page.getByRole('button', { name: '退出全屏' }).click();
    await expect(page.getByRole('button', { name: '全屏', exact: true })).toBeVisible();
    if (info.project.name === '1920x1080') {
      await page.setViewportSize({ width: 1100, height: 768 });
      await expect.poll(columns).toBe(2);
      await page.setViewportSize({ width: 640, height: 768 });
      await expect.poll(columns).toBe(1);
    }
  });

  test('locates a verified alert and preserves the scene across refresh and recovery', async ({ page }, info) => {
    await page.clock.install();
    await page.goto('/screen');
    const main = page.locator('.operations-screen');
    const before = await main.locator('canvas').elementHandle();
    await page.getByRole('button', { name: /演示未定位告警 1/ }).first().click();
    await expect(page.getByRole('button', { name: '定位机柜' })).toHaveCount(0);
    await page.getByRole('button', { name: /演示严重端口告警/ }).click();
    await page.getByRole('button', { name: '定位机柜' }).click();
    await expect(page.locator('.selection-header')).toContainText('演示机柜');
    await expect(page.getByRole('button', { name: '剖视', exact: true })).toHaveAttribute('aria-pressed', 'true');

    await Promise.all([
      page.waitForResponse((response) => response.url().includes('/api/screen/digital-twin?') && response.ok()),
      page.clock.fastForward(30_000)
    ]);
    await expect(page.locator('.selection-header')).toContainText('演示机柜');
    await expect(page.getByRole('button', { name: '剖视', exact: true })).toHaveAttribute('aria-pressed', 'true');
    expect(await main.locator('canvas').evaluate((canvas, initial) => canvas === initial, before)).toBe(true);

    await page.route('**/api/screen/overview', (route) => route.fulfill({ status: 503 }));
    await page.getByRole('button', { name: '刷新', exact: true }).click();
    await expect(page.getByRole('status').filter({ hasText: '数据过期' })).toBeVisible();
    await expect(page.locator('.selection-header')).toContainText('演示机柜');
    await page.unroute('**/api/screen/overview');
    await page.getByRole('button', { name: '刷新', exact: true }).click();
    await expect(page.getByRole('status').filter({ hasText: '更新于' })).toBeVisible();
    if (info.project.name === '1920x1080') await screenshot(page, info, 'after-selected');

    await page.getByRole('link', { name: '告警详情' }).click();
    await expect(page).toHaveURL(/\/phase2\/alerts\?alertId=\d+$/);
    await expect(page.locator('.el-drawer')).toContainText('CI-SCREEN-CRITICAL');
  });

  test('supports building changes, rack drilldown and WebGL fallback', async ({ page }) => {
    await page.addInitScript(() => {
      Object.defineProperty(window, 'WebGL2RenderingContext', { configurable: true, value: undefined });
    });
    await page.goto('/screen');
    const buildings = page.getByRole('region', { name: '楼栋运营状态' });
    const floors = page.getByRole('navigation', { name: '楼层导航' });
    await expect(page.getByText('浏览器未启用 WebGL')).toBeVisible();
    await buildings.getByRole('button', { name: /演示研发楼/ }).click();
    await expect(floors.getByRole('button', { name: /研发楼一层/ })).toBeVisible();
    await buildings.getByRole('button', { name: /演示办公楼/ }).click();
    await floors.getByRole('button', { name: /办公楼三层/ }).click();
    await page.getByRole('button', { name: '演示机柜 · CI-SCREEN-RACK', exact: true }).click();
    await expect(page.locator('.selection-metrics').getByText('1 / 2')).toBeVisible();
    await page.getByRole('button', { name: '查看机柜' }).click();
    // RackPage adds the selected device to the URL after resolving the rack.
    await expect(page).toHaveURL(url => url.pathname === '/racks'
      && /^[1-9]\d*$/.test(url.searchParams.get('rackId') ?? '')
      && url.searchParams.get('view') === 'single');
    await expect(page.getByText(/演示机柜.*CI-SCREEN-RACK/).first()).toBeVisible();
  });

  test('releases WebGL when changing buildings repeatedly', async ({ page }, info) => {
    test.skip(info.project.name !== '1920x1080');
    await page.addInitScript(() => {
      const stats = { created: 0, released: 0 };
      Object.defineProperty(window, 'screenContexts', { value: stats });
      const original = HTMLCanvasElement.prototype.getContext;
      HTMLCanvasElement.prototype.getContext = function (type: string, ...options: unknown[]) {
        const context = Reflect.apply(original, this, [type, ...options]);
        if (type === 'webgl2' && context) {
          stats.created += 1;
          this.addEventListener('webglcontextlost', () => stats.released += 1, { once: true });
        }
        return context;
      } as typeof HTMLCanvasElement.prototype.getContext;
    });
    const errors: string[] = [];
    page.on('pageerror', (error) => errors.push(error.message));
    await page.goto('/screen');
    const buildings = page.getByRole('region', { name: '楼栋运营状态' });
    for (const name of ['演示研发楼', '演示办公楼', '演示研发楼', '演示办公楼']) {
      await expect(page.locator('.digital-twin-canvas')).toBeVisible();
      await buildings.getByRole('button', { name: new RegExp(name) }).click();
      await expect(page.locator('.twin-header')).toContainText(name);
    }
    await expect(page.locator('.digital-twin-canvas')).toHaveCount(1);
    await expect.poll(() => page.evaluate(() => {
      const stats = (window as unknown as { screenContexts: { created: number; released: number } }).screenContexts;
      return stats.created - stats.released;
    })).toBe(1);
    expect(errors).toEqual([]);
  });
});
