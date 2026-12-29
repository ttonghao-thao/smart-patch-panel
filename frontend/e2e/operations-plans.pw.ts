import { expect, test, type Page } from '@playwright/test';

test.skip(!!process.env.UI_E2E_PRODUCTION, 'Local isolated fixtures only');
test.use({ launchOptions: {
  executablePath: process.env.PLAYWRIGHT_CHROMIUM_EXECUTABLE,
  args: ['--use-angle=swiftshader', '--enable-unsafe-swiftshader']
} });

const floors = [5, 4, 3, 2, 1].map(id => ({
  id, floor_no: id, name: id + 'F', rack_count: 2, room_count: 2, device_count: 8,
  dtu_total: 2, dtu_online: id === 4 ? 1 : 2, alert_count: id === 5 ? 1 : 0,
  rooms: [{ id: id * 10, name: '配线间' }, { id: id * 10 + 1, name: '办公室' }],
  racks: [0, 1].map(i => ({
    id: id * 100 + i, code: 'R-' + id + i, name: id + 'F 机柜 ' + (i + 1),
    room_id: id * 10, room_name: '配线间', alert_count: id === 5 && !i ? 1 : 0,
    device_count: 4, dtu_total: 1, dtu_online: id === 4 && i ? 0 : 1
  }))
}));
const buildings = [
  { id: 1, name: '研发中心', floor_count: 5, rack_count: 10, dtu_total: 10, dtu_online: 9, alert_count: 1 },
  { id: 2, name: '综合办公楼', floor_count: 0, rack_count: 0, dtu_total: 0, dtu_online: 0, alert_count: 0 }
];

