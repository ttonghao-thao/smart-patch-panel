import { describe, expect, it } from 'vitest';
import { createLatestRequestGuard, sameReportRequest, type ReportRequestSnapshot } from './reportRequestState';

const august: ReportRequestSnapshot = {
  type: 'commands',
  label: '指令信息查询',
  semantics: '按命令创建日期统计期间事件及当前处理状态',
  params: { keyword: 'DTU-1', startDate: '2026-08-01', endDate: '2026-08-31' }
};

describe('report request state', () => {
  it('detects that changed filters no longer describe the generated result', () => {
    expect(sameReportRequest(august, { ...august, params: { ...august.params } })).toBe(true);
    expect(sameReportRequest(august, {
      ...august,
      params: { ...august.params, startDate: '2026-09-01', endDate: '2026-09-30' }
    })).toBe(false);
  });

  it('accepts only the newest asynchronous request', () => {
    const guard = createLatestRequestGuard();
    const older = guard.start();
    const newer = guard.start();

    expect(guard.isLatest(older)).toBe(false);
    expect(guard.isLatest(newer)).toBe(true);
  });
});
