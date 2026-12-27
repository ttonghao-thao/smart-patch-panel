import { describe, expect, it } from 'vitest';
import pageSource from '../pages/ServiceCommandPage.vue?raw';

describe('service command presentation', () => {
  it('uses consistent table text and shows only the concrete object name', () => {
    expect(pageSource).toContain('.command-table :deep(.cell),.command-table :deep(.el-tag) { font-size: 14px; }');
    expect(pageSource).toContain('.command-no { font: inherit; }');
    expect(pageSource).toContain("{{ row.target_name || '-' }}");
    expect(pageSource).not.toContain('targetKindLabel(row.target_kind)');
    expect(pageSource).not.toContain('targetKindLabel(selected.target_kind)');
  });

  it('merges lifecycle timestamps visually without collapsing their source fields', () => {
    expect(pageSource).toContain('v-for="item in timeEntries(selected)"');
    expect(pageSource).toContain("{ label: '创建', value: row.created_at }");
    expect(pageSource).toContain("{ label: '发布', value: row.published_at }");
    expect(pageSource).toContain("value: row.responded_at");
    expect(pageSource).toContain("{ label: '完成', value: row.finished_at }");
    expect(pageSource).toContain('<el-option label="创建时间" value="createdAt" />');
    expect(pageSource).toContain('<el-option label="完成时间" value="finishedAt" />');
  });

  it('labels broadcast counts as response progress rather than an expected execution result', () => {
    expect(pageSource).toContain("row.result_kind === 'RESPONSE_PROGRESS' ? '响应进度' : '执行结果'");
    expect(pageSource).toContain('已响应 ${Number(row.response_count || 0)} / 目标 DTU');
    expect(pageSource).toContain('成功和失败响应都会计入已响应');
    expect(pageSource).toContain("row.result_kind === 'RESPONSE_PROGRESS' && Number(row.failure_count || 0) > 0");
    expect(pageSource).toContain('发现请求未保存目标总数');
    expect(pageSource).not.toContain('预期 2');
  });
});
