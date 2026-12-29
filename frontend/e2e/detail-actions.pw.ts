import { expect, test } from '@playwright/test';
import { assignableMenus } from '../src/utils/menuAccess';

test.skip(!!process.env.UI_E2E_PRODUCTION, '仅在隔离浏览器中模拟下发和告警操作');

test.beforeEach(async ({ page, baseURL }) => {
  expect(new URL(baseURL!).hostname).toBe('127.0.0.1');
  const user = { username: 'operator', role: 'ADMIN', active: true, menuPaths: assignableMenus.join(',') };
  await page.addInitScript(profile => {
    localStorage.smart_patch_token = 'local-test';
    localStorage.smart_patch_user = JSON.stringify(profile);
  }, user);
  await page.route(url => url.pathname.startsWith('/api/'), route => route.fulfill({
    json: route.request().url().endsWith('/auth/me') ? user : { records: [] }
  }));
});

test('批量升级逐台报告异常，设备上报前不显示下载进度', async ({ page }) => {
  const sent: string[] = [];
  await page.route('**/api/ops-monitor/dtus', route => route.fulfill({
    json: { records: [1, 2].map(id => ({ id, code: 'LAB-' + id, firmware_version: '1.0' })) }
  }));
  await page.route('**/api/dtus/firmware/upload', route => route.fulfill({
    json: { firmwareVersion: '2.0', checksumType: 'SHA-256', fileSize: 512 }
  }));
  await page.route('**/api/dtus/*/ota-upgrade', route => {
    const path = new URL(route.request().url()).pathname;
    sent.push(path);
    return path.includes('/2/') ? route.fulfill({ status: 409, json: { message: '设备已离线' } })
      : route.fulfill({ json: { commandNo: 'TEST-1' } });
  });
  await page.goto('/system/firmware-upgrade');
  await page.locator('input[type=file]').setInputFiles({
    name: 'test.tar.gz', mimeType: 'application/gzip', buffer: Buffer.from('test')
  });
  await page.getByRole('button', { name: /批量升级.*2/ }).click();
  const box = page.locator('.el-message-box:visible');
  await expect(box).toContainText('LAB-1、LAB-2');
  expect(sent).toEqual([]);
  await box.getByRole('button', { name: '批量下发' }).click();
  const results = box.filter({ hasText: '下发成功 1 台' });
  await expect(results).toContainText('LAB-2 · 设备已离线');
  expect(sent.sort()).toEqual(['/api/dtus/1/ota-upgrade', '/api/dtus/2/ota-upgrade']);
  await results.locator('.el-message-box__btns button').click();
  await page.locator('tr').filter({ hasText: 'LAB-1' }).getByText('详情').click();
  const detail = page.getByRole('dialog', { name: 'DTU 升级详情' });
  await expect(detail).toContainText('已下发，等待设备上报');
  await expect(detail).not.toContainText('下载中');
});

test('告警关闭前确认对象，取消不提交，已关闭行只保留详情', async ({ page }) => {
  let requests = 0;
  await page.route('**/api/phase2/alerts**', route => route.fulfill({
    json: { records: ['ACTIVE', 'CLOSED'].map((lifecycle_status, id) =>
      ({ id: id + 1, alert_no: 'LAB-' + id, title: '端口告警', lifecycle_status })), total: 2 }
  }));
  await page.route('**/api/alerts/1/close', route => {
    requests++;
    return route.fulfill({ json: {} });
  });
  await page.goto('/phase2/alerts');
  await expect(page.locator('tr').filter({ hasText: 'LAB-1' }).getByRole('button')).toHaveText(['详情']);
  const close = async () => {
    await page.locator('tr').filter({ hasText: 'LAB-0' }).getByText('更多').click();
    await page.getByRole('menuitem', { name: '关闭' }).click();
  };
  const box = page.locator('.el-message-box:visible');
  await close();
  await expect(box).toContainText('LAB-0 · 端口告警');
  await box.getByText('取消').click();
  await expect(box).toHaveCount(0);
  expect(requests).toBe(0);
  await close();
  await box.locator('.el-message-box__btns').getByText('关闭').click();
  await expect.poll(() => requests).toBe(1);
});
