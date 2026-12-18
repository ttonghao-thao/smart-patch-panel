import { describe, expect, it } from 'vitest';
import crudPageSource from '../components/CrudPage.vue?raw';
import adminLayoutSource from '../layout/AdminLayout.vue?raw';
import buildingWorkbenchSource from '../pages/BuildingWorkbenchPage.vue?raw';
import infoPointManageSource from '../pages/InfoPointManagePage.vue?raw';
import operationsScreenSource from '../pages/OperationsScreenPage.vue?raw';
import resourcePageSource from '../pages/ResourcePage.vue?raw';
import routerSource from '../router/index.ts?raw';

const pageSources = import.meta.glob('../pages/*.vue', {
  eager: true,
  import: 'default',
  query: '?raw'
}) as Record<string, string>;

const pagesWithoutPageHeading = [
  'AlertCenterPage.vue',
  'BuildingWorkbenchPage.vue',
  'CadImportPage.vue',
  'CommandManagePage.vue',
  'FirmwareUpgradePage.vue',
  'GlobalSearchPage.vue',
  'InfoPointManagePage.vue',
  'NmsMacMonitorPage.vue',
  'NmsSwitchOpsPage.vue',
  'NmsVctPage.vue',
  'OpsMonitorPage.vue',
  'RackPage.vue',
  'ReportCenterPage.vue',
  'ServiceCommandPage.vue',
  'SnmpScanPage.vue',
  'SystemConfigPage.vue',
  'WorkOrderPage.vue'
];

describe('second-level page layout', () => {
  it('renders only the second-level menu name as the top title', () => {
    expect(adminLayoutSource).toContain('const moduleNavigationItem = currentModuleNavigation.value?.items.find((item) => routeMatches(item.path));');
    expect(adminLayoutSource).toContain('return moduleNavigationItem.label;');
    expect(adminLayoutSource).toContain('return item.label;');
    expect(adminLayoutSource).not.toContain('`${group.title} / ${item.label}`');
    expect(adminLayoutSource).toContain("{ path: '/building-workbench', label: '楼栋管理'");
    expect(adminLayoutSource).toContain("{ path: '/info-points', label: '信息点管理'");
    expect(adminLayoutSource).not.toContain("label: '快速查询'");
    expect(adminLayoutSource).toContain('<h1>{{ currentMenuTitle }}</h1>');
    expect(adminLayoutSource).not.toContain('综合布线资源、端口和链路管理');
    expect(operationsScreenSource).toContain('<h1>综合运营大屏</h1>');
    expect(operationsScreenSource).not.toContain('<h1>工作台 / 综合运营大屏</h1>');
  });

  it('removes the home dashboard menu, route and page entry', () => {
    expect(adminLayoutSource).not.toContain('首页工作台');
    expect(routerSource).not.toContain('DashboardPage');
    expect(routerSource).not.toContain("path: 'dashboard'");
    expect(routerSource).toContain("redirect: '/workbench/dtu-monitor'");
  });

  it('removes the legacy batch operations menu and route', () => {
    expect(adminLayoutSource).not.toContain('批量运维');
    expect(routerSource).not.toContain('Phase2OperationPage');
    expect(routerSource).not.toContain("phase2/imports");
    expect(pageSources['../pages/Phase2OperationPage.vue']).toBeUndefined();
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

  it('consolidates the sidebar into business entries while preserving operation pages in module navigation', () => {
    const primaryMenu = adminLayoutSource.slice(
      adminLayoutSource.indexOf('const menuGroups'),
      adminLayoutSource.indexOf('const moduleNavigations')
    );
    expect(primaryMenu.match(/title: '/g)).toHaveLength(4);
    expect(primaryMenu.match(/icon: /g)).toHaveLength(17);
    expect(primaryMenu).toContain("title: '运维闭环'");
    expect(primaryMenu).not.toContain("label: '链路工作台'");
    expect(primaryMenu).not.toContain("label: '空间可视化'");
    expect(primaryMenu).toContain("label: '服务中心'");
    expect(primaryMenu).toContain("label: '报表中心'");
    expect(primaryMenu.indexOf("label: 'SPP 运维'")).toBeGreaterThan(primaryMenu.indexOf("title: '运维闭环'"));
    expect(primaryMenu).toMatch(/path: '\/nms\/topology',\s+label: 'SPP 运维'/);
    expect(routerSource).toContain("path: 'system/basic-data', redirect: '/system/basic-data/device-brands'");
    expect([...adminLayoutSource.matchAll(/path: '\/system\/basic-data\/([^']+)'/g)].map(match => match[1]))
      .toEqual(['device-brands', 'device-types', 'info-point-types', 'port-types', 'room-types']);
    expect(primaryMenu).not.toContain("label: '运维健康'");
    expect(primaryMenu).not.toContain("title: '自动化'");
    expect(adminLayoutSource).toContain('const activeMenuPath = computed');
    expect(adminLayoutSource).toContain(':default-active="activeMenuPath"');
    expect(adminLayoutSource).toContain('aria-label="当前业务模块导航"');
    expect(adminLayoutSource).toContain("{ path: '/nms/switch-ops', label: '交换机运维' }");
    expect(adminLayoutSource).toContain("{ path: '/phase2/snmp-scan', label: 'SNMP MAC 扫描' }");
    expect(adminLayoutSource).toContain("{ path: '/phase3/work-orders', label: '工单管理' }");
    expect(adminLayoutSource).toContain("{ path: '/service/commands', label: '指令管理', roles: ['SUPER_ADMIN', 'ADMIN', 'OPERATOR'] }");
    expect(adminLayoutSource.indexOf("label: '指令管理'")).toBeLessThan(adminLayoutSource.indexOf("label: '告警处理'"));
    expect(adminLayoutSource.indexOf("label: '告警处理'")).toBeLessThan(adminLayoutSource.indexOf("label: '工单管理'"));
    expect(adminLayoutSource).not.toContain("{ path: '/phase3/integrations', label: '系统集成' }");
    expect(adminLayoutSource).not.toContain('高级台账');
    expect(routerSource).toContain("{ path: 'alarms', redirect: '/phase2/alerts' }");
    expect(routerSource).toContain("{ path: 'search', redirect: '/phase2/search' }");
    expect(routerSource).toContain("path: 'service/commands',");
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

  it('keeps building refresh beside delete', () => {
    const buildingActions = buildingWorkbenchSource.slice(
      buildingWorkbenchSource.indexOf('<div class="search-actions">'),
      buildingWorkbenchSource.indexOf('</div>\n      </section>')
    );
    expect(buildingActions).toContain('@click="reloadAll"');
    expect(buildingActions).toContain('删除楼栋');
  });
});
