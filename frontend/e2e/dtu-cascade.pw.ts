import { assignableMenus } from '../src/utils/menuAccess';
import { expect, test } from '@playwright/test';

test.skip(!!process.env.UI_E2E_PRODUCTION, '仅本地接口隔离测试');

for (const role of ['ADMIN', 'VIEWER']) {
  test(`多 DTU 级联折叠、只读位置和离线删除 · ${role}`, async ({ page, baseURL }) => {
    expect(new URL(baseURL!).hostname).toBe('127.0.0.1');
    const user = { menuPaths: assignableMenus.join(','), role, username: 'lab', active: true };
    await page.addInitScript(profile => {
      localStorage.smart_patch_token = 'local-test';
      localStorage.smart_patch_user = JSON.stringify(profile);
    }, user);
    let resumeTrend!: () => void;
    const trend = new Promise<void>(resolve => { resumeTrend = resolve; });
    const calls: URL[] = [];
    let runtime = false;
    let conflict = true;
    const deleted: string[] = [];
    await page.route(url => url.pathname.startsWith('/api/'), async route => {
      const request = route.request();
      const url = new URL(request.url());
      calls.push(url);
      const path = url.pathname;
      if (path.endsWith('/trend')) await trend;
      if (request.method() === 'DELETE') {
        if (conflict) {
          conflict = false;
          return route.fulfill({ status: 409, json: { message: '设备已恢复在线' } });
        }
        deleted.push(path);
      }
      const panels: Record<string, unknown>[] = [1, 2].map(id => ({
        id, panel_id: 'PANEL_DTU7_' + id, device_id: id, address: id, communication: 'ONLINE', position: id
      }));
      if (!deleted.includes('/api/devices/73/offline')) panels.push(runtime
        ? { id: 3, device_id: 73, position: 3, panel_id: 'PANEL_DTU7_3', address: 3, communication: 'OFFLINE', runtime_missing: true,
            can_delete: true, last_online_at: '2026-12-19T01:05:06Z' }
        : { id: null, address: null, position: 3, communication: 'OFFLINE', register_missing: true });
      const rows = [
        { summary: { dtuId: 7, code: 'DTU7', dtuStatus: 'ONLINE', panels, online: 2, offline: panels.length - 2, unknown: 0,
          controller: { customerId: 'C', deviceId: 70, rack: 'A01', startU: 6, lastOnlineAt: '2026-12-19T02:03:04Z', canDelete: false } },
          warning: runtime ? null : '注册配线架数量为3，实际上报配线架为2，级联位置 [3] 注册缺报，按离线展示' },
        { summary: { dtuId: 9, code: 'DTU9', dtuStatus: 'ONLINE', online: 1, offline: 1, unknown: 0,
          controller: { customerId: 'C', deviceId: 90, canDelete: false },
          panels: [
            { id: 95, address: 5, position: 1, panel_id: 'PANEL_DTU9_5', communication: 'ONLINE' },
            { id: 93, address: 3, position: 2, confirmed_position: 99, panel_id: 'PANEL_DTU9_3', communication: 'OFFLINE', runtime_missing: true }
          ] }, warning: null },
        { summary: { dtuId: 8, code: 'DTU8', dtuStatus: 'OFFLINE', panels: [], online: 0, offline: 0, unknown: 0,
          controller: { customerId: 'C', deviceId: 80, canDelete: true } } }
      ].filter(row => !deleted.includes('/api/devices/' + row.summary.controller.deviceId + '/offline'));
      const data: Record<string, unknown> = {
        '/api/ops-monitor/dtus/7/trend': { hardware: [], environment: [] },
        '/api/auth/me': user,
        '/api/ops-monitor/dtus': { records: rows.map(({ summary }) => ({
          id: summary.dtuId, code: summary.code, online_status: summary.dtuStatus })) },
        '/api/ops-monitor/dtus/7/snapshot': { device: { onlineStatus: 'ONLINE' } },
        '/api/dtu-ports/cascades': rows
      };
      await route.fulfill({ json: data[path] || { records: [] } });
    });
    await page.goto('/workbench/dtu-monitor');
    const table = page.locator('.bus-panel');
    const summaries = table.locator('.summary');
    await expect(summaries).toHaveCount(3);
    expect(calls.find(url => url.pathname === '/api/ops-monitor/dtus')?.searchParams.get('view')).toBe('monitor');
    expect(calls.some(url => url.pathname.endsWith('/customer-options'))).toBe(false);
    await expect(page.locator('.trend-chart-frame .el-loading-mask')).toBeVisible();
    await expect(page.locator('.ops-monitor-page > .el-loading-mask')).toBeHidden();
    resumeTrend();
    if (role === 'ADMIN') {
      await page.route('**/api/ops-monitor/customer-options?*', route => route.fulfill({ status: 503 }));
      await page.getByRole('button', { name: 'DTU发现' }).click();
      await expect(page.getByText('读取 MQTT 客户端配置失败')).toBeVisible();
      expect(calls.some(url => url.pathname.endsWith('/broadcast/discover'))).toBe(false);
    }
    await expect(summaries.first()).toContainText('A01 / U6');
    await expect(summaries.first()).toContainText('2026-12-19 10:03:04');
    await expect(summaries.first()).toContainText('在线 2 · 离线 1 · 未知 0');
    await expect(summaries.first().locator('.delete')).toHaveCount(0);
    await expect(page.getByText('链路诊断', { exact: true }).and(page.locator('main *'))).toHaveCount(0);
    await expect(table.locator('.details')).toHaveCount(0);
    const sparse = table.getByRole('button', { name: 'DTU9' });
    await sparse.click();
    await expect(table.locator('.details .el-alert')).toHaveCount(0);
    await expect(table.locator('.details tbody tr')).toHaveCount(2);
    await expect(table.locator('.details tbody tr').first().locator('td').nth(1)).toHaveText('5');
    await expect(table.locator('.details tbody tr').last().locator('td').nth(1)).toHaveText('3');
    await expect(table.locator('.details tbody tr td:nth-child(1)')).toHaveText(['1', '2']);
    await expect(table.locator('.details tbody button')).toHaveCount(0);
    await expect(table.locator('.details tbody tr').first()).toContainText('在线');
    await expect(table.locator('.details tbody tr').last()).toContainText('离线 · 运行缺报');
    await sparse.click();
    await table.getByRole('button', { name: 'DTU7' }).click();
    await expect(table).toContainText('级联位置 [3] 注册缺报，按离线展示');
    await page.getByLabel('配线架状态').selectOption('OFFLINE');
    await expect(table.locator('.details tbody tr')).toHaveCount(1);
    await expect(table.locator('.details')).toContainText('位置 3（注册缺报）');
    await expect(table.locator('.details a, .details button')).toHaveCount(0);
    await page.getByLabel('配线架状态').selectOption('');
    await expect(table.getByTitle('调整安装位置')).toHaveCount(0);
    await expect(table.locator('.details input')).toHaveCount(0);
    runtime = true;
    await page.reload();
    await table.getByRole('button', { name: 'DTU7' }).click();
    await expect(table).toContainText('2026-12-19 09:05:06');
    await expect(table).toContainText('运行缺报');
    if (role === 'VIEWER') {
      await expect(table.locator('.delete, .details button')).toHaveCount(0);
      return;
    }
    const confirm = page.locator('.el-message-box__btns .el-button--primary');
    await table.locator('.details .delete').click();
    await expect(page.locator('.el-message-box')).toContainText('端口和关联链路');
    await confirm.click();
    await expect(page.getByText('设备已恢复在线').first()).toBeVisible();
    await table.locator('.details .delete').click();
    await confirm.click();
    await expect(summaries.first()).toContainText('在线 2 · 离线 0');
    await summaries.last().locator('.delete').click();
    await expect(page.locator('.el-message-box')).toContainText('全部归属配线架');
    await confirm.click();
    await expect(summaries).toHaveCount(2);
    expect(deleted).toEqual(['/api/devices/73/offline', '/api/devices/80/offline']);
  });
}

