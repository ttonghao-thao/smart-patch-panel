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

async function installCandidateApi(page: Page, role = 'ADMIN', status = 'NEEDS_REVIEW') {
  await installCadApi(page, role);
  const job = cadJob(21, '二层');
  const shared = { selected: true, confirmed: true, action: 'CREATE', coordinateSheetId: 210 };
  const floor = { ...job.floors[0],
    rooms: [{ ...shared, id: 7, proposedName: '会议室', proposedCode: 'R7', proposedRoomType: 'NORMAL' }],
    points: [{ ...shared, id: 7, proposedCode: 'D7', cadLocalId: 'D7', serviceType: 'DATA', roomCandidateId: 7 as number | null }]
  };
  const calls: string[] = [];
  await page.route(/\/api\/cad\/imports\/21(?:$|\/candidates\/)/, route => {
    const request = route.request();
    if (request.method() === 'DELETE') {
      const url = new URL(request.url());
      calls.push(url.pathname.split('/candidates/')[1] + url.search);
      if (calls.length === 1) return route.fulfill({ status: 409, json: { message: '复核版本已变化，请刷新' } });
      if (url.pathname.endsWith('/ROOM/7')) {
        floor.rooms = [];
        floor.points[0].roomCandidateId = null;
        floor.points[0].confirmed = false;
      } else {
        floor.points = [];
      }
      job.reviewVersion++;
    }
    return route.fulfill({ json: { ...job, status, floors: [floor] } });
  });
  await page.goto('/cad-imports');
  await openTask(page, '二层.dxf');
  return calls;
}

test('candidate deletion confirms effects, preserves rows on conflict and refreshes both tabs', async ({ page }) => {
  const calls = await installCandidateApi(page);
  const remove = page.getByRole('button', { name: '删除', exact: true });
  const confirm = page.getByRole('button', { name: '确认删除' });
  await remove.click();
  await expect(page.getByText(/关联的 1 个信息点将保留/)).toBeVisible();
  await page.locator('.el-message-box').getByRole('button', { name: '取消' }).click();
  expect(calls).toEqual([]);
  await remove.click();
  await confirm.click();
  await expect(page.getByText('复核版本已变化，请刷新')).toBeVisible();
  await remove.click();
  await confirm.click();
  await expect(page.getByRole('tab', { name: '房间候选（0）' })).toBeVisible();
  await page.getByRole('tab', { name: '信息点候选（1）' }).click();
  await expect(page.getByRole('row').filter({ hasText: 'D7' })).toContainText('未分配');
  await remove.click();
  await confirm.click();
  await expect(page.getByRole('tab', { name: '信息点候选（0）' })).toBeVisible();
  expect(calls).toEqual(['ROOM/7?reviewVersion=1', 'ROOM/7?reviewVersion=1', 'POINT/7?reviewVersion=2']);
  await page.reload();
  await openTask(page, '二层.dxf');
  await expect(page.getByRole('tab', { name: '房间候选（0）' })).toBeVisible();
  await expect(page.getByRole('tab', { name: '信息点候选（0）' })).toBeVisible();
});

test('unsaved candidate edits block deletion', async ({ page }) => {
  const calls = await installCandidateApi(page);
  await page.getByRole('row').filter({ hasText: '会议室' }).locator('.el-checkbox').first().click();
  await page.getByRole('button', { name: '删除', exact: true }).click();
  await expect(page.getByText('请先保存复核修改，再删除候选')).toBeVisible();
  expect(calls).toEqual([]);
});

for (const [role, status] of [['VIEWER', 'NEEDS_REVIEW'], ['ADMIN', 'PUBLISHED']]) {
  test(`candidate deletion unavailable for ${role} in ${status}`, async ({ page }) => {
    await installCandidateApi(page, role, status);
    const remove = page.getByRole('button', { name: '删除', exact: true });
    await expect(remove).toHaveCount(0);
    await page.getByRole('tab', { name: '信息点候选（1）' }).click();
    await expect(remove).toHaveCount(0);
  });
}
