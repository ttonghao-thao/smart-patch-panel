import { assignableMenus } from '../src/utils/menuAccess';
import { expect, test, type Page, type TestInfo } from '@playwright/test';
import { resolve } from 'node:path';
import type { DeviceDetail, RackRecord, RackVisualizationSnapshot } from '../src/types/rackVisualization';

const baseline = process.env.UI_E2E_RACK_BASELINE;
const evidence = process.env.UI_E2E_RACK_EVIDENCE;
const panelType = 'ELECTRONIC_PATCH_PANEL';
const models = [
  { id: 1, device_category: 'SWITCH', model_code: 'SW-1U', u_height: 1, panel_image_url: '/device-panels/default-sw-1u-24-front.png' },
  { id: 2, device_category: panelType, model_code: 'PP-1U', u_height: 1, panel_image_url: '/device-panels/default-panel-1u-24-front.png' },
  { id: 3, device_category: 'SWITCH', model_code: 'SW-2U', u_height: 2, panel_image_url: '/device-panels/default-sw-2u-48-front.png' },
  { id: 4, device_category: 'CABLE_MANAGER', model_code: 'CM-1U', u_height: 1, panel_image_url: '/device-panels/default-cable-1u-front.png' }
];

function device(id: number, rackId: number, startU: number, modelIndex: number, uHeight?: number): DeviceDetail {
  const model = models[modelIndex];
  const isPanel = model.device_category === panelType;
  return {
    device: {
      id, rackId, startU, uHeight: uHeight ?? model.u_height,
      deviceId: model.model_code + '-' + id, deviceType: model.device_category,
      modelId: model.id, model: model.model_code, status: 'ACTIVE', snmpVersion: 'v2c', snmpCommunity: 'public'
    },
    model: { ...model, standard_width: 1000, standard_height: 120 * (uHeight ?? model.u_height) },
    modelPorts: [],
    ports: modelIndex > 1 ? [] : [1, 2, 3].map((number) => ({
      id: id * 100 + number, device_id: id, port_id: number, port_name: (isPanel ? 'P' : 'GE') + number,
      status: 'ACTIVE', port_type: 'RJ45', link_state: number === 1 ? 'CORRECT' : 'IDLE',
      xRatio: (isPanel ? 0.13725 : 0.027) + (number - 1) * (isPanel ? 0.0275 : 0.033),
      yRatio: isPanel ? 0.497 : 0.424, widthRatio: isPanel ? 0.0295 : 0.033, heightRatio: 0.13
    }))
  };
}

async function installRackApi(page: Page, role = 'ADMIN', live = false, direct = false, passive: boolean | 'mixed' = false) {
  const user = { menuPaths: assignableMenus.join(','), id: 1, username: 'rack-review', name: '机柜验收', role, active: true };
  const racks: RackRecord[] = [
    { id: 22, code: 'EMPTY-22', name: '空机柜', capacityU: 22 },
    { id: 37, code: 'EMPTY-37', name: '空机柜', capacityU: 37 },
    { id: 42, code: 'EMPTY-42', name: '空机柜', capacityU: 42 },
    { id: 43, code: 'PARTIAL-42', name: '部分上架', capacityU: 42 },
    { id: 44, code: 'DENSE-22', name: '高占用率', capacityU: 22 }
  ];
  racks.forEach((rack) => Object.assign(rack, {
    buildingName: '验收楼栋', floorName: '一层', roomCode: 'TR-01', roomName: '配线间'
  }));
  const details = [
    device(11, 43, 40, 0), device(12, 43, 35, 2), device(13, 43, 30, 2, 3),
    device(14, 43, 28, 1), device(15, 43, 1, 3)
  ];
  Object.assign(details[0].device, { snmpVersion: null, snmpCommunity: null });
  const dense = Array.from({ length: 10 }, (_, index) => device(30 + index, 44, index * 2 + 2, 2));
  const manual = { id: 1, rack_id: 43, port_a_id: 1101, port_b_id: 1401, source: 'MANUAL' as const,
    verification_state: 'CORRECT' as const, switch_device_id: 'SW-1U-11', panel_device_id: 'PP-1U-14',
    switch_port_name: 'GE1', panel_port_name: 'P1', switch_port_id: 1, panel_port_id: 1,
    switch_start_u: 40, panel_start_u: 28, version: 3 };
  const staticLink = { ...manual, id: 2, source: 'STATIC' as const, port_a_id: 1103, port_b_id: 1403,
    switch_port_name: 'GE3', panel_port_name: 'P3', switch_port_id: 3, panel_port_id: 3,
    verification_state: 'UNKNOWN' as const };
  if (live) Object.assign(manual, { dtu_id: 7, dtu_code: 'DTU-QA' });
  if (direct) Object.assign(manual, { port_b_id: null, verification_state: 'DIRECT', panel_device_id: null, panel_port_name: null });
  if (live) Object.assign(manual, {
    verification_reason_code: 'PANEL_UID_MATCH', mapping_expected_jumper_uid: 'AABB112233445566',
    mapping_actual_jumper_uid: 'CCDD334455667788', panel_jumper_uid: 'AABB112233445566', panel_observed_at: '2026-12-22T10:24:10',
    switch_diagnostic_status: 'OBSERVED', switch_admin_status: 'UP', switch_oper_status: 'UP', switch_observed_at: '2026-12-22T10:24:30'
  });
  if (live) Object.assign(staticLink, { switch_diagnostic_status: 'OBSERVED', switch_admin_status: 'UP', switch_oper_status: 'DOWN' });
  if (direct) Object.assign(staticLink, { switch_diagnostic_status: 'STALE', switch_admin_status: 'UP', switch_oper_status: 'UP' });
  if (passive === true) {
    details[3].device.deviceType = 'PASSIVE_PATCH_PANEL';
    Object.assign(manual, { verification_state: 'PASSIVE', info_point_id: 9, info_point_code: 'IP-09' });
    Object.assign(staticLink, { verification_state: 'PASSIVE', info_point_id: 10, info_point_code: 'IP-10' });
  }
  if (passive === 'mixed') {
    details[4].device.routeEligible = true;
    if (direct) Object.assign(manual, {
      route_device_id: 15, route_device_code: 'CM-1U-15', route_start_u: 1, info_point_id: 42, info_point_code: 'TP-42'
    });
    const ordinary = device(17, 43, 25, 1);
    ordinary.device.deviceType = 'PASSIVE_PATCH_PANEL';
    const custom = device(18, 43, 23, 1);
    Object.assign(custom.device, { deviceType: 'CAT6_PANEL', genericDevice: true, deviceId: 'CAT6-18' });
    details.push(ordinary, custom);
  }
  const links = [manual, staticLink];
  const writes: { path: string; data: Record<string, unknown> }[] = [];
  const available = device(16, 43, 0, 3);
  await page.addInitScript((profile) => {
    localStorage.setItem('smart_patch_token', 'rack-visualization-test');
    localStorage.setItem('smart_patch_user', JSON.stringify(profile));
  }, user);
  await page.route((url) => url.pathname.startsWith('/api/'), async (route) => {
    const request = route.request();
    const path = new URL(request.url()).pathname;
    if (path === "/api/link-health") return route.fulfill({ json: { total:0, rows:[], alerts:[] } })
    if (path === '/api/dtu-ports/cascades') return route.fulfill({ json: [] });
    if (path === '/api/auth/me') return route.fulfill({ json: user });
    if (path === '/api/alerts/summary') return route.fulfill({ json: { unhandled: 0 } });
    if (path === '/api/realtime/tickets') return route.fulfill({ status: 503 });
    if (path === '/api/system/device-types/options') return route.fulfill({ json: [
      { code:'SWITCH', name:'交换机', enabled:true, supports_ip:true },
      { code:panelType, name:'配线架', enabled:true },
      { code:'CABLE_MANAGER', name:'理线架', enabled:true }
    ] })
    if (path === '/api/system/info-point-types/options') return route.fulfill({ json: [] })
    if (path === '/api/phase2/device-models') return route.fulfill({ json: { records: models } });
    if (path === '/api/devices/available-for-rack') {
      const records = details.includes(available) ? [] : [
        { id: 16, device_id: available.device.deviceId, device_type: 'CABLE_MANAGER', model_id: 4 }
      ];
      return route.fulfill({ json: { records } });
    }
    if (path === '/api/racks/overview') return route.fulfill({ json: { records: racks.map((rack) => {
      const installed = rack.id === 43 ? details : rack.id === 44 ? dense : [];
      return { ...rack, deviceCount: installed.length, occupiedU: installed.reduce((sum, detail) => sum + detail.device.uHeight, 0),
        plannedLinkCount: rack.id === 43 ? links.length : 0, unknownLinkCount: rack.id === 43 ? 1 : 0 };
    }) } });
    const match = path.match(/^\/api\/racks\/(\d+)\/visualization$/);
    if (match) {
      const id = Number(match[1]);
      const rack = racks.find((item) => item.id === id)!;
      const activeLinks = id === 43 ? links : [];
      const installed = id === 43 ? details : id === 44 ? dense : [];
      const deviceDetails: DeviceDetail[] = installed.map((detail) => ({
        ...detail, ports: detail.ports.map((port) => ({
          ...port, link_state: activeLinks.find((link) => [link.port_a_id, link.port_b_id].includes(port.id))?.verification_state ?? 'IDLE'
        }))
      }));
      const snapshot: RackVisualizationSnapshot = {
        rack, devices: deviceDetails.map((item) => item.device), deviceDetails,
        plannedLinks: activeLinks, alerts: [],
        portStatuses: deviceDetails.flatMap((item) => item.ports.map((port) => ({ portId: port.id, state: port.link_state! })))
      };
      return route.fulfill({ json: snapshot });
    }
    if (path.endsWith('/available-info-points')) return route.fulfill({ json: [] });
    if (['PUT', 'PATCH', 'POST'].includes(request.method())) {
      const data = request.postDataJSON();
      writes.push({ path, data });
      if (path === '/api/devices/11') {
        details[0].device.startU = data.startU;
        links.forEach((link) => { link.switch_start_u = data.startU; });
      }
      if (path === '/api/devices/16') {
        available.device.startU = data.startU;
        details.push(available);
        return route.fulfill({ json: available.device });
      }
      if (path === '/api/devices/16/rack-placement') details.splice(details.indexOf(available), 1);
      if (passive === true && path.endsWith('/confirm-wiring')) {
        Object.assign(staticLink, { wiring_confirmed_by: 'rack-review', wiring_confirmed_at: '2026-12-28T10:00:00Z', version: 4 });
      }
      if (path.endsWith('/endpoint')) manual.port_a_id = data.targetPortId;
      if (path === '/api/racks/43/planned-links') links.push({
        ...manual, id: 3, port_a_id: data.portAId, port_b_id: data.portBId
      });
      if (path === '/api/devices/11') return route.fulfill({ json: details[0].device });
      return route.fulfill({ json: {} });
    }
    return route.fulfill({ json: { records: [] } });
  });
  return writes;
}

const stage = (page: Page) => page.locator('.rack-stage');
const useMode = (page: Page, mode: string) => page.getByText(mode, { exact: true }).click();
const pickRack = (page: Page, code: string) => page.locator('.rack-navigator-item').filter({ hasText: code }).click();
const port = (page: Page, id: number) => page.locator(`[data-rack-port-id="${id}"]`);

async function openRack(page: Page, id: number, origin?: string) {
  const path = '/racks?rackId=' + id;
  await page.goto(origin ? new URL(path, origin).href : path);
  await expect(page.locator('.rack-navigator-item.is-active')).toBeVisible();
}