test('级联告警详情区分首个异常、下游影响及缺报来源', async ({ page, baseURL }) => {
  expect(new URL(baseURL!).hostname).toBe('127.0.0.1');
  const user = { menuPaths: assignableMenus.join(','), role: 'VIEWER', username: 'lab', active: true };
  await page.addInitScript(profile => {
    localStorage.smart_patch_token = 'local-test';
    localStorage.smart_patch_user = JSON.stringify(profile);
  }, user);
  const incident = {
    id: 8, alert_type: 'CASCADE_INTERRUPTED', title: 'DTU7 · 疑似级联通信中断', severity: 'critical',
    first_seen_at: '2026-12-19T01:00:00Z', content: '优先检查位置 1 至位置 2 之间的线缆、接口及位置 2 的供电和设备状态。',
    last_payload: {
      cascadeBoundary: { lastOnline: 1, firstAffected: 2, end: 3, registrationGaps: [3], runtimeGaps: [] },
      ports: [{ code: 'DTU7', port: 1, panels: [
        { position: 1, address: 7, panel_id: 'PANEL_DTU7_7', communication: 'ONLINE' },
        { position: 2, address: 3, panel_id: 'PANEL_DTU7_3', communication: 'OFFLINE' },
        { position: 3, address: null, panel_id: null, communication: 'OFFLINE', register_missing: true }
      ] }]
    }
  };
  await page.route(url => url.pathname.startsWith('/api/'), async route => {
    const path = new URL(route.request().url()).pathname;
    await route.fulfill({ json: path === '/api/auth/me' ? user : path === '/api/alerts/8/detail' ? incident : { records: [] } });
  });
  await page.goto('/phase2/alerts?alertId=8');
  const drawer = page.locator('.el-drawer');
  await expect(drawer).toContainText('优先检查位置 1 至位置 2');
  await expect(drawer.getByRole('row').filter({ hasText: '最后正常' })).toContainText('PANEL_DTU7_7');
  await expect(drawer.getByRole('row').filter({ hasText: '首个异常' })).toContainText('PANEL_DTU7_3');
  await expect(drawer.getByRole('row').filter({ hasText: '下游受影响' })).toContainText('注册缺报');
});

