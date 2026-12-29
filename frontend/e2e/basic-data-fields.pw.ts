import { assignableMenus } from '../src/utils/menuAccess';
import { expect, test } from '@playwright/test';

for (const [key, label, field, value] of [
  ['device-types', '设备分类', 'category_name', '网络设备'],
  ['info-point-types', '显示颜色', 'color', '#2563eb']
]) {
  test(`${key} omits ${field} from the list, forms and edit request`, async ({ page }) => {
    const user = { menuPaths: assignableMenus.join(','), id: 1, username: 'admin', name: '管理员', role: 'ADMIN', active: true };
    const row = { id: 1, code: 'TEST', name: '测试类型', enabled: true, assetCapabilitiesLocked: key === 'device-types' || undefined, [field]: value };
    const path = '/api/system/' + key;
    await page.addInitScript((profile) => {
      localStorage.setItem('smart_patch_token', 'basic-data-test');
      localStorage.setItem('smart_patch_user', JSON.stringify(profile));
    }, user);
    await page.route(url => url.pathname.startsWith('/api/'), (route) => {
      const url = new URL(route.request().url()).pathname;
      if (url === '/api/auth/me') return route.fulfill({ json: user });
      if (url === '/api/alerts/summary') return route.fulfill({ json: { unhandled: 0 } });
      if (url === path && route.request().method() === 'POST') return route.fulfill({ json: row });
      if (url === path) return route.fulfill({ json: { records: [row], total: 1 } });
      if (url === path + '/1') return route.fulfill({ json: row });
      if (url.endsWith('/options')) return route.fulfill({ json: [row] });
      return route.fulfill({ status: 503 });
    });
    await page.goto('/system/basic-data/' + key);
    await expect(page.getByText(row.name).first()).toBeVisible();
    await expect(page.getByText(label)).toHaveCount(0);
    const dialog = page.getByRole('dialog');
    for (const action of ['新增', '编辑']) {
      await page.getByRole('button', { name: action }).first().click();
      await expect(dialog.getByText('图标', { exact: true })).toBeVisible();
      await expect(dialog.getByText(label)).toHaveCount(0);
      if (key === 'device-types') {
        await expect(dialog.getByText('允许接入登记')).toBeVisible();
        await expect(dialog.getByText('接入关系')).toBeVisible();
        await expect(dialog.getByText('资产能力')).toBeVisible();
        await expect(dialog.locator('.type-option p')).toHaveCount(7);
        await expect(dialog.getByText(/IP 电话下接电脑/)).toBeVisible();
        await expect(dialog.getByText(/AC 管理 AP/)).toBeVisible();
        for (const label of ['支持机柜上架', '支持端口配置', '支持管理 IP']) {
          await expect(dialog.getByRole('switch', { name: label })).toBeEnabled({ enabled: action === '新增' });
        }
        if (action === '编辑') {
          await expect(dialog.getByText(/已有设备或型号/)).toBeVisible();
          await dialog.locator('.type-option').filter({ hasText: '允许管理其他设备' }).locator('.el-switch').click();
          await expect(dialog.getByRole('switch', { name: '允许管理其他设备' })).toBeChecked();
        }
      }
      if (action === '新增') {
        if (key === 'device-types') {
          await dialog.getByLabel('编码').fill('NEW_TYPE');
          await dialog.getByLabel('名称').fill('新设备类型');
          const create = page.waitForRequest(req => req.method() === 'POST' && req.url().endsWith(path));
          await dialog.getByText('保存').click();
          expect((await create).postDataJSON()).toMatchObject({
            supports_access: true, supports_downstream: false, supports_management: false,
            supports_rack: true, supports_ports: true, supports_ip: true, enabled: true
          });
        } else {
          await dialog.getByText('取消').click();
        }
        await expect(dialog).toBeHidden();
      }
    }
    const request = page.waitForRequest(req => req.method() === 'PUT' && req.url().endsWith(path + '/1'));
    await dialog.getByText('保存').click();
    const payload = (await request).postDataJSON();
    expect(payload.name).toBe(row.name);
    await expect(dialog).toBeHidden();
    expect(payload).not.toHaveProperty(field);
    if (key === 'device-types') {
      expect(payload.supports_management).toBe(true);
      await page.setViewportSize({ width: 390, height: 700 });
      await page.route(url => url.pathname === path, route => route.fulfill({
        json: { records: [{ ...row, builtin: true, code: 'SWITCH', name: '交换机' }], total: 1 }
      }));
      await page.getByRole('button', { name: '刷新' }).click();
      await expect(page.getByText('交换机', { exact: true }).first()).toBeVisible();
      await page.getByRole('button', { name: '编辑' }).first().click();
      await expect(dialog.getByText(/系统内置类型，以下三项不可修改/)).toBeVisible();
      await expect(dialog.getByRole('switch', { name: '启用' })).toBeDisabled();
      await expect(dialog.getByRole('switch', { name: '允许下挂设备' })).toBeEnabled();
      await dialog.getByText('使用设置').scrollIntoViewIfNeeded();
      await expect(dialog.getByText('保存')).toBeInViewport();
      expect(await dialog.locator('.el-dialog__body').evaluate(el => el.scrollWidth <= el.clientWidth)).toBe(true);
      for (const prop of ['assetCapabilitiesLocked', 'supports_rack', 'supports_ports', 'supports_ip']) {
        expect(payload).not.toHaveProperty(prop);
      }
    }
  });
}
