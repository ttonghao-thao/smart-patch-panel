import { describe, expect, it } from 'vitest';
import { cadDiagnosis } from './cadDiagnosis';

describe('CAD 诊断', () => {
  it.each([
    ['ROOM_CONFLICT', '待核对'], ['XREF_NOT_LOADED', '外参'], ['UNKNOWN_SYMBOL', '补录'],
    ['TIMEOUT', '管理员'], ['OOM', '系统问题'], ['UNSPECIFIED', '原因待确认']
  ])('%s 依据实际证据提供下一步', (code, action) => {
    expect(cadDiagnosis(code, '')).toContain(action);
  });
});