async function readyImages(page: Page, count: number) {
  const images = stage(page).locator('img');
  await expect(images).toHaveCount(count);
  await expect.poll(() => images.evaluateAll((elements: HTMLImageElement[]) =>
    elements.every((image) => image.complete && image.naturalWidth > 0)
  )).toBe(true);
}

function capture(page: Page, info: TestInfo, name: string, frame = false) {
  const path = evidence ? resolve(evidence, name + '.png') : info.outputPath(name + '.png');
  const options = { path, animations: 'disabled' as const, caret: 'hide' as const };
  return frame ? stage(page).screenshot(options) : page.screenshot(options);
}

test('captures the original rack with the same resource fixture', async ({ page }, info) => {
  test.skip(!baseline || info.project.name !== '1440x900');
  await installRackApi(page);
  await openRack(page, 43, baseline);
  await readyImages(page, 5);
  await capture(page, info, 'before-compact');
  await useMode(page, '显示机柜');
  await capture(page, info, 'before-42-partial');
  await pickRack(page, 'EMPTY-42');
  await readyImages(page, 0);
  await capture(page, info, 'before-42-empty');
});

const structure = (page: Page) => stage(page).locator('.rack-structure');
const canvas = (page: Page) => page.locator('[data-scroll-region="rack-canvas"]');
const mountingWidth = (unitHeight: number) => 482.6 / 44.45 * unitHeight;

async function expectRack(page: Page, units: number[], unitHeight: number) {
  await expect(structure(page).locator('[data-rack-unit]')).toHaveCount(units.length);
  await expect(structure(page).locator('.rack-u-label')).toHaveText(units.map((unit) => 'U' + unit));
  const groups = await structure(page).locator('[data-rack-rail]').evaluateAll((rails) =>
    rails.map((rail) => Array.from(rail.querySelectorAll('rect'), (hole) => ({
      y: Number(hole.getAttribute('y')), x: Number(hole.getAttribute('x')), width: Number(hole.getAttribute('width'))
    })))
  );
  const { width } = (await structure(page).boundingBox())!;
  expect(groups).toHaveLength(units.length * 2);
  for (let i = 0; i < groups.length; i += 2) {
    const left = groups[i];
    const right = groups[i + 1];
    expect(left).toHaveLength(3);
    expect(right).toHaveLength(3);
    for (let j = 0; j < 3; j += 1) {
      expect(left[j].y).toBe(right[j].y);
      expect(left[j].x + right[j].x + left[j].width).toBeCloseTo(width, 1);
      if (i > 0) expect(left[j].y - groups[i - 2][j].y).toBeCloseTo(unitHeight);
    }
  }
  await expect(page.locator('.rack-frame')).toHaveCSS('height', units.length * unitHeight + 'px');
  expect((await page.locator('.rack-frame').boundingBox())!.width).toBeCloseTo(mountingWidth(unitHeight), 1);
}

const descending = (count: number) => Array.from({ length: count }, (_, index) => count - index);

async function expectFullRackInViewport(page: Page, capacity: number) {
  await expect(stage(page)).toBeInViewport({ ratio: 1 });
  await expect(structure(page).locator('.rack-u-label')).toHaveText(descending(capacity).map(unit => 'U' + unit));
  await expect.poll(() => canvas(page).evaluate(element => element.scrollHeight === element.clientHeight)).toBe(true);
  const bounds = await page.locator('.rack-frame').boundingBox();
  expect(bounds!.width / bounds!.height).toBeCloseTo(482.6 / (44.45 * capacity), 3);
}

async function expectEndpoints(page: Page, pairs: number[][]) {
  await expect(page.locator('.link-overlay .link-group')).toHaveCount(pairs.length);
  const errors = async () => page.locator('.link-overlay .link-group').evaluateAll((groups, links) => groups.flatMap((group, i) => {
    const path = group.querySelector<SVGPathElement>('.link-path')!;
    return links[i].map((id, side) => {
      const hotspot = document.querySelector<HTMLElement>('[data-rack-port-id="' + id + '"]')!.getBoundingClientRect();
      const end = path.getPointAtLength(side ? path.getTotalLength() : 0).matrixTransform(path.getScreenCTM()!);
      return Math.hypot(end.x - hotspot.left - hotspot.width / 2, end.y - hotspot.top - hotspot.height / 2);
    });
  }), pairs);
  await expect.poll(async () => Math.max(...await errors())).toBeLessThanOrEqual(2);
  return Math.max(...await errors());
}

async function expectPanelsSpanMountingWidth(page: Page, deviceSelector: string) {
  const panels = page.locator(`${deviceSelector} img`);
  await expect(panels).toHaveCount(5);
  await expect.poll(() => panels.evaluateAll((images: HTMLImageElement[]) =>
    images.every((image) => image.complete && image.naturalWidth > 0))).toBe(true);
  for (const panel of await panels.all()) {
    const alignment = await panel.evaluate((image: HTMLImageElement, selector) => {
      const area = image.closest(selector)!.getBoundingClientRect();
      const rect = image.getBoundingClientRect();
      const fittedHeight = Math.min(area.height, area.width * image.naturalHeight / image.naturalWidth);
      return {
        left: rect.left - area.left,
        right: rect.right - area.right,
        height: rect.height - fittedHeight,
        centerY: rect.top + rect.height / 2 - area.top - area.height / 2
      };
    }, deviceSelector);
    for (const offset of Object.values(alignment)) expect(offset).toBeCloseTo(0, 1);
    await expect(panel).toHaveCSS('object-fit', 'fill');
  }
}

test('spans the mounting width in device layout and on both full rack faces', async ({ page }, info) => {
  const writes = await installRackApi(page);
  await openRack(page, 43);
  await useMode(page, '设备布局');
  await useMode(page, '放大');
  await expectPanelsSpanMountingWidth(page, '.rack-device-item');
  await expectEndpoints(page, [[1101, 1401], [1103, 1403]]);
  const patchPortOffset = await port(page, 1401).evaluate((hotspot) => {
    const image = hotspot.closest('.rack-device-image-box')!.querySelector('img')!.getBoundingClientRect();
    const rect = hotspot.getBoundingClientRect();
    return { x: (rect.x - image.x) / image.width, y: (rect.y - image.y) / image.height };
  });
  expect(patchPortOffset.x).toBeCloseTo(0.13725, 4);
  expect(patchPortOffset.y).toBeCloseTo(0.497, 3);
  if (info.project.name === '1440x900') await captureFullRack(page, info, 'mounting-area-device-layout');

  await useMode(page, '显示机柜');
  await expectFullRackInViewport(page, 42);
  await expectPanelsSpanMountingWidth(page, '.rack-device-item');
  await expectPanelsSpanMountingWidth(page, '.rack-rear-device');
  await expectEndpoints(page, [[1101, 1401], [1103, 1403]]);
  if (info.project.name === '1440x900') await capture(page, info, 'mounting-area-full-rack');
  expect(writes).toEqual([]);
});

async function captureFullRack(page: Page, info: TestInfo, name: string) {
  const viewport = page.viewportSize()!;
  const { height, width } = (await stage(page).boundingBox())!;
  await page.setViewportSize({ width: Math.max(viewport.width, Math.ceil(width) + 960), height: Math.ceil(height) + 480 + Math.ceil((await page.locator(".rack-ledger").boundingBox())?.height ?? 0) });
  await page.evaluate(() => new Promise<void>(resolve => requestAnimationFrame(() => requestAnimationFrame(() => resolve()))));
  await stage(page).evaluate(el => el.scrollIntoView({ block: 'center', inline: 'center' }));
  await expect(stage(page)).toBeInViewport({ ratio: 1 });
  await capture(page, info, name, true);
  await page.setViewportSize(viewport);
}

async function zoomRack(page: Page, unit: 60 | 72 | 'fit') {
  const pane = canvas(page);
  await pane.dispatchEvent('wheel', { deltaY: unit === 'fit' ? 5000 : -5000 });
  if (unit === 60) await pane.dispatchEvent('wheel', { deltaY: Math.log(72 / 60) / 0.002 });
}

test('renders rack capacities, preset scaling, folded rows and existing panel artwork', async ({ page }, info) => {
  await installRackApi(page);
  await openRack(page, 22);
  await useMode(page, '设备布局');
  await expect(page.getByText('当前机柜暂无已上架设备')).toBeVisible();
  await useMode(page, '显示机柜');
  const recordVisuals = info.project.name === '1440x900';
  for (const capacity of [22, 37, 42]) {
    await pickRack(page, 'EMPTY-' + capacity);
    await expectFullRackInViewport(page, capacity);
    if (capacity === 42) {
      await page.getByRole('button', { name: '新增设备到 U1', exact: true }).click();
      const placement = page.getByRole('dialog', { name: '上架设备' });
      await expect(placement.getByText('U1', { exact: true })).toBeVisible();
      await placement.getByRole('button', { name: '取消' }).click();
    }
  await zoomRack(page, 60);
    await expectRack(page, descending(capacity), 60);
    if (recordVisuals) {
      if (capacity === 42) await capture(page, info, 'after-42-empty');
      await captureFullRack(page, info, 'empty-' + capacity + 'u');
    }
  }
  await pickRack(page, 'PARTIAL-42');
  await readyImages(page, 5);
  await expectFullRackInViewport(page, 42);
  await expectEndpoints(page, [[1101, 1401], [1103, 1403]]);
  await zoomRack(page, 60);
  await expectRack(page, descending(42), 60);
  await expectEndpoints(page, [[1101, 1401], [1103, 1403]]);
  const dimensions = await stage(page).locator('.rack-device-item').evaluateAll((devices) => devices.map((device) => {
    const height = device.getBoundingClientRect().height;
    const image = device.querySelector('img')!;
    const rect = image.getBoundingClientRect();
    return [height, rect.width, rect.height, image.naturalWidth / image.naturalHeight];
  }));
  expect(dimensions.map(([height]) => height)).toEqual([60, 120, 180, 60, 60]);
  for (const [height, width, imageHeight, aspect] of dimensions) {
    expect(width).toBeCloseTo(mountingWidth(60), 1);
    expect(imageHeight).toBeCloseTo(Math.min(height, width / aspect), 1);
  }
  const hotspotOffset = await port(page, 1101).evaluate((hotspot) => {
    const imageBox = hotspot.closest('.rack-device-image-box')!;
    const image = imageBox.querySelector('img')!.getBoundingClientRect();
    const rect = hotspot.getBoundingClientRect();
    return { x: rect.x - image.x, y: rect.y - image.y, width: image.width, height: image.height };
  });
  expect(hotspotOffset.x).toBeCloseTo(hotspotOffset.width * 0.027, 1);
  expect(hotspotOffset.y).toBeCloseTo(hotspotOffset.height * 0.424, 1);
  if (recordVisuals) {
    await capture(page, info, 'after-42-partial');
    await captureFullRack(page, info, 'standard-42u');
    const visibility = page.locator('.link-mode-select .el-select__wrapper');
    await visibility.click();
    await page.getByRole('option', { name: '不显示链路' }).click();
    await expect(page.locator('.link-path')).toHaveCount(0);
    await stage(page).evaluate(el => el.scrollIntoView({block:'start', inline:'center'}));
    const box = (await stage(page).boundingBox())!;
    await page.screenshot({ path: evidence ? resolve(evidence, 'rail-detail.png') : info.outputPath('rail-detail.png'),
      clip: { x: box.x, y: box.y, width: box.width, height: 395 }, animations: 'disabled' });
    await visibility.click();
    await page.getByRole('option', { name: '全部链路' }).click();
  }
  await zoomRack(page, 72);
  await expectRack(page, descending(42), 72);
  await expectEndpoints(page, [[1101, 1401], [1103, 1403]]);
  if (recordVisuals) await captureFullRack(page, info, 'large-42u');
  await useMode(page, '设备布局');
  await expectRack(page, [40, 36, 35, 32, 31, 30, 28, 1], 60);
  await expect(structure(page).locator('.rack-fold-mark')).toHaveCount(4);
  await expectEndpoints(page, [[1101, 1401], [1103, 1403]]);
  if (recordVisuals) await capture(page, info, 'after-compact');
  await useMode(page, '显示机柜');
  await pickRack(page, 'DENSE-22');
  await readyImages(page, 10);
  await expectFullRackInViewport(page, 22);
  await zoomRack(page, 60);
  await expectRack(page, descending(22), 60);
  if (recordVisuals) await captureFullRack(page, info, 'dense-22u');
});