async function setup(page: Page, geometryGate?: Promise<void>) {
  page.on('pageerror', error => console.error(error.message));
  await page.addInitScript(() => {
    localStorage.setItem('smart_patch_token', 'isolated');
    localStorage.setItem('smart_patch_user', JSON.stringify({ id: 1, role: 'ADMIN' }));
    const stats = { created: 0, deleted: 0 };
    Object.assign(window, { stats });
    if (!window.WebGL2RenderingContext) return;
    const proto = WebGL2RenderingContext.prototype;
    const create = proto.createTexture, remove = proto.deleteTexture;
    proto.createTexture = function () { stats.created++; return create.call(this); };
    proto.deleteTexture = function (texture) { stats.deleted++; remove.call(this, texture); };
  });
  const counts = { maps: 0, images: 0, geometry: 0, details: 0, scene: 0 };
  await page.route(url => url.pathname.startsWith('/api/'), async route => {
    const url = new URL(route.request().url());
    const path = url.pathname;
    const id = Number(url.searchParams.get('floorId') || path.split('/')[path.split('/').length - 2]);
    const send = (json: unknown) => route.fulfill({ json });
    if (path === '/api/auth/me') return send({ id: 1, role: 'ADMIN', menuPaths: '/screen' });
    if (path.endsWith('/overview')) return send({
      buildings, assets: { buildings: 2, floors: 5, rooms: 10, racks: 10, infoPoints: 15, dtus: 10, patchPanels: 10, switches: 10 },
      dtuUsage: { total: 10, online: 9 }, patchPanelPortUsage: { total: 480, used: 312, free: 168, abnormal: 1 },
      infoPointSummary: { normal: 10, important: 5 }, alertSummary: { total: 1, bySeverity: { CRITICAL: 1 } },
      activeAlerts: [{ id: 1, title: '配线架端口异常', lifecycle_status: 'ACTIVE', severity: 'CRITICAL',
        alert_no: 'TEST-001', building_name: '研发中心', floor_name: '5F', rack_name: '5F 机柜 1',
        building_id: 1, floor_id: 5, rack_id: 500, last_seen_at: new Date() }],
      latestEvents: ['PORT', 'MAC', 'DEVICE'].map((category, i) => ({
        category, event_type: ['CONNECT', 'MAC_MOVED', 'QUERY_STATUS'][i], status: 'SUCCESS',
        event_key: category, event_time: new Date()
      }))
    });
    if (path.endsWith('/digital-twin')) {
      counts.scene++;
      return send(url.searchParams.get('buildingId') === '1' ? { building: buildings[0], floors } : { building: buildings[1], floors: [] });
    }
    if (path.endsWith('/maps')) {
      counts.maps++;
      const cad = id === 5 || id === 3;
      const fileName = id + (cad ? '.svg' : '.png');
      return send({ records: id === 2 ? [] : [{
        id, floorId: id, fileName, fileUrl: '/uploads/' + fileName, isActive: true,
        assetType: cad ? 'CAD_SVG' : 'RASTER', sourceType: cad ? 'CAD_IMPORT' : 'MANUAL_UPLOAD',
        sourceSheetId: cad ? id : undefined, contentType: cad ? 'image/svg+xml' : 'image/png'
      }] });
    }
    if (path.endsWith('/geometry')) {
      counts.geometry++;
      if (id === 5) await geometryGate;
      return send([
        { id: 1, featureType: 'ROOM', targetId: id * 10, sheetId: id,
          geometry: { type: 'Polygon', coordinates: [[[5, 10], [35, 10], [35, 42], [5, 42], [5, 10]]] } },
        { id: 2, featureType: 'CABINET', targetId: id * 100, sheetId: id, xPercent: 24, yPercent: 30 },
        { id: 3, featureType: 'CABINET', targetId: null, sheetId: id, xPercent: 45, yPercent: 60 }
      ]);
    }
    if (path === '/api/system/info-point-types/options') return send([]);
    counts.details++;
    if (path.endsWith('/markers')) return send([{ id: 1, targetType: 'ROOM', floorId: id, markerType: 'WIRING_ROOM',
      targetId: id * 10, targetName: '配线间', xPercent: 12, yPercent: 20 }]);
    if (path.endsWith('/map-markers')) return send([15, 50, 80].map(x =>
      ({ id: x, floorId: id, mapAssetId: id, xPercent: x, yPercent: 72, code: 'P-' + x })));
    return route.fulfill({ status: 404 });
  });
  await page.route('**/uploads/**', async route => {
    counts.images++;
    const url = route.request().url();
    if (url.endsWith('1.png')) return route.fulfill({ status: 404 });
    const black = url.endsWith('5.svg');
    const svg = `<svg xmlns="http://www.w3.org/2000/svg" width="${black ? 1200 : 720}" height="${black ? 640 : 900}" viewBox="0 0 1000 600" preserveAspectRatio="none">
      ${black ? '<rect width="1000" height="600" fill="#101820"/>' : ''}
      <g fill="none" stroke="${black ? '#e2f5f9' : '#fff'}" stroke-width="4">
      <path d="M50 60H950V540H50Z M350 60V252H50 M350 252H550 M630 252H950 M650 60V252 M50 348H220 M295 348H710 M780 348H950 M350 348V540 M650 348V540"/>
      <path stroke="#48a3ac" stroke-width="2" d="M150 60V48H250V60 M450 60V48H550V60 M750 60V48H850V60 M220 348v75a75 75 0 0 0 75-75 M710 348v70a70 70 0 0 0 70-70 M550 252v-80a80 80 0 0 1 80 80"/>
      ${[120, 420, 720].map(x => `<path d="M${x} 460h160v40h-160z M${x} 480h160 M${x+80} 460v40"/>`).join('')}
      </g></svg>`;
    if (url.endsWith('.svg')) return route.fulfill({ contentType: 'image/svg+xml', body: svg });
    const png = await page.evaluate(async source => {
      const image = new Image();
      image.src = 'data:image/svg+xml,' + encodeURIComponent(source.replace('#fff', '#475f78'));
      await image.decode();
      const canvas = document.createElement('canvas');
      canvas.width = 1024;
      canvas.height = 400;
      const ctx = canvas.getContext('2d')!;
      ctx.fillStyle = 'white';
      ctx.fillRect(0, 0, 1024, 400);
      ctx.drawImage(image, 0, 0, 1024, 400);
      return canvas.toDataURL().split(',')[1];
    }, svg);
    return route.fulfill({ contentType: 'image/png', body: Buffer.from(png, 'base64') });
  });
  await page.goto('/screen');
  await expect(page.locator('.plan-status')).toHaveText(['CAD', '户型图', 'CAD', '无图纸', '加载失败'], { timeout: 20000 });
  return counts;
}

