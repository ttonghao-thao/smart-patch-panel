import { assignableMenus } from '../src/utils/menuAccess';
import { expect, test } from '@playwright/test';

test('只读诊断保留端口歧义、证据与失败重试', async ({ page }) => {
  const user = { menuPaths: assignableMenus.join(','), id: 7, role: 'ADMIN', name: '运维', username: 'ops', active: true };
  await page.addInitScript(profile => {
    localStorage.setItem('smart_patch_token', 'link-test');
    localStorage.setItem('smart_patch_user', JSON.stringify(profile));
  }, user);
  let fail = true;
  await page.route(url => url.pathname.startsWith('/api/'), async route => {
    const url = new URL(route.request().url());
    if (url.pathname === '/api/link-health') {
      expect(route.request().method()).toBe('GET');
      if (fail) {
        fail = false;
        return route.fulfill({ status: 503, json: {} });
      }
      const rows = url.searchParams.get('q') ? [] : [{
        planned_link_id: 7, status: 'FAULT', rack_id: 8, port_a_id: 9, location: 'LAB / A08',
        cross_rack: true, switch_path: 'LAB / A08', panel_path: 'LAB / B11',
        panel_rack_id: 11, port_b_id: 15, link_domain: 'QA01',
        evidence: { rfid: 'CORRECT', management: 'ONLINE', business: 'DOWN', diagnosis: 'AMBIGUOUS', candidates: [3,4] },
        timeline: [{ id: 1, trap_id: 5, port_check: 'DOWN', fact_id: 2, diagnosis: 'TRAP_ONLY' }]
      }];
      return route.fulfill({ json: { total: rows.length, rows, alerts: [] } });
    }
    await route.fulfill({ json: url.pathname === '/api/auth/me' ? user : { records: [] } });
  });
  await page.goto('/nms/link-health');
  const panel = page.locator('.link-health');
  await expect(panel).toContainText('链路诊断读取失败');
  await expect(panel).toContainText('请检查服务状态');
  await panel.getByRole('button', {name:'重试',exact:true}).click();
  await panel.locator('details > summary').first().click();
  await panel.getByText('质量基线、候选端口与 VCT').click();
  await panel.getByText('诊断时间线 · 1').click();
  await expect(panel).toContainText('跨柜规划 · LAB / A08 → LAB / B11');
  await expect(panel).toContainText('实控 DTU QA01');
  await expect(panel.getByText('定位配线架')).toHaveAttribute('href', /racks.*rackId=11.*portId=15/);
  await expect(panel).toContainText('多个候选');
  await expect(panel).toContainText('3、4');
  await expect(panel).toContainText('管理 在线 · 业务 DOWN');
  await expect(panel).toContainText('定向复查 DOWN');
  await expect(panel.getByText('定位机柜')).toHaveAttribute('href', /racks.*rackId=8.*portId=9/);
  await panel.getByPlaceholder('位置、设备或信息点').fill('其他');
  await panel.getByPlaceholder('位置、设备或信息点').press('Enter');
  await expect(panel).toContainText('暂无匹配');
});
