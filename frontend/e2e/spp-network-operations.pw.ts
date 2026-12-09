import { expect, test } from '@playwright/test';

const routes = [
  { path: '/nms/switch-ops', label: '交换机运维', detail: '详情' },
  { path: '/phase2/snmp-scan', label: 'SNMP MAC 扫描', detail: '详情' },
  { path: '/nms/mac-monitor', label: 'MAC 监控', detail: '详情' },
  { path: '/nms/vct', label: 'VCT 检测', detail: '详情' }
];

test.describe('SPP 运维真实 API 浏览器验收', () => {
  const password = process.env.UI_E2E_PASSWORD;
  test.skip(process.env.UI_E2E_SPP_OPS !== '1' || !password, '需要隔离 SPP 数据及 UI_E2E_PASSWORD');

  test.beforeEach(async ({ page }) => {
    const session = await page.request.post('/api/auth/login', {
      data: { username: process.env.UI_E2E_USER || 'admin', password }
    });
    expect(session.ok()).toBeTruthy();
    await page.addInitScript(({ token, user }) => {
      localStorage.setItem('smart_patch_token', token);
      localStorage.setItem('smart_patch_user', JSON.stringify(user));
    }, await session.json());
  });

  for (const entry of routes) {
    test(`${entry.label} 导航、核心列、分页和详情`, async ({ page }, testInfo) => {
      const assertPageWidth = async () => {
        const layout = await page.evaluate(() => ({
          viewport: document.documentElement.clientWidth,
          document: document.documentElement.scrollWidth,
          body: document.body.scrollWidth
        }));
        expect(layout.document).toBeLessThanOrEqual(layout.viewport);
        expect(layout.body).toBeLessThanOrEqual(layout.viewport);
      };
      await page.goto(entry.path);
      const main = page.locator('[data-ops-page]');
      await expect(main.locator('.el-table__row').first()).toBeVisible();
      await expect(main.locator('.ops-pagination').first()).toBeInViewport();
      await assertPageWidth();
      const toggle = page.getByRole('button', { name: '折叠主导航' });
      await expect(toggle).toBeVisible();
      if (process.env.UI_E2E_SPP_SCREENSHOTS) {
        await page.screenshot({ path: testInfo.outputPath('expanded.png'), animations: 'disabled' });
      }
      await toggle.click();
      await expect(page.getByRole('button', { name: '展开主导航' })).toBeVisible();
      await assertPageWidth();
      if (process.env.UI_E2E_SPP_SCREENSHOTS) {
        await page.screenshot({ path: testInfo.outputPath('collapsed.png'), animations: 'disabled' });
      }
      await main.getByRole('button', { name: entry.detail, exact: true }).first().click();
      const drawer = page.getByRole('dialog');
      await expect(drawer).toBeVisible();
      await expect(drawer).toHaveCSS('height', page.viewportSize()!.height + 'px');
      await assertPageWidth();
      if (process.env.UI_E2E_SPP_SCREENSHOTS) {
        await page.screenshot({ path: testInfo.outputPath('details.png'), animations: 'disabled' });
      }
      if (entry.path !== '/nms/switch-ops') {
        await page.reload();
        await expect(page.getByRole('dialog')).toBeVisible();
      }
    });
  }

  test('MAC 筛选在刷新后保留，VCT 表单的目标只影响检测入口', async ({ page }) => {
    await page.goto('/nms/mac-monitor');
    const workspace = page.locator('[data-ops-page]');
    await expect(workspace.locator('.el-table__row').first()).toBeVisible();
    await workspace.getByPlaceholder('MAC 地址', { exact: true }).fill('DE:AD:BE:EF:00:99');
    const filtered = page.waitForResponse(response => response.url().includes('/nms-mac/timeline?') && response.url().includes('DE'));
    await workspace.getByRole('button', { name: '查询', exact: true }).click();
    expect((await (await filtered).json()).total).toBe(0);
    await workspace.getByRole('button', { name: '刷新数据' }).click();
    await expect(workspace.getByPlaceholder('MAC 地址', { exact: true })).toHaveValue('DE:AD:BE:EF:00:99');
    await expect(workspace.locator('.el-table__row')).toHaveCount(0);

    await page.goto('/nms/vct');
    const count = workspace.locator('.ops-pagination .el-pagination__total');
    await expect(count).not.toHaveText(/共 0 条/);
    const before = await count.innerText();
    await workspace.getByRole('button', { name: '新建检测' }).click();
    const drawer = page.getByRole('dialog');
    await expect(drawer.getByRole('button', { name: '提交检测' })).toBeDisabled();
    await drawer.getByRole('button', { name: '取消', exact: true }).click();
    await expect(count).toHaveText(before);
  });
});