test('polling stability', async ({ page, browser }, info) => {
  test.skip(info.project.name !== '1440x900' || !process.env.SCREEN_SOAK);
  const seconds = Number(process.env.SCREEN_SOAK);
  test.setTimeout((seconds + 90) * 1000);
  const counts = await setup(page);
  await page.locator('.floor-navigator button').first().click();
  await page.getByText('2D 平面图').click();
  await page.getByLabel('信息点', { exact: true }).uncheck();
  await expect(page.locator('.rack-pin')).toHaveCount(1);
  const session = await page.context().newCDPSession(page);
  async function sample() {
    await session.send('HeapProfiler.collectGarbage');
    const heap = await session.send('Runtime.getHeapUsage');
    const textures = await page.evaluate(() => (window as any).stats);
    console.log({ time: new Date(), heap: heap.usedSize, textures, counts });
    return textures;
  }
  console.log(browser.version());
  await page.waitForTimeout(2000);
  const first = await sample();
  for (let i = 0; i < seconds; i += 30) {
    await page.waitForTimeout(30000);
    expect(await sample()).toEqual(first);
    await expect(page.getByLabel('信息点', { exact: true })).not.toBeChecked();
  }
  expect(counts.images).toBe(4);
  expect(counts.scene).toBeGreaterThanOrEqual(1 + Math.floor(seconds / 30));
});

