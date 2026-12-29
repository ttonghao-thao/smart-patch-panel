import { expect, test, type Page } from '@playwright/test';
import { assignableMenus } from '../src/utils/menuAccess';

test.skip(!!process.env.UI_E2E_PRODUCTION, '仅使用本地隔离接口');
const longName = '六类非屏蔽配线架（数据中心三层弱电间）'.repeat(6);
const types = [
  { id: 1, code: 'ELECTRONIC_PATCH_PANEL', name: '配线架', builtin: true, enabled: true, sort_order: 20 },
  { id: 2, code: 'PASSIVE_PATCH_PANEL', name: '普通配线架', builtin: true, enabled: true, sort_order: 21 },
  { id: 3, code: 'PANEL', name: longName, builtin: false, enabled: true, sort_order: 50 }
];

async function install(page: Page, role = 'SUPER_ADMIN') {
  const user = { id: 1, username: role === 'SUPER_ADMIN' ? 'admin' : 'reader', role, active: true, menuPaths: assignableMenus.join(',') };
  await page.addInitScript(profile => {
    localStorage.setItem('smart_patch_ui.operations.1.switch-ports', JSON.stringify([{ key: 'port_name', width: 216 }]));
    localStorage.smart_patch_user = JSON.stringify(profile);
    localStorage.smart_patch_token = 'table-layout-test';
  }, user);
  const row = {
    lifecycle_status: 'ACTIVE', alert_no: 'LAB-ALERT', severity: 'WARNING', occurrence_count: 3,
    port_name: 'Gi1', device_id: 4, switch_name: 'LAB-SW', event_type: 'MAC_NEW', deviceId: 'LAB-DTU',
    deviceType: 'DTU', customerId: 'LAB', rackId: 1, runtimeStatus: 'OFFLINE',
    id: 4, name: longName, code: 'LAB', enabled: true, username: 'qa', active: true, role: 'ADMIN',
    menuPaths: user.menuPaths, email: 'qa@example.invalid', broker_uri: 'tcp://example.invalid:1883',
    mqtt_status: 'ABNORMAL', last_test_message: longName, config_key: 'smtp', smtp_host: 'smtp.example.invalid',
    target_email: 'qa@example.invalid', title: longName, error_message: longName, status: 'failed',
    command_no: 'LAB-COMMAND-00000001', message: longName, order_no: 'LAB-WORK-01',
    task_no: 'LAB-TASK', customer_id: 'LAB', scope: 'ALL', created_at: '2026-12-29T12:00:00',
    hostName: longName, firmware_version: '1.0', online_status: 'ONLINE'
  };
  const model = { id: 1, model_code: longName, brand_name: '测试品牌', device_category: 'PASSIVE_PATCH_PANEL',
    panel_medium: 'COPPER', port_count: 24, u_height: 1, configuration_status: 'READY' };
  await page.route(url => url.pathname.startsWith('/api/'), route => {
    const path = new URL(route.request().url()).pathname.slice(4);
    if (path === '/device-model-management/models') return route.fulfill({ json: { records: [model] } });
    if (path === '/device-models/1/visual-editor') return route.fulfill({ json: { model, ports: [] } });
    if (path === '/alerts/summary') return route.fulfill({ json: { unhandled: 0 } });
    if (path === '/cad/imports') return route.fulfill({ json: [{ id: 1, jobNo: 'CAD-42', originalFileName: longName + '.dxf',
      buildingName: '测试楼栋', fileSize: 4096, status: 'NEEDS_REVIEW', progress: 90 }] });
    if (path === '/devices/management-overview') return route.fulfill({ json: {
      dtuGroups: [{ dtuControllerId: 4, dtu: row, panels: [] }], assets: [row]
    } });
    if (path === '/dtu-management-domains') return route.fulfill({ json: [] });
    if (path === '/auth/me') return route.fulfill({ json: user });
    if (path === '/system/device-types') return route.fulfill({ json: { records: types, total: types.length } });
    if (path === '/reports/info-point-usage') return route.fulfill({ json: { rows: [{ status: 'FREE', count: 42 }] } });
    if (path === '/nms/access/points' || path.startsWith('/system/') && path.endsWith('/options')) return route.fulfill({ json: [] });
    return route.fulfill({ json: { records: [row], total: 1 } });
  });
}

test('配线架名称、类型说明、内置保护与长名称', async ({ page }, info) => {
  await install(page);
  await page.goto('/system/basic-data/device-types');
  const rows = page.locator('.el-table__row');
  await expect(rows).toHaveCount(3);
  await expect(page.locator('th .cell')).toHaveText(['图标', '编码', '名称', '来源', '状态', '排序', '备注', '操作']);
  for (const [i, type] of types.entries()) {
    const row = rows.nth(i);
    await expect(row.locator('td').nth(2)).toHaveText(type.name);
    await expect(row.getByText('删除')).toHaveCount(type.builtin ? 0 : 1);
  }
  await expect.poll(() => rows.evaluateAll(nodes => nodes.every(n => n.clientHeight >= 36 && n.clientHeight <= 40))).toBe(true);
  const widths = await rows.first().locator('td').evaluateAll(cells => cells.map(cell => cell.getBoundingClientRect().width));
  expect(widths.slice(0, 2)).toEqual([64, 230]);
  expect(widths[2]).toBeGreaterThanOrEqual(180);
  expect(widths.slice(3, 6)).toEqual([100, 88, 72]);
  await expect(page.locator('.el-table__body-wrapper .el-scrollbar__wrap').first().evaluate(el => el.scrollWidth - el.clientWidth)).resolves.toBeLessThanOrEqual(1);
  await expect(rows.first().locator('.el-tag').last()).toHaveCSS('opacity', '1');
  await page.screenshot({ path: info.outputPath('types.png'), animations: 'disabled' });
  await rows.last().locator('td').nth(2).hover();
  await expect(page.getByRole('tooltip')).toHaveText(longName);
  await rows.first().getByText('编辑').click();
  await expect(page.getByRole('dialog')).toContainText('电子配线架支持 RFID 读卡');
});

