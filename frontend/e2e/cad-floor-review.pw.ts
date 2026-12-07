import { expect, test, type Page } from '@playwright/test';

function cadJob(id: number, title: string) {
  const primarySheetId = id * 10;
  return {
    id, jobNo: `CAD-${id}`, originalFileName: `${title}.dxf`, buildingId: 1, buildingName: '测试楼栋',
    fileSize: 4096, progress: 70, status: 'NEEDS_REVIEW', reviewVersion: 1, summary: {},
    existingFloors: [{ id: 1, floorNo: 1, name: '首层' }, { id: 4, floorNo: 4, name: '办公层' }],
    existingRooms: [], floorCapacity: { configured: 5, existing: 2 },
    floors: [{ id, detectedLabel: '1层', proposedName: '1层', proposedFloorNo: 1, action: 'CREATE',
      primarySheetId, selected: true, rooms: [], points: [] }],
    sheets: [
      { id: primarySheetId, sheetTitle: '默认弱电平面图', professionalType: 'WEAK_CURRENT', primaryFloorPlan: true, planSheet: true, selected: true },
      { id: primarySheetId + 1, sheetTitle: '建筑户型平面图', professionalType: 'ARCHITECTURE', primaryFloorPlan: false, planSheet: true, selected: true },
      { id: primarySheetId + 2, sheetTitle: '设备系统图', professionalType: 'SYSTEM_DIAGRAM', primaryFloorPlan: false, planSheet: false, selected: true },
      { id: primarySheetId + 3, sheetTitle: '已移除平面图', professionalType: 'ARCHITECTURE', primaryFloorPlan: false, planSheet: true, selected: false }
    ].map(sheet => ({ ...sheet, floorLabel: '1层', entityCount: 50 }))
  };
}

async function installCadApi(page: Page, role = 'ADMIN') {
  const jobs = [cadJob(21, '二层'), cadJob(41, '四层')];
  const user = { id: 21, username: 'cad-review', name: 'CAD 验收', role, active: true };
  const writes: { jobId: number; payload: Record<string, unknown> }[] = [];
  await page.addInitScript((profile) => {
    localStorage.setItem('smart_patch_token', 'cad-floor-review-test');
    localStorage.setItem('smart_patch_user', JSON.stringify(profile));
  }, user);
  await page.route((url) => url.pathname.startsWith('/api/'), async (route) => {
    const request = route.request();
    const path = new URL(request.url()).pathname;
    if (path === '/api/auth/me') return route.fulfill({ json: user });
    if (path === '/api/alerts/summary') return route.fulfill({ json: { unhandled: 0 } });
    if (path === '/api/cad/imports') return route.fulfill({ json: jobs });
    const match = path.match(/^\/api\/cad\/imports\/(\d+)(?:\/([\w-]+))?$/);
    if (!match) return route.fulfill({ json: { records: [] } });
    const job = jobs.find(item => item.id === Number(match[1]))!;
    if (match[2] === 'review') {
      const payload = request.postDataJSON();
      writes.push({ jobId: job.id, payload });
      job.floors = job.floors.map(floor => ({ ...floor, ...payload.floors.find((row: { id: number }) => row.id === floor.id) }));
      job.sheets = job.sheets.map(sheet => ({ ...sheet, ...payload.sheets.find((row: { id: number }) => row.id === sheet.id) }));
      job.reviewVersion++;
      job.status = 'READY_TO_PUBLISH';
    }
    if (match[2] === 'publish-preview') return route.fulfill({ json: { reviewVersion: job.reviewVersion, issues: [], switches: [], changes: {} } });
    if (match[2] === 'report') return route.fulfill({ json: { runs: [] } });
    if (['issues', 'unknown-symbols'].includes(match[2])) return route.fulfill({ json: [] });
    return route.fulfill({ json: job });
  });
  return writes;
}

async function openTask(page: Page, file: string) {
  await page.getByRole('tab', { name: '识别任务' }).click();
  await page.getByRole('row', { name: new RegExp(file) }).getByRole('button', { name: '查看' }).click();
  await expect(page.locator('.floor-review-summary')).toContainText('识别楼层1层');
}

test('corrects two jobs with the same detected floor and previews the saved floor and main drawing', async ({ page }) => {
  const writes = await installCadApi(page);
  await page.goto('/cad-imports');
  await openTask(page, '二层.dxf');
  await page.getByRole('button', { name: '调整楼层与户型' }).click();
  const dialog = page.getByRole('dialog', { name: '调整楼层与户型' });
  await expect(dialog).toContainText('该楼层号已存在');
  const floorNo = dialog.getByRole('spinbutton', { name: '楼层号' });
  await floorNo.fill('2');
  await floorNo.press('Tab');
  await expect(dialog.getByRole('textbox', { name: '楼层名称' })).toHaveValue('2层');
  await dialog.locator('.el-form-item').filter({ hasText: '主户型图' }).locator('.el-select__wrapper').click();
  await expect(page.getByRole('option', { name: /设备系统图|已移除平面图/ })).toHaveCount(0);
  await page.getByRole('option', { name: '建筑户型平面图' }).click();
  await dialog.getByRole('button', { name: '应用到复核' }).click();
  await expect(page.getByText('有未保存修改')).toBeVisible();
  await page.getByRole('button', { name: '保存复核' }).click();
  await expect(page.getByText('复核已保存，任务可以发布')).toBeVisible();
  expect(writes[0]).toMatchObject({ jobId: 21, payload: { reviewVersion: 1,
    floors: [{ id: 21, proposedName: '2层', proposedFloorNo: 2, primarySheetId: 211, action: 'CREATE' }],
    sheets: [{ id: 210, primaryFloorPlan: false }, { id: 211, primaryFloorPlan: true }, { id: 212 }, { id: 213 }] } });
  await page.reload();
  await openTask(page, '二层.dxf');
  await page.getByRole('button', { name: '发布到楼栋' }).click();
  const preview = page.getByRole('dialog', { name: '发布差异预览' });
  await expect(preview).toContainText('新建 2层（楼层号 2）');
  await expect(preview).toContainText('建筑户型平面图');
  await preview.getByRole('button', { name: '返回复核' }).click();

  await openTask(page, '四层.dxf');
  await page.getByRole('button', { name: '调整楼层与户型' }).click();
  await dialog.getByText('关联已有楼层', { exact: true }).click();
  await dialog.locator('.el-form-item').filter({ hasText: '已有楼层' }).locator('.el-select__wrapper').click();
  await page.getByRole('option', { name: '办公层（楼层号 4）' }).click();
  await dialog.getByRole('button', { name: '应用到复核' }).click();
  await page.getByRole('button', { name: '保存复核' }).click();
  await expect.poll(() => writes.length).toBe(2);
  expect(writes[1]).toMatchObject({ jobId: 41, payload: { reviewVersion: 1,
    floors: [{ id: 41, proposedName: '办公层', proposedFloorNo: 4, targetFloorId: 4, primarySheetId: 410, action: 'MATCH' }] } });
  await expect(page.locator('.floor-review-summary')).toContainText('关联 办公层（楼层号 4）');
});

test('shows CAD floor assignments to read-only users without an adjustment action', async ({ page }) => {
  const writes = await installCadApi(page, 'VIEWER');
  await page.goto('/cad-imports');
  await openTask(page, '二层.dxf');
  await expect(page.locator('.floor-review-summary')).toContainText('默认弱电平面图');
  await expect(page.getByRole('button', { name: '调整楼层与户型' })).toHaveCount(0);
  await expect(page.getByRole('button', { name: '保存复核' })).toHaveCount(0);
  expect(writes).toHaveLength(0);
});
