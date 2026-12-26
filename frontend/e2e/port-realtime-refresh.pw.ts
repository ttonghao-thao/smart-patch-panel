import { assignableMenus } from '../src/utils/menuAccess';
import { expect, test } from '@playwright/test';

test('updates port cards and the selected detail without mounting any refresh mask', async ({ page }) => {
  const user = { menuPaths: assignableMenus.join(','), id: 1, username: 'port-review', name: '端口验收', role: 'ADMIN', active: true };
  await page.addInitScript((profile) => {
    localStorage.setItem('smart_patch_token', 'port-review-token');
    localStorage.setItem('smart_patch_user', JSON.stringify(profile));
    const fetchRequest = window.fetch.bind(window);
    window.fetch = (input, init) => {
      if (!String(input).endsWith('/port-overview/events')) return fetchRequest(input, init);
      return Promise.resolve(new Response(new ReadableStream({
        start(controller) {
          window.addEventListener('test-port-refresh', () => controller.enqueue(new TextEncoder().encode(
            'event: port-overview\ndata: {"deviceIds":[7],"portIds":[1]}\n\n'
          )));
          document.documentElement.dataset.testSseReady = 'true';
        }
      }), { headers: { 'content-type': 'text/event-stream' } }));
    };
  }, user);

  let changed = false;
  let release: () => void;
  const delayed = new Promise<void>((resolve) => { release = resolve; });
  const refreshReads: string[] = [];
  await page.route((url) => url.pathname.startsWith('/api/'), async (route) => {
    const path = new URL(route.request().url()).pathname;
    if (new URL(route.request().url()).pathname === '/api/system/device-types/options') {
      return route.fulfill({ json: [{ code: 'SWITCH', name: '交换机', enabled: true }, { code: 'DTU', name: 'DTU', enabled: true }] });
    }
    if (path === '/api/auth/me') return route.fulfill({ json: user });
    if (path === '/api/port-overview/options') return route.fulfill({ json: {} });
    if (path.startsWith('/api/port-overview/') && changed) {
      refreshReads.push(path);
      await delayed;
    }
    const port = { id: 71, businessPortId: 1, deviceType: 'SWITCH', deviceId: 'SW-7', portName: 'GE1', state: changed ? 'ERROR' : 'IDLE' };
    const device = { deviceDbId: 7, deviceId: 'SW-7', deviceType: 'SWITCH', portCount: 1, ports: [port] };
    if (path === '/api/port-overview/devices') return route.fulfill({ json: { devices: [device] } });
    if (path === '/api/port-overview/devices/7') return route.fulfill({ json: { device } });
    if (path === '/api/port-overview/ports/71') return route.fulfill({ json: port });
    return route.fulfill({ json: {} });
  });

  await page.goto('/ports?deviceId=7');
  const card = page.locator('.port-card').first();
  const detail = page.locator('.port-detail');
  await expect(card).toContainText('空闲');
  await card.click();
  await expect(detail).toContainText('空闲');
  await expect(page.locator('html')).toHaveAttribute('data-test-sse-ready', 'true');
  await expect(page.locator('.port-overview-page .el-loading-mask:visible')).toHaveCount(0);
  await card.evaluate((element) => element.setAttribute('data-original-node', 'true'));
  await page.evaluate(() => {
    const observer = new MutationObserver((changes) => {
      for (const change of changes) {
        if (Array.from(change.addedNodes).some((node) => node instanceof Element && node.matches('.el-loading-mask'))) {
          document.documentElement.dataset.testRefreshMask = 'true';
        }
      }
    });
    observer.observe(document.querySelector('.port-overview-page')!, { childList: true, subtree: true });
  });
  changed = true;
  await page.evaluate(() => window.dispatchEvent(new Event('test-port-refresh')));
  try {
    await expect.poll(() => refreshReads).toContain('/api/port-overview/devices');
    await expect(card).toContainText('空闲');
    await expect(detail).toContainText('空闲');
    await expect(page.locator('.port-overview-page .el-loading-mask')).toHaveCount(0);
  } finally {
    release!();
  }
  await expect(card).toContainText('错误');
  await expect(detail).toContainText('错误');
  await expect(card).toHaveAttribute('data-original-node', 'true');
  await expect(card).toHaveAttribute('aria-pressed', 'true');
  await expect(page.locator('[data-test-refresh-mask]')).toHaveCount(0);
  expect(refreshReads).toEqual(['/api/port-overview/devices', '/api/port-overview/devices/7', '/api/port-overview/ports/71']);
});
