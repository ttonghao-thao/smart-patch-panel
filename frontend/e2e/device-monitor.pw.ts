import { expect, test } from '@playwright/test';
import { readFileSync } from 'node:fs';

test.skip(!process.env.SPP_MONITOR_FIXTURE_AUTH || !!process.env.UI_E2E_PRODUCTION, 'Requires isolated LAB database');
test.use({ launchOptions: { executablePath: process.env.PLAYWRIGHT_CHROMIUM_EXECUTABLE } });
test.beforeEach(async ({page,baseURL}) => {
  expect(new URL(baseURL!).hostname).toBe('127.0.0.1');
  const auth = JSON.parse(readFileSync(process.env.SPP_MONITOR_FIXTURE_AUTH!, 'utf8'));
  await page.addInitScript(({token,user}) => {
    localStorage.smart_patch_token = token;
    localStorage.smart_patch_user = JSON.stringify(user);
  }, auth);
});

test('级联内部滚动、筛选、刷新与配线架定位', async ({page}) => {
  test.setTimeout(50000);
  await page.goto('/workbench/dtu-monitor');
  const list = page.locator('.bus-scroll');
  await expect(list.getByText('暂无心跳记录')).toHaveCount(1);
  await expect(list.getByText('部分在线')).toHaveCount(1);
  expect(await list.evaluate(el => el.scrollHeight > el.clientHeight)).toBe(true);
  await list.evaluate(el => { el.scrollTop=150; });
  await page.waitForResponse(r=>r.url().includes('/api/dtu-ports') && r.ok(),{timeout:22000});
  expect(await list.evaluate(el => el.scrollTop)).toBe(150);
  await page.getByLabel('配线架状态').selectOption('OFFLINE');
  await expect(list.locator('tbody tr:not(.summary)')).toHaveCount(5);
  await list.getByRole('link',{name:/PP-03$/}).click();
  await expect(page).toHaveURL(/devices\?dtuId=1&panelId=5/);
  await expect(page.locator('.el-drawer').getByText('LAB-PANEL-3',{exact:true})).toBeVisible();
});

test('控制器级联展开和告警证据', async ({page}) => {
  await page.goto('/ports?deviceType=DTU');
  await expect(page.locator('.bus-scroll')).toContainText('未连接配线架');
  await page.getByText('PORT-1 ▾',{exact:true}).click();
  await page.locator('.bus-scroll .alert-title').first().click();
  await expect(page.locator('.el-drawer')).toContainText('疑似级联通信中断');
  await expect(page.locator('.el-drawer')).toContainText('PP-05');
});

test('Trap 校验状态与人工 VCT 入口',async ({page}) => {
  await page.goto('/nms/traps');
  await expect(page.locator('.observation')).toContainText('未通过校验');
  await expect(page.locator('.observation')).toContainText('已复查');
  await page.goto('/nms/switch-ops');
  await expect(page.locator('.metrics')).toContainText('疑似私接');
  await page.goto('/phase2/alerts?alertId=8');
  await expect(page.locator('.el-drawer')).toContainText('LAB-1');
  await page.getByRole('link',{name:'进入 VCT 检测'}).click();
  await expect(page).toHaveURL(/nms\/vct.*devicePortId=/);
});
