import { describe, expect, it } from 'vitest';
import { cadDiagnosis } from './cadDiagnosis';

describe('CAD 诊断', () => {
  it('does not infer a missing reference from a truncated header', () => {
    const guidance = cadDiagnosis('', 'DXF 文件头读取提前结束');
    expect(guidance).toContain('文件完整性');
    expect(guidance).not.toContain('外参');
  });
  it.each([
    ['MULTIPORT_ORDER', '逐口'], ['OPEN_ROOM_BOUNDARY', '补画'], ['DOOR_BOUNDARY_BRIDGES', '门洞'],
    ['ROOM_INSTRUCTION_TEXT', '施工说明'], ['SHX_FONT', '字形'], ['DXF_AUDIT', '修复记录'],
    ['ROOM_CONFLICT', '待核对'], ['XREF_NOT_LOADED', '外参'], ['UNKNOWN_SYMBOL', '补录'],
    ['TIMEOUT', '管理员'], ['OOM', '系统问题'], ['UNSPECIFIED', '原因待确认']
  ])('%s 依据实际证据提供下一步', (code, action) => {
    expect(cadDiagnosis(code, '')).toContain(action);
  });
});
