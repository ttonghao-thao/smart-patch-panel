import { assignableMenus } from '../src/utils/menuAccess';
import { expect, test } from '@playwright/test';

test('H3C 整体、开路线对和最近 Trap 拒收来源', async ({ page }) => {
  const user = { menuPaths: assignableMenus.join(','), id: 7, role: 'ADMIN', name: '运维', username: 'ops', active: true };
  await page.addInitScript(profile => {
    localStorage.setItem('smart_patch_token', 'vct-test');
    localStorage.setItem('smart_patch_user', JSON.stringify(profile));
  }, user);
  await page.route(url => url.pathname.startsWith('/api/'), async route => {
    const path = new URL(route.request().url()).pathname;
    if (path === '/api/nms/observations/traps') {
      return route.fulfill({ json: { rows: [], window: 300, receiver: {
        state: 'LISTENING', rejected: 1, lastRejection: {
          source: '192.0.2.1', version: 'v2c', reason: 'unmatched-management-ip', time: '2026-12-17T00:00:00Z'
        }
      } } });
    }
    if (path.startsWith('/api/nms-vct/jobs/')) {
      const overall = path.endsWith('/1');
      const pairs = overall ? { overall: { state: 'NORMAL', lengthMeters: 1 } }
        : Object.fromEntries([6,7,11,7].map((lengthMeters,i) => ['pair' + 'ABCD'[i], { state: 'OPEN', lengthMeters }]));
      return route.fulfill({ json: { status: 'COMPLETED', result_status: overall ? 'NORMAL' : 'FAULT',
        pair_status_json: { type: 'jsonb', value: JSON.stringify(pairs) } } });
    }
    await route.fulfill({ json: path === '/api/auth/me' ? user : { records: [], summary: {}, total: 0 } });
  });
  await page.goto('/nms/vct?vctJobId=1');
  const rows = page.locator('.ops-drawer .el-table__row');
  await expect(rows).toHaveCount(1);
  await expect(rows).toContainText(['整体正常1 m']);
  await page.goto('/nms/vct?vctJobId=2');
  await expect(rows).toHaveCount(4);
  for (const [index, distance] of [6,7,11,7].entries()) {
    await expect(rows.nth(index)).toContainText('开路');
    await expect(rows.nth(index)).toContainText(distance + ' m');
  }
  await page.goto('/nms/traps');
  await expect(page.getByText(/192\.0\.2\.1 · v2c/)).toBeVisible();
  await expect(page.getByText(/核对交换机 Trap 源接口/)).toBeVisible();
});