async function chooseDialogOption(page: Page, label: string, name: string | RegExp) {
  await page.getByRole('dialog').locator('.el-form-item').filter({ has: page.getByText(label, { exact: true }) })
    .locator('.el-select__wrapper').click();
  await page.getByRole('option', { name, exact: typeof name === 'string' }).click();
}

test('keeps links and port actions aligned through scroll, rack switches, and device movement', async ({ page }, info) => {
  const writes = await installRackApi(page);
  await openRack(page, 43);
  await readyImages(page, 5);
  await useMode(page, '显示机柜');
  await expectFullRackInViewport(page, 42);
  const measurements = [await expectEndpoints(page, [[1101, 1401], [1103, 1403]])];
  await zoomRack(page, 60);
  await expect(port(page, 1101)).toHaveClass(/normal/);
  await expect(port(page, 1101)).toHaveAttribute('title', /GE1/);
  await port(page, 1101).hover();
  await port(page, 1101).dblclick();
  await expect(page).toHaveURL(/portId=1101/);
  await expect(page.getByRole('dialog')).toHaveCount(0);
  await zoomRack(page, 72);
  measurements.push(await expectEndpoints(page, [[1101, 1401], [1103, 1403]]));
  await canvas(page).evaluate((element) => element.scrollTo(120, 390));
  await expect.poll(() => canvas(page).evaluate((element) => element.scrollTop)).toBe(390);
  measurements.push(await expectEndpoints(page, [[1101, 1401], [1103, 1403]]));
  await pickRack(page, 'EMPTY-37');
  await expectFullRackInViewport(page, 37);
  await expect(page.locator('.link-path')).toHaveCount(0);
  await pickRack(page, 'PARTIAL-42');
  await readyImages(page, 5);
  measurements.push(await expectEndpoints(page, [[1101, 1401], [1103, 1403]]));
  await zoomRack(page, 60);
  await canvas(page).evaluate((element) => element.scrollTo(0, 0));

  const switchImage = page.getByAltText('SW-1U-11', { exact: true });
  await switchImage.locator('..').click({ position: { x: 240, y: 8 } });
  await expect(page).toHaveURL(/deviceId=11/);
  await switchImage.locator('..').dblclick({ position: { x: 240, y: 8 } });
  await expect(page.getByRole('dialog')).toBeVisible();
  await chooseDialogOption(page, '安装 U 位', 'U39');
  await page.getByRole('dialog').getByRole('button', { name: '保存', exact: true }).click();
  await expect.poll(() => writes.find((write) => write.path === '/api/devices/11')?.data)
    .toMatchObject({ startU: 39, snmpVersion: null, snmpCommunity: null });
  await expect(switchImage.locator('../..')).toHaveCSS('top', '180px');
  measurements.push(await expectEndpoints(page, [[1101, 1401], [1103, 1403]]));
  console.log(info.project.name + ' max port-to-link error (CSS px): ' + Math.max(...measurements).toFixed(3));

  await page.getByRole('button', { name: '新增设备到 U42', exact: true }).click();
  await chooseDialogOption(page, '设备类型', '理线架');
  await chooseDialogOption(page, '设备型号', /CM-1U/);
  await chooseDialogOption(page, '选择设备', /CM-1U-16/);
  await page.getByRole('dialog').getByRole('button', { name: '保存', exact: true }).click();
  await expect.poll(() => writes.find((write) => write.path === '/api/devices/16')?.data.startU).toBe(42);
  await expect(page.getByAltText('CM-1U-16', { exact: true })).toBeVisible();
  await page.getByRole('button', { name: '从机柜移除', exact: true }).click();
  await page.getByRole('button', { name: '确认移除', exact: true }).click();
  await expect.poll(() => writes.find((write) => write.path === '/api/devices/16/rack-placement')?.data)
    .toEqual({ rackId: null, startU: null });
  await expect(page.getByAltText('CM-1U-16', { exact: true })).toHaveCount(0);
});

test('selects, hides, creates and drags planning links with existing permissions and endpoints', async ({ page }, info) => {
  const writes = await installRackApi(page);
  await openRack(page, 43);
  await useMode(page, '设备布局');
  await readyImages(page, 5);
  await expect(page.getByText('链路规划', { exact: true })).toHaveCount(0);
  await expect(page.locator('.rack-ledger').getByRole('heading', { name: '链路台账' })).toBeVisible();
  await expectEndpoints(page, [[1101, 1401], [1103, 1403]]);
  const toggle = page.locator('.link-mode-select .el-select__wrapper');
  await toggle.click();
  await page.getByRole('option', { name: '不显示链路' }).click();
  await expect(page.locator('.link-path')).toHaveCount(0);
  await toggle.click();
  await page.getByRole('option', { name: '全部链路' }).click();
  await expectEndpoints(page, [[1101, 1401], [1103, 1403]]);
  const groups = page.locator('.link-overlay .link-group');
  for (const index of [1, 0]) {
    await groups.nth(index).locator('.link-path').evaluate((path: SVGPathElement) => {
      const pane = path.closest('.rack-left-panel')!;
      const pt = path.getPointAtLength(path.getTotalLength() * 0.43).matrixTransform(path.getScreenCTM()!);
      pane.scrollBy(0, pt.y - pane.getBoundingClientRect().top - pane.clientHeight / 2);
    });
    const point = await groups.nth(index).locator('.link-path').evaluate((element: SVGPathElement) => {
      const p = element.getPointAtLength(element.getTotalLength() * 0.43).matrixTransform(element.getScreenCTM()!);
      return { x: p.x, y: p.y };
    });
    await expect.poll(() => page.evaluate(({ x, y }) => document.elementFromPoint(x, y)?.getAttribute('class'), point))
      .toMatch(/link-(path|halo)/);
    await page.mouse.click(point.x, point.y);
    await expect(groups.nth(index).locator('.link-path')).toHaveClass(/selected/);
    await expect(groups.nth(1 - index)).toHaveClass(/is-muted/);
    await expect(page.locator('.drag-handle')).toHaveCount(index === 0 ? 2 : 0);
  }
  if (info.project.name === '1440x900') {
    const viewport = page.viewportSize()!;
    await page.setViewportSize({ width: 1920, height: 1080 });
    await canvas(page).evaluate((element) => element.scrollTo(0, 110));
    await expect(page.locator('.el-message')).toHaveCount(0);
    await capture(page, info, 'planning');
    await page.setViewportSize(viewport);
    await captureFullRack(page, info, 'planning-rack');
  }
  await page.locator('.drag-handle').first().scrollIntoViewIfNeeded();
  const handle = (await page.locator('.drag-handle').first().boundingBox())!;
  const target = (await port(page, 1102).boundingBox())!;
  await page.mouse.move(handle.x + handle.width / 2, handle.y + handle.height / 2);
  await page.mouse.down();
  await page.mouse.move(target.x + target.width / 2, target.y + target.height / 2, { steps: 5 });
  await page.mouse.up();
  await page.getByRole('button', { name: '确认移动', exact: true }).click();
  await expect.poll(() => writes.find((write) => write.path.endsWith('/endpoint'))?.data)
    .toEqual({ movingEnd: 'SWITCH', targetPortId: 1102, expectedVersion: 3 });
  await expectEndpoints(page, [[1102, 1401], [1103, 1403]]);
  await port(page, 1101).click();
  await expect(port(page, 1402)).toHaveClass(/planning-eligible/);
  await port(page, 1402).click();
  await expect(page.getByRole('dialog', { name: '创建规划' })).toBeVisible();
  await page.getByRole('button', { name: '创建端口链路' }).click();
  await expect.poll(() => writes.find((write) => write.path === '/api/racks/43/planned-links')?.data)
    .toMatchObject({ portAId: 1101, portBId: 1402 });
  await expectEndpoints(page, [[1102, 1401], [1103, 1403], [1101, 1402]]);
});

test('keeps rack inspection read-only for a viewer, including at narrow viewport', async ({ page }) => {
  const writes = await installRackApi(page, 'VIEWER');
  await openRack(page, 43);
  await readyImages(page, 5);
  await useMode(page, '显示机柜');
  await expect(page.getByText('链路规划', { exact: true })).toHaveCount(0);
  await page.locator('.workbench-toolbar').getByText('更多').click();
  await expect(page.getByRole('menuitem', { name: '管理范围', exact: true })).toBeVisible();
  await expect(page.getByRole('menuitem', { name: '管理范围配置' })).toHaveCount(0);
  await page.keyboard.press('Escape');
  await expect(page.getByRole('button', { name: /^新增设备到 U/ })).toHaveCount(0);
  await expect(page.getByRole('button', { name: '从机柜移除' })).toHaveCount(0);
  await expectFullRackInViewport(page, 42);
  await page.getByAltText('SW-1U-11', { exact: true }).locator('..').dblclick();
  await expect(page.getByRole('dialog')).toHaveCount(0);
  await page.setViewportSize({ width: 1000, height: 768 });
  await expectFullRackInViewport(page, 42);
  await zoomRack(page, 72);
  await expect.poll(async () => (await page.locator('.rack-frame').boundingBox())?.width).toBeCloseTo(mountingWidth(72), 1);
  await expect.poll(() => canvas(page).evaluate((element) => element.scrollWidth - element.clientWidth)).toBeGreaterThan(0);
  await canvas(page).evaluate((element) => element.scrollTo(470, 200));
  await expect.poll(() => canvas(page).evaluate((element) => element.scrollLeft)).toBeGreaterThan(0);
  await expectEndpoints(page, [[1101, 1401], [1103, 1403]]);
  expect(writes).toEqual([]);
});

