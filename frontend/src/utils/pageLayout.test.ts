import { describe, expect, it } from 'vitest';
import crudPageSource from '../components/CrudPage.vue?raw';
import adminLayoutSource from '../layout/AdminLayout.vue?raw';
import buildingWorkbenchSource from '../pages/BuildingWorkbenchPage.vue?raw';
import dashboardSource from '../pages/DashboardPage.vue?raw';
import infoPointManageSource from '../pages/InfoPointManagePage.vue?raw';
import operationsScreenSource from '../pages/OperationsScreenPage.vue?raw';
import resourcePageSource from '../pages/ResourcePage.vue?raw';

const pageSources = import.meta.glob('../pages/*.vue', {
  eager: true,
  import: 'default',
  query: '?raw'
}) as Record<string, string>;

const pagesWithoutPageHeading = [
  'AlertCenterPage.vue',
  'AnalysisPage.vue',
  'BuildingWorkbenchPage.vue',
  'CadImportPage.vue',
  'CommandManagePage.vue',
  'DashboardPage.vue',
  'DynamicPatchPage.vue',
  'FirmwareUpgradePage.vue',
  'GisCampusPage.vue',
  'GlobalSearchPage.vue',
  'InfoPointManagePage.vue',
  'InspectionPage.vue',
  'IntegrationPage.vue',
  'LinkPage.vue',
  'NmsCorePage.vue',
  'NmsHealthPage.vue',
  'NmsMacMonitorPage.vue',
  'NmsSwitchOpsPage.vue',
  'NmsVctPage.vue',
  'OpsMonitorPage.vue',
  'OpticalFiberPage.vue',
  'Phase2OperationPage.vue',
  'RackPage.vue',
  'ReportCenterPage.vue',
  'SnmpScanPage.vue',
  'StaticLinkTracePage.vue',
  'SystemConfigPage.vue',
  'ThreeRoomPage.vue',
  'WorkOrderPage.vue'
];

describe('second-level page layout', () => {
  it('renders the top title from the sidebar group and item labels without a description', () => {
    expect(adminLayoutSource).toContain('return `${group.title} / ${item.label}`');
    expect(adminLayoutSource).toContain("{ path: '/building-workbench', label: '楼栋管理'");
    expect(adminLayoutSource).toContain("{ path: '/info-points', label: '信息点管理'");
    expect(adminLayoutSource).toContain('<h1>{{ currentMenuTitle }}</h1>');
    expect(adminLayoutSource).not.toContain('综合布线资源、端口和链路管理');
    expect(operationsScreenSource).toContain('<h1>工作台 / 综合运营大屏</h1>');
  });

  it('removes page-level headings and descriptions from custom second-level pages', () => {
    pagesWithoutPageHeading.forEach((fileName) => {
      const source = pageSources[`../pages/${fileName}`];
      expect(source, fileName).toBeTypeOf('string');
      expect(source, fileName).not.toMatch(/<h2(?:\s|>)/);
    });
    expect(buildingWorkbenchSource).not.toContain('楼栋、楼层、房间、信息点与楼层地图统一管理');
    expect(infoPointManageSource).not.toContain('维护信息点资料、二维码和 Excel/CSV 导入数据');
    expect(pageSources['../pages/HelpDocumentPage.vue']).not.toContain('线架系统接口帮助文档</h2>');
  });

  it('hides only the shared CRUD page heading for direct menu pages', () => {
    expect(resourcePageSource).toContain('hide-page-heading');
    expect(crudPageSource).toContain('<div v-if="!hidePageHeading">');
    expect(crudPageSource).toContain('<h2>{{ config.title }}</h2>');
  });

  it('keeps desktop navigation and workspace in independent scroll containers', () => {
    expect(adminLayoutSource).toContain('data-scroll-region="navigation"');
    expect(adminLayoutSource).toContain('data-scroll-region="navigation-menu"');
    expect(adminLayoutSource).toContain('data-scroll-region="workspace"');
  });

  it('keeps the help table of contents and document body independently scrollable', () => {
    const helpSource = pageSources['../pages/HelpDocumentPage.vue'];
    expect(helpSource).toContain('ref="contentRef" class="help-document-content"');
    expect(helpSource).toContain("container.scrollTo({ top, behavior: 'smooth' })");
    expect(helpSource).toContain('.help-document-page {\n  display: flex;\n  flex-direction: column;\n  height: 100%;');
    expect(helpSource).toContain('.help-document-toc {');
    expect(helpSource).toContain('.help-document-content {');
    expect(helpSource).toContain('overflow-y: auto;');
  });

  it('places the six dashboard shortcuts beside status refresh and building refresh beside delete', () => {
    const dashboardToolbar = dashboardSource.slice(
      dashboardSource.indexOf('<div class="page-toolbar">'),
      dashboardSource.indexOf('<div class="section-label">')
    );
    const dashboardActions = dashboardSource.slice(
      dashboardSource.indexOf('const quickActions = ['),
      dashboardSource.indexOf('];', dashboardSource.indexOf('const quickActions = ['))
    );
    ['快速查询', '机柜视图', '告警处理', '工单管理', '报表中心', '运营大屏'].forEach((label) => {
      expect(dashboardActions).toContain(`label: '${label}'`);
    });
    expect(dashboardToolbar).toContain('v-for="action in quickActions"');
    expect(dashboardToolbar).toContain(':icon="Refresh" @click="loadSummary">状态刷新</el-button>');
    expect(dashboardSource).not.toContain("label: '地图定位'");
    expect(dashboardSource).not.toContain('class="quick-actions"');

    const buildingActions = buildingWorkbenchSource.slice(
      buildingWorkbenchSource.indexOf('<div class="search-actions">'),
      buildingWorkbenchSource.indexOf('</div>\n      </section>')
    );
    expect(buildingActions).toContain('@click="reloadAll"');
    expect(buildingActions).toContain('删除楼栋');
  });
});
