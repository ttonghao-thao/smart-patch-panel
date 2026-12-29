import { assignableMenus } from '../src/utils/menuAccess';
import { expect, test, type Locator, type Page } from '@playwright/test';

function cadJob(id: number, title: string) {
  const primarySheetId = id * 10;
  return {
    id, jobNo: `CAD-${id}`, originalFileName: `${title}.dxf`, buildingId: 1, buildingName: '测试楼栋',
    fileSize: 4096, progress: 70, status: 'NEEDS_REVIEW', reviewVersion: 1, summary: {},
    existingFloors: [{ id: 1, floorNo: 1, name: '首层' }, { id: 4, floorNo: 4, name: '办公层', mapId: 88, mapVersion: 3, roomCount: 1, pointCount: 2, rackCount: 0 }],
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

async function installCadApi(page: Page, role = 'ADMIN', jobs = [cadJob(21, '二层'), cadJob(41, '四层')]) {
  const user = { menuPaths: assignableMenus.join(','), id: 21, username: 'cad-review', name: 'CAD 验收', role, active: true };
  const writes: { jobId: number; payload: Record<string, unknown> }[] = [];
  await page.addInitScript((profile) => {
    localStorage.setItem('smart_patch_token', 'cad-floor-review-test');
    localStorage.setItem('smart_patch_user', JSON.stringify(profile));
  }, user);
  await page.route((url) => url.pathname.startsWith('/api/'), async (route) => {
    const request = route.request();
    const path = new URL(request.url()).pathname;
    if (path.endsWith('/options')) return route.fulfill({ json: [] });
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
    if (match[2] === 'publish-preview') return route.fulfill({ json: { reviewVersion: job.reviewVersion, floorCandidateIds: [job.id], issues: [], switches: [], changes: {} } });
    if (match[2] === 'report') return route.fulfill({ json: { runs: [] } });
    if (['issues', 'unknown-symbols'].includes(match[2])) return route.fulfill({ json: [] });
    return route.fulfill({ json: job });
  });
  return writes;
}

async function openTask(page: Page, file: string) {
  await page.getByRole('tab', { name: '图纸识别' }).click();
  await page.getByRole('row', { name: new RegExp(file) }).getByRole('button', { name: '进入复核' }).click();
  await expect(page.locator('.floor-review-summary')).toContainText('识别楼层1层');
}

test('failed and cancelled jobs keep diagnostics but cannot enter review', async ({ page }) => {
  const jobs = [
    { ...cadJob(21, '二层'), status: 'FAILED' },
    { ...cadJob(41, '四层'), status: 'CANCELLED' }
  ];
  await installCadApi(page, 'ADMIN', jobs);
  await page.goto('/cad-imports?jobId=21&view=review');
  await expect(page.getByRole('tab', { name: '图纸识别' })).toHaveAttribute('aria-selected', 'true');
  await expect(page.locator('.cad-import-page')).not.toContainText('园区光缆');
  for (const job of jobs) {
    const row = page.getByRole('row', { name: new RegExp(job.jobNo) });
    const entry = row.getByRole('button', { name: '进入复核' });
    await expect(entry).toBeDisabled();
    await expect(entry).toHaveCSS('color', 'rgb(192, 196, 204)');
    await row.getByRole('button', { name: '更多' }).click();
    const report = page.getByRole('menuitem', { name: '查看识别报告' });
    await expect(report).toBeVisible();
    await expect(report).toBeEnabled();
    await row.getByRole('button', { name: '更多' }).click();
    await expect(report).toBeHidden();
    if (job.id === 41) await row.getByRole('button', { name: '查看', exact: true }).click();
    await expect(row.getByRole('button', { name: '收起' })).toBeVisible();
    await expect(page.getByRole('tab', { name: '图纸复核' })).toHaveClass(/is-disabled/);
    await expect(page.getByRole('button', { name: '图纸复核' })).toBeDisabled();
    await expect(page.getByRole('button', { name: '查看图纸' })).toBeDisabled();
    await expect(page.getByRole('button', { name: '重新识别', exact: true })).toBeEnabled();
  }
});

test('corrects two jobs with the same detected floor and previews the saved floor and main drawing', async ({ page }) => {
  const writes = await installCadApi(page);
  await page.goto('/cad-imports');
  await openTask(page, '二层.dxf');
  await page.getByRole('button', { name: '编辑楼层' }).click();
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
  await page.getByRole('button', { name: '保存草稿' }).click();
  await expect(page.getByText('复核已保存，任务可以发布')).toBeVisible();
  expect(writes[0]).toMatchObject({ jobId: 21, payload: { reviewVersion: 1,
    floors: [{ id: 21, proposedName: '2层', proposedFloorNo: 2, primarySheetId: 211, action: 'CREATE' }],
    sheets: [{ id: 210, primaryFloorPlan: false }, { id: 211, primaryFloorPlan: true }, { id: 212 }, { id: 213 }] } });
  await page.reload();
  await openTask(page, '二层.dxf');
  await expect(page.getByRole('button', { name: '关联与发布' })).toHaveCount(0);
  await page.getByRole('button', { name: '确认本层并更新台账' }).click();
  const preview = page.getByRole('dialog', { name: '核对更新内容' });
  await expect(preview).toContainText('新建 2层（楼层号 2）');
  await expect(preview).toContainText('建筑户型平面图');
  await expect(preview).toContainText('本次仅更新楼层平面图');
  await expect(preview.getByRole('checkbox')).toHaveCount(0);
  await expect(preview.getByRole('button', { name: '确认更新台账' })).toBeEnabled();
  await preview.getByRole('button', { name: '返回复核' }).click();

  await openTask(page, '四层.dxf');
  await page.getByRole('button', { name: '编辑楼层' }).click();
  await dialog.getByText('关联已有楼层', { exact: true }).click();
  await dialog.locator('.el-form-item').filter({ hasText: /^已有楼层/ }).locator('.el-select__wrapper').click();
  await page.getByRole('option', { name: '办公层（楼层号 4）' }).click();
  await expect(dialog).toContainText('原图 V3');
  await expect(dialog.getByRole('radio', { name: /更新为右侧主图/ })).toBeChecked();
  await dialog.getByText('保留原户型图', { exact: true }).click();
  await dialog.getByRole('button', { name: '应用到复核' }).click();
  await page.getByRole('button', { name: '保存草稿' }).click();
  await expect.poll(() => writes.length).toBe(2);
  expect(writes[1]).toMatchObject({ jobId: 41, payload: { reviewVersion: 1,
    floors: [{ id: 41, proposedName: '办公层', proposedFloorNo: 4, targetFloorId: 4, expectedMapId: 88, mapPolicy: 'KEEP', primarySheetId: 410, action: 'MATCH' }] } });
  await expect(page.locator('.floor-review-summary')).toContainText('关联 办公层（楼层号 4）');
});

test('shows CAD floor assignments to read-only users without an adjustment action', async ({ page }) => {
  const writes = await installCadApi(page, 'VIEWER');
  await page.goto('/cad-imports');
  await expect(page.getByRole("row").filter({ hasText: "二层.dxf" })).toBeVisible();
  await expect(page.getByRole("button", { name: "删除", exact: true })).toHaveCount(0);
  await openTask(page, '二层.dxf');
  await expect(page.locator('.floor-review-summary')).toContainText('默认弱电平面图');
  await expect(page.getByRole('button', { name: '编辑楼层' })).toHaveCount(0);
  await expect(page.getByRole('button', { name: '保存草稿' })).toHaveCount(0);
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
  await page.getByText('高级处理', { exact: true }).click();
  await page.locator('.label:visible').filter({ hasText: '会议室' }).click();
  const remove = page.getByRole('button', { name: '永久删除', exact: true });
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
  await expect(page.getByRole('tab', { name: '房间清单（0）' })).toBeVisible();
  await page.getByRole('tab', { name: '信息点清单（1）' }).click();
  await expect(page.getByRole('row').filter({ hasText: 'D7' })).toContainText('未分配');
  await page.locator('.label:visible').filter({ hasText: 'D7' }).click();
  await remove.click();
  await confirm.click();
  await expect(page.getByRole('tab', { name: '信息点清单（0）' })).toBeVisible();
  expect(calls).toEqual(['ROOM/7?reviewVersion=1', 'ROOM/7?reviewVersion=1', 'POINT/7?reviewVersion=2']);
  await page.reload();
  await openTask(page, '二层.dxf');
  await expect(page.getByRole('tab', { name: '房间清单（0）' })).toBeVisible();
  await expect(page.getByRole('tab', { name: '信息点清单（0）' })).toBeVisible();
});

test('unsaved candidate edits block deletion', async ({ page }) => {
  const calls = await installCandidateApi(page);
  await page.getByText('高级处理', { exact: true }).click();
  await page.locator('.label:visible').filter({ hasText: '会议室' }).click();
  await page.getByRole('button', { name: '编辑', exact: true }).click();
  await page.getByLabel('房间名称').fill('会议室二');
  await page.getByText('完成编辑，返回复核').click();
  await page.getByRole('button', { name: '永久删除', exact: true }).click();
  await expect(page.getByText('请先保存复核修改，再删除候选')).toBeVisible();
  expect(calls).toEqual([]);
});

for (const [role, status] of [['VIEWER', 'NEEDS_REVIEW'], ['ADMIN', 'PUBLISHED']]) {
  test(`candidate deletion unavailable for ${role} in ${status}`, async ({ page }) => {
    await installCandidateApi(page, role, status);
    const remove = page.getByRole('button', { name: '删除', exact: true });
    await expect(remove).toHaveCount(0);
    await page.getByRole('tab', { name: '信息点清单（1）' }).click();
    await expect(remove).toHaveCount(0);
  });
}

type Call = { method: string; path: string; body: Record<string, any> };

/** Two rooms and three points with symbol, text and room evidence. */
async function installBatchApi(page: Page, reply: (path: string, body: Record<string, any>) => Record<string, any> | undefined = () => undefined, existingPointCodes: string[] = []) {
  await installCadApi(page);
  const job = { ...cadJob(21, '二层'), existingPointCodes };
  const shared = { selected: true, confirmed: false, action: 'CREATE', coordinateSheetId: 210 };
  const floor = { ...job.floors[0],
    rooms: [
      { ...shared, id: 7, proposedName: '弱电间', proposedCode: 'R7', proposedRoomType: 'NORMAL', confirmed: true, confidenceLevel: 'HIGH' },
      { ...shared, id: 8, proposedName: '待命名空间', proposedCode: 'R8', proposedRoomType: 'NORMAL', confidenceLevel: 'UNKNOWN',
        evidence: { evidence: { boundary: 'POLYGONIZED_WALL', name: 'POLYGONIZED_WALL' }, warnings: ['房间边界缺少名称'] } }
    ],
    points: [
      { ...shared, id: 7, proposedCode: 'D7', cadLocalId: 'D7', serviceType: 'DATA', roomCandidateId: 7 as number | null, confidenceLevel: 'LOW',
        evidence: { evidence: { symbol: 'LAYER_GLYPH', identifier: 'LOCAL_OPTIMAL_MATCH' }, warnings: [] }, xPercent: 30, yPercent: 30 },
      { ...shared, id: 9, proposedCode: 'D9', cadLocalId: 'D9', serviceType: 'DATA', roomCandidateId: null, confidenceLevel: 'LOW',
        evidence: { evidence: { identifier: 'LABEL_ONLY', room: 'REVIEW_REQUIRED' }, warnings: [] }, xPercent: 40, yPercent: 40 },
      { ...shared, id: 10, proposedCode: 'D10', cadLocalId: 'D10', serviceType: 'DATA', roomCandidateId: null, evidence: { evidence: { room: 'REVIEW_ANCHOR', anchorName: '仪器室', alternativeNames: ['分析室'], anchorDistanceMm: 1200, wallCrossings: 1 } }, xPercent: 85, yPercent: 85 }
    ]
  };
  const calls: Call[] = [];
  await page.route(/\/api\/cad\/imports\/21$/, route => route.fulfill({ json: { ...job, status: 'NEEDS_REVIEW', floors: [floor] } }));
  await page.route(/\/api\/cad\/imports\/21\/(candidates|assistance|geometry|review)/, route => {
    const request = route.request();
    const path = new URL(request.url()).pathname.replace('/api/cad/imports/21/', '');
    const body = request.method() === 'GET' ? {} : request.postDataJSON();
    calls.push({ method: request.method(), path, body });
    const extra = reply(path, body) ?? {};
    if (path === 'geometry') return route.fulfill({ json: { rooms: [{ id: 7, sheetId: 210, spaceType: 'UNKNOWN',
      geometry: { type: 'Polygon', coordinates: [[[20, 20], [60, 20], [60, 60], [20, 60], [20, 20]]] } }],
      CABINET: [], DEVICE: [], ROUTE: [], TOPOLOGY: [], symbols: [] } });
    if (path === 'review') {
      for (const kind of ['rooms', 'points'] as const) {
        for (const row of body[kind]) Object.assign(floor[kind].find(item => item.id === row.id) ?? {}, row);
      }
      job.reviewVersion++;
    }
    if (path.startsWith('candidates/batch-delete/preview') || path === 'assistance') return route.fulfill({ json: extra });
    if (path === 'candidates/batch-delete') {
      floor.rooms = floor.rooms.filter(room => !body.items.some((item: { id: number }) => item.kind === 'ROOM' && item.id === room.id));
      floor.points = floor.points.filter(point => !body.items.some((item: { id: number }) => item.kind === 'POINT' && item.id === point.id));
      job.reviewVersion++;
      return route.fulfill({ json: { ...extra, job: { ...job, status: 'NEEDS_REVIEW', floors: [floor] }, reviewVersion: job.reviewVersion } });
    }
    return route.fulfill({ json: { ...job, status: 'NEEDS_REVIEW', floors: [floor] } });
  });
  await page.goto('/cad-imports');
  await openTask(page, '二层.dxf');
  return { calls, floor };
}

const roomRow = (page: Page, name: string) => page.getByRole('row').filter({ hasText: name });
const pick = (row: Locator) => row.locator('.el-checkbox').first().click();

test('batch deletion previews blocked candidates and removes the rest in one request', async ({ page }) => {
  const { calls } = await installBatchApi(page, path => path.endsWith('/preview') ? {
    reviewVersion: 1, deletable: [{ kind: 'ROOM', id: 8, code: 'R8', label: '待命名空间', dependents: 0 }],
    blocked: [{ kind: 'ROOM', id: 7, label: '弱电间', reason: '该房间已用于新建机柜，请先调整机柜归属或处理方式并保存复核' }],
    affectedPoints: 0, unmergedSources: 0 } : { deleted: 1, blocked: [] });
  await page.getByText('高级处理', { exact: true }).click();
  await pick(roomRow(page, '待命名空间'));
  await pick(roomRow(page, '弱电间'));
  await expect(page.getByText('已选 2 项')).toBeVisible();
  await page.getByRole('button', { name: '永久删除所选…' }).click();
  const dialog = page.getByRole('dialog', { name: '批量删除候选' });
  await expect(dialog).toContainText('将删除 1 个房间候选、0 个信息点候选');
  await expect(dialog).toContainText('该房间已用于新建机柜');
  await dialog.getByRole('button', { name: '取消' }).click();
  expect(calls.filter(call => call.method === 'POST' && call.path === 'candidates/batch-delete')).toHaveLength(0);
  await page.getByRole('button', { name: '永久删除所选…' }).click();
  await dialog.getByRole('button', { name: '确认删除' }).click();
  await expect(page.getByText('已删除 1 项候选。1 项保留未删。')).toBeVisible();
  await expect(page.getByRole('tab', { name: '房间清单（1）' })).toBeVisible();
  await expect(roomRow(page, '待命名空间')).toHaveCount(0);
  const preview = calls.find(call => call.path.endsWith('/preview'))!;
  expect(preview.body).toMatchObject({ reviewVersion: 1, items: [{ kind: 'ROOM', id: 7 }, { kind: 'ROOM', id: 8 }] });
  const removal = calls.find(call => call.path === 'candidates/batch-delete')!;
  expect(removal.body).toMatchObject({ reviewVersion: 1, items: [{ kind: 'ROOM', id: 8 }] });
});

test('withdrawn candidates are saved at once, hidden and can be restored', async ({ page }) => {
  const { calls } = await installBatchApi(page);
  await pick(roomRow(page, '待命名空间'));
  await page.getByRole('button', { name: '批量删除', exact: true }).click();
  await page.getByText('确认删除', { exact: true }).click();
  await expect(page.getByText('已删除 1 项；复核已保存，仍有阻断项')).toBeVisible();
  await expect(roomRow(page, '待命名空间')).toHaveCount(0);
  await expect(page.getByText('未纳入 / 已删除（1）')).toBeVisible();
  await expect(page.getByRole('tab', { name: '房间清单（1）' })).toBeVisible();
  const withdrawn = calls.filter(call => call.path === 'review').at(-1)!;
  expect(withdrawn.body.rooms.find((row: { id: number }) => row.id === 8)).toMatchObject({ action: 'SKIP', confirmed: false });
  expect(withdrawn.body.rooms.find((row: { id: number }) => row.id === 7)).toMatchObject({ action: 'CREATE', confirmed: true });
  await page.locator('.el-checkbox:visible').filter({ hasText: '已删除（1）' }).click();
  await expect(roomRow(page, '待命名空间')).toHaveClass(/cad-row-withdrawn/);
  await pick(roomRow(page, '待命名空间'));
  await page.getByRole('button', { name: '恢复', exact: true }).click();
  await expect(page.getByText('已恢复 1 项为待复核的新建候选；复核已保存，仍有阻断项')).toBeVisible();
  expect(calls.filter(call => call.path === 'review').at(-1)!.body.rooms.find((row: { id: number }) => row.id === 8))
    .toMatchObject({ action: 'CREATE', selected: true, confirmed: false });
  await page.locator('.el-checkbox:visible').filter({ hasText: '已删除（0）' }).click();
  await expect(roomRow(page, '待命名空间')).not.toHaveClass(/cad-row-withdrawn/);
});

test('withdrawing a room retains points and releases ownership', async ({ page }) => {
  const { calls } = await installBatchApi(page);
  await pick(roomRow(page, '弱电间'));
  await page.getByRole('button', { name: '批量删除', exact: true }).click();
  const prompt = page.locator('.el-message-box');
  await expect(prompt).toContainText('解除归属并保留 1 个点位');
  await prompt.getByRole('button', { name: '确认删除' }).click();
  await expect.poll(() => calls.filter(call => call.path === 'review').length).toBe(1);
  const saved = calls.find(call => call.path === 'review')!.body;
  expect(saved.rooms.map((row: { id: number; action: string }) => [row.id, row.action])).toEqual([[7, 'SKIP'], [8, 'CREATE']]);
  expect(saved.points[0].roomCandidateId).toBeUndefined();
  expect(saved.points.map((row: { id: number; action: string }) => [row.id, row.action])).toEqual([[7, 'CREATE'], [9, 'CREATE'], [10, 'CREATE']]);
});

test('batch confirmation separates suggestions and saves in one step', async ({ page }) => {
  const { calls } = await installBatchApi(page, path => path === 'assistance' ? {
    reviewVersion: 1, operation: 'CONFIRM_ALL', suggested: 1, unchanged: 0,
    changes: [
      { kind: 'ROOM', id: 7, label: '弱电间', reason: '位置、编号及处理方式符合批量确认条件', values: { confirmed: true }, tier: 'HIGH' },
      { kind: 'POINT', id: 7, label: 'D7', reason: '已分配有效房间，位置及编号符合批量确认条件', values: { confirmed: true }, tier: 'SUGGESTED' }
    ],
    skipped: [
      { kind: 'POINT', id: 9, label: 'D9', reason: '只有编号文字，没有识别到对应符号，请对照原图逐项确认', code: 'POINT_TEXT_ONLY' },
      { kind: 'FLOOR', id: 21, label: '1层', reason: '楼层号重复，请先关联已有楼层或处理重复候选', code: 'FLOOR_NUMBER_DUPLICATE' }
    ] } : undefined);
  await page.getByText('高级处理', { exact: true }).click();
  await page.getByRole('button', { name: '一键确认符合条件项' }).click();
  const dialog = page.getByRole('dialog', { name: '复核辅助处理清单' });
  await expect(dialog).toContainText('其中 1 项为「建议确认」，请抽查');
  await expect(dialog.getByRole('button', { name: '应用并保存复核' })).toBeDisabled();
  await dialog.locator('.el-checkbox').filter({ hasText: '我已对照图纸抽查' }).click();
  await dialog.getByRole('button', { name: '应用并保存复核' }).click();
  await expect(page.getByText('已应用 2 项，2 项仍需处理；复核已保存，仍有阻断项')).toBeVisible();
  const saved = calls.filter(call => call.path === 'review');
  expect(saved).toHaveLength(1);
  expect(saved[0]!.body.points.find((row: { id: number }) => row.id === 7)).toMatchObject({ confirmed: true });
  expect(saved[0]!.body.points.find((row: { id: number }) => row.id === 9)).toMatchObject({ confirmed: false });

  await page.getByRole('button', { name: '一键确认符合条件项' }).click();
  await dialog.getByRole('tab', { name: /需人工处理/ }).click();
  await expect(dialog.getByRole('row').filter({ hasText: '只有编号文字' }).first()).toContainText('1');
  await dialog.getByRole('button', { name: '选中这些候选' }).click();
  await expect(page.getByText('已选中 1 项，可在候选表下方的批量操作栏处理')).toBeVisible();
  await page.getByRole('tab', { name: /信息点清单/ }).click();
  await expect(page.getByText('已选 1 项')).toBeVisible();
});

test('assigns points inside a room boundary and confirms them without a preview', async ({ page }) => {
  const { calls } = await installBatchApi(page, path => path === 'assistance' ? {
    reviewVersion: 1, operation: 'ASSIGN_ROOM', suggested: 0, unchanged: 0, changes: [7, 9].map(id => ({ kind: 'POINT', id, label: `D${id}`,
      reason: '所属房间改为：弱电间', values: { roomCandidateId: 7, confirmed: false } })), skipped: [] } : undefined);
  await roomRow(page, '弱电间').locator('.label').click();
  await page.getByText('分配信息点', { exact: true }).click();
  await page.getByText('选中边界内点位').click();
  await page.getByText('确认分配 2 个信息点').click();
  const dialog = page.getByRole('dialog', { name: '复核辅助处理清单' });
  await expect(dialog).toHaveCount(0);
  const request = calls.find(call => call.path === 'assistance')!;
  expect(request.body).toMatchObject({ operation: 'ASSIGN_ROOM', roomCandidateId: 7, floorCandidateId: 21, pointIds: [7, 9] });

  await expect.poll(() => calls.filter(call => call.path === 'review').length).toBe(1);
  const points = calls.find(call => call.path === 'review')!.body.points;
  expect(calls.find(c => c.path === 'review')!.body.confirmation).toEqual({ floorId: 21, roomCandidateId: 7, rooms: [], points: [7, 9] });
  for (const id of [7, 9]) expect(points.find((row: { id: number }) => row.id === id)).toMatchObject({ roomCandidateId: 7, confirmed: true });
  expect(points.find((row: { id: number }) => row.id === 10).roomCandidateId).toBeFalsy();
});

test('room assignment resolves floor mismatch before preview and explicit save', async ({ page }) => {
  const { calls } = await installBatchApi(page, (path, body) => {
    if (path !== 'assistance') return;
    const acknowledged = body.draft.floors[0].mappingAcknowledged;
    return { reviewVersion: 1, operation: body.operation, suggested: 0, unchanged: 1,
      changes: acknowledged ? [{ kind: 'POINT', id: 9, label: 'D9', reason: '未分配 → 弱电间',
        values: { roomCandidateId: 7, confirmed: false } }] : [],
      skipped: acknowledged ? [] : [{ kind: 'FLOOR', id: 21, label: '1层', code: 'FLOOR_MAPPING_CONFLICT', reason: '请先确认目标楼层' }] };
  });
  await roomRow(page, '弱电间').locator('.label').click();
  await page.getByText('分配信息点', { exact: true }).click();
  await page.getByText('选中边界内点位').click();
  const dialog = page.getByRole('dialog', { name: '复核辅助处理清单' });
  await page.getByText('确认分配 2 个信息点').click();
  await expect(dialog).toContainText('二层.dxf');
  await expect(dialog).toContainText('新建 1层（楼层号 1）');
  await dialog.getByText('取消', { exact: true }).click();
  await page.getByText('确认分配 2 个信息点').click();
  expect(calls.filter(c => c.path === 'review')).toHaveLength(0);
  await dialog.getByText('确认目标楼层并分配').click();
  await expect(dialog).toBeHidden();
  const previews = calls.filter(c => c.path === 'assistance');
  expect(previews.map(c => !!c.body.draft.floors[0].mappingAcknowledged)).toEqual([false, false, true]);
  expect(previews[2]!.body).toMatchObject({ floorCandidateId: 21, roomCandidateId: 7, pointIds: [7, 9] });
  await expect.poll(() => calls.find(c => c.path === 'review')?.body).toMatchObject({
    floors: [{ id: 21, mappingAcknowledged: true }],
    points: expect.arrayContaining([expect.objectContaining({ id: 9, roomCandidateId: 7, confirmed: true })])
  });
});

test('floor assignment is a versioned preview and requires acknowledgement even for draft', async ({ page }) => {
  const { calls } = await installBatchApi(page, (path, body) => path === 'assistance' ? {
    reviewVersion: 1, operation: body.operation, suggested: 1, unchanged: 0, skipped: [],
    changes: [{ kind: 'POINT', id: 7, label: 'D7', reason: '唯一边界包含',
      values: { confirmed: true, roomCandidateId: 7 }, tier: 'SUGGESTED' }]
  } : undefined);
  await page.getByText('高级处理', { exact: true }).click();
  await page.getByRole('button', { name: '预览本层归属与确认' }).click();
  const dialog = page.getByRole('dialog', { name: '复核辅助处理清单' });
  await expect(dialog).toContainText('唯一边界包含');
  const draft = dialog.getByRole('button', { name: '仅应用到草稿' });
  await expect(draft).toBeDisabled();
  await dialog.locator('.el-checkbox').filter({ hasText: '我已对照图纸抽查' }).click();
  await draft.click();
  await expect(dialog).toBeHidden();
  expect(calls.filter(c => c.path === 'review')).toHaveLength(0);
  expect(calls.find(c => c.path === 'assistance')?.body).toMatchObject({ operation: 'CONFIRM_FLOOR', reviewVersion: 1 });
});

test('retry rejects duplicate floors and submits the chosen order without editing the review', async ({ page }) => {
  const { calls } = await installBatchApi(page);
  const scopes: (string | null)[] = [];
  await page.route(/\/api\/cad\/imports\/21\/parse(\?|$)/, route => {
    scopes.push(new URL(route.request().url()).searchParams.get('floorNumbers'));
    return route.fulfill({ json: cadJob(21, '二层') });
  });
  await page.getByText('返回识别', { exact: true }).click();
  await page.getByRole('button', { name: '按当前规则重新识别' }).click();
  const input = page.getByPlaceholder('沿用上次识别范围');
  await input.fill('2,2');
  const submit = page.locator('.el-message-box').getByRole('button', { name: '开始识别' });
  await submit.click();
  await expect(page.getByText('请输入最多 80 个不重复的非零楼层号', { exact: true })).toBeVisible();
  expect(scopes).toHaveLength(0);
  await input.fill('2，-1,1');
  await submit.click();
  await expect.poll(() => scopes).toEqual(['2,-1,1']);
  expect(calls.filter(c => c.path === 'review')).toHaveLength(0);
});

test('filters ambiguous room anchors and displays competing evidence', async ({ page }) => {
  await installBatchApi(page);
  await page.getByRole('tab', { name: /信息点清单/ }).click();
  await page.getByRole('tabpanel', { name: /信息点清单/ }).getByText('全部点位', { exact: true }).click();
  await page.getByRole('option', { name: '房名归属待核对' }).click();
  await expect(roomRow(page, 'D7')).toHaveCount(0);
  const point = roomRow(page, 'D10');
  await page.getByText('高级处理', { exact: true }).click();
  await expect(point).toContainText('仪器室');
  await point.locator('.label').click();
  await expect(page.locator('.candidate-evidence')).toContainText('备选 分析室');
});

test('confirms low confidence candidates on the current floor without prior edits', async ({ page }) => {
  const { calls } = await installBatchApi(page);
  await expect(page.locator('.cad-nav [role=tab]')).toHaveCount(2);
  await page.getByRole('tab', { name: /信息点清单/ }).click();
  await page.getByRole('button', { name: '选待确认 3' }).click();
  await page.getByRole('button', { name: '批量确认' }).click();
  await expect(page.locator('.el-message-box')).toContainText('低置信度');
  await page.getByText('确认并保存', { exact: true }).click();
  await expect.poll(() => calls.find(c => c.path === 'review')?.body.confirmation)
    .toEqual({ floorId: 21, rooms: [], points: [7, 9, 10] });
  await expect(page).toHaveURL(/jobId=21/);
  await page.reload();
  await expect(page.locator('.floor-review-summary')).toContainText('识别楼层');
});

test('limits bulk selection to matching results and clears it on search', async ({ page }) => {
  await installBatchApi(page);
  await page.getByRole('button', { name: '收起详情' }).click();
  await expect(page.locator('.cad-evidence-card')).toBeHidden();
  await page.getByRole('button', { name: '展开详情' }).click();
  await page.getByPlaceholder('搜索房间名称 / 编号').fill('待命名空间');
  await expect(page.getByRole('button', { name: '选已确认 0' })).toBeDisabled();
  await page.getByRole('button', { name: '全选筛选结果' }).click();
  await expect(page.getByText('已选 1 项')).toBeVisible();
  await page.getByPlaceholder('搜索房间名称 / 编号').fill('');
  await expect(page.getByRole('tabpanel', { name: /房间清单/ }).getByText('已选 0 项')).toBeVisible();
});

test('keeps publication conflicts visible after confirmation and filters existing system IDs', async ({ page }) => {
  await installBatchApi(page, undefined, ['D9']);
  await page.getByRole('tab', { name: /信息点清单/ }).click();
  await page.getByRole('button', { name: '选待确认 3' }).click();
  await page.getByRole('button', { name: '批量确认' }).click();
  await expect(page.locator('.el-message-box')).toContainText('台账 ID 已存在');
  await page.getByText('确认并保存', { exact: true }).click();
  await expect(page.getByText('未分配房间 · 2', { exact: true })).toHaveCount(0);
  await page.getByRole('tab', { name: /信息点清单/ }).click();
  await page.getByRole('tabpanel', { name: /信息点清单/ }).getByText('全部点位', { exact: true }).click();
  await page.getByRole('option', { name: '台账 ID 已存在' }).click();
  await expect(page.locator('.candidate:visible')).toHaveCount(1);
  await expect(page.locator('.candidate:visible')).toContainText('D9');
});

test('detaches a point through the room and persists the cleared assignment', async ({ page }) => {
  const { calls } = await installBatchApi(page);
  await roomRow(page, '弱电间').locator('.label').click();
  await page.getByText('分配信息点', { exact: true }).click();
  await page.getByText('全部', { exact: true }).click();
  await pick(roomRow(page, 'D7'));
  await page.getByRole('button', { name: '解除归属' }).click();
  await page.getByRole('button', { name: '解除并保存' }).click();
  await expect.poll(() => calls.find(call => call.path === 'review')?.body.points[0])
    .toMatchObject({ id: 7, roomCandidateId: null, confirmed: false });
});

test('floor marker controls are independent and assignment restores the original selection', async ({ page }) => {
  const { calls } = await installBatchApi(page);
  const rooms = page.getByRole('checkbox', { name: '房间', exact: true });
  const points = page.getByRole('checkbox', { name: '信息点', exact: true });
  await expect(rooms).toBeChecked();
  await expect(points).not.toBeChecked();
  await rooms.locator('../..').click();
  await expect(points).not.toBeChecked();
  await points.locator('../..').click();
  await expect(rooms).not.toBeChecked();
  await page.getByRole('button', { name: '全部显示' }).click();
  await expect(rooms).toBeChecked();
  await expect(points).toBeChecked();
  await points.locator('../..').click();
  await roomRow(page, '弱电间').locator('.label').click();
  await page.getByText('分配信息点', { exact: true }).click();
  await page.getByText('全选筛选结果', { exact: true }).click();
  await expect(page.getByText('确认分配 2 个信息点')).toBeEnabled();
  await page.getByText('取消分配', { exact: true }).click();
  await expect(rooms).toBeChecked();
  await expect(points).not.toBeChecked();
  await expect(page.getByText('有未保存修改')).toHaveCount(0);
  expect(calls.filter(c => c.path === 'review')).toHaveLength(0);
});

test('publishes only the current floor and keeps the next floor editable', async ({ page }) => {
  await installCadApi(page);
  const job = cadJob(21, '二层');
  const row = { selected: true, confirmed: true, action: 'CREATE', coordinateSheetId: 210 };
  const first = { ...job.floors[0], publishedFloorId: undefined as number | undefined,
    rooms: [{ ...row, id: 11, proposedName: '办公室', proposedCode: 'R11', proposedRoomType: 'NORMAL' }],
    points: [{ ...row, id: 12, roomCandidateId: 11, proposedCode: 'D12', serviceType: 'DATA' }] };
  const second = { ...job.floors[0], id: 22, detectedLabel: '2层', proposedName: '2层', proposedFloorNo: 2, primarySheetId: 220,
    rooms: [{ ...first.rooms[0], id: 13, coordinateSheetId: 220, confirmed: false }] };
  const detail = { ...job, floors: [first, second], sheets: [...job.sheets, { ...job.sheets[0], id: 220, floorLabel: '2层' }] };
  const requests: string[] = [];
  await page.route(/\/api\/cad\/imports\/21(?:\/publish(?:-preview)?(?:\?.*)?)?$/, route => {
    const url = new URL(route.request().url());
    if (url.pathname.endsWith('/publish-preview')) {
      requests.push(url.search);
      return route.fulfill({ json: { reviewVersion: 1, floorCandidateIds: [21], issues: [], changes: {}, switches: [] } });
    }
    if (url.pathname.endsWith('/publish')) {
      requests.push(url.search);
      first.publishedFloorId = 201;
      detail.reviewVersion++;
    }
    return route.fulfill({ json: detail });
  });
  await page.goto('/cad-imports');
  await openTask(page, '二层.dxf');
  const tabs = page.locator('.sheet-tabs');
  await expect(tabs).not.toContainText('（50）');
  const alternate = tabs.getByRole('button', { name: '建筑户型平面图', exact: true });
  await alternate.click();
  await expect(alternate).toHaveClass(/el-button--primary/);
  await page.getByText('确认本层并更新台账').click();
  await expect(page.getByRole('dialog', { name: '核对更新内容' })).toContainText('默认弱电平面图');
  expect(requests).toEqual(['?floorCandidateId=21']);
  await page.getByRole('button', { name: '确认更新台账' }).click();
  await expect(page.getByText('1层 已更新台账', { exact: true })).toBeVisible();
  expect(requests).toEqual(['?floorCandidateId=21', '?reviewVersion=1&floorCandidateId=21']);
  await expect(page.getByText('编辑楼层', { exact: true })).toHaveCount(0);
  await expect(page.getByText('查看楼栋管理')).toBeVisible();
  await page.getByRole('button', { name: '继续复核 · 2层' }).click();
  await expect(tabs).toHaveCount(0);
  await expect(page.getByText('编辑楼层', { exact: true })).toBeVisible();
  await expect(page.getByText('确认本层并更新台账')).toBeEnabled();
  await page.locator('.floor-list-card').getByText('1层', { exact: true }).first().click();
  const list = page.waitForRequest(req => new URL(req.url()).pathname === '/api/info-points');
  await page.getByText('查看信息点管理').click();
  expect(new URL((await list).url()).searchParams.get('floorId')).toBe('201');
});

test('failed assignment keeps selection and requires an explicit transfer from another room', async ({ page }) => {
  const { floor } = await installBatchApi(page, (_path, body) => ({
    reviewVersion: 1, operation: body.operation, skipped: [],
    changes: [{ id: 9, kind: 'POINT', values: { roomCandidateId: 7, confirmed: false } }]
  }));
  floor.points[1]!.roomCandidateId = 8;
  await page.reload();
  await expect(page.locator('.floor-review-summary')).toContainText('识别楼层');
  await roomRow(page, '弱电间').locator('.label').click();
  await page.getByText('分配信息点', { exact: true }).click();
  await page.getByText('全部', { exact: true }).click();
  await pick(roomRow(page, 'D9'));
  let saves = 0;
  await page.route('**/api/cad/imports/21/review', route => {
    saves++;
    return route.fulfill({ status: 409, json: { message: '复核版本已变化' } });
  });
  const button = page.getByRole('button', { name: '确认分配 1 个信息点' });
  await button.click();
  const confirm = page.locator('.el-message-box');
  await expect(confirm).toContainText('待命名空间 → 弱电间');
  await confirm.getByText('取消').click();
  expect(saves).toBe(0);
  await button.click();
  await confirm.getByText('确认改派', { exact: true }).click();
  await expect.poll(() => saves).toBe(1);
  await expect(button).toBeEnabled();
  await expect(roomRow(page, 'D9')).toContainText('待命名空间');
  await expect(roomRow(page, 'D9')).toContainText('待确认');
});

const unknownScale = { method: 'AUTO', originalUnit: 'UNKNOWN', unit: 'UNKNOWN', raster: false,
  canUseUnits: true, calibration: {} };

async function scaleFixture(page: Page, role = 'ADMIN') {
  await installCadApi(page, role);
  await page.route('**/cad16.svg', route => route.fulfill({ contentType: 'image/svg+xml',
    body: '<svg xmlns="http://www.w3.org/2000/svg" width="800" height="400" viewBox="0 0 800 400"><rect width="800" height="400" fill="white"/></svg>' }));
}

async function pickReference(dialog: Locator) {
  const canvas = dialog.locator('.cad-viewer__canvas');
  await expect(canvas.locator('.ol-viewport')).toBeVisible();
  const box = (await canvas.boundingBox())!;
  await canvas.click({ position: { x: box.width / 2 - 100, y: box.height / 2 } });
  await expect(dialog).toContainText('点击图纸选择终点');
  await canvas.click({ position: { x: box.width / 2 + 100, y: box.height / 2 } });
}

test('CAD-16 未知单位两点校准、缩放和测距', async ({ page }) => {
  await scaleFixture(page);
  const job = cadJob(21, '二层');
  const sheet = Object.assign(job.sheets[0]!, { scale: unknownScale, previewUrl: '/cad16.svg' });
  await page.route('**/api/cad/imports/21', route => route.fulfill({ json: job }));
  const writes: Record<string, unknown>[] = [];
  await page.route('**/api/cad/imports/21/calibration', route => {
    const data = route.request().postDataJSON();
    writes.push(data);
    const widthMeters = data.knownMeters * 100 / (data.x2 - data.x1);
    Object.assign(sheet.scale = { ...unknownScale }, { method: data.method, widthMeters,
      heightMeters: widthMeters / 2, calibration: data });
    job.reviewVersion++;
    return route.fulfill({ json: job });
  });
  await page.goto('/cad-imports');
  await openTask(page, '二层.dxf');
  const measure = page.getByRole('button', { name: '测量距离' });
  await expect(measure).toBeDisabled();
  await page.getByRole('button', { name: '校准比例' }).click();
  const dialog = page.getByRole('dialog', { name: '校准图纸比例' });
  await pickReference(dialog);
  await expect(dialog).toContainText('填写两点间的实际长度');
  await dialog.getByPlaceholder('输入已知长度').fill('6000');
  await dialog.locator('.el-select').click();
  await page.getByRole('option', { name: '毫米' }).click();
  await dialog.getByText('保存校准').click();
  await expect(page.locator('.scale-tools')).toContainText('已人工校准');
  expect(writes[0]).toMatchObject({ reviewVersion: 1, sheetId: 210, method: 'TWO_POINT', knownMeters: 6 });
  const bar = page.locator('.drawing-scale-bar');
  await expect(bar).toBeVisible();
  const pixelsPerMeter = () => bar.evaluate(element => {
    const [value, unit] = element.querySelectorAll('span')[1]!.textContent!.split(' ');
    return element.querySelector('i')!.getBoundingClientRect().width / (Number(value) * (unit === 'cm' ? .01 : 1));
  });
  const before = await pixelsPerMeter();
  await expect(dialog).toBeHidden();
  await page.locator('#app').getByLabel('放大CAD图').click();
  await expect.poll(pixelsPerMeter).toBeCloseTo(before * 2, 0);
  await measure.click();
  const reading = page.getByRole('dialog', { name: '测量距离' });
  await pickReference(reading);
  await expect(reading.locator('.measurement')).toBeVisible();
  expect(parseFloat(await reading.locator('.measurement').innerText())).toBeCloseTo(6, 1);
  expect(writes).toHaveLength(1);
});

for (const role of ['ADMIN', 'VIEWER']) {
  test('CAD-16 楼栋底图单位、恢复自动与权限 ' + role, async ({ page }) => {
    await scaleFixture(page, role);
    const floors = [{ id: 2, floorNo: 2, buildingId: 1, name: '二层' }];
    const buildings = [{ id: 1, name: '测试楼栋', floors }];
    const maps = [{ id: 3, floorId: 2, fileName: 'plan.svg', fileUrl: '/cad16.svg', sourceType: 'CAD_IMPORT',
      sourceSheetId: 210, assetType: 'CAD_SVG', versionNo: 2, isActive: true }];
    const responses: Record<string, unknown> = {
      '/api/buildings': { records: buildings }, '/api/buildings/workbench-tree': { records: buildings },
      '/api/buildings/1/floors': { records: floors }, '/api/maps': { records: maps },
      '/api/floors/2/markers': [], '/api/info-points/map-markers': [], '/api/cad/floors/2/geometry': []
    };
    await page.route(url => url.pathname in responses, route => route.fulfill({ json: responses[new URL(route.request().url()).pathname] }));
    const writes: Record<string, unknown>[] = [];
    await page.route('**/api/maps/3/calibration', route => {
      if (route.request().method() === 'PUT') writes.push(route.request().postDataJSON());
      const manual = writes.length === 1;
      return route.fulfill({ json: { ...unknownScale, revision: writes.length, active: true, versionNo: 2,
        originalUnit: 'METER', unit: manual ? 'FOOT' : 'METER', method: manual ? 'UNIT' : 'AUTO',
        widthMeters: manual ? 30.48 : 100, heightMeters: manual ? 15.24 : 50 } });
    });
    await page.goto('/building-workbench');
    const tools = page.locator('.scale-tools');
    await expect(tools).toContainText('图纸声明 · 米');
    const edit = tools.getByText('校准比例');
    if (role === 'VIEWER') {
      await expect(edit).toHaveCount(0);
      await expect(tools.getByText('测量距离')).toBeEnabled();
      return;
    }
    await edit.click();
    const dialog = page.getByRole('dialog', { name: '校准图纸比例' });
    await dialog.getByText('指定绘图单位').click();
    await dialog.locator('.el-select').click();
    await page.getByRole('option', { name: '英尺' }).click();
    await dialog.getByText('保存校准').click();
    await expect(tools).toContainText('已指定单位 · 英尺');
    await expect(dialog).toBeHidden();
    await edit.click();
    await dialog.getByText('恢复自动识别').click();
    await dialog.getByText('保存校准').click();
    await expect(tools).toContainText('图纸声明 · 米');
    expect(writes).toEqual([{ method: 'UNIT', unit: 'FOOT', revision: 0, versionNo: 2 },
      { method: 'AUTO', revision: 1, versionNo: 2 }]);
  });
}

test('quick selection replaces the previous set and undo keeps room ownership', async ({ page }) => {
  const { calls } = await installBatchApi(page);
  await expect(page.getByText('图纸工具', { exact: true })).toHaveCount(0);
  await expect(page.getByText('框选候选', { exact: true })).toHaveCount(0);
  await page.getByRole('button', { name: '选待确认 1' }).click();
  await expect(roomRow(page, '待命名空间').getByRole('checkbox')).toBeChecked();
  await page.getByRole('button', { name: '全选', exact: true }).click();
  await expect(page.getByText('已选 2 项')).toBeVisible();
  await page.getByRole('button', { name: '选已确认 1' }).click();
  await expect(roomRow(page, '待命名空间').getByRole('checkbox')).not.toBeChecked();
  await expect(page.getByRole('button', { name: '批量确认' })).toBeDisabled();
  await page.getByRole('button', { name: '取消确认' }).click();
  await page.getByText('确认并保存', { exact: true }).click();
  await expect.poll(() => calls.find(c => c.path === 'review')?.body.rooms[0].confirmed).toBe(false);
  expect(calls.find(c => c.path === 'review')?.body.points[0].roomCandidateId).toBe(7);
});

test('canvas focuses the selected point inside the list and preserves assignment selections', async ({ page }) => {
  await scaleFixture(page);
  const job = cadJob(21, '二层');
  Object.assign(job.sheets[0]!, { previewUrl: '/cad16.svg' });
  const common = { selected: true, action: 'CREATE', confirmed: false, coordinateSheetId: 210 };
  const points = Array.from({ length: 40 }, (_, i) => ({
    ...common, id: i + 1, cadLocalId: 'D' + (i + 1), serviceType: 'DATA', proposedCode: 'QA-F2-DATA-D' + (i + 1),
    xPercent: i === 30 ? 50 : i === 26 ? 65 : 10, yPercent: 50
  }));
  Object.assign(job.floors[0]!, { points, rooms: [
    { ...common, id: 1, proposedName: '宴会厅', proposedCode: 'R1', proposedRoomType: 'NORMAL', xPercent: 35, yPercent: 50 }
  ] });
  await page.route(/\/api\/cad\/imports\/21$/, route => route.fulfill({ json: job }));
  await page.goto('/cad-imports');
  await openTask(page, '二层.dxf');
  await page.getByRole('button', { name: '全部显示' }).click();
  const canvas = page.locator('.cad-viewer__canvas');
  await expect(canvas.locator('canvas').first()).toBeVisible();
  await canvas.scrollIntoViewIfNeeded();
  const size = (await canvas.boundingBox())!;
  const x = size.width / 2, y = size.height / 2, delta = Math.min(size.width - 40, (size.height - 40) * 2) * .15;
  const active = page.locator('.candidate:visible[data-current="true"]');
  await canvas.click({ position: { x, y } });
  await expect(active).toContainText('QA-F2-DATA-D31');
  await expect(active).toBeInViewport();
  await canvas.click({ position: { x: x - delta, y } });
  await expect(active).toContainText('宴会厅');
  await page.getByRole('button', { name: '分配信息点', exact: true }).click();
  await page.getByPlaceholder('搜索信息点编号').fill('D1');
  await canvas.click({ position: { x, y } });
  await expect(active).toContainText('QA-F2-DATA-D31');
  await expect(active).toBeInViewport();
  await canvas.click({ position: { x: x + delta, y } });
  await expect(active).toContainText('QA-F2-DATA-D27');
  await expect(page.getByRole('button', { name: '确认分配 2 个信息点' })).toBeEnabled();
  await page.getByText('清空', { exact: true }).click();
  const box = page.getByRole('button', { name: '框选信息点' });
  await box.click();
  await page.keyboard.press('Escape');
  await expect(page.getByText('取消框选')).toHaveCount(0);
  await box.click();
  await canvas.scrollIntoViewIfNeeded();
  const rect = (await canvas.boundingBox())!;
  await page.mouse.move(rect.x + x - 25, rect.y + y - 25);
  await page.mouse.down();
  await page.mouse.move(rect.x + x + delta + 25, rect.y + y + 25, { steps: 8 });
  await page.mouse.up();
  await expect(page.getByRole('button', { name: '确认分配 2 个信息点' })).toBeEnabled();
});

test('partial preview locates the blocking point without writing the floor', async ({ page }) => {
  await installBatchApi(page);
  await page.route('**/api/cad/imports/21/publish-preview?floorCandidateId=21', route => route.fulfill({
    json: { reviewVersion: 1, floorCandidateIds: [21], issues: ['D9 · 台账 ID 已存在'], blockingPointIds: [9], changes: {}, switches: [] }
  }));
  await page.getByText('确认本层并更新台账', { exact: true }).click();
  await expect(page.locator('.el-message-box')).toContainText('台账 ID 已存在');
  await page.getByRole('button', { name: '定位信息点' }).click();
  await expect(page.locator('.candidate:visible[data-current="true"]')).toContainText('D9');
  await expect(page.getByRole('button', { name: '确认更新台账' })).toHaveCount(0);
});

test('single drawing hides tabs and restores a skipped floor with capacity and matching tools', async ({ page }) => {
  const job = cadJob(21, '二层');
  job.sheets = [{ ...job.sheets[0], professionalType: 'UNKNOWN', entityCount: 8373 }];
  job.floorCapacity.configured = 2;
  job.summary = { reviewIssues: ['楼栋容量不足'] };
  const writes = await installCadApi(page, 'ADMIN', [job]);
  await page.goto('/cad-imports');
  await openTask(page, '二层.dxf');
  await expect(page.locator('.sheet-tabs')).toHaveCount(0);
  await page.getByText('高级处理', { exact: true }).click();
  await expect(page.getByRole('button', { name: '楼层匹配建议', exact: true })).toBeVisible();
  await expect(page.getByRole('button', { name: '本层已有房间匹配建议' })).toBeVisible();
  await page.getByText(/上次保存时整份图纸/).click();
  await expect(page.locator('.review-content .issue-list')).toContainText('楼栋容量不足');
  const capacity = page.getByRole('button', { name: '调整楼栋层数', exact: true });
  await capacity.click();
  await page.getByRole('dialog', { name: '明确调整楼栋层数' }).getByText('取消').click();
  const dialog = page.getByRole('dialog', { name: '调整楼层与户型' });
  await page.getByRole('button', { name: '编辑楼层' }).click();
  await dialog.getByText('跳过', { exact: true }).click();
  await dialog.getByText('应用到复核').click();
  await expect(capacity).toHaveCount(0);
  await expect(page.getByRole('button', { name: '确认本层并更新台账' })).toHaveCount(0);
  await page.getByRole('button', { name: '编辑楼层' }).click();
  await dialog.getByText('新建楼层', { exact: true }).click();
  await dialog.getByRole('spinbutton').fill('2');
  await dialog.getByRole('spinbutton').press('Tab');
  await dialog.getByText('应用到复核').click();
  await expect(capacity).toBeDisabled();
  await expect(page.getByRole('button', { name: '确认本层并更新台账' })).toBeEnabled();
  expect(writes).toHaveLength(0);
});

test('rejects a preview covering more than the requested floor', async ({ page }) => {
  await installCadApi(page);
  await page.route('**/api/cad/imports/21/publish-preview?floorCandidateId=21', route => route.fulfill({
    json: { reviewVersion: 1, floorCandidateIds: [21, 22], issues: [], changes: {}, switches: [] }
  }));
  await page.goto('/cad-imports');
  await openTask(page, '二层.dxf');
  await page.getByRole('button', { name: '确认本层并更新台账' }).click();
  await expect(page.getByText(/未能核对单层更新范围/)).toBeVisible();
  await expect(page.getByRole('dialog', { name: '核对更新内容' })).toHaveCount(0);
});

test('area evidence does not add a room or dirty the draft when changing map visibility', async ({ page }) => {
  const calls = await installCadApi(page);
  const job = cadJob(21, '二层');
  const room = { id: 12, proposedName: '房间', proposedCode: 'R12', selected: true, action: 'CREATE', confirmed: false,
    evidence: { evidence: { areaAnnotation: { text: '32.65', explicit: false, sourceHandle: 'C1' } } } };
  await page.route('**/api/cad/imports/21', route => route.fulfill({ json: {
    ...job, floors: [{ ...job.floors[0], rooms: [room] }]
  } }));
  await page.goto('/cad-imports');
  await openTask(page, '二层.dxf');
  await expect(page.locator('.candidate:visible')).toHaveCount(1);
  await expect(page.locator('.candidate-note')).toContainText('疑似面积 32.65');
  await page.getByText('面积标注', { exact: true }).click();
  await page.getByText('CAD底图', { exact: true }).click();
  await expect(page.getByText('当前显示设置已隐藏底图')).toBeVisible();
  await page.getByRole('button', { name: '恢复底图显示' }).click();
  await expect(page.getByRole('checkbox', { name: 'CAD底图' })).toBeChecked();
  await expect(page.getByText('有未保存修改')).toHaveCount(0);
  expect(calls).toHaveLength(0);
});

for (const role of ['ADMIN', 'VIEWER']) {
  test('empty map repair uses current version and sheet with role ' + role, async ({ page }) => {
    await installCadApi(page, role);
    const job = cadJob(21, '二层');
    await page.route('**/api/cad/imports/21', route => route.fulfill({ json: {
      ...job, sheets: [{ ...job.sheets[0], previewIssue: '底图无绘图内容' }]
    } }));
    const writes: string[] = [];
    await page.route('**/api/cad/imports/21/sheets/**', route => {
      const req = route.request();
      const url = new URL(req.url());
      writes.push(req.method() + ' ' + url.pathname + url.search);
      return route.fulfill({ status: 409, json: { message: '复核版本已变化，请刷新' } });
    });
    await page.goto('/cad-imports');
    await openTask(page, '二层.dxf');
    await expect(page.getByText('底图无绘图内容')).toBeVisible();
    const repair = page.getByRole('button', { name: '修复底图', exact: true });
    if (role === 'VIEWER') {
      await expect(repair).toHaveCount(0);
      return;
    }
    await repair.click();
    await page.getByRole('button', { name: '开始修复' }).click();
    await expect(page.getByText('复核版本已变化，请刷新', { exact: true })).toBeVisible();
    expect(writes).toEqual(['POST /api/cad/imports/21/sheets/210/repair-preview?reviewVersion=1']);
    await expect(repair).toBeEnabled();
  });
}

test('selects only unchanged pending measurement names for manual cleanup', async ({ page }) => {
  await installCadApi(page);
  const job = cadJob(21, '二层');
  const rooms = ['12.45', '机房', '12.45'].map((proposedName, id) => ({
    id: id + 12, proposedName, proposedCode: 'R' + id, sourceText: '12.45', measurementWarning: '疑似面积',
    selected: true, action: 'CREATE', confirmed: id === 2
  }));
  await page.route('**/api/cad/imports/21', route => route.fulfill({ json: {
    ...job, floors: [{ ...job.floors[0], rooms }]
  } }));
  await page.goto('/cad-imports');
  await openTask(page, '二层.dxf');
  await page.getByRole('button', { name: '选疑似标注 1' }).click();
  await expect(page.getByText('已选 1 项', { exact: true })).toBeVisible();
  await expect(page.locator('.candidate:visible')).toHaveCount(3);
});