test('fits both rack faces and preserves the wheel anchor, panning and read-only rear', async ({ page }, info) => {
  const writes = await installRackApi(page);
  await openRack(page, 43);
  await useMode(page, '设备布局');
  await expect(page.locator('.rack-rear-stage')).toHaveCount(0);
  await useMode(page, '显示机柜');
  await expectFullRackInViewport(page, 42);
  const rear = page.locator('.rack-rear-stage');
  await expect(rear).toBeInViewport({ ratio: 1 });
  await expect(rear.getByAltText('SW-1U-11 背面')).toHaveAttribute('src', '/device-panels/default-sw-1u-24-rear.png');
  await expect(rear.getByAltText('SW-2U-12 背面')).toHaveAttribute('src', '/device-panels/default-sw-2u-48-rear.png');
  await expect(rear.getByAltText('PP-1U-14 背面')).toHaveAttribute('src', '/device-panels/default-panel-1u-24-rear.png');
  await expect(rear.getByAltText('CM-1U-15 背面')).toHaveAttribute('src', '/device-panels/default-cable-1u-rear.png');
  await expect(rear.locator('button, [role="button"], [data-rack-port-id], .link-path')).toHaveCount(0);
  await expect.poll(() => rear.locator('img').evaluateAll((images: HTMLImageElement[]) =>
    images.every((image) => image.complete && image.naturalWidth > 0))).toBe(true);
  const frontBox = (await stage(page).boundingBox())!;
  const rearBox = (await rear.boundingBox())!;
  expect(rearBox.x - frontBox.x - frontBox.width).toBeCloseTo(60, 1);
  const unitLabelSizes = () => page.locator(
    '.rack-visual-container--dual :is([data-rack-unit="33"], [data-rack-unit="1"]) .rack-u-label'
  ).evaluateAll((labels) => labels.map((label) => Number.parseFloat(getComputedStyle(label).fontSize)));
  const fitLabelSizes = await unitLabelSizes();
  expect(fitLabelSizes).toHaveLength(4);
  expect(rearBox.y).toBeCloseTo(frontBox.y, 1);
  expect(rearBox.height).toBeCloseTo(frontBox.height, 1);
  const frontDevice = (await stage(page).getByAltText('SW-1U-11', { exact: true }).locator('../..').boundingBox())!;
  const rearDevice = rear.getByAltText('SW-1U-11 背面').locator('..');
  expect((await rearDevice.boundingBox())!.y).toBeCloseTo(frontDevice.y, 1);
  expect((await rearDevice.boundingBox())!.height).toBeCloseTo(frontDevice.height, 1);
  await port(page, 1402).click();
  await expect(page).toHaveURL(/portId=1402/);
  const selectedUrl = page.url();
  await rearDevice.dblclick();
  await expect(page).toHaveURL(selectedUrl);
  await expect(page.getByRole('dialog')).toHaveCount(0);
  if (info.project.name === '1440x900') await capture(page, info, 'rack-front-and-rear');

  const viewport = (await canvas(page).boundingBox())!;
  const beforeZoom = (await rear.boundingBox())!;
  const x = beforeZoom.x + beforeZoom.width * 0.6;
  const y = beforeZoom.y + beforeZoom.height * 0.6;
  await page.mouse.move(x, y);
  await page.mouse.wheel(0, -500);
  await expect.poll(async () => (await rear.boundingBox())!.height).toBeGreaterThan(beforeZoom.height * 1.5);
  const anchored = (await rear.boundingBox())!;
  expect(Math.abs(anchored.x + anchored.width * 0.6 - x)).toBeLessThan(2);
  expect(Math.abs(anchored.y + anchored.height * 0.6 - y)).toBeLessThan(2);
  await expect.poll(async () => (await unitLabelSizes()).every((size, index) => size > fitLabelSizes[index])).toBe(true);
  await expectEndpoints(page, [[1101, 1401], [1103, 1403]]);

  await page.mouse.wheel(0, -4000);
  await expect.poll(async () => (await page.locator('.rack-frame').boundingBox())!.height).toBe(42 * 72);
  await canvas(page).evaluate((element) => element.scrollTo(0, 0));
  const dragX = viewport.x + viewport.width * 0.4;
  const dragY = viewport.y + viewport.height * 0.6;
  await page.mouse.move(dragX, dragY);
  await page.mouse.down({ button: 'middle' });
  await page.mouse.move(dragX - 90, dragY - 110, { steps: 6 });
  await page.mouse.up({ button: 'middle' });
  await expect.poll(() => canvas(page).evaluate((element) => [element.scrollLeft, element.scrollTop]))
    .toEqual([90, 110]);

  await page.mouse.wheel(0, 5000);
  await expectFullRackInViewport(page, 42);
  await expect(rear).toBeInViewport({ ratio: 1 });
  await expect.poll(unitLabelSizes).toEqual(fitLabelSizes);
  expect(writes).toEqual([]);
});

test('multi-rack real hotspots, rear, read-only selection, domain drawer and cascade', async ({ page }, info) => {
  const writes = await installRackApi(page);
  const racks = await setupDomain(page);
  await page.route('**/api/dtu-ports/cascades',route=>route.fulfill({json:[{
    orderConfirmed:false,warning:'级联位置未确认',summary:{dtuId:7,code:'DTU-7',controller:{rack:'机柜43'},panels:[
      {panel_id:'PP-1',rack_id:44,panel_rack:'机柜44',start_u:28,address:5,communication:'UNKNOWN'}
    ]}
  }]}));
  const link = { id:27, rack_id:43, switchRackId:43, panelRackId:44,switchRackName:'机柜43',panelRackName:'机柜44',
    crossRack:true,source:'MANUAL',port_a_id:1101,port_b_id:1401,switch_port_name:'GE1',panel_port_name:'P1',verification_state:'UNKNOWN' };
  await page.route('**/api/racks/snapshots?*',route=>route.fulfill({json:racks.map((rack,i)=>{
    const deviceDetails=[device([11,14,16][i],rack.id,28,i===1?1:0)];
    return {rack,deviceDetails,devices:deviceDetails.map(d=>d.device),plannedLinks:i===0?[link]:[],alerts:[],portStatuses:[]};
  }).filter(s=>new URL(route.request().url()).searchParams.get('rackIds')?.split(',').includes(String(s.rack.id)))}));
  await page.route('**/planned-links/precheck',route=>route.fulfill({json:{switchPortId:1102,panelPortId:1402}}));
  await openRack(page,43);
  await useMode(page,'多机柜协同');
  await expect(page.locator('.stage article')).toHaveCount(3);
  await expect(page.locator('.stage article header b')).toHaveText(['同名柜 · R43 · 42U','同名柜 · R44 · 42U','同名柜 · R45 · 42U']);
  await useMode(page,'概览');
  await expect(page.getByText('紧凑',{exact:true})).toHaveCount(0);
  await expect.poll(() => page.locator('.stage .rack-frame').evaluateAll(frames => frames.every(frame => {
    const box = frame.getBoundingClientRect();
    const viewport = frame.closest('.viewport')!.getBoundingClientRect();
    return box.height > 0 && box.top >= viewport.top && box.bottom <= viewport.bottom
      && Math.abs(box.height / box.width - 42 * 44.45 / 482.6) < 0.01;
  }))).toBe(true);
  await page.locator('.choice .el-checkbox').filter({hasText:'同名柜 · R45'}).click();
  await expect(page.locator('.stage article')).toHaveCount(2);
  await expect(page.locator('.stage .rack-frame').last()).toBeInViewport({ratio:1});
  await page.screenshot({path:info.outputPath('fit.png'),animations:'disabled'});
  await expect(page.getByText(/跨柜规划 1$/)).toBeVisible();
  const check = async () => expect.poll(()=>page.evaluate(()=>{
    const line=document.querySelector<SVGPathElement>('.business path');
    if(!line) return 999;
    return Math.max(...[1101,1401].map((id,i)=>{
      const p=line.getPointAtLength(i*line.getTotalLength()).matrixTransform(line.getScreenCTM()!);
      const box=document.querySelector('[data-rack-port-id="'+id+'"]')!.getBoundingClientRect();
      return Math.hypot(p.x-box.x-box.width/2,p.y-box.y-box.height/2);
    }));
  })).toBeLessThan(2);
  await check();
  const pane = page.locator('.workbench-inspector');
  await expect(pane).toBeHidden();
  await page.locator('.badge').click();
  await check();
  await expect(pane).toBeHidden();
  await check();
  await page.getByText('＋',{exact:true}).click();
  await check();
  await page.getByText('看背面').first().click();
  await expect(port(page,1101)).toHaveCount(0);
  await expect(page.locator('.business path')).toHaveCount(0);
  await page.getByText('看正面').first().click();
  await check();
  await page.screenshot({path:info.outputPath('multi.png')});
  await port(page,1102).click();
  await port(page,1402).click();
  await page.route('**/api/racks/snapshots?*', route=>route.fulfill({status:503,json:{message:'读取快照失败'}}));
  await page.getByRole('button',{name:'刷新',exact:true}).first().evaluate((button: HTMLElement) => button.click());
  await expect(page.locator('.planning-dialog')).toBeHidden();
  await expect(page.getByText(/数据可能已过期/).first()).toBeVisible();
  await expect(page.locator('.stage article')).toHaveCount(2);
  await expect(page.locator('.endpoint-planning-section')).toHaveCount(0);
  await useMode(page,'更多');
  await useMode(page,'管理范围配置');
  await expect(page.getByText('解除人工关联',{exact:true})).toBeVisible();
  await page.keyboard.press('Escape');
  await useMode(page,'RS-485 级联');
  await expect(page.getByText('级联位置未确认')).toBeVisible();
  await expect(page.locator('.node')).toHaveCount(1);
  await expect(page.locator('.node')).toContainText('同名柜 · R44');
  await expect(page.locator('.controller')).toContainText('同名柜 · R43');
  await expect(page.locator('.node.confirmed')).toHaveCount(0);
  await expect(page.locator('.workbench-inspector')).toBeHidden();
  await page.route('**/api/dtu-ports/cascades',route=>route.fulfill({json:[{
    orderConfirmed:true,cascadeBoundary:{lastOnline:1,firstAffected:2,end:2},
    summary:{dtuId:7,code:'DTU-7',dtuStatus:'ONLINE',controller:{rack:'同名柜',startU:32},panels:[
      {id:1,position:1,panel_id:'PP-1',rack_id:43,start_u:28,address:5,communication:'ONLINE'},
      {id:2,position:2,panel_id:'PP-2',rack_id:44,start_u:14,address:8,communication:'OFFLINE'}
    ]}
  }]}));
  await page.getByRole('button',{name:'刷新',exact:true}).first().click();
  await expect(page.locator('.node.confirmed')).toHaveCount(2);
  await expect(page.locator('.node.fault')).toContainText('PP-2');
  await expect(page.getByText(/疑似故障边界/)).toContainText('同名柜 · R43 → 同名柜 · R44');
  await expect(page.locator('.body > .el-loading-mask:visible')).toHaveCount(0);
  await expect(page.locator('.topology img')).toHaveCount(3);
  await expect.poll(()=>page.locator('.topology img').evaluateAll(images =>
    images.every(image => (image as HTMLImageElement).naturalWidth>0))).toBe(true);
  await page.screenshot({path:info.outputPath('bus.png'),animations:'disabled'});
});

async function setupDomain(page: Page) {
  const racks = [43,44,45].map(id=>({id,code:'R'+id,name:'同名柜',capacityU:42,buildingId:1}));
  const members = racks.map((r,i)=>({rack_id:r.id,dtu_id:7,code:'DTU-7',sources:['HOST','PANEL_CONTROL','MANUAL'][i],panel_count:i===1?1:0}));
  await page.route('**/api/dtu-management-domains',route=>route.fulfill({json:{
    racks:racks.map(r=>({rack_id:r.id,rack_name:r.name,code:r.code,building_id:1,path:'一楼 / '+r.name,default_dtu_id:7,domain_label:'DTU-7'})),
    controllers:[{id:7,code:'DTU-7',building_id:1,customer_id:'QA',rack_id:43}],members
  }}));
  return racks;
}

