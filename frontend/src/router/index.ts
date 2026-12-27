import { createRouter, createWebHistory } from 'vue-router';
import { canView } from '../utils/menuAccess';
import { useAuthStore } from '../stores/auth';

const AdminLayout = () => import('../layout/AdminLayout.vue');
const ChangePasswordPage = () => import('../pages/ChangePasswordPage.vue');
const CommandManagePage = () => import('../pages/CommandManagePage.vue');
const ControlInterfaceTestPage = () => import('../pages/ControlInterfaceTestPage.vue');
const DeviceTemplatePage = () => import('../pages/DeviceTemplatePage.vue');
const DeviceManagePage = () => import('../pages/DeviceManagePage.vue');
const DtuConfigPage = () => import('../pages/DtuConfigPage.vue');
const DtuManagePage = () => import('../pages/DtuManagePage.vue');
const FirmwareUpgradePage = () => import('../pages/FirmwareUpgradePage.vue');
const InfoPointManagePage = () => import('../pages/InfoPointManagePage.vue');
const AlertCenterPage = () => import('../pages/AlertCenterPage.vue');
const BuildingWorkbenchPage = () => import('../pages/BuildingWorkbenchPage.vue');
const CadImportPage = () => import('../pages/CadImportPage.vue');
const GlobalSearchPage = () => import('../pages/GlobalSearchPage.vue');
const HelpDocumentPage = () => import('../pages/HelpDocumentPage.vue');
const LoginPage = () => import('../pages/LoginPage.vue');
const MobileInfoPointPage = () => import('../pages/MobileInfoPointPage.vue');
const NmsMacMonitorPage = () => import('../pages/NmsMacMonitorPage.vue');
const NmsSwitchOpsPage = () => import('../pages/NmsSwitchOpsPage.vue');
const NmsVctPage = () => import('../pages/NmsVctPage.vue');
const OperationsScreenPage = () => import('../pages/OperationsScreenPage.vue');
const OpsMonitorPage = () => import('../pages/OpsMonitorPage.vue');
const PortOverviewPage = () => import('../pages/PortOverviewPage.vue');
const RackPage = () => import('../pages/RackPage.vue');
const ReportCenterPage = () => import('../pages/ReportCenterPage.vue');
const ResourcePage = () => import('../pages/ResourcePage.vue');
const ServiceCommandPage = () => import('../pages/ServiceCommandPage.vue');
const SnmpScanPage = () => import('../pages/SnmpScanPage.vue');
const NotificationRecordsPage = () => import('../pages/NotificationRecordsPage.vue');
const SystemConfigPage = () => import('../pages/SystemConfigPage.vue');
const WorkOrderPage = () => import('../pages/WorkOrderPage.vue');

