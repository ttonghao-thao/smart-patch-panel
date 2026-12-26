import { expect, test, type Page } from '@playwright/test';
import { assignableMenus } from '../src/utils/menuAccess';

async function install(page: Page, role: string, menuPaths: string) {
  const user = { username: role === 'SUPER_ADMIN' ? 'admin' : 'qa', role, menuPaths, active: true, id: 1 };
  await page.addInitScript(() => localStorage.setItem('smart_patch_token', 'menu-test'));
  const writes: string[] = [];
  await page.route(url => url.pathname.startsWith('/api/'), async route => {
    const request = route.request();
    const path = new URL(request.url()).pathname;
    if (path === '/api/auth/me') return route.fulfill({ json: user });
    if (path === '/api/realtime/tickets') return route.fulfill({ status: 503 });
    if (request.method() !== 'GET') writes.push(path);
    if (path === '/api/users') return route.fulfill({ json: { records: [user], total: 1 } });
    if (path.endsWith('/options')) return route.fulfill({ json: [] });
    return route.fulfill({ json: { records: [], total: 0 } });
  });
  return writes;
}

test('admin can assign only business menus and cannot delete itself', async ({ page }) => {
  await install(page, 'SUPER_ADMIN', '');
  await page.goto('/users');
  await expect(page.getByText('超级管理员', { exact: true })).toBeVisible();
  await expect(page.getByRole('button', { name: '删除' })).toHaveCount(0);
  await page.getByRole('button', { name: '新增', exact: true }).click();
  const dialog = page.getByRole('dialog');
  await expect(dialog.locator('.el-checkbox')).toHaveCount(assignableMenus.length);
  await expect(dialog.getByText('用户管理', { exact: true })).toHaveCount(0);
  await dialog.locator('.el-select__wrapper').click();
  await expect(page.getByRole('option')).toHaveText(['普通管理员', '只读用户']);
  await page.getByRole('option', { name: '只读用户' }).click();
  await dialog.getByLabel('用户名').fill('read-only');
  await dialog.getByLabel('姓名').fill('查看账号');
  await dialog.getByRole('button', { name: '保存' }).click();
  await expect(dialog.getByText('请选择或输入授权菜单')).toBeVisible();
  await dialog.getByText('信息点管理').click();
  const submitted = page.waitForRequest(r => r.url().endsWith('/api/users') && r.method() === 'POST');
  await dialog.getByRole('button', { name: '保存' }).click();
  expect((await submitted).postDataJSON()).toMatchObject({ role: 'VIEWER', menuPaths: '/info-points' });
});

for (const role of ['ADMIN', 'VIEWER']) {
  test(role + ' sees only assigned menus even after direct navigation', async ({ page }) => {
    const writes = await install(page, role, '/info-points');
    await page.goto('/users');
    await expect(page).toHaveURL(/\/info-points$/);
    await expect(page.locator('.el-menu-item')).toHaveText(['信息点管理']);
    await expect(page.locator('.point-toolbar')).toBeVisible();
    await expect(page.locator('.point-toolbar button').filter({ hasText: /新增信息点|导入|导出|下载二维码/ })).toHaveCount(role === 'ADMIN' ? 4 : 0);
    await page.goto('/devices');
    await expect(page).toHaveURL(/\/info-points$/);
    expect(writes).toEqual([]);
  });
}

test('viewer cannot open command or configuration tools through a nested URL', async ({ page }) => {
  const writes = await install(page, 'VIEWER', '/system/config');
  for (const path of ['dtu/history/1', 'control-test', 'test-commands']) {
    await page.goto('/system/config/' + path);
    await expect(page).toHaveURL(/\/system\/config\/notifications$/);
    await expect(page.getByText('控制接口测试', { exact: true })).toHaveCount(0);
  }
  expect(writes).toEqual([]);
});

for (const role of ['ADMIN', 'VIEWER']) {
  test(role + ' topology respects export permissions and hides unrelated navigation', async ({ page }) => {
    const writes = await install(page, role, '/nms/topology');
    await page.route('**/api/nms/topology/graph*', route => route.fulfill({ json: {
      wirelessStatus: 'DISABLED',
      nodes: [{ id: 'a', kind: 'SWITCH', name: 'A', rack_id: 1 }, { id: 'x', kind: 'POINT', name: 'X' }],
      paths: [{ id: '1', nodes: ['a', 'x'], detail: { status: 'NORMAL' }, evidence: 'PLANNED_LINK' }]
    } }));
    await page.goto('/nms/topology');
    await expect(page.getByRole('button', { name: '适应', exact: true })).toBeVisible();
    await expect(page.getByRole('button', { name: /^(SVG|PNG)$/ })).toHaveCount(role === 'ADMIN' ? 2 : 0);
    await expect(page.locator('a[href^="/racks"], a[href^="/info-points"]')).toHaveCount(0);
    expect(writes).toEqual([]);
  });
}
