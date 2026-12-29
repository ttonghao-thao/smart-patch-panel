import { assignableMenus } from '../src/utils/menuAccess';
import { expect, test, type Page } from '@playwright/test';
import { readFileSync } from 'node:fs';

type Box = { x: number; y: number; width: number; height: number };
type Port = Box & { id?: number; port_name: string; port_order: number; port_type: string; port_purpose: string; originalWidth: number; originalHeight: number };
type Save = { expectedVersion: number; port_count: number; removed_port_ids: number[]; ports: (Port & { xRatio: number })[] };

const panelReference = JSON.parse(readFileSync(new URL('../../backend/src/main/resources/rack/bundled-panel-ports.json', import.meta.url), 'utf8'));

function storedPort(id: number, order: number, name: string, box: Box, imageHeight: number): Port {
  return { id, port_order: order, port_name: name, ...box, originalWidth: 1600, originalHeight: imageHeight,
    port_type: 'RJ45', port_purpose: 'UNKNOWN' };
}

async function openModel(page: Page, file: string, height: number, initialPorts: Port[], uploaded = false, attributes: Record<string, unknown> = {}) {
  const user = { menuPaths: assignableMenus.join(','), id: 1, username: 'panel-review', name: '样张测试', role: 'ADMIN', active: true };
  const model = { id: 7, brand_id: 1, model_code: 'TEST-SW', device_category: 'SWITCH', brand_name: '系统默认',
    panel_image_url: `${uploaded ? '/uploads' : ''}/device-panels/${file}`, u_height: height, configuration_status: 'READY', version: 5,
    port_count: initialPorts.length, standard_width: 1000, standard_height: 120 * height, ...attributes };
  const submitted: Save[] = [];
  let ports = initialPorts;
  const reference = panelReference.find((entry: { file: string }) => entry.file === file);

  await page.addInitScript((profile) => {
    localStorage.setItem('smart_patch_token', 'panel-editor-test');
    localStorage.setItem('smart_patch_user', JSON.stringify(profile));
  }, user);
  await page.route((url) => url.pathname.startsWith('/api/'), async (route) => {
    const request = route.request();
    const url = new URL(request.url());
    const path = url.pathname;
    if (path === '/api/auth/me') return route.fulfill({ json: user });
    if (path === '/api/device-model-management/models') return route.fulfill({ json: { records: [model] } });
    if (path === '/api/device-models/supported-types') {
      return route.fulfill({ json: { samples: [], standardUHeights: [1, 2, 4], sampleWidth: 3200, sampleHeightPerU: 300 } });
    }
    if (path === '/api/device-models/7/visual-editor') return route.fulfill({ json: { model, ports } });
    if (path === '/api/system/device-types/options') {
      return route.fulfill({ json: [
        ['SWITCH', '交换机'], ['ELECTRONIC_PATCH_PANEL', '配线架'], ['PASSIVE_PATCH_PANEL', '普通配线架'], ['PANEL', '自定义架']
      ].map(([code, name], id) => ({ id, code, name, builtin: code !== 'PANEL', enabled: true, supports_ports: true })) });
    }
    if (path === '/api/system/port-types/options') {
      return route.fulfill({ json: ['RJ45', 'SFP', 'LC'].map((code, id) => ({
        id, code, name: code, builtin: true, enabled: true,
        interface_category: ['COPPER', 'SLOT', 'FIBER'][id], media: ['COPPER', 'COPPER,FIBER', 'FIBER'][id]
      })) });
    }
    if (path === '/api/system/device-brands') return route.fulfill({ json: { records: [{ id: 1, name: '系统默认', code: 'DEFAULT' }] } });
    if (path === '/api/device-models/7/ports/detect') {
      expect(url.searchParams.get('save')).toBe('false');
      if (uploaded) expect(request.postDataJSON()).toEqual({ imageUrl: model.panel_image_url });
      else expect(request.postDataJSON().imageData).toMatch(/^data:image\/png;base64,/);
      return route.fulfill({ json: { imageWidth: reference.width, imageHeight: reference.height, calibrated: !uploaded, ports: reference.ports } });
    }
    if (path === '/api/device-model-management/models/7/configuration') {
      expect(request.method()).toBe('PUT');
      const save: Save = request.postDataJSON();
      submitted.push(save);
      ports = save.ports.map((port) => ({ ...port, id: port.id ?? 100 + port.port_order }));
      model.port_count = ports.length;
      model.version++;
      return route.fulfill({ json: model });
    }
    return route.fulfill({ json: { records: [] } });
  });
  await page.goto('/system/device-info');
  await expect(page.getByRole('button', { name: '识别端口' })).toHaveCount(0);
  await page.getByRole('button', { name: '编辑型号' }).click();
  await expect(page.locator('.port-overlay')).toBeVisible();
  return submitted;
}