test.describe('触屏', () => {
  test.use({ hasTouch: true, viewport: { width: 390, height: 844 } });
  test('只读账号可横向浏览并点开截断内容', async ({ page }, info) => {
    await install(page, 'VIEWER');
    await page.goto('/system/basic-data/device-types');
    const cell = page.locator('.el-table__row').last().locator('td').nth(2);
    await expect(cell).toHaveText(longName);
    await expect(page.getByText('操作', { exact: true })).toHaveCount(0);
    await expect(page.getByText('新增', { exact: true })).toHaveCount(0);
    const scroll = page.locator('.el-table__body-wrapper .el-scrollbar__wrap').first();
    expect(await scroll.evaluate(el => el.scrollWidth > el.clientWidth)).toBe(true);
    await scroll.evaluate(el => el.scrollLeft = 294);
    await cell.tap();
    await expect(page.locator('.table-cell-preview')).toContainText(longName);
    await expect(page.locator('.el-overlay').filter({ has: page.locator('.table-cell-preview') })).toHaveCSS('opacity', '1');
    await expect(page.locator('.table-cell-preview')).toBeInViewport();
    await page.screenshot({ path: info.outputPath('touch.png'), animations: 'disabled' });
    await page.getByText('知道了').tap();
    await expect(page.locator('.table-cell-preview')).toBeHidden();
    const prev = await page.locator('.btn-prev').boundingBox();
    const next = await page.locator('.btn-next').boundingBox();
    expect(prev?.y).toBe(next?.y);
    expect(await page.locator('.pagination-row').evaluate(el => el.scrollWidth - el.clientWidth)).toBeLessThanOrEqual(1);
  });
});

for (const path of [
  'system/basic-data/device-brands', 'system/basic-data/port-types', 'system/basic-data/info-point-types',
  'system/basic-data/room-types', 'users', 'system/config/mqtt', 'system/config/mail', 'system/config/notifications',
  'system/config/test-commands', 'phase3/work-orders', 'phase2/reports', 'info-points', 'service/commands',
  'system/device-info', 'system/config/dtu/history', 'system/firmware-upgrade', 'phase2/alerts', 'devices', 'cad-imports',
  'nms/switch-ops', 'nms/mac-monitor', 'nms/vct', 'phase2/snmp-scan'
]) {
  test('列表实际宽度及操作可见性 ' + path, async ({ page }, info) => {
    await install(page);
    await page.goto('/' + path);
    if (path === 'phase2/reports') await page.getByText('生成', { exact: true }).click();
    if (path === 'phase3/work-orders') await page.getByText('独立查询全部日志').click();
    const rows = page.locator('.el-table__row:visible');
    await expect(rows).toHaveCount(['phase3/work-orders', 'system/config/test-commands'].includes(path) ? 2 : 1);
    await expect.poll(() => rows.evaluateAll(nodes => nodes.flatMap(row =>
      [...row.querySelectorAll<HTMLElement>('td:last-child .cell')].filter(cell =>
        cell.querySelector('button') && (cell.scrollWidth > cell.clientWidth + 1 || cell.offsetHeight > 34)
      ).map(cell => cell.innerText)))).toEqual([]);
    expect(await page.locator('.workspace').evaluate(el => el.scrollWidth - el.clientWidth)).toBeLessThanOrEqual(1);
    if (path === 'phase2/reports') await expect(rows.locator('td').last()).toHaveCSS('text-align', 'right');
    if (path.includes('basic-data')) await expect(rows.locator('td').filter({ hasText: longName })).toHaveCount(1);
    if (path === 'nms/switch-ops') await expect(rows.first().locator('td').first()).toHaveCSS('width', '216px');
    if (path === 'system/firmware-upgrade') expect(await rows.first().evaluate(row => row.clientHeight)).toBeLessThanOrEqual(64);
    if (path === 'system/config/mqtt') {
      const buttons = rows.getByRole('button');
      await expect(buttons).toHaveCount(3);
      expect(await buttons.evaluateAll(nodes => nodes.every(node => node.scrollWidth <= node.clientWidth))).toBe(true);
    }
    if (path === 'system/device-info') await expect(rows.first()).toContainText('普通铜缆配线架');
    await rows.first().scrollIntoViewIfNeeded();
    await page.screenshot({ path: info.outputPath('layout.png'), animations: 'disabled' });
    if (path === 'devices' || path === 'cad-imports') {
      await rows.getByText('更多').click();
      await expect(page.getByRole('menuitem', { name: path === 'devices' ? '查看机柜' : '查看识别报告' })).toBeVisible();
      await page.getByRole('menuitem', { name: '删除' }).click();
      await expect(page.locator('.el-message-box:visible')).toContainText(path === 'devices' ? 'LAB-DTU' : 'CAD-42');
      await page.locator('.el-message-box:visible').getByText('取消').click();
    }
  });
}
