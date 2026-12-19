import { expect, test } from '@playwright/test';

test.skip(!!process.env.UI_E2E_PRODUCTION, '仅本地接口隔离测试');

test('跨管理口按 DTU 展示、位置独立维护和离线移除', async ({ page, baseURL }) => {
  expect(new URL(baseURL!).hostname).toBe('127.0.0.1');
  const user = { role: 'OPERATOR', username: 'lab', active: true };
  await page.addInitScript(profile => {
    localStorage.smart_patch_token = 'local-test';
    localStorage.smart_patch_user = JSON.stringify(profile);
  }, user);
  let status = 'ONLINE';
  let hidden = false;
  let runtime = false;
  let panelDeleted = false;
  let saved;
  await page.route(url => url.pathname.startsWith('/api/'), async route => {
    const request = route.request();
    const path = new URL(request.url()).pathname;
    if (request.method() === 'DELETE' && path === '/api/devices/73/offline') panelDeleted = true;
    if (request.method() === 'PUT') saved = request.postDataJSON();
    if (request.method() === 'DELETE' && path === '/api/ops-monitor/dtus/7') hidden = true;
    const panels = [1, 2].map(id => ({
      id, panel_id: 'P' + id, panel_name: 'P' + id, device_id: id, address: id,
      communication: 'ONLINE', position: 5, management_port: id === 1 ? 2 : null
    }));
    const data: Record<string, unknown> = {
      '/api/ops-monitor/dtus/7/trend': { hardware: [], environment: [] },
      '/api/link-health': { rows: [], total: 0, history: [], alerts: [] },
      '/api/auth/me': user,
      '/api/ops-monitor/dtus': { records: [{ id: 7, code: 'DTU7', online_status: status, monitor_hidden: hidden }] },
      '/api/ops-monitor/dtus/7/snapshot': { device: { onlineStatus: status } },
      '/api/dtu-ports/7/cascade': {
        summary: { dtuId: 7, code: 'DTU7', expected: 3,
          panels: panelDeleted ? panels : [...panels, runtime
            ? { id: 3, device_id: 73, panel_id: 'P3', address: 3, communication: 'OFFLINE', runtime_missing: true,
                can_delete: true, last_online_at: '2026-12-19T01:05:06Z', alert_title: '3号配线架离线', alert_id: 4 }
            : { id: null, address: 3, communication: 'OFFLINE', register_missing: true }],
          state: panelDeleted ? 'ONLINE' : 'PARTIAL', online: 2, offline: panelDeleted ? 0 : 1, unknown: 0 },
        warning: runtime ? null : '注册配线架数量为3，实际上报配线架为2，3号配线架离线'
      }
    };
    await route.fulfill({ json: data[path] || { records: [] } });
  });
  await page.goto('/workbench/dtu-monitor');
  const table = page.locator('.bus-panel');
  await expect(table.locator('.summary')).toHaveCount(1);
  await expect(table).toContainText('3号配线架离线');
  await expect(table.locator('.summary')).toContainText('在线 2 · 离线 1');
  await page.getByLabel('配线架状态').selectOption('OFFLINE');
  await expect(table.locator('tbody tr:not(.summary)')).toHaveCount(1);
  await expect(table.locator('tbody tr:not(.summary)')).toContainText('3号配线架（注册缺报）');
  await expect(table.locator('tbody a, tbody button')).toHaveCount(0);
  await page.getByLabel('配线架状态').selectOption('');
  await expect(table).not.toContainText('DTU7 · DTU7');
  const remove = page.getByText('从列表删除', { exact: true });
  await expect(remove).toHaveCount(0);
  await table.getByText('调整').last().click();
  await page.getByPlaceholder('沿用上报位置').fill('8');
  await page.getByRole('button', { name: '保存' }).click();
  await expect.poll(() => saved).toEqual({ port: null, position: 8 });
  runtime = true;
  await page.reload();
  await expect(table).toContainText('2026-12-19 09:05:06');
  await expect(table).toContainText('运行缺报');
  await table.getByRole('button', { name: '删除', exact: true }).click();
  await expect(page.locator('.el-message-box')).toContainText('端口和关联链路');
  await page.locator('.el-message-box__btns .el-button--primary').click();
  await expect(table.locator('.summary')).toContainText('在线 2 · 离线 0');
  await expect(table).not.toContainText('3号配线架离线');
  status = 'OFFLINE';
  await page.reload();
  await remove.click();
  await page.locator('.el-message-box__btns .el-button--primary').click();
  await expect(page.getByText('暂无 DTU 数据')).toBeVisible();
});