test('real page themes, layers, navigation, fallback and refresh', async ({ page }, info) => {
  test.setTimeout(120000);
  const errors: string[] = [];
  page.on('pageerror', error => errors.push(error.message));
  await page.clock.install();
  const counts = await setup(page);
  const root = page.locator('.operations-screen');
  const nav = page.locator('.floor-navigator button');
  const button = (name: string) => page.getByRole('button', { name, exact: true });
  const shot = async (name: string) => {
    expect(await page.evaluate(() => [document.documentElement.scrollWidth - innerWidth,
      document.documentElement.scrollHeight - innerHeight])).toEqual([0, 0]);
    await page.screenshot({ path: '../build/operations-plans/' + info.project.name + '-' + name + '.png' });
  };
  const poll = async () => {
    await Promise.all([page.waitForResponse('**/api/screen/digital-twin?*'), page.clock.fastForward(30000)]);
  };
  await expect(root).toHaveAttribute('data-theme', 'light');
  await expect(page.locator('.metric strong').first()).toHaveCSS('color', 'rgb(21, 41, 68)');
  await expect(page.locator('.metric span').first()).toHaveCSS('color', 'rgb(83, 103, 129)');
  const canvas = page.locator('.digital-twin-canvas');
  await expect(canvas).toBeVisible();
  await page.waitForTimeout(600);
  await shot('light-3d');
  await button('分层展开').click();
  await expect(button('分层展开')).toHaveAttribute('aria-pressed', 'false');
  await button('分层展开').click();
  await canvas.hover();
  await page.mouse.down();
  await page.mouse.move(800, 400, { steps: 6 });
  await page.mouse.up();
  await page.mouse.wheel(0, -120);
  await page.mouse.move(15, 15);
  await page.waitForTimeout(1200);
  const before = await canvas.elementHandle();
  await poll();
  expect(await canvas.evaluate((c, old) => c === old, before)).toBe(true);
  await nav.first().click();
  await expect(button('剖视')).toHaveAttribute('aria-pressed', 'true');
  await button('2D 平面图').click();
  for (const theme of ['light', 'dark']) {
    if (theme === 'dark') await button('深色').click();
    for (const [index, ratio] of [1200 / 640, 1024 / 400, 720 / 900].entries()) {
      await nav.nth(index).click();
      await expect(page.locator('.marker-info')).toHaveCount(3);
      await expect.poll(() => page.locator('.plan-image').evaluate((img: HTMLImageElement) =>
        img.clientWidth / img.clientHeight)).toBeCloseTo(ratio, 1);
      await expect(page.locator('.rack-pin')).toHaveCount(index === 1 ? 0 : 1);
      await shot(theme + '-' + ['black', 'white', 'transparent'][index]);
    }
  }
  await button('放大图纸').click();
  await page.getByLabel('信息点', { exact: true }).uncheck();
  await page.locator('.alert-row').click();
  await button('定位机柜').click();
  await expect(page.locator('.rack-pin.selected.alarm')).toHaveText('柜1');
  await button('放大图纸').click();
  const width = await page.locator('.plan-image').evaluate(img => img.clientWidth);
  await poll();
  await expect(page.locator('.rack-pin.selected.alarm')).toBeVisible();
  await expect(page.locator('.marker-info')).toHaveCount(0);
  expect(await page.locator('.plan-image').evaluate(img => img.clientWidth)).toBe(width);
  await shot('alert');
  await button('3D 整栋').click();
  await button('2D 平面图').click();
  await expect(page.getByLabel('信息点', { exact: true })).not.toBeChecked();
  await button('5F 机柜 2 · R-51').click();
  await expect(page.locator('.floor-view footer')).toContainText('所选机柜无可靠坐标');
  await nav.nth(3).click();
  await expect(page.locator('.plan-message')).toContainText('无图纸');
  await nav.nth(4).click();
  await expect(page.locator('.plan-message')).toContainText('加载失败');
  await shot('failed');
  await button('3D 整栋').click();
  await expect(canvas).toBeVisible();
  await shot('dark-3d');
  expect(counts).toMatchObject({ images: 4, maps: 5, geometry: 2, details: 6 });
  await page.locator('.building-row').last().click();
  await expect(canvas).toHaveCount(0);
  await expect.poll(() => page.evaluate(() => (window as any).stats.deleted)).toBeGreaterThanOrEqual(3);
  await page.reload();
  await expect(root).toHaveAttribute('data-theme', 'dark');
  expect(errors).toEqual([]);
});

test('one simulated hour keeps camera projection, texture allocations and drawing requests stable', async ({ page }, info) => {
  test.skip(info.project.name !== '1366x768');
  test.setTimeout(120000);
  await page.clock.install();
  const counts = await setup(page);
  const stats = () => page.evaluate(() => (window as any).stats);
  const projection = () => page.locator('.twin-floor-label').evaluateAll(labels =>
    labels.map(label => (label as HTMLElement).style.transform));
  await expect(page.locator('.digital-twin-canvas')).toBeVisible();
  await page.waitForTimeout(1200);
  const initial = await projection();
  await page.locator('.digital-twin-canvas').hover();
  await page.mouse.wheel(0, -150);
  await page.mouse.move(20, 20);
  await expect.poll(projection).not.toEqual(initial);
  await page.waitForTimeout(500);
  const view = await projection();
  const first = await stats();
  const session = await page.context().newCDPSession(page);
  const heaps: number[] = [];
  for (let i = 0; i <= 120; i++) {
    if (i) {
      await Promise.all([page.waitForResponse('**/api/screen/digital-twin?*'), page.clock.fastForward(30000)]);
    }
    if (i % 30 === 0) {
      await session.send('HeapProfiler.collectGarbage');
      heaps.push((await session.send('Runtime.getHeapUsage')).usedSize);
      expect(await stats()).toEqual(first);
      expect(await projection()).toEqual(view);
    }
  }
  console.log({ heaps, counts, textures: first });
  expect(counts).toMatchObject({ images: 4, maps: 5, geometry: 2, details: 0 });
  expect(counts.scene).toBeGreaterThanOrEqual(121);
  await page.getByRole('button', { name: '刷新', exact: true }).click();
  await expect.poll(() => counts.images).toBe(5); // Only the failed download retries.
  await expect.poll(() => counts.geometry).toBe(4);
  expect(await stats()).toEqual(first);
});