const configurationRoles = ['SUPER_ADMIN', 'ADMIN'];
const testRoles = configurationRoles;

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/login', component: LoginPage },
    { path: '/change-password', component: ChangePasswordPage },
    { path: '/mobile/info-points/:code', component: MobileInfoPointPage, meta: { public: true, title: '信息点详情' } },
    { path: '/screen', component: OperationsScreenPage, meta: { title: '综合运营大屏' } },
    {
      path: '/',
      component: AdminLayout,
      redirect: '/workbench/dtu-monitor',
      children: [
        { path: 'workbench/dtu-monitor', component: OpsMonitorPage, meta: { title: 'DTU监控大屏' } },
        { path: 'users', component: ResourcePage, meta: { title: '用户管理', resourceKey: 'users' } },
        { path: 'building-workbench', component: BuildingWorkbenchPage, meta: { title: '楼栋管理' } },
        { path: 'cad-imports', component: CadImportPage, meta: { title: 'CAD图纸识别' } },
        { path: 'cad-imports/campus', component: () => import('../pages/CampusPage.vue'), meta: { title: '园区光缆' } },
        { path: 'cad-imports/help', component: HelpDocumentPage, meta: { title: 'CAD识别使用帮助', documentKind: 'CAD识别使用帮助', documentSource: '/docs/cad-recognition-guide.md' } },
        { path: 'buildings', redirect: '/building-workbench' },
        { path: 'floors', redirect: '/building-workbench' },
        { path: 'rooms', redirect: '/building-workbench' },
        { path: 'racks', component: RackPage, meta: { title: '机柜管理' } },
        { path: 'devices', component: DeviceManagePage, meta: { title: '设备管理' } },
        { path: 'ports', component: PortOverviewPage, meta: { title: '端口管理' } },
        { path: 'info-points', component: InfoPointManagePage, meta: { title: '信息点管理' } },
        { path: 'links', redirect: '/racks' },
        { path: 'maps', redirect: '/building-workbench' },
        { path: 'alarms', redirect: '/phase2/alerts' },
        {
          path: 'service/commands',
          component: ServiceCommandPage,
          meta: { title: '指令管理', roles: ['SUPER_ADMIN', 'ADMIN', 'VIEWER'] }
        },
        { path: 'search', redirect: '/phase2/search' },
        { path: 'nms/health', redirect: '/nms/switch-ops' },
        { path: 'nms/core', redirect: '/nms/switch-ops' },
        { path: 'nms/customers', redirect: '/nms/switch-ops' },
        { path: 'nms/topology', component: () => import('../pages/NetworkTopologyPage.vue'), meta: { title: '网络拓扑' } },
        { path: 'nms/switch-ops', component: NmsSwitchOpsPage, meta: { title: '交换机运维' } },
        { path: 'nms/switches', redirect: '/nms/switch-ops' },
        { path: 'nms/switch-ports', redirect: '/nms/switch-ops' },
        { path: 'nms/patch-panels', redirect: '/ports' },
        { path: 'nms/patch-panel-ports', redirect: '/ports' },
        { path: 'nms/rs485-nodes', redirect: '/workbench/dtu-monitor' },
        { path: 'nms/port-relations', redirect: '/ports' },
        { path: 'nms/mib-profiles', redirect: '/nms/switch-ops' },
        { path: 'nms/mac-monitor', component: NmsMacMonitorPage, meta: { title: 'MAC 监控' } },
        { path: 'nms/link-health', component: () => import('../pages/LinkHealthPage.vue'), meta: { title: '链路诊断' } },
        { path: 'nms/traps', component: () => import('../pages/NmsTrapPage.vue'), meta: { title: 'Trap 事件' } },
        { path: 'nms/terminal-macs', redirect: '/nms/mac-monitor' },
        { path: 'nms/mac-events', redirect: '/nms/mac-monitor' },
        { path: 'nms/vct', component: NmsVctPage, meta: { title: 'VCT 线缆检测' } },
        { path: 'nms/vct-tests', redirect: '/nms/vct' },
        { path: 'phase2/static-links', redirect: '/racks' },
        { path: 'phase2/dynamic-patch', redirect: '/racks' },
        { path: 'system/config', redirect: (to) => {
          const role = useAuthStore().user?.role?.toUpperCase() || '';
          const page = configurationRoles.includes(role) ? 'mqtt' : 'notifications';
          return { path: '/system/config/' + page, query: to.query };
        } },
        { path: 'system/config/mqtt', component: SystemConfigPage, meta: { title: 'MQTT配置' } },
        { path: 'system/config/dtu', component: DtuConfigPage, meta: { title: 'DTU参数配置', roles: configurationRoles } },
        { path: 'system/config/dtu/history/:id(\\d+)?', component: DtuConfigPage, meta: { title: 'DTU下发历史', roles: configurationRoles } },
        { path: 'system/config/mail', component: SystemConfigPage, meta: { title: '邮件配置', resourceKey: 'notificationConfigs' } },
        { path: 'system/config/notifications', component: NotificationRecordsPage, meta: { title: '通知记录' } },
        { path: 'system/config/control-test', component: ControlInterfaceTestPage, meta: { title: '控制接口测试', roles: testRoles } },
        { path: 'system/config/test-commands', component: CommandManagePage, meta: { title: '测试指令记录', roles: testRoles } },
        { path: 'system/device-brands', redirect: (to) => ({ path: '/system/basic-data/device-brands', query: to.query }) },
        { path: 'system/basic-data', redirect: '/system/basic-data/device-brands' },
        { path: 'system/basic-data/device-types', component: ResourcePage, meta: { title: '设备类型', resourceKey: 'deviceTypes' } },
        { path: 'system/basic-data/device-brands', component: ResourcePage, meta: { title: '设备品牌', resourceKey: 'systemDeviceBrands' } },
        { path: 'system/basic-data/port-types', component: ResourcePage, meta: { title: '端口类型', resourceKey: 'portTypes' } },
        { path: 'system/basic-data/info-point-types', component: ResourcePage, meta: { title: '信息点用途', resourceKey: 'infoPointTypes' } },
        { path: 'system/basic-data/room-types', component: ResourcePage, meta: { title: '房间类型', resourceKey: 'roomTypes' } },
        { path: 'system/device-info', component: DeviceTemplatePage, meta: { title: '设备型号管理' } },
        { path: 'system/device-ports', redirect: '/system/device-info' },
        { path: 'system/control-interface-test', redirect: (to) => ({ path: '/system/config/control-test', query: to.query }) },
        { path: 'system/ops-monitor', redirect: '/workbench/dtu-monitor' },
        { path: 'system/mqtt-configs', redirect: (to) => ({ path: '/system/config/mqtt', query: to.query }) },
        { path: 'system/dtus', component: DtuManagePage, meta: { title: 'DTU 管理' } },
        { path: 'system/firmware-upgrade', component: FirmwareUpgradePage, meta: { title: '固件升级' } },
        {
          path: 'system/help',
          component: HelpDocumentPage,
          meta: { title: '接口规范', documentKind: '接口规范', documentSource: '/docs/mqtt-protocol.md' }
        },
        {
          path: 'system/manual',
          component: HelpDocumentPage,
          meta: { title: '系统操作手册', documentKind: '系统操作手册', documentSource: '/docs/system-operation-manual.md' }
        },
        { path: 'phase2/dtus', component: DtuManagePage, meta: { title: 'DTU 管理' } },
        { path: 'phase2/commands', redirect: (to) => ({ path: '/system/config/test-commands', query: to.query }) },
        { path: 'phase2/alerts', component: AlertCenterPage, meta: { title: '告警中心' } },
        { path: 'phase2/search', component: GlobalSearchPage, meta: { title: '快速查询' } },
        { path: 'phase2/reports', component: ReportCenterPage, meta: { title: '报表中心' } },
        { path: 'phase2/notification-configs', redirect: (to) => ({ path: '/system/config/mail', query: to.query }) },
        { path: 'phase2/notification-events', redirect: (to) => ({ path: '/system/config/notifications', query: to.query }) },
        { path: 'phase2/help-documents', redirect: '/system/help' },
        { path: 'phase2/device-brands', redirect: (to) => ({ path: '/system/basic-data/device-brands', query: to.query }) },
        { path: 'phase2/device-models', redirect: '/system/device-info' },
        { path: 'phase2/device-templates', redirect: '/system/device-info' },
        { path: 'phase2/snmp-scan', component: SnmpScanPage, meta: { title: 'SNMP MAC 扫描' } },
        { path: 'phase3/three-room', redirect: '/building-workbench' },
        { path: 'phase3/gis', redirect: '/building-workbench' },
        { path: 'phase3/cad-imports', redirect: '/cad-imports' },
        { path: 'phase3/fibers', redirect: '/racks' },
        { path: 'phase3/work-orders', component: WorkOrderPage, meta: { title: '工单管理' } },
        { path: 'phase3/inspections', redirect: '/phase3/work-orders' },
        { path: 'phase3/analysis', redirect: '/phase2/reports' },
        { path: 'phase3/integrations', redirect: '/phase2/reports' }
      ]
    }
  ]
});