test('首段中断展示告警时总线状态及排查步骤，未确认位置时无定位标签', async ({ page, baseURL }) => {
  expect(new URL(baseURL!).hostname).toBe('127.0.0.1');
  const user = { menuPaths: assignableMenus.join(','), role: 'VIEWER', username: 'lab', active: true };
  await page.addInitScript(profile => {
    localStorage.smart_patch_token = 'local-test';
    localStorage.smart_patch_user = JSON.stringify(profile);
  }, user);
  await page.route(url => url.pathname.startsWith('/api/'), async route => {
    const path = new URL(route.request().url()).pathname;
    if (!path.endsWith('/detail')) return route.fulfill({ json: path === '/api/auth/me' ? user : { records: [] } });
    const mapped = path === '/api/alerts/9/detail';
    const incident = {
      id: mapped ? 9 : 10, alert_type: 'DTU_PORT_OFFLINE', title: 'DTU7 · 配线架全部离线，疑似全链路中断',
      severity: 'critical', first_seen_at: '2026-12-19T01:00:00Z',
      last_payload: { value: JSON.stringify({
        firstHop: {
          status: mapped ? 'error' : 'unknown', summary: 'DTU7 在线，下联 4 台均显示离线',
          scope: mapped ? 'DTU 管理口至位置 1 PANEL_DTU7_7，下游受影响 3 台' : '级联位置不完整或重复，无法指定首台设备',
          steps: ['检查管理口', '验证首段线缆', '复核下游设备']
        },
        cascadeBoundary: mapped ? { lastOnline: null, firstAffected: 1, end: 4 } : undefined,
        ports: [{ code: 'DTU7', port: 1, panels: [7, 3, 4, 2].map((address, i) => ({
          position: mapped ? i + 1 : null, address, panel_id: 'PANEL_DTU7_' + address, communication: 'OFFLINE'
        })) }]
      }) }
    };
    await route.fulfill({ json: incident });
  });
  const drawer = page.locator('.el-drawer');
  await page.goto('/phase2/alerts?alertId=9');
  await expect(drawer).toContainText('下游受影响 3 台');
  await expect(drawer).toContainText('错误');
  await expect(drawer.getByLabel('首段排查建议').locator('li')).toHaveText(['检查管理口', '验证首段线缆', '复核下游设备']);
  await expect(drawer.getByRole('row').filter({ hasText: '首个异常' })).toContainText('PANEL_DTU7_7');
  await expect(drawer.getByText('下游受影响', { exact: true })).toHaveCount(3);
  await expect(drawer.getByText('最后正常')).toHaveCount(0);
  await page.goto('/phase2/alerts?alertId=10');
  await expect(drawer).toContainText('无法指定首台设备');
  await expect(drawer).toContainText('未知或已过期');
  await expect(drawer.getByText('首个异常')).toHaveCount(0);
});
