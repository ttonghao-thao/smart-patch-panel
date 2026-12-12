import { expect, test } from '@playwright/test';
import { resolve } from 'node:path';

test('shows rear defaults by device type and replaces the rear image without changing front ports', async ({ page }) => {
  const user = { id: 1, username: 'model-review', name: '型号验收', role: 'ADMIN', active: true };
  const models = [
    { id: 1, model_code: 'TEST-DTU', device_category: 'DTU', panel_image_url: '/device-panels/DTU-1U.png', port_count: 1 },
    { id: 2, model_code: 'TEST-SW', device_category: 'SWITCH', panel_image_url: '/device-panels/SWITCH-1U-24.png', port_count: 1 },
    { id: 3, model_code: 'TEST-PANEL', device_category: 'ELECTRONIC_PATCH_PANEL', panel_image_url: '/device-panels/PANEL-1U-24.png', port_count: 1 },
    { id: 4, model_code: 'TEST-CABLE', device_category: 'CABLE_MANAGER', panel_image_url: '/device-panels/CABLE-1U.png', port_count: 0 }
  ].map((model) => ({ ...model, u_height: 1, brand_id: 1, version: 3, configuration_status: 'READY', panel_rear_image_url: null as string | null }));
  const replacement = '/uploads/device-panel-rears/replacement.png';
  const photo = resolve('public/device-panels/dtu.rear.png');

  await page.addInitScript((profile) => {
    localStorage.setItem('smart_patch_token', 'model-rear-image-test');
    localStorage.setItem('smart_patch_user', JSON.stringify(profile));
  }, user);
  await page.route((url) => url.pathname === replacement, (route) => route.fulfill({ path: photo, contentType: 'image/png' }));
  await page.route((url) => url.pathname.startsWith('/api/'), async (route) => {
    const request = route.request();
    const path = new URL(request.url()).pathname;
    if (path === '/api/auth/me') return route.fulfill({ json: user });
    if (path === '/api/device-model-management/models') return route.fulfill({ json: { records: models } });
    if (path === '/api/system/device-types/options' || path === '/api/system/port-types/options') {
      return route.fulfill({ json: [] });
    }
    const editor = path.match(/^\/api\/device-models\/(\d+)\/visual-editor$/);
    if (editor) {
      const model = models.find(({ id }) => id === Number(editor[1]))!;
      const ports = model.port_count ? [{ id: 10 + model.id, port_name: 'GE1', port_type: 'RJ45', port_order: 1 }] : [];
      return route.fulfill({ json: { model, ports } });
    }
    if (path === '/api/device-model-management/models/2/rear-image') {
      expect(request.method()).toBe('PUT');
      expect(request.headers()['content-type']).toContain('multipart/form-data; boundary=');
      expect(request.postData()).toContain('name="expectedVersion"\r\n\r\n3');
      Object.assign(models[1], { version: 4, panel_rear_image_url: replacement });
      return route.fulfill({ json: { id: 2, version: 4, panel_rear_image_url: replacement } });
    }
    return route.fulfill({ json: { records: [] } });
  });

  await page.goto('/system/device-info');
  await expect(page.getByRole('button', { name: '识别端口' })).toBeVisible();
  await page.getByText('背面', { exact: true }).click();
  const rear = page.getByAltText('设备背面样张');
  for (const [code, image] of [
    ['TEST-DTU', 'dtu.rear.png'],
    ['TEST-PANEL', 'panel-rear.png'],
    ['TEST-CABLE', 'panel-rear.png'],
    ['TEST-SW', 's-default-rear.png']
  ]) {
    await page.getByRole('row').filter({ hasText: code }).click();
    await expect(rear).toHaveAttribute('src', '/device-panels/' + image);
    await expect(page.getByRole('button', { name: '识别端口' })).toHaveCount(0);
    await expect(page.getByRole('button', { name: '新增端口' })).toHaveCount(0);
  }
  await page.locator('input[type="file"]').filter({ visible: false }).last().setInputFiles(photo);
  await expect(rear).toHaveAttribute('src', replacement);
  await page.getByText('正面', { exact: true }).click();
  await expect(page.getByRole('button', { name: '识别端口' })).toBeVisible();
  await expect(page.locator('.port-coordinate-table').getByText('GE1')).toBeVisible();
  await page.reload();
  await page.getByRole('row').filter({ hasText: 'TEST-SW' }).click();
  await page.getByText('背面', { exact: true }).click();
  await expect(rear).toHaveAttribute('src', replacement);
});