test('multi-rack routes dense rows and follows off-page links over the middle rack', async ({ page }, info) => {
  const writes = await installRackApi(page);
  const racks = await setupDomain(page);
  await page.route('**/api/dtu-ports/cascades',route=>route.fulfill({json:[]}));
  const links = Array.from({length:7}, (_,i) => ({
    id:101+i,rack_id:43,switchRackId:43,panelRackId:i<6?44:45,crossRack:true,source:'MANUAL',
    port_a_id:1101+i,port_b_id:(i<6?1401:1601)+i,switch_port_name:'GE'+(i+1),panel_port_name:'P'+(i+1)
  }));
  await page.route('**/api/racks/snapshots?*',route=>route.fulfill({json:racks.map((rack,i)=>{
    const d=device([11,14,16][i],rack.id,28,i?1:0);
    d.ports=links.map((l,j)=>({...d.ports[0], id:d.device.id*100+j+1,port_id:j+1,
      port_name:i?l.panel_port_name:l.switch_port_name,xRatio:.1+j*.1,widthRatio:.05,heightRatio:.6}));
    return {rack,deviceDetails:[d],devices:[d.device],plannedLinks:i?[]:links,alerts:[],portStatuses:[]};
  })}));
  await openRack(page,43);
  await useMode(page,'多机柜协同');
  const badges = page.locator('.stage .badge');
  await expect(badges).toHaveCount(6);
  await expect(page.locator('.multi .tools')).toContainText('共 7 条');
  await expect(page.locator('.stage mask rect[fill="black"]')).toHaveCount(21);
  await expect.poll(()=>badges.evaluateAll(nodes=>nodes.every((n,i)=>!i ||
    n.getBoundingClientRect().top > nodes[i-1].getBoundingClientRect().bottom))).toBe(true);
  await page.screenshot({path:info.outputPath('dense.png'),animations:'disabled'});
  await port(page,1107).click();
  const bridge = page.locator('.business[data-link="107"] path');
  await expect(bridge).toHaveCount(1);
  await expect(port(page,1107)).toHaveClass(/selected/);
  await expect(port(page,1607)).toHaveClass(/selected/);
  await expect.poll(()=>bridge.evaluate((node:SVGPathElement)=>{
    const rack=document.querySelectorAll('.stage .rack-frame')[1].getBoundingClientRect();
    const mid=node.getPointAtLength(node.getTotalLength()/2).matrixTransform(node.getScreenCTM()!);
    return mid.x > rack.left && mid.x < rack.right && mid.y < rack.top;
  })).toBe(true);
  await page.screenshot({path:info.outputPath('bridge.png'),animations:'disabled'});
  await page.locator('.multi .btn-prev').click();
  await expect(badges).toHaveCount(6);
  await port(page,1107).click();
  await expect(bridge).toHaveCount(1);
  await page.locator('.multi .btn-prev').click();
  await page.keyboard.press('Escape');
  await expect(page.locator('.selected-link-detail')).toBeHidden();
  await page.getByText('取消高亮',{exact:true}).click();
  await expect(page.locator('.workbench-inspector')).toBeHidden();
  await page.locator('.trace input').fill('GE7');
  await page.getByRole('option',{name:/#107/}).click();
  await expect(bridge).toHaveCount(1);
  await page.locator('.multi .btn-prev').click();
  await page.locator('.order').last().getByText('上移').click();
  await expect(page.locator('.workbench-inspector')).toBeHidden();
  await expect(page.locator('.stage article header b').nth(1)).toContainText('R45');
  await expect(badges).toHaveCount(0);
  await expect(page.locator('.business path')).toHaveCount(6);
  expect(writes).toEqual([]);
});

test('preserves canvas during sixty seconds of heartbeat and RFID updates', async ({ page }, info) => {
  test.skip(info.project.name !== '1440x900');
  test.setTimeout(170000);
  await installRackApi(page);
  await page.route('**/api/realtime/tickets', r => r.fulfill({ json: { ticket: 'test' } }));
  let connected = 0;
  const listeners = new Set<(event: string) => void>();
  await page.routeWebSocket(/\/ws\/racks/, ws => { connected++; const send = (event: string) => ws.send(event); listeners.add(send); ws.onClose(() => listeners.delete(send)); });
  let full = 0;
  let reads = 0;
  let red = false;
  page.on('request', r => { if (r.url().includes('/43/visualization')) full++; });
  await page.route('**/api/racks/43/port-statuses', r => {
    reads++;
    return r.fulfill({ json: [{ portId: 1402, state: 'IDLE', rfid: {
      displayStatus: red ? 'ILLEGAL_CONNECT' : 'IDLE', warning: red ? '未规划端口插入标签' : null,
      sampledAt: Date.now(), uid: red ? '1122334455667788' : null
    } }] });
  });
  await page.route('**/api/racks/43/planned-links', r => r.fulfill({ json: [] }));
  for (const before of baseline ? [true, false] : [false]) {
    const prior = connected;
    await openRack(page, 43, before ? baseline : undefined);
    await readyImages(page, 5);
    await expect.poll(() => connected).toBeGreaterThan(prior);
    await page.waitForLoadState('networkidle');
    await expect.poll(() => listeners.size).toBeGreaterThan(0);
    await capture(page, info, before ? 'rack-before' : 'rack-after');
    await page.evaluate(() => {
      const pane = document.querySelector('.rack-canvas-pane')!;
      const stats = { masks: 0, images: 0, port: pane.querySelector('[data-rack-port-id="1402"]') };
      Object.assign(window, { rackStats: stats });
      pane.addEventListener('load', () => stats.images++, true);
      new MutationObserver(records => {
        for (const record of records) for (const n of record.addedNodes)
          if (n instanceof HTMLElement && n.matches('.el-loading-mask')) stats.masks++;
      }).observe(pane, { childList:true, subtree:true });
    });
    full = reads = 0;
    const times: number[] = [];
    const began = Date.now();
    for (let i = 0; i < 120; i++) {
      red = i % 2 === 0;
      const start = Date.now();
      for (const type of ['DTU_HEARTBEAT', 'RFID_STATUS_CHANGED', 'LINK_VERIFICATION_CHANGED'])
        for (const notify of listeners) notify(JSON.stringify({ rackId:43, type, data:{ dtuId:7, plannedLinkId:1 } }));
      if (!before) {
        await page.waitForFunction(expected => document.querySelector('[data-rack-port-id="1402"]')?.classList.contains('illegal-connect') === expected, red, { timeout: 2000 });
        times.push(Date.now()-start);
      }
      await page.waitForTimeout(Math.max(1, began + (i+1)*500 - Date.now()));
    }
    const stats = await page.evaluate(() => {
      const { masks, images, port } = (window as any).rackStats;
      return { masks, images, stable: port === document.querySelector('[data-rack-port-id="1402"]') };
    });
    console.log({ before, full, reads, ...stats, p95:times.sort((a,b)=>a-b)[113], elapsed:Date.now()-began });
    if (!before) {
      expect(stats).toEqual({ masks:0, images:0, stable:true });
      expect(full).toBe(0);
      expect(times[113]).toBeLessThan(1000);
    }
  }
});

test('requires operator approval and separate clearance before sending the reviewed DTU mapping', async ({ page }) => {
  await installRackApi(page, 'ADMIN', true);
  const confirmations: unknown[] = [];
  let queries = 0;
  await page.route('**/api/racks/43/mapping-sync/**', route => {
    const url = route.request().url();
    if (url.endsWith('/live-preview')) return route.fulfill({ json: { queryId: ++queries } });
    if (url.endsWith('/confirm')) {
      confirmations.push(route.request().postDataJSON());
      return route.fulfill({ json: { commandId: 77, mappingCount: 1 } });
    }
    if (url.endsWith('/commands/77')) return route.fulfill({ json: { status: 'success', terminal: true } });
    return route.fulfill({ json: {
      queryId: queries, reviewId: 'review', rackId: 43, dtuId: 7, dtuCode: 'DTU-QA', status: 'success',
      outsideCurrentRackPortCount: 1, ports: [{ id: 65, panel_id: 'PANEL_QA_1', port_no: 1,
        expected_jumper_uid: '1122334455667788', observed_uid: null, physical_payload_timestamp: Date.now(),
        raw_dtu_status: 'DISCONNECTED', changed: queries < 3 },
        { id: 66, panel_id: 'PANEL_QA_2', port_no: 1, observed_uid: '8877665544332211', changed: false }]
    } });
  });
  await openRack(page, 43);
  const collect = async () => {
    await page.getByText(/DTU 期望映射下发/).click();
    await page.getByText(/采集 DTU-QA/).click();
    await page.getByText(/全选配线架/).click();
    await expect(page.getByRole('dialog')).not.toContainText('8877665544332211');
    await page.getByText(/显示一致项/).click();
    await expect(page.getByRole('dialog')).toContainText('8877665544332211');
    await page.locator('.el-checkbox__label').filter({hasText:'PANEL_QA_2'}).click();
    await expect(page.getByRole('dialog')).not.toContainText('8877665544332211');
    await expect(page.getByRole('dialog')).toContainText('1122334455667788');
  };
  await collect();
  await page.getByRole('dialog').getByText('取消').click();
  await expect(page.getByRole('dialog')).toBeHidden();
  expect(confirmations).toEqual([]);
  await collect();
  const submit = page.getByText('确认全量下发');
  await expect(submit).toBeDisabled();
  await page.getByText('批准', { exact: true }).click();
  await expect(submit).toBeDisabled();
  await page.getByText(/确认清除 1 个/).click();
  await submit.click();
  expect(confirmations).toEqual([]);
  await page.locator('.el-message-box .el-button--primary').click();
  await expect.poll(() => queries).toBe(3);
  expect(confirmations).toEqual([{ queryId: 2, reviewId: 'review', panelIds: ['PANEL_QA_1'], approvedIds: [65], confirmClear: true }]);
  await expect(page.getByText(/未独立读回设备期望配置/)).toBeVisible();
});

test('preserves the ledger size and selection across collapse and canvas fullscreen', async ({ page }) => {
  await installRackApi(page);
  await openRack(page, 43);
  await port(page, 1101).click();
  const handle = page.getByRole('separator', { name: '调整链路台账高度' });
  await expect.poll(() => canvas(page).evaluate(e => e.clientHeight)).toBeGreaterThanOrEqual(300);
  const initial = Number(await handle.getAttribute('aria-valuenow'));
  const box = (await handle.boundingBox())!;
  await page.mouse.move(box.x + box.width / 2, box.y + box.height / 2);
  await page.mouse.down();
  await page.mouse.move(box.x + box.width / 2, box.y + box.height / 2 - 24);
  await page.mouse.up();
  const adjusted = Number(await handle.getAttribute('aria-valuenow'));
  if (page.viewportSize()!.height >= 900) expect(adjusted).toBe(204);
  expect(adjusted).toBeGreaterThanOrEqual(initial);
  expect(adjusted).toBeLessThanOrEqual(initial + 24);
  expect(await canvas(page).evaluate(e=>e.clientHeight)).toBeGreaterThanOrEqual(300);
  await handle.press('ArrowDown');
  await expect(handle).toHaveAttribute('aria-valuenow', String(adjusted - 24));
  await page.getByText('收起台账').click();
  await expect(page.locator('.ledger-body')).toBeHidden();
  await page.getByText('展开台账').click();
  await page.getByText('全屏').click();
  await expect(page.locator('.rack-ledger')).toBeHidden();
  await page.getByText('退出全屏').click();
  await expect(handle).toHaveAttribute('aria-valuenow', String(adjusted - 24));
  await expect(page).toHaveURL(/portId=1101/);
});

const record = process.env.RACK_VIDEO === '1';
if (record) test.use({ video: { mode: 'on', size: { width: 1440, height: 900 } } });

test.describe('rack viewport acceptance', () => {
  for (const mode of ['single', 'multi']) test(mode + ' wheel, pan and ledger', async ({ page }, info) => {
    const writes = await installRackApi(page, 'ADMIN', true);
    const racks = await setupDomain(page);
    const multi = mode === 'multi';
    const sockets = new Map<number, (event: object) => void>();
    await page.route('**/api/realtime/tickets', r => r.fulfill({ json: { ticket: 'test' } }));
    await page.routeWebSocket(/\/ws\/racks/, ws => {
      const id = Number(new URL(ws.url()).searchParams.get('rackId'));
      sockets.set(id, event => ws.send(JSON.stringify({rackId:id,...event})));
    });
    const link = { id:27, rack_id:43, switchRackId:43, panelRackId:44, crossRack:true, source:'MANUAL',
      port_a_id:1101, port_b_id:1401, switch_device_id:'SW-1U-11', panel_device_id:'PP-1U-14',
      switch_port_name:'GE1', panel_port_name:'P1', verification_state:'UNKNOWN', dtu_id:7, dtu_code:'DTU-7' };
    await page.route('**/api/racks/snapshots?*', route => route.fulfill({ json: racks.slice(0,2).map((rack,i) => {
      const deviceDetails = [device(i ? 14 : 11,rack.id,i ? 39 : 40,i),device(20+i,rack.id,37,3),device(30+i,rack.id,34,2)];
      return { rack,deviceDetails,devices:deviceDetails.map(d=>d.device),plannedLinks:[link],alerts:[],portStatuses:[] };
    }) }));
    if (multi) await page.goto('/racks?view=multi&racks=43,44');
    else await openRack(page,43);
    await expect.poll(() => sockets.size, {timeout:2000}).toBe(multi ? 2 : 1);
    const pane = multi ? page.locator('.multi .viewport') : canvas(page);
    const frame = pane.locator('.rack-stage').first();
    await expect(frame).toBeVisible();
    await expect(page.locator('.ledger-body tbody tr')).toHaveCount(multi ? 0 : 2);
    if (multi) {
      await expect(page.locator('.badge')).toHaveCount(1);
      await expect(page.locator('.stage article > button')).toHaveCount(0);
    } else await expectFullRackInViewport(page,42);
    await page.waitForLoadState('networkidle');
    expect(await pane.evaluate(el=>el.clientHeight)).toBeGreaterThanOrEqual(300);
    expect(await page.locator('.workspace').evaluate(el=>el.scrollHeight-el.clientHeight)).toBeLessThanOrEqual(1);
    await page.screenshot({path:info.outputPath(mode+'.png'),animations:'disabled'});
    const pause = async (ms:number) => { if (record) await page.waitForTimeout(ms); };
    if (record) await page.evaluate(() => {
      const cursor = document.createElement('div');
      cursor.style.cssText = 'position:fixed;pointer-events:none;z-index:9999;border:2px solid #1565db;border-radius:50%;width:20px;height:20px;transform:translate(-50%,-50%);display:none';
      document.body.append(cursor);
      for (const type of ['pointermove','pointerdown','pointerup','wheel']) document.addEventListener(type,e=>{
        const event = e as MouseEvent;
        Object.assign(cursor.style,{display:'block',left:event.clientX+'px',top:event.clientY+'px',
          background:event.buttons?'#f28b30bc':'#236de733'});
      },true);
    });
    await pause(700);
    if (multi) await useMode(page,'概览');
    else await page.locator('.rack-view-toolbar').getByText('正面',{exact:true}).click();
    await pause(700);
    const before = (await frame.boundingBox())!;
    const x = Math.round(before.x + before.width*0.52);
    const y = Math.round(before.y + before.height*0.23);
    await page.mouse.move(x,y);
    for (let i=0;i<9;i++) {
      await page.mouse.wheel(0,-85);
      await page.waitForTimeout(record ? 135 : 35);
    }
    const after = (await frame.boundingBox())!;
    expect(after.height).toBeGreaterThan(before.height*2);
    for (const axis of ['x','y'] as const) {
      const pt = axis==='x' ? x : y;
      const dim = axis==='x' ? 'width' : 'height';
      expect(Math.abs(after[axis]+(pt-before[axis])*after[dim]/before[dim]-pt)).toBeLessThan(6);
    }
    const scroll = () => pane.evaluate(el=>el.scrollTop);
    const top = await scroll();
    await page.mouse.down();
    for (let i=1;i<=20;i++) {
      await page.mouse.move(x+4*i,y+5*i);
      await pause(35);
    }
    await page.mouse.up();
    await expect.poll(scroll).toBe(top-100);
    const panelRack = multi ? 44 : 43;
    const marker = port(page,1402);
    const previous = await marker.elementHandle();
    const state = () => pane.evaluate(el=>[el.scrollLeft, el.scrollTop, el.querySelector('.rack-stage')!.clientHeight]);
    const original = await state();
    const notify = sockets.get(panelRack)!;
    notify({type:'DTU_HEARTBEAT',data:{dtuId:7,onlineStatus:'ONLINE',heartbeatTime:new Date().toISOString()}});
    for (const [displayStatus, color] of [
      ['CORRECT','34, 197, 94'], ['ILLEGAL_DISCONNECT','59, 130, 246'], ['ILLEGAL_CONNECT','239, 68, 68'],
      ['CORRECT','34, 197, 94'], ['UNKNOWN','234, 179, 8'], ['IDLE','148, 163, 184']
    ]) {
      notify({type:'PORT_STATUS_CHANGED',data:{portId:1402,state:'IDLE',rfid:{
        sampledAt:Date.now(),displayStatus,evidenceFresh:displayStatus !== 'UNKNOWN'
      }}});
      await expect(marker).toHaveCSS('background-color', 'rgb(' + color + ')');
      expect(await previous!.evaluate(el=>el.isConnected)).toBe(true);
      expect(await state()).toEqual(original);
    }
    await pause(550);
    for (let i=0;i<5;i++) {
      await page.mouse.wheel(0,90);
      await page.waitForTimeout(record ? 140 : 35);
    }
    await expect.poll(async ()=>(await frame.boundingBox())!.height).toBeLessThan(after.height);
    if (!multi) {
      await zoomRack(page, 'fit');
      await page.locator('.rack-view-toolbar').getByText('背面',{exact:true}).click();
      const rear = page.locator('.rack-rear-stage');
      const height = (await rear.boundingBox())!.height;
      await rear.hover();
      await page.mouse.wheel(0,-320);
      await expect.poll(async ()=>(await rear.boundingBox())!.height).toBeGreaterThan(height);
      await pause(600);
      await zoomRack(page, 'fit');
      await useMode(page,'双面');
    }
    await pause(500);
    if (multi) {
      await useMode(page,'全屏');
      await page.locator('.badge').click();
      await expect(page.locator('.workbench-layout')).toHaveClass(/is-fullscreen/);
      await useMode(page,'退出全屏');
      expect(writes).toEqual([]);
      return;
    }
    const row = page.locator('.ledger-body tbody tr').first();
    await row.getByText('定位').click();
    await expect(row).toHaveClass(/link-ledger-row--selected/);
    await expect(page.locator('.selected-link-detail')).toHaveCount(0);
    await pause(550);
    await row.getByText('详情').click();
    await expect(page.locator('.selected-link-detail')).toBeVisible();
    await page.getByText('更多操作').click();
    await expect(page.getByRole('menuitem', {name:'移动端点'})).toBeVisible();
    await page.getByText('更多操作').click();
    await expect(page.getByRole('menuitem', {name:'移动端点'})).toBeHidden();
    await pause(1200);
    await page.keyboard.press('Escape');
    await expect(page.locator('.selected-link-detail')).toBeHidden();
    await page.getByText('收起台账').click();
    await pause(600);
    await page.getByText('展开台账').click();
    await pause(800);
    expect(writes).toEqual([]);
  });
});

test('fits one and eight empty racks and constrains an oversized saved ledger', async ({page}) => {
  await installRackApi(page,'VIEWER');
  const subscriptions = new Set<string>();
  await page.route('**/api/realtime/tickets',r=>r.fulfill({json:{ticket:'test'}}));
  await page.routeWebSocket(/\/ws\/racks/,ws=>{subscriptions.add(new URL(ws.url()).searchParams.get('rackId')!);});
  await page.addInitScript(() => localStorage.setItem('smart_patch_ui.rack-ledger.1.multi', JSON.stringify({height:9000})));
  const racks = Array.from({length:8}, (_,i)=>({id:43+i,capacityU:i%2 ? 42 : 22,code:'R'+i,name:'空柜'+i}));
  await page.route('**/api/dtu-management-domains', r=>r.fulfill({json:{
    controllers:[],members:[],racks:racks.map(rack=>({rack_id:rack.id,rack_name:rack.name,code:rack.code,path:rack.name,building_id:1}))
  }}));
  await page.route('**/api/racks/snapshots?*',r=>{
    const ids = new URL(r.request().url()).searchParams.get('rackIds')!.split(',').map(Number);
    return r.fulfill({json:racks.filter(rack=>ids.includes(rack.id)).map(rack=>({
      rack,devices:[],deviceDetails:[],plannedLinks:[],portStatuses:[],alerts:[]
    }))});
  });
  for (const count of [1,8]) {
    subscriptions.clear();
    await page.goto('/racks?view=multi&racks='+racks.slice(0,count).map(r=>r.id).join(','));
    await expect(page.locator('.stage article')).toHaveCount(count);
    await expect.poll(()=>subscriptions.size,{timeout:2000}).toBe(count);
    await expect(page.locator('.ledger-bar').getByText('新建链路')).toHaveCount(0);
    const viewport = page.locator('.multi .viewport');
    await expect.poll(()=>viewport.evaluate(el=>el.clientHeight)).toBeGreaterThanOrEqual(300);
    await useMode(page,'概览');
    await expect.poll(()=>viewport.evaluate(el=>el.scrollWidth-el.clientWidth)).toBeLessThanOrEqual(1);
    await expect(page.locator('.stage .rack-frame').last()).toBeInViewport({ratio:1});
  }
});

test('cascade keeps physical order, separates missing evidence and supports navigation',async ({page})=>{
  await installRackApi(page);
  await setupDomain(page);
  const panels = [43,44,43].map((rack_id,i)=>({id:i+1,panel_id:'PP-'+i,rack_id,
    position:i+1,start_u:28-i,address:i+5,communication:'ONLINE',device_id:14+i}));
  await page.route('**/api/dtu-ports/cascades', r=>r.fulfill({json:[
    {orderConfirmed:true,summary:{dtuId:7,code:'DTU-7',dtuStatus:'ONLINE',controller:{startU:32},panels}},
    {orderConfirmed:false,warning:'上报位置不连续',summary:{dtuId:8,code:'DTU-8',dtuStatus:'UNKNOWN',controller:{},panels:[
      {position:3,address:3,register_missing:true,communication:'UNKNOWN'},
      {position:5,address:5,runtime_missing:true,communication:'UNREACHABLE',device_id:32}
    ]}}
  ]}));
  await page.goto('/racks?view=cascade');
  await expect(page.locator('.node.confirmed')).toHaveCount(3);
  await expect(page.locator('.node')).toHaveText([/R43/,/R44/,/R43/]);
  await expect(page.locator('.rack-ledger,.body table')).toHaveCount(0);
  await expect(page.getByText('查看 DTU 监控')).toHaveAttribute('href','/workbench/dtu-monitor');
  await page.locator('.bus-choice').last().click();
  await expect(page.locator('.controller')).toContainText('在线 0 · 离线 0 · 未知或不可达 2');
  await expect(page.locator('.node.confirmed,.node.fault')).toHaveCount(0);
  await expect(page.locator('.node')).toHaveText([/位置 3.*注册缺报/,/位置 5.*运行缺报.*未上架/]);
  await page.locator('.bus-choice').first().click();
  await useMode(page,'全屏');
  await page.locator('.graph').hover();
  await page.mouse.wheel(0,-460);
  const area = page.locator('.topology');
  await expect.poll(()=>area.evaluate(e=>e.scrollWidth-e.clientWidth)).toBeGreaterThan(100);
  const before = await area.evaluate(e=>e.scrollLeft);
  const rect = (await area.boundingBox())!;
  await page.mouse.move(rect.x+rect.width/2,rect.y+10);
  await page.mouse.down();
  await page.mouse.move(rect.x+rect.width/2-80,rect.y+10,{steps:6});
  await page.mouse.up();
  await expect.poll(()=>area.evaluate(e=>e.scrollLeft)).toBe(before+80);
  await useMode(page,'退出全屏');
  await page.locator('.node').first().click();
  await expect(page).toHaveURL(/rackId=43.*deviceId=14/);
  await expect(page.locator('.rack-right-panel')).toContainText('PP-1U-14');
});

test('blocks DTU mapping confirmation after incomplete live sampling', async ({page})=>{
  await installRackApi(page,'ADMIN',true);
  const posts:string[]=[];
  await page.route('**/api/racks/43/mapping-sync/**',r=>{
    const path = new URL(r.request().url()).pathname;
    if (r.request().method()==='POST') posts.push(path);
    return r.fulfill({json:path.endsWith('live-preview') ? {queryId:45} :
      {status:'timeout',message:'硬件采样超时',missing:['PP-1']}});
  });
  await openRack(page,43);
  await page.getByText(/DTU 期望映射下发/).click();
  await page.getByText(/采集 DTU-QA/).click();
  await expect(page.getByText(/硬件采样超时.*PP-1/)).toBeVisible();
  await expect(page.getByText('确认全量下发')).toBeHidden();
  expect(posts).toEqual(['/api/racks/43/mapping-sync/dtus/7/live-preview']);
});

test('restores a selected port after reconnect and rapid rack changes',async ({page})=>{
  await installRackApi(page);
  await page.route('**/api/realtime/tickets',r=>r.fulfill({json:{ticket:'test'}}));
  let connections=0;
  let closeSocket: (()=>Promise<void>) | undefined;
  await page.routeWebSocket(/\/ws\/racks/,ws=>{
    connections++;
    closeSocket=()=>ws.close();
  });
  await openRack(page,43);
  await zoomRack(page, 60);
  await port(page,1402).click();
  await expect(page).toHaveURL(/portId=1402/);
  const before=connections;
  const refresh = page.waitForResponse(r=>r.url().includes('/43/visualization'));
  await closeSocket!();
  await expect(page.getByText(/实时连接中断/)).toBeVisible();
  await refresh;
  expect(connections).toBeGreaterThan(before);
  await expect(page.getByText(/实时连接中断/)).toBeHidden();
  await expect(port(page,1402)).toHaveClass(/selected/);
  await expectRack(page,descending(42),60);
  await page.route('**/api/racks/22/visualization',async r=>{
    await new Promise(resolve=>setTimeout(resolve,300));
    await r.fallback();
  });
  const late = page.waitForResponse(r=>r.url().includes('/22/visualization'));
  await pickRack(page,'EMPTY-22');
  await pickRack(page,'EMPTY-37');
  await late;
  await expectFullRackInViewport(page, 37);
  await expect(page).toHaveURL(/rackId=37/);
});

test('keeps cross-rack and direct links read-only in overview',async ({page})=>{
  const writes=await installRackApi(page);
  const racks=await setupDomain(page);
  const plan={id:27,version:4,rack_id:43,switchRackId:43,panelRackId:44,crossRack:true,source:'MANUAL',
    port_a_id:1101,port_b_id:1401,switch_port_name:'GE1',panel_port_name:'P1',verification_state:'UNKNOWN'};
  const direct={id:28,rack_id:43,switchRackId:43,port_a_id:1102,source:'MANUAL',verification_state:'DIRECT',info_point_code:'IP-A'};
  await page.route('**/api/racks/snapshots?*',r=>r.fulfill({json:racks.slice(0,2).map((rack,i)=>{
    const deviceDetails=[device(i ? 14 : 11,rack.id,40,i)];
    return {rack,deviceDetails,devices:deviceDetails.map(d=>d.device),plannedLinks:i?[]:[plan,direct],portStatuses:[],alerts:[]};
  })}));
  await page.goto('/racks?view=multi&racks=43,44');
  await expect(page.locator('.stage article')).toHaveCount(2);
  await expect(page.getByText(/^(详情|布线操作|标准|放大|新建链路)$/)).toHaveCount(0);
  await expect(page.locator('.ledger-body, .workbench-inspector')).toHaveCount(0);
  await port(page,1101).click();
  await expect(port(page,1401)).toHaveClass(/selected/);
  expect(writes).toEqual([]);
});

test('link drawer separates samples and requests fresh single-link mapping data', async ({ page }, info) => {
  const writes = await installRackApi(page, 'ADMIN', true);
  let update: (() => void) | undefined;
  await page.route('**/api/realtime/tickets', r => r.fulfill({ json: { ticket: 'test' } }));
  await page.routeWebSocket(/\/ws\/racks/, ws => {
    update = () => ws.send(JSON.stringify({ rackId: 43, type: 'PORT_STATUS_CHANGED', data: {
      portId: 1401, plannedLinkId: 1, state: 'ERROR',
      rfid: { uid: '9988776655443322', sampledAt: Date.parse('2026-12-22T02:24:35Z'),
        warning: '实测 UID 与期望不符', displayStatus: 'ILLEGAL_CONNECT', evidenceFresh: true }
    }}));
  });
  let reads = 0;
  await page.route('**/api/link-health?*', route => {
    expect(new URL(route.request().url()).searchParams.get('linkId')).toBe('1');
    reads++;
    return route.fulfill({ json: { total: 1, alerts: [], rows: [{
      planned_link_id: 1, status: 'FAULT', computed_at: '2026-12-22T10:24:16',
      evidence: { management: 'ONLINE', business: 'DOWN', rfid: 'CORRECT', diagnosis: 'TERMINAL_OR_CABLE',
        uid: 'AABB112233445566', panel_observed_at: '2026-12-22T10:24:08', last_poll_time: '2026-12-22T10:24:12',
        terminal: 'LOST', expected_mac: '02:3A:7B:21:46:10' },
      timeline: [{ id: 1, observed_at: '2026-12-22T02:24:08Z', trap_id: 721, port_check: 'DOWN',
        checked_at: '2026-12-22T10:24:12', diagnosis: 'TERMINAL_OR_CABLE' }]
    }] } });
  });
  await openRack(page, 43);
  expect(reads).toBe(0);
  const ledger = page.locator('.ledger-body');
  await expect(ledger.getByText('管理 / 操作', { exact: true })).toBeVisible();
  await expect(ledger.locator('.switch-observation')).toHaveText(['UP/UP', 'UP/DOWN']);
  await expect(ledger.locator('.switch-observation').first()).toHaveAttribute('title', /10:24:30/);
  await page.locator('.ledger-body tbody tr').first().getByText('详情').click();
  const drawer = page.getByRole('dialog', { name: '链路详情与诊断' });
  await expect(drawer.locator('.states')).toContainText('DOWN');
  await expect(drawer.locator('.states')).toContainText('正确连接');
  const pane = drawer.getByRole('tabpanel');
  await expect(pane).toContainText('10:24:08');
  await expect(pane).toContainText('10:24:10');
  await expect(pane).toContainText('CCDD3344');
  await expect(pane).toContainText('采样时间未知');
  await expect.poll(() => !!update).toBe(true);
  update!();
  await expect(drawer.locator('.states')).toContainText('非法插入');
  await expect(page.locator('.ledger-body tbody tr').first()).toContainText('非法插入');
  await expect(page.locator('.rfid-summary')).toContainText(/非法插入\s*1/);
  await expect(pane).toContainText('9988776655443322');
  await expect(pane).toContainText('10:24:35');
  await expect(pane).toContainText('10:24:08');
  await expect(drawer.locator('.sample-warning')).toContainText('实测 UID 与期望不符');
  expect(reads).toBe(1);
  await drawer.screenshot({path: info.outputPath('rfid.png'), animations:'disabled'});
  await drawer.getByRole('tab', { name: '交换机诊断' }).click();
  await expect(pane).toContainText('10:24:12');
  await expect(pane).toContainText('10:24:30');
  await expect(pane).toContainText('运行 UP');
  await expect(drawer.getByText('重新核验')).toBeInViewport();
  await drawer.screenshot({path: info.outputPath('switch.png'), animations:'disabled'});
  await drawer.getByRole('tab', { name: '终端信息' }).click();
  await expect(pane).toContainText('02:3A:7B:21:46:10');
  await drawer.screenshot({path: info.outputPath('terminal.png'), animations:'disabled'});
  await drawer.getByRole('tab', { name: '历史事件' }).click();
  await expect(pane).toContainText('2026-12-22 10:24:08');
  await expect(pane).toContainText('2026-12-22 10:24:12');
  await drawer.getByText('刷新诊断').click();
  await expect.poll(() => reads).toBe(2);
  await expect(pane).toContainText('Trap #721');
  await drawer.screenshot({path: info.outputPath('history.png'), animations:'disabled'});
  await drawer.getByText('更多操作').click();
  await page.getByRole('menuitem', { name:'清除期望映射' }).click();
  await page.getByText('取消', {exact:true}).last().click();
  expect(writes).toEqual([]);
  let preview = '';
  await page.route('**/api/racks/43/mapping-sync/dtus/7/live-preview?*', route => {
    preview = route.request().url();
    return route.fulfill({status: 409, json:{message:'采集未完成'}});
  });
  await drawer.getByRole('button',{ name:'采用当前 UID' }).click();
  await expect.poll(() => preview).toContain('linkId=1');
  await expect(page.getByText('采集未完成')).toBeVisible();
  expect(writes).toEqual([]);
  let verified = false;
  await page.route('**/api/racks/43/planned-links/1/verify', route => {
    verified = route.request().method() === 'POST';
    return route.fulfill({ json: {} });
  });
  await drawer.getByRole('button',{name:'重新核验'}).click();
  await expect.poll(() => verified).toBe(true);
  await expect(page.getByText(/正在等待目标端口的 RFID 读数/)).toBeVisible();
});

test('passive panel deep link keeps its target through rack loading', async ({ page }) => {
  await installRackApi(page, 'VIEWER', false, false, true);
  await page.goto('/racks?rackId=43&portId=1401');
  const panel = page.locator('.device-detail-panel');
  await expect(panel.locator('h3')).toContainText('PP-1U-14');
  await expect(panel).toContainText('IP-09');
  await expect(page).toHaveURL(/portId=1401/);
});

test('passive panel static template, import preview and rejected commit', async ({ page }) => {
  await installRackApi(page);
  await page.route('**/rack/static-links/import/template', route => route.fulfill({
    contentType: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet', body: 'template'
  }));
  const row = { rowIndex: 2, valid: true, direct: false, panelType: 'PASSIVE_PATCH_PANEL', data: { 'L 配线架ID': 'PP-01' } };
  await page.route('**/rack/static-links/import/validate', route => route.fulfill({ json: {
    importId: 'test-import', total: 1, validCount: 1, invalidCount: 0, rows: [row]
  } }));
  await page.route('**/rack/static-links/import/commit', route => {
    expect(route.request().postDataJSON()).toEqual({ importId: 'test-import', onlyValid: true });
    return route.fulfill({ json: { imported: 0, failed: 1, failures: [{ ...row, valid: false, errors: ['预检后配线架类型已变化'] }] } });
  });
  await openRack(page, 43);
  const download = page.waitForEvent('download');
  await page.getByRole('button', { name: '静态链路模板' }).click();
  expect((await download).suggestedFilename()).toBe('static-links-template.xlsx');
  const chooser = page.waitForEvent('filechooser');
  await page.locator('button').filter({ hasText: '静态链路导入' }).click();
  await (await chooser).setFiles({ name: 'links.xlsx', mimeType: 'application/octet-stream', buffer: Buffer.from('fixture') });
  const preview = page.getByRole('dialog', { name: '静态链路信息导入预览' });
  await expect(preview.getByText('普通配线架', { exact: true })).toBeVisible();
  await preview.getByText('只导入校验通过的数据').click();
  await expect(page.getByText('第 2 行：预检后配线架类型已变化')).toBeVisible();
});

for (const role of ['ADMIN', 'VIEWER']) test('passive panel wiring ' + role, async ({ page }) => {
  const writes = await installRackApi(page, role, false, false, true);
  await openRack(page, 43);
  const row = page.locator('.ledger-body tbody tr').filter({ hasText: 'IP-10' });
  await expect(row).toContainText('待人工确认');
  await row.getByText('详情').click();
  const drawer = page.getByRole('dialog', { name: '链路详情与诊断' });
  await expect(drawer.locator('.path')).toContainText('普通跳线');
  await expect(drawer.locator('.path')).toContainText('普通配线架');
  await expect(drawer.getByText(/重新核验|采用当前 UID|RFID 核验|DTU 管理通信/)).toHaveCount(0);
  const button = drawer.getByRole('button', { name: '现场确认接线' });
  if (role === 'ADMIN') {
    await button.click();
    await page.getByRole('button', { name: '确认接线', exact: true }).click();
    await expect(row).toContainText('已人工确认');
    expect(writes).toEqual([{ path: '/api/racks/43/planned-links/2/confirm-wiring', data: { expectedVersion: 3 } }]);
  } else {
    await expect(button).toHaveCount(0);
    expect(writes).toEqual([]);
  }
});

test('shows and clears a direct route without changing the point', async ({ page }) => {
  const writes = await installRackApi(page, 'ADMIN', false, true, 'mixed');
  await page.route('**/available-info-points?*', route => route.fulfill({ json: [{ id: 42, infoPointId: 'TP-42' }] }));
  await openRack(page, 43);
  const row = page.locator('.ledger-body tbody tr').first();
  await expect(row).toContainText('经 CM-1U-15 · U1');
  await row.getByText('详情').click();
  const drawer = page.getByRole('dialog', { name: '链路详情与诊断' });
  await expect(drawer.locator('.path')).toContainText('CM-1U-15');
  await expect(drawer.getByText('RFID 核验')).toHaveCount(0);
  await drawer.getByText('更多操作').click();
  await page.getByText('编辑直连走线与信息点').click();
  const plan = page.getByRole('dialog', { name: '编辑直连走线与信息点' });
  const picker = plan.locator('.planning-path-node .el-select');
  await expect(picker).toContainText('CM-1U-15');
  await picker.hover();
  await picker.locator('.el-select__clear').click();
  await plan.getByRole('button', { name: '保存直连' }).click();
  await expect.poll(() => writes.find(w => w.path.endsWith('/1/info-point'))?.data)
    .toEqual({ infoPointId: 42, expectedVersion: 3, routeDeviceId: null });
});

test('link drawer supports direct read-only diagnosis and retry', async ({ page }) => {
  const writes = await installRackApi(page, 'VIEWER', false, true);
  await page.route('**/api/link-health?*', route => route.fulfill({status:500, json:{ message:'读取失败' }}), {times:1});
  await openRack(page,43);
  await expect(page.locator('.ledger-body .switch-observation')).toHaveText(['—', '已过期']);
  await page.locator('.ledger-body tbody tr').first().getByText('详情').click();
  const drawer = page.getByRole('dialog', {name:'链路详情与诊断'});
  await expect(drawer.getByRole('tab', {name:'交换机诊断'})).toHaveAttribute('aria-selected','true');
  await expect(drawer.locator('.path')).toContainText('直连');
  await expect(drawer.locator('.path')).not.toContainText('电子配线架');
  await expect(drawer.getByText(/更多操作|重新核验|采用当前 UID/)).toHaveCount(0);
  await drawer.getByText('重试').click();
  await expect(drawer).toContainText('暂无匹配的当前规划链路');
  await drawer.getByText('定位机柜').click();
  await expect(drawer).toBeHidden();
  expect(writes).toEqual([]);
});

test('keeps rack controls on one row and moves controller location into details', async ({ page }, info) => {
  await installRackApi(page);
  await setupDomain(page);
  await openRack(page, 43);
  const toolbar = page.locator('.workbench-toolbar');
  const content = toolbar.locator('.workbench-toolbar-content');
  await expect(toolbar.getByText('双面')).toBeVisible();
  await expect(toolbar).not.toContainText(/默认域|跨柜规划|DTU 安装|面板实控/);
  await expect(page.locator('.workbench-inspector').getByText(/定位 DTU-7/)).toBeVisible();
  await toolbar.screenshot({ path: info.outputPath('toolbar.png') });
  expect(await toolbar.evaluate(el => el.clientHeight)).toBeLessThanOrEqual(44);
  expect(await content.evaluate(el => el.scrollWidth - el.clientWidth)).toBe(0);
  await toolbar.locator('.domain-select').click();
  await page.getByRole('option', { name: 'DTU-7 · QA' }).click();
  await expect(page).toHaveURL(/dtuId=7/);
  await expect(page.locator('.rack-navigator-item')).toHaveCount(2);
  await page.locator('.rack-navigator-item').filter({ hasText: 'DENSE-22' }).click();
  await expect(page).toHaveURL(/rackId=44/);
  await page.locator('.workbench-inspector').getByText(/定位 DTU-7/).click();
  await expect(page).toHaveURL(/rackId=43/);
  await expect(page).not.toHaveURL(/dtuId=7/);
  await toolbar.getByRole('button', { name: '隐藏详情' }).click();
  await toolbar.getByText('更多').click();
  await expect(page.getByRole('menuitem', { name: '导出规划' })).toBeVisible();
  await page.getByRole('menuitem', { name: '恢复布局' }).click();
  await expect(page.locator('.workbench-inspector')).toBeVisible();
  await page.setViewportSize({ width: 1000, height: 768 });
  await toolbar.getByText('背面', { exact: true }).click();
  await expect(page.locator('.rack-rear-stage')).toBeVisible();
  await expect(toolbar.getByText('更多')).toBeInViewport();
  expect(await toolbar.evaluate(el => el.scrollWidth - el.clientWidth)).toBe(0);
});

for (const [scenario, portBId] of [['直连信息点', null], ['途经理线架', null], ['普通配线架', 1702], ['六类非屏蔽配线架', 1802], ['电子配线架', 1402]] as const) {
  test('creates rack scenario ' + scenario, async ({ page }) => {
    const writes = await installRackApi(page, 'ADMIN', false, false, 'mixed');
    await page.route('**/available-info-points?*', route => route.fulfill({ json: [{ id: 42, infoPointId: 'TP-42' }] }));
    await openRack(page, 43);
    await useMode(page, '设备布局');
    await page.getByRole('button', { name: '新建链路' }).click();
    const dialog = page.getByRole('dialog', { name: '新建链路' });
    const choose = async (step: number, placeholder: string, option: string) => {
      const block = dialog.locator('.endpoint-block').nth(step - 1);
      await block.getByText(placeholder, { exact: true }).click();
      await page.getByRole('option', { name: option, exact: true }).click();
    };
    await choose(1, '交换机', 'SW-1U-11');
    await choose(1, '端口', '端口ID 2 · GE2');
    const next = dialog.getByRole('button', { name: '继续选择信息点' });
    const modes = dialog.getByRole('radiogroup');
    await expect(modes.getByRole('radio')).toHaveCount(2);
    await modes.getByText('直连信息点').click();
    await expect(dialog).toContainText('理线架');
    const chooseRoute = async () => {
      await dialog.getByText('理线架等无端口设备（可选）').click();
      await expect(page.getByRole('option')).toHaveText(['CM-1U-15 · CM-1U · U1']);
      await page.getByRole('option').click();
    };
    await chooseRoute();
    const via = dialog.getByText('经过普通配线架端口');
    await via.click();
    await choose(2, '普通配线架', 'PP-1U-17');
    await choose(2, '端口', '端口ID 2 · P2');
    await expect(next).toBeEnabled();
    await modes.getByText('电子配线架').click();
    await expect(next).toBeDisabled();
    const electronic = portBId === 1402;
    if (!electronic) await modes.getByText('直连信息点').click();
    if (portBId) {
      if (!electronic) await via.click();
      await expect(next).toBeDisabled();
      await dialog.locator('.endpoint-block').last().getByText(electronic ? '电子配线架' : '普通配线架', { exact: true }).click();
      await expect(page.getByRole('option')).toHaveText(electronic ? ['PP-1U-14'] : ['PP-1U-17', 'CAT6-18']);
      await page.getByRole('option', { name: portBId === 1802 ? 'CAT6-18' : electronic ? 'PP-1U-14' : 'PP-1U-17' }).click();
      await choose(2, '端口', '端口ID 2 · P2');
    } else {
      await expect(dialog.locator('.endpoint-block')).toHaveCount(1);
    }
    const routed = scenario === '途经理线架';
    if (routed) await chooseRoute();
    await next.click();
    const plan = page.getByRole('dialog', { name: '创建规划' });
    if (routed) await expect(plan).toContainText('CM-1U-15');
    if (portBId && !electronic) {
      await expect(plan).toContainText('人工确认');
      await expect(plan).not.toContainText('RFID');
    }
    if (!portBId) await expect(plan.getByRole('button', { name: '创建直连' })).toBeDisabled();
    await plan.getByText('TP-42', { exact: true }).click();
    await plan.getByRole('button', { name: portBId ? '创建完整规划' : '创建直连' }).click();
    const path = '/api/racks/43/planned-links';
    await expect.poll(() => writes.find(w => w.path === path)?.data).toMatchObject({ portAId: 1102, portBId, infoPointId: 42 });
    const routeDeviceId = routed ? 15 : undefined;
    expect(writes.find(w => w.path === path)?.data.routeDeviceId).toBe(routeDeviceId);
    expect(writes.find(w => w.path === path + '/precheck')?.data).toEqual({ portAId: 1102, portBId, routeDeviceId });
  });
}

test('selects a custom panel from the rack without RFID', async ({ page }) => {
  await installRackApi(page, 'ADMIN', false, false, 'mixed');
  await openRack(page, 43);
  await useMode(page, '设备布局');
  await port(page, 1102).click();
  await expect(port(page, 1802)).toHaveClass(/planning-eligible/);
  await port(page, 1802).click();
  const plan = page.getByRole('dialog', { name: '创建规划' });
  await expect(plan).toContainText('CAT6-18');
  await expect(plan).toContainText('人工确认');
  await expect(plan).not.toContainText('RFID');
});

test('机柜快照返回时不打断正在鉴权的菜单跳转', async ({ page, baseURL }) => {
  expect(new URL(baseURL!).hostname).toBe('127.0.0.1');
  await installRackApi(page);
  let releaseSnapshot!: () => void;
  const snapshot = new Promise<void>(resolve => { releaseSnapshot = resolve; });
  await page.route('**/api/racks/43/visualization', async route => {
    await snapshot;
    await route.fallback();
  });
  await openRack(page, 43);
  await page.waitForURL(/view=single/);
  await page.route('**/api/auth/me', async route => {
    releaseSnapshot();
    await expect(stage(page)).toBeVisible();
    await route.fallback();
  }, { times: 1 });
  await page.locator('.el-menu-item').getByText('DTU监控大屏').click();
  await expect(page.locator('.ops-monitor-page')).toBeVisible();
});