async function drawPort(page: Page, box: Box, rightToLeft = false) {
  const [start, end] = await page.locator('.port-overlay').evaluate((svg, geometry) => {
    const matrix = (svg as SVGSVGElement).getScreenCTM()!;
    return [
      new DOMPoint(geometry.x, geometry.y).matrixTransform(matrix),
      new DOMPoint(geometry.x + geometry.width, geometry.y + geometry.height).matrixTransform(matrix)
    ].map(({ x, y }) => ({ x, y }));
  }, box);
  const from = rightToLeft ? end : start;
  const to = rightToLeft ? start : end;
  await page.mouse.move(from.x, from.y);
  await page.mouse.down();
  await page.mouse.move(to.x, to.y, { steps: 6 });
  await page.mouse.up();
}

function portRect(page: Page, name: string) {
  return page.locator('.device-port-image__port').filter({ has: page.locator('text').getByText(name, { exact: true }) }).locator('rect');
}

test('redraws a saved origin placeholder and adds consecutive ports in zoomed and scrolled coordinates', async ({ page }) => {
  const submitted = await openModel(page, 'default-sw-1u-24-front.png', 1, [
    storedPort(31, 1, '1', { x: 757, y: 42, width: 41, height: 33 }, 146),
    storedPort(3, 2, 'P27', { x: 0, y: 0, width: 38.4, height: 26.28 }, 146)
  ]);
  const overlay = page.locator('.port-overlay');
  await expect(overlay).toHaveAttribute('viewBox', '0 0 3200 300');
  await expect(portRect(page, '1')).toHaveAttribute('x', '1514');
  await expect(page.getByText('1 个端口待定位。')).toBeVisible();
  await expect(portRect(page, 'P27')).toHaveCount(0);
  await page.getByRole('button', { name: 'P27 待定位' }).click();
  await page.getByRole('button', { name: '重画选中端口' }).click();
  await overlay.scrollIntoViewIfNeeded();
  await drawPort(page, { x: 2940, y: 82, width: 94, height: 72 }, true);
  await expect(portRect(page, 'P27')).toBeVisible();

  await page.getByRole('button', { name: '放大样张' }).click();
  await page.getByRole('button', { name: '新增端口' }).click();
  await overlay.scrollIntoViewIfNeeded();
  await page.locator('.port-editor-scroll').evaluate((scroll) => { scroll.scrollLeft = scroll.scrollWidth; });
  await drawPort(page, { x: 2768, y: 82, width: 94, height: 72 });
  await drawPort(page, { x: 2768, y: 177, width: 94, height: 72 }, true);
  await expect(page.getByRole('button', { name: '结束新增' })).toBeVisible();
  await expect(overlay.locator('.device-port-image__port')).toHaveCount(4);
  await page.getByRole('button', { name: '结束新增' }).click();

  const draft = page.getByRole('row').filter({ has: page.getByRole('button', { name: 'P3', exact: true }) });
  const xInput = draft.getByRole('spinbutton').first();
  await xInput.fill('2780');
  await xInput.press('Tab');
  await expect(portRect(page, 'P3')).toHaveAttribute('x', '2780');

  await page.getByRole('button', { name: '保存并完成型号' }).click();
  await expect.poll(() => submitted.length).toBe(1);
  expect(submitted[0]).toMatchObject({ expectedVersion: 5, port_count: 4, removed_port_ids: [] });
  expect(submitted[0].ports.map((port) => port.id)).toEqual([31, 3, undefined, undefined]);
  expect(submitted[0].ports[0]).toMatchObject({ originalWidth: 3200, originalHeight: 300, x: 1514 });
  expect(submitted[0].ports[1].x).toBeCloseTo(2940, -1);
  expect(submitted[0].ports[2].xRatio).toBeCloseTo(2780 / 3200, 6);
  expect(submitted[0].ports[3].y).toBeCloseTo(177, -1);
  await expect(overlay.locator('.device-port-image__port')).toHaveCount(4);
});

test('repositions calibrated 48-port labels while retaining saved identities and unmatched rows', async ({ page }) => {
  const submitted = await openModel(page, 'default-sw-2u-48-front.png', 2, [
    storedPort(41, 1, '1', { x: 40, y: 44, width: 42, height: 30 }, 147),
    storedPort(42, 2, '25', { x: 40, y: 90, width: 42, height: 30 }, 147),
    storedPort(43, 3, 'FIELD', { x: 73, y: 9, width: 45, height: 31 }, 147)
  ]);
  const overlay = page.locator('.port-overlay');
  await expect(overlay).toHaveAttribute('viewBox', '0 0 3200 600');
  await page.getByRole('button', { name: '识别端口' }).click();
  await expect(overlay.locator('.device-port-image__port')).toHaveCount(53);
  await expect(portRect(page, '1')).toHaveAttribute('x', '316');
  await expect(portRect(page, '25')).toHaveAttribute('x', '1528');
  await expect(portRect(page, 'FIELD')).toHaveAttribute('x', '146');
  expect(submitted).toHaveLength(0);
  await page.getByRole('button', { name: '保存并完成型号' }).click();
  await expect.poll(() => submitted.length).toBe(1);
  expect(submitted[0].removed_port_ids).toEqual([]);
  expect(submitted[0].ports.slice(0, 3).map((port) => port.id)).toEqual([41, 42, 43]);
});