if (import.meta.env.DEV) {
  router.addRoute({
    path: '/dev/ui-gallery',
    component: () => import('../dev/UiGalleryPage.vue'),
    meta: { public: true, title: 'UI Gallery' }
  });
}

router.beforeEach(async (to, from) => {
  const auth = useAuthStore();
  if (!['/login', '/change-password'].includes(to.path) && !to.meta.public && !auth.isLoggedIn) {
    return '/login';
  }
  if (to.path === '/change-password' && !auth.isLoggedIn) {
    return '/login';
  }
  if (to.path === '/login' && auth.isLoggedIn) {
    if (auth.user?.passwordChangeRequired) {
      return '/change-password';
    }
    return '/screen';
  }
  if (auth.isLoggedIn && auth.user?.passwordChangeRequired && to.path !== '/change-password') {
    return '/change-password';
  }
  if (to.meta.public || to.path === '/change-password' || !auth.isLoggedIn) return true;
  if (!auth.profileLoaded || (from.matched.length && from.path !== to.path)) {
    try {
      await auth.fetchMe();
    } catch {
      if (auth.profileLoaded) return false;
      auth.logout();
      return '/login';
    }
    if (auth.user?.passwordChangeRequired) return '/change-password';
  }
  const grants = auth.user?.menuPaths?.split(',') || [];
  const home = grants.find(menu => menu !== '/screen') || grants[0];
  if (!canView(auth.user, to.path)) {
    if (to.path.startsWith('/system/config/') && canView(auth.user, '/system/config')) return '/system/config/notifications';
    if (home && home !== to.path && canView(auth.user, home)) return home;
    auth.logout();
    return '/login';
  }
  const allowedRoles = to.meta.roles as string[] | undefined;
  if (auth.isLoggedIn && allowedRoles?.length) {
    const currentRole = String(auth.user?.role || '').toUpperCase();
    if (!allowedRoles.includes(currentRole)) {
      if (to.path.startsWith('/system/config/')) return '/system/config/notifications';
      return home || '/workbench/dtu-monitor';
    }
  }
  return true;
});

export default router;
