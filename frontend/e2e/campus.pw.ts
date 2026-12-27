import { expect, test, type Page } from '@playwright/test';

async function setup(page: Page, role: 'VIEWER' | 'ADMIN') {
  const user = { id: 21, name: '测试', username: 'campus', menuPaths: '/cad-imports', active: true, role };
  const root = '/api/cad/campuses';
  const plan = {
    id: 5, name: '测试园区', version: 1, publishedVersion: 1, filename: 'test.dxf',
    geometry: {
      bounds: [0, 0, 800, 600], background: [], wells: [], layers: [], outlines: [], skipped: 0,
      segments: [{ a: [100, 200], b: [500, 200], handle: 'A' }]
    },
    state: {
      buildings: [0, 500].map((x, i) => ({ buildingId: i + 1,
        shape: { label: '楼' + i, points: [[x, 100], [x + 100, 100], [x + 100, 300], [x, 300]] } })),
      additions: [], cables: []
    },
    paths: [] as unknown[]
  };
  const proposal = { points: [[100, 200], [500, 200]], segments: [0], gap: 0, crossings: 0, joins: [] };
  const writes: { query: { via: number[] }; cores: unknown[] }[] = [];
  await page.addInitScript(u => {
    localStorage.setItem('smart_patch_token', 'test');
    localStorage.setItem('smart_patch_user', JSON.stringify(u));
  }, user);
  await page.route(url => url.pathname.startsWith('/api/'), async r => {
    const req = r.request();
    const url = new URL(req.url()).pathname;
    if (url === '/api/auth/me') return r.fulfill({ json: user });
    if (url === '/api/buildings/options') return r.fulfill({ json: { records: [
      { id: 1, name: '一栋', code: 'B1' }, { id: 2, name: '二栋', code: 'B2' }
    ] } });
    if (url === root || url === root + '/drafts') return r.fulfill({ json: [plan] });
    if (url.endsWith('/routes')) return r.fulfill({ json: [proposal] });
    if (url === root + '/5/draft' && req.method() === 'PUT') {
      plan.state = req.postDataJSON().state;
      writes.push(...plan.state.cables);
      plan.paths = [proposal];
      return r.fulfill({ json: ++plan.version });
    }
    if (url === root + '/5' || url === root + '/5/draft') return r.fulfill({ json: plan });
    await r.fulfill({ json: {} });
  });
  await page.goto('/cad-imports/campus');
  await expect(page.locator('.campus-canvas')).toBeVisible();
  return writes;
}

test('campus editor picks building endpoints, reviews route and saves twelve independent cores', async ({ page }) => {
  const writes = await setup(page, 'ADMIN');
  await page.getByRole('button', { name: '光缆布设' }).click();
  await page.getByPlaceholder('光缆编号').fill('C01');
  for (const index of [0, 1]) await page.locator('[data-building="' + index + '"] rect').click();
  const save = page.getByRole('button', { name: '保存光缆草稿' });
  await expect(save).toBeDisabled();
  await expect(page.locator('animateMotion')).toHaveCount(1);
  await page.getByText('我已核对入楼点、交叉转向及间隙').click();
  await save.click();
  await expect(page.locator('.cores button')).toHaveCount(12);
  expect(writes[0].cores).toHaveLength(12);
  await page.locator('[data-building="0"] rect').click();
  await expect(page.getByText(/关联光缆 1 根/)).toBeVisible();
});

test('CAD viewer only reads the published campus', async ({ page }) => {
  const writes = await setup(page, 'VIEWER');
  await expect(page.getByText(/发布版 v1/)).toBeVisible();
  await expect(page.locator('.campus .tabs')).toHaveCount(0);
  await expect(page.getByRole('button', { name: /发布总图|导入园区|换图|编辑路由/ })).toHaveCount(0);
  expect(writes).toHaveLength(0);
});

test('GIS navigation and CAD record deletion with confirmation and conflict', async ({ page }) => {
  await setup(page, 'ADMIN');
  await expect(page.getByRole('menuitem', { name: 'GIS园区地图' })).toHaveAttribute('aria-current', 'page');
  await page.route('**/api/cad/imports', r => r.fulfill({ json: [
    { id: 12, jobNo: 'CAD12', originalFileName: 'sample.dwg', status: 'PUBLISHED' }
  ] }));
  let calls = 0;
  await page.route('**/api/cad/imports/12', r => {
    expect(r.request().method()).toBe('DELETE');
    return ++calls === 1 ? r.fulfill({ status: 409, json: { message: '任务处理中' } }) : r.fulfill({ status: 204 });
  });
  await page.getByRole('menuitem', { name: 'CAD图纸识别' }).click();
  const row = page.getByRole('row').filter({ hasText: 'CAD12' });
  for (const action of ['取消', '确认删除', '确认删除']) {
    await row.getByText('删除', { exact: true }).click();
    await page.getByRole('button', { name: action, exact: true }).click();
    if (action === '取消') expect(calls).toBe(0);
  }
  await expect(row).toHaveCount(0);
  expect(calls).toBe(2);
  await page.getByRole('menuitem', { name: 'GIS园区地图' }).click();
  await expect(page.locator('.campus-canvas')).toBeVisible();
});