for (const [height, count] of [[1, 24], [2, 48]]) {
  test(`preserves saved ${count}-port coordinates while the panel loads`, async ({ page }) => {
    const file = `default-sw-${height}u-${count}-front.png`;
    const reference = panelReference.find((entry: { file: string }) => entry.file === file);
    const boxes: (Box & { port: string })[] = reference.ports;
    const ports = boxes.map((box, i) => ({
      ...storedPort(i + 1, i + 1, `P${i + 1}`, box, reference.height),
      originalWidth: reference.width, indicator_center_x: box.x + 4, indicator_center_y: box.y + 4
    }));
    await page.route(`**/uploads/device-panels/${file}`, async (route) => {
      await page.locator('.port-coordinate-table tbody tr').first().waitFor();
      await route.fulfill({ path: `public/device-panels/${file}` });
    });
    const submitted = await openModel(page, file, height, ports, true);
    const last = ports[ports.length - 1];
    await expect(portRect(page, last.port_name)).toHaveAttribute('x', String(last.x));
    await page.getByRole('button', { name: '识别端口' }).click();
    await expect(page.getByText(`已更新 ${ports.length} 个，新增 0 个候选`, { exact: false })).toBeVisible();
    expect(submitted).toHaveLength(0);
    await page.getByRole('button', { name: '保存并完成型号' }).click();
    await expect.poll(() => submitted.length).toBe(1);
    expect(submitted[0].ports).toMatchObject(ports.map(({ id, x, y, width, height, indicator_center_x, indicator_center_y }) =>
      ({ id, x, y, width, height, indicator_center_x, indicator_center_y })));
  });
}

test('unifies panel creation, resets non-panel fields and locks DTU defaults', async ({ page }) => {
  await openModel(page, 'default-panel-1u-24-front.png', 1, [], false,
    { device_category: 'ELECTRONIC_PATCH_PANEL', panel_medium: 'COPPER', panel_referenced: true });
  await expect(page.getByRole('switch', { name: '支持 RFID' })).toBeDisabled();
  await expect(page.getByRole('radio', { name: '光纤' })).toBeDisabled();
  await expect(page.getByRole('button', { name: '识别端口' })).toBeVisible();
  await page.getByRole('button', { name: '新增型号' }).click();
  const dialog = page.getByRole('dialog');
  const select = dialog.locator('.el-select').first();
  await expect(dialog.getByText('支持 RFID')).toHaveCount(0);
  await select.click();
  await expect(page.getByRole('option', { name: '普通配线架' })).toHaveCount(0);
  await page.getByRole('option', { name: '配线架', exact: true }).click();
  await expect(dialog.getByText('电子铜缆配线架')).toBeVisible();
  await dialog.locator('.el-switch').click();
  await expect(dialog.getByText('普通铜缆配线架')).toBeVisible();
  await dialog.getByText('光纤', { exact: true }).click();
  await expect(dialog.getByText('普通光纤配线架')).toBeVisible();
  await dialog.locator('.el-switch').click();
  await expect(dialog.getByText('电子光纤配线架')).toBeVisible();
  await select.click();
  await page.getByRole('option', { name: '自定义架' }).click();
  await expect(dialog.getByText('支持 RFID')).toHaveCount(0);
  await dialog.getByPlaceholder('请输入型号编码').fill('TEST-CUSTOM');
  const post = page.waitForRequest(req => req.method() === 'POST' && req.url().endsWith('/models'));
  await dialog.getByText('创建并配置端口').click();
  const payload = (await post).postDataJSON();
  expect(payload.device_category).toBe('PANEL');
  expect(payload).not.toHaveProperty('panel_medium');
  expect(payload).not.toHaveProperty('supports_rfid');
});

test('optical panel only offers fiber connectors and manual positioning', async ({ page }) => {
  const port = storedPort(21, 1, 'P1', { x: 80, y: 30, width: 40, height: 30 }, 150);
  const saves = await openModel(page, 'default-panel-1u-24-front.png', 1, [{ ...port, port_type: 'LC' }], false,
    { device_category: 'PASSIVE_PATCH_PANEL', panel_medium: 'FIBER' });
  await expect(page.getByRole('button', { name: '识别端口' })).toHaveCount(0);
  await expect(page.getByRole('button', { name: '新增端口' })).toBeEnabled();
  await page.locator('.port-coordinate-table .el-select').first().click();
  await expect(page.getByRole('option', { name: 'LC' })).toBeVisible();
  await expect(page.getByRole('option', { name: /RJ45|SFP/ })).toHaveCount(0);
  await page.keyboard.press('Escape');
  await page.getByRole('button', { name: '保存并完成型号' }).click();
  await expect.poll(() => saves.length).toBe(1);
  expect(saves[0]).toMatchObject({ supports_rfid: false, panel_medium: 'FIBER', ports: [{ port_type: 'LC' }] });
});