test('WebGL fallback still supports 2D and invalidates replaced plans', async ({ page }, info) => {
  test.skip(info.project.name !== '1440x900');
  test.setTimeout(60000);
  await page.addInitScript(() => Object.defineProperty(window, 'WebGL2RenderingContext', { value: undefined }));
  await setup(page);
  await expect(page.getByText('浏览器未启用 WebGL')).toBeVisible();
  await page.getByText('2D 平面图').click();
  await expect(page.locator('.rack-pin')).toHaveCount(1);
  await expect(page.locator('.marker-info')).toHaveCount(3);
  const previous = await page.locator('.plan-image').getAttribute('src');
  await page.route(url => url.pathname === '/api/maps' && url.searchParams.get('floorId') === '5',
    route => route.fulfill({ json: { records: [{
      id: 25, floorId: 5, fileUrl: '/uploads/4.png', fileName: 'new.png',
      contentType: 'image/png', sourceType: 'MANUAL_UPLOAD', assetType: 'RASTER', isActive: true
    }] } }));
  await page.getByRole('button', { name: '刷新', exact: true }).click();
  await expect(page.locator('.plan-image')).toHaveAttribute('alt', 'new.png');
  await expect(page.locator('.rack-pin')).toHaveCount(0);
  await expect(page.locator('.marker-info')).toHaveCount(0);
  expect(await page.evaluate(async url => {
    try { await fetch(url!); return true; } catch { return false; }
  }, previous)).toBe(false);
});

test('dark overview and alert layer without a coordinate', async ({ page }, info) => {
  test.setTimeout(60000);
  await setup(page);
  const capture = (name: string) => page.screenshot({
    path: '../build/operations-plans/' + info.project.name + '-' + name + '.png'
  });
  await page.getByRole('button', { name: '深色' }).click();
  await expect(page.locator('.digital-twin-canvas')).toBeVisible();
  await page.waitForTimeout(500);
  await capture('dark-overview');
  await page.getByText('2D 平面图').click();
  await expect(page.locator('.rack-pin.alarm')).toHaveCount(1);
  await page.getByLabel('告警', { exact: true }).uncheck();
  await expect(page.locator('.rack-pin.alarm')).toHaveCount(0);
  await page.getByLabel('机柜', { exact: true }).uncheck();
  await expect(page.locator('.rack-pin')).toHaveCount(0);
  await page.locator('.alert-row').click();
  await page.getByText('定位机柜').click();
  await expect(page.locator('.rack-pin.selected.alarm')).toHaveCount(1);
  await page.getByRole('button', { name: '5F 机柜 2' }).click();
  await expect(page.locator('.rack-pin.selected')).toHaveCount(0);
  await expect(page.locator('.floor-view footer')).toContainText('所选机柜无可靠坐标');
  await capture('missing-position');
  await page.locator('.floor-navigator button').nth(3).click();
  await expect(page.locator('.plan-message')).toContainText('无图纸');
  await capture('missing-map');
});

test('CAD 底图不等待几何数据，坐标返回后补齐机柜并保留信息点', async ({ page }) => {
  let resume!: () => void;
  const gate = new Promise<void>(resolve => { resume = resolve; });
  try {
    const counts = await setup(page, gate);
    await page.locator('.floor-navigator button').first().click();
    await page.getByText('2D 平面图').click();
    await expect(page.locator('.plan-image')).toBeVisible();
    await expect(page.locator('.marker-info')).toHaveCount(3);
    await expect(page.getByText('正在加载房间与机柜位置')).toBeVisible();
    await expect(page.locator('.rack-pin')).toHaveCount(0);
    const requests = counts.details;
    resume();
    await expect(page.locator('.rack-pin')).toHaveCount(1);
    await expect(page.locator('.marker-info')).toHaveCount(3);
    expect(counts.details).toBe(requests);
  } finally {
    resume();
  }
});
