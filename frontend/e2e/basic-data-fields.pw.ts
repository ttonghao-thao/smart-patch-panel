import { assignableMenus } from '../src/utils/menuAccess';
import { expect, test } from '@playwright/test';

for (const [key, label, field, value] of [
  ['device-types', '设备分类', 'category_name', '网络设备'],
  ['info-point-types', '显示颜色', 'color', '#2563eb']
]) {
  test(`${key} omits ${field} from the list, forms and edit request`, async ({ page }) => {
    const user = { menuPaths: assignableMenus.join(','), id: 1, username: 'admin', name: '管理员', role: 'ADMIN', active: true };
    const row = { id: 1, code: 'TEST', name: '测试类型', enabled: true, [field]: value };
    const path = '/api/system/' + key;
    await page.addInitScript((profile) => {
      localStorage.setItem('smart_patch_token', 'basic-data-test');
      localStorage.setItem('smart_patch_user', JSON.stringify(profile));
    }, user);
    await page.route(url => url.pathname.startsWith('/api/'), (route) => {
      const url = new URL(route.request().url()).pathname;
      if (url === '/api/auth/me') return route.fulfill({ json: user });
      if (url === '/api/alerts/summary') return route.fulfill({ json: { unhandled: 0 } });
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
      if (key === 'device-types') await expect(dialog.getByText('允许接入登记')).toBeVisible();
      if (action === '新增') {
        await dialog.getByText('取消').click();
        await expect(dialog).toBeHidden();
      }
    }
    const request = page.waitForRequest(req => req.method() === 'PUT' && req.url().endsWith(path + '/1'));
    await dialog.getByText('保存').click();
    const payload = (await request).postDataJSON();
    expect(payload.name).toBe(row.name);
    expect(payload).not.toHaveProperty(field);
  });
}
