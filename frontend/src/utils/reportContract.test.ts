import { describe, expect, it } from 'vitest';
import reportPageSource from '../pages/ReportCenterPage.vue?raw';
import infoPointPageSource from '../pages/InfoPointManagePage.vue?raw';
import rackPageSource from '../pages/RackPage.vue?raw';
import rackTypesSource from '../types/rackWorkbench.ts?raw';
import visualizationTypesSource from '../types/rackVisualization.ts?raw';

describe('report and import contracts', () => {
  it('separates current inventory reports from period event filters', () => {
    expect(reportPageSource).toContain("date: true");
    expect(reportPageSource).toContain("selectedReport.value.date ? filters.startDate");
    expect(reportPageSource).toContain("当前配线架配置端口状态，不含交换机端口");
    expect(reportPageSource).toContain("按命令创建日期");
    expect(reportPageSource).toContain("按首次发生日期");
  });

  it('freezes successful filters for report export and paged drilldown', () => {
    expect(reportPageSource).toContain("generatedRequest.value = request");
    expect(reportPageSource).toContain("request.params");
    expect(reportPageSource).toContain("page: drillPage.value, size: drillSize");
    expect(reportPageSource).toContain("筛选条件已变化，请重新生成报表");
    expect(reportPageSource).toContain("request.type !== 'devices'");
  });

  it('states that import previews must be revalidated after backend restart', () => {
    expect(infoPointPageSource).toContain("过期、服务重启或请求切换到其他实例后需重新上传校验");
    expect(rackPageSource).toContain("过期、服务重启或请求切换到其他实例后需重新上传校验");
    expect(infoPointPageSource).toContain('preview.expiresAt');
    expect(rackPageSource).toContain('preview.expiresAt');
  });

  it('removes retired rack domain variants and represents SQL null', () => {
    expect(rackTypesSource).not.toContain("'router'");
    expect(rackTypesSource).not.toContain("'actual'");
    expect(rackTypesSource).toContain("'unsupported'");
    expect(visualizationTypesSource).not.toContain("in_dynamic_link");
    expect(visualizationTypesSource).toContain("info_point_id?: number | null");
  });
});
