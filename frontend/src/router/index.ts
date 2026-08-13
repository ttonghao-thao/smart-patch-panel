import { createRouter, createWebHistory } from 'vue-router';
import AdminLayout from '../layout/AdminLayout.vue';
import AnalysisPage from '../pages/AnalysisPage.vue';
import CadImportPage from '../pages/CadImportPage.vue';
import ChangePasswordPage from '../pages/ChangePasswordPage.vue';
import CommandManagePage from '../pages/CommandManagePage.vue';
import ControlInterfaceTestPage from '../pages/ControlInterfaceTestPage.vue';
import DeviceTemplatePage from '../pages/DeviceTemplatePage.vue';
import DeviceManagePage from '../pages/DeviceManagePage.vue';
import DtuManagePage from '../pages/DtuManagePage.vue';
import FirmwareUpgradePage from '../pages/FirmwareUpgradePage.vue';
import GisCampusPage from '../pages/GisCampusPage.vue';
import InspectionPage from '../pages/InspectionPage.vue';
import InfoPointManagePage from '../pages/InfoPointManagePage.vue';
import IntegrationPage from '../pages/IntegrationPage.vue';
import AlertCenterPage from '../pages/AlertCenterPage.vue';
import BuildingWorkbenchPage from '../pages/BuildingWorkbenchPage.vue';
import BroadcastConfigPage from '../pages/BroadcastConfigPage.vue';
import DynamicPatchPage from '../pages/DynamicPatchPage.vue';
import GlobalSearchPage from '../pages/GlobalSearchPage.vue';
import HelpDocumentPage from '../pages/HelpDocumentPage.vue';
import LinkPage from '../pages/LinkPage.vue';
import LoginPage from '../pages/LoginPage.vue';
import MapEditorPage from '../pages/MapEditorPage.vue';
import MobileInfoPointPage from '../pages/MobileInfoPointPage.vue';
import NmsMacMonitorPage from '../pages/NmsMacMonitorPage.vue';
import NmsCorePage from '../pages/NmsCorePage.vue';
import NmsHealthPage from '../pages/NmsHealthPage.vue';
import NmsSwitchOpsPage from '../pages/NmsSwitchOpsPage.vue';
import NmsVctPage from '../pages/NmsVctPage.vue';
import OperationsScreenPage from '../pages/OperationsScreenPage.vue';
import OpsMonitorPage from '../pages/OpsMonitorPage.vue';
import OpticalFiberPage from '../pages/OpticalFiberPage.vue';
import Phase2OperationPage from '../pages/Phase2OperationPage.vue';
import PortOverviewPage from '../pages/PortOverviewPage.vue';
import RackPage from '../pages/RackPage.vue';
import ReportCenterPage from '../pages/ReportCenterPage.vue';
import ResourcePage from '../pages/ResourcePage.vue';
import SnmpScanPage from '../pages/SnmpScanPage.vue';
import StaticLinkTracePage from '../pages/StaticLinkTracePage.vue';
import SystemConfigPage from '../pages/SystemConfigPage.vue';
import ThreeRoomPage from '../pages/ThreeRoomPage.vue';
import WorkOrderPage from '../pages/WorkOrderPage.vue';
import { useAuthStore } from '../stores/auth';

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
        { path: 'buildings', redirect: '/building-workbench' },
        { path: 'floors', redirect: '/building-workbench' },
        { path: 'rooms', redirect: '/building-workbench' },
        { path: 'racks', component: RackPage, meta: { title: '机柜管理' } },
        { path: 'devices', component: DeviceManagePage, meta: { title: '设备管理' } },
        { path: 'ports', component: PortOverviewPage, meta: { title: '端口管理' } },
        { path: 'info-points', component: InfoPointManagePage, meta: { title: '信息点管理' } },
        { path: 'links', component: LinkPage, meta: { title: '链路管理' } },
        { path: 'maps', component: MapEditorPage, meta: { title: '地图标注' } },
        { path: 'alarms', redirect: '/phase2/alerts' },
        { path: 'search', redirect: '/phase2/search' },
        { path: 'nms/health', component: NmsHealthPage, meta: { title: '运维健康' } },
        { path: 'nms/core', component: NmsCorePage, meta: { title: 'NMS 核心闭环' } },
        { path: 'nms/customers', component: ResourcePage, meta: { title: 'NMS 客户', resourceKey: 'nmsCustomers' } },
        { path: 'nms/switch-ops', component: NmsSwitchOpsPage, meta: { title: '交换机运维' } },
        { path: 'nms/switches', component: ResourcePage, meta: { title: 'NMS 交换机', resourceKey: 'nmsSwitches' } },
        { path: 'nms/switch-ports', component: ResourcePage, meta: { title: '交换机端口', resourceKey: 'nmsSwitchPorts' } },
        { path: 'nms/patch-panels', component: ResourcePage, meta: { title: '电子配线架', resourceKey: 'nmsPatchPanels' } },
        { path: 'nms/patch-panel-ports', component: ResourcePage, meta: { title: '配线架端口', resourceKey: 'nmsPatchPanelPorts' } },
        { path: 'nms/rs485-nodes', component: ResourcePage, meta: { title: 'DTU RS-485 节点', resourceKey: 'nmsRs485Nodes' } },
        { path: 'nms/port-relations', component: ResourcePage, meta: { title: '端口关联', resourceKey: 'nmsPortRelations' } },
        { path: 'nms/mib-profiles', component: ResourcePage, meta: { title: 'MIB 模板', resourceKey: 'nmsMibProfiles' } },
        { path: 'nms/mac-monitor', component: NmsMacMonitorPage, meta: { title: 'MAC 监控' } },
        { path: 'nms/terminal-macs', component: ResourcePage, meta: { title: '终端 MAC', resourceKey: 'nmsTerminalMacs' } },
        { path: 'nms/mac-events', component: ResourcePage, meta: { title: 'MAC 事件', resourceKey: 'nmsMacEvents' } },
        { path: 'nms/vct', component: NmsVctPage, meta: { title: 'VCT 线缆检测' } },
        { path: 'nms/vct-tests', component: ResourcePage, meta: { title: 'VCT 检测', resourceKey: 'nmsVctTests' } },
        { path: 'phase2/imports', component: Phase2OperationPage, meta: { title: '批量导入导出' } },
        { path: 'phase2/static-links', component: StaticLinkTracePage, meta: { title: '静态链接管理' } },
        { path: 'phase2/dynamic-patch', component: DynamicPatchPage, meta: { title: '动态链接 / 智能跳线' } },
        { path: 'system/config', component: SystemConfigPage, meta: { title: '系统配置' } },
        { path: 'system/broadcast-config', component: BroadcastConfigPage, meta: { title: 'DTU 批量配置广播', roles: ['SUPER_ADMIN', 'ADMIN', 'OPERATOR'] } },
        { path: 'system/device-brands', component: ResourcePage, meta: { title: '设备品牌', resourceKey: 'systemDeviceBrands' } },
        { path: 'system/device-info', component: DeviceTemplatePage, meta: { title: '设备型号管理' } },
        { path: 'system/device-ports', redirect: '/system/device-info' },
        {
          path: 'system/control-interface-test',
          component: ControlInterfaceTestPage,
          meta: { title: '控制接口测试', roles: ['SUPER_ADMIN', 'ADMIN', 'OPERATOR'] }
        },
        { path: 'system/ops-monitor', redirect: '/workbench/dtu-monitor' },
        { path: 'system/mqtt-configs', redirect: '/system/config' },
        { path: 'system/dtus', component: DtuManagePage, meta: { title: 'DTU 管理' } },
        { path: 'system/firmware-upgrade', component: FirmwareUpgradePage, meta: { title: '固件升级' } },
        { path: 'system/help', component: HelpDocumentPage, meta: { title: '帮助文档' } },
        { path: 'phase2/dtus', component: DtuManagePage, meta: { title: 'DTU 管理' } },
        {
          path: 'phase2/commands',
          component: CommandManagePage,
          meta: { title: '指令管理', roles: ['SUPER_ADMIN', 'ADMIN', 'OPERATOR'] }
        },
        { path: 'phase2/alerts', component: AlertCenterPage, meta: { title: '告警中心' } },
        { path: 'phase2/search', component: GlobalSearchPage, meta: { title: '快速查询' } },
        { path: 'phase2/reports', component: ReportCenterPage, meta: { title: '报表中心' } },
        { path: 'phase2/notification-configs', component: ResourcePage, meta: { title: '邮件通知配置', resourceKey: 'notificationConfigs' } },
        { path: 'phase2/notification-events', component: ResourcePage, meta: { title: '通知事件', resourceKey: 'notificationEvents' } },
        { path: 'phase2/help-documents', redirect: '/system/help' },
        { path: 'phase2/device-brands', redirect: '/system/device-brands' },
        { path: 'phase2/device-models', redirect: '/system/device-info' },
        { path: 'phase2/device-templates', redirect: '/system/device-info' },
        { path: 'phase2/snmp-scan', component: SnmpScanPage, meta: { title: 'SNMP / IP-MAC 扫描' } },
        { path: 'phase3/three-room', component: ThreeRoomPage, meta: { title: '3D 机房' } },
        { path: 'phase3/gis', component: GisCampusPage, meta: { title: 'GIS 园区' } },
        { path: 'phase3/cad-imports', component: CadImportPage, meta: { title: 'CAD/DXF 导入' } },
        { path: 'phase3/fibers', component: OpticalFiberPage, meta: { title: '光缆与光纤芯' } },
        { path: 'phase3/work-orders', component: WorkOrderPage, meta: { title: '工单管理' } },
        { path: 'phase3/inspections', component: InspectionPage, meta: { title: '巡检管理' } },
        { path: 'phase3/analysis', component: AnalysisPage, meta: { title: '智能分析' } },
        { path: 'phase3/integrations', component: IntegrationPage, meta: { title: '系统集成' } }
      ]
    }
  ]
});

router.beforeEach((to) => {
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
  const allowedRoles = to.meta.roles as string[] | undefined;
  if (auth.isLoggedIn && allowedRoles?.length) {
    const currentRole = String(auth.user?.role || '').toUpperCase();
    if (!allowedRoles.includes(currentRole)) {
      return '/workbench/dtu-monitor';
    }
  }
  return true;
});

export default router;
