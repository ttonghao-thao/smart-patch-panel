<script setup lang="ts">
import {
  Bell,
  Box,
  Compass,
  Connection,
  Cpu,
  Location,
  Memo,
  Monitor,
  OfficeBuilding,
  Operation,
  Promotion,
  Search,
  SwitchButton,
  Tickets,
  Tools,
  TrendCharts,
  Upload,
  User
} from '@element-plus/icons-vue';
import { computed, onMounted, onUnmounted, ref } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import http from '../api/http';
import { useAuthStore } from '../stores/auth';

const route = useRoute();
const router = useRouter();
const auth = useAuthStore();
const unhandledAlerts = ref(0);
let alertSocket: WebSocket | undefined;

interface NavigationItem {
  path: string;
  label: string;
  roles?: string[];
}

interface MenuItem extends NavigationItem {
  icon: object;
  activePaths?: string[];
}

interface ModuleNavigation {
  paths: string[];
  items: NavigationItem[];
  advancedItems?: NavigationItem[];
}

const menuGroups: Array<{ title: string; items: MenuItem[] }> = [
  {
    title: '工作台',
    items: [
      { path: '/workbench/dtu-monitor', label: 'DTU监控大屏', icon: Monitor },
      { path: '/screen', label: '综合运营大屏', icon: TrendCharts }
    ]
  },
  {
    title: '资源台账',
    items: [
      { path: '/building-workbench', label: '楼栋管理', icon: OfficeBuilding },
      { path: '/racks', label: '机柜管理', icon: Operation },
      { path: '/devices', label: '设备管理', icon: Cpu },
      { path: '/ports', label: '端口管理', icon: Tickets },
      { path: '/info-points', label: '信息点管理', icon: Location },
      { path: '/phase2/search', label: '快速查询', icon: Search, activePaths: ['/search'] },
      { path: '/phase2/imports', label: '批量运维', icon: Upload }
    ]
  },
  {
    title: 'NMS 运维',
    items: [
      {
        path: '/nms/core',
        label: 'NMS 运维',
        icon: Monitor,
        activePaths: [
          '/nms/health',
          '/nms/customers',
          '/nms/switch-ops',
          '/nms/switches',
          '/nms/switch-ports',
          '/nms/patch-panels',
          '/nms/patch-panel-ports',
          '/nms/rs485-nodes',
          '/nms/port-relations',
          '/nms/mib-profiles',
          '/nms/mac-monitor',
          '/nms/terminal-macs',
          '/nms/mac-events',
          '/nms/vct',
          '/nms/vct-tests',
          '/phase2/snmp-scan'
        ]
      }
    ]
  },
  {
    title: '链路与空间',
    items: [
      {
        path: '/links',
        label: '链路工作台',
        icon: Connection,
        activePaths: ['/phase2/static-links', '/phase2/dynamic-patch', '/phase3/fibers']
      },
      {
        path: '/phase3/gis',
        label: '空间可视化',
        icon: Compass,
        activePaths: ['/maps', '/phase3/cad-imports', '/phase3/three-room']
      }
    ]
  },
  {
    title: '服务闭环',
    items: [
      {
        path: '/phase2/alerts',
        label: '服务中心',
        icon: Bell,
        activePaths: ['/alarms', '/phase3/work-orders', '/phase3/inspections']
      }
    ]
  },
  {
    title: '分析集成',
    items: [
      {
        path: '/phase2/reports',
        label: '分析中心',
        icon: TrendCharts,
        activePaths: ['/phase3/analysis', '/phase3/integrations']
      }
    ]
  },
  {
    title: '系统',
    items: [
      { path: '/system/config', label: '系统配置', icon: Connection },
      { path: '/system/device-brands', label: '设备品牌', icon: Box },
      { path: '/system/device-info', label: '设备型号管理', icon: Cpu },
      {
        path: '/system/control-interface-test',
        label: '控制接口测试',
        icon: Tools,
        roles: ['SUPER_ADMIN', 'ADMIN', 'OPERATOR'],
        activePaths: ['/phase2/commands']
      },
      { path: '/system/firmware-upgrade', label: '固件升级', icon: Upload },
      { path: '/users', label: '用户管理', icon: User },
      {
        path: '/phase2/notification-configs',
        label: '邮件通知',
        icon: Promotion,
        activePaths: ['/phase2/notification-events']
      },
      { path: '/system/help', label: '帮助文档', icon: Memo }
    ]
  }
];

const moduleNavigations: ModuleNavigation[] = [
  {
    paths: [
      '/nms/core',
      '/nms/health',
      '/nms/customers',
      '/nms/switch-ops',
      '/nms/switches',
      '/nms/switch-ports',
      '/nms/patch-panels',
      '/nms/patch-panel-ports',
      '/nms/rs485-nodes',
      '/nms/port-relations',
      '/nms/mib-profiles',
      '/nms/mac-monitor',
      '/nms/terminal-macs',
      '/nms/mac-events',
      '/nms/vct',
      '/nms/vct-tests',
      '/phase2/snmp-scan'
    ],
    items: [
      { path: '/nms/core', label: '核心闭环' },
      { path: '/nms/switch-ops', label: '交换机运维' },
      { path: '/nms/mac-monitor', label: 'MAC 监控' },
      { path: '/nms/vct', label: 'VCT 检测' },
      { path: '/nms/health', label: '运维健康' },
      { path: '/phase2/snmp-scan', label: 'SNMP 扫描' }
    ],
    advancedItems: [
      { path: '/nms/customers', label: '客户台账' },
      { path: '/nms/switches', label: '交换机台账' },
      { path: '/nms/switch-ports', label: '交换机端口台账' },
      { path: '/nms/patch-panels', label: '配线架台账' },
      { path: '/nms/patch-panel-ports', label: '配线架端口台账' },
      { path: '/nms/rs485-nodes', label: 'RS-485 节点台账' },
      { path: '/nms/port-relations', label: '端口关联台账' },
      { path: '/nms/mib-profiles', label: 'MIB 模板' },
      { path: '/nms/terminal-macs', label: '终端 MAC 台账' },
      { path: '/nms/mac-events', label: 'MAC 事件台账' },
      { path: '/nms/vct-tests', label: 'VCT 记录台账' }
    ]
  },
  {
    paths: ['/links', '/phase2/static-links', '/phase2/dynamic-patch', '/phase3/fibers'],
    items: [
      { path: '/links', label: '链路管理' },
      { path: '/phase2/static-links', label: '静态链路' },
      { path: '/phase2/dynamic-patch', label: '智能跳线' },
      { path: '/phase3/fibers', label: '光缆纤芯' }
    ]
  },
  {
    paths: ['/maps', '/phase3/gis', '/phase3/cad-imports', '/phase3/three-room'],
    items: [
      { path: '/phase3/gis', label: 'GIS 园区' },
      { path: '/phase3/cad-imports', label: 'CAD/DXF 导入' },
      { path: '/phase3/three-room', label: '3D 机房' },
      { path: '/maps', label: '楼层地图定位' }
    ]
  },
  {
    paths: ['/alarms', '/phase2/alerts', '/phase3/work-orders', '/phase3/inspections'],
    items: [
      { path: '/phase2/alerts', label: '告警处理' },
      { path: '/phase3/work-orders', label: '工单管理' },
      { path: '/phase3/inspections', label: '巡检管理' }
    ]
  },
  {
    paths: ['/phase2/reports', '/phase3/analysis', '/phase3/integrations'],
    items: [
      { path: '/phase2/reports', label: '报表中心' },
      { path: '/phase3/analysis', label: '智能分析' },
      { path: '/phase3/integrations', label: '系统集成' }
    ]
  },
  {
    paths: ['/system/control-interface-test', '/phase2/commands'],
    items: [
      {
        path: '/system/control-interface-test',
        label: '控制接口测试',
        roles: ['SUPER_ADMIN', 'ADMIN', 'OPERATOR']
      },
      { path: '/phase2/commands', label: '指令记录', roles: ['SUPER_ADMIN', 'ADMIN', 'OPERATOR'] }
    ]
  },
  {
    paths: ['/phase2/notification-configs', '/phase2/notification-events'],
    items: [
      { path: '/phase2/notification-configs', label: '邮件配置' },
      { path: '/phase2/notification-events', label: '通知事件' }
    ]
  }
];

function canSeeNavigationItem(item: { roles?: string[] }) {
  const role = String(auth.user?.role || '').toUpperCase();
  return !item.roles?.length || item.roles.includes(role);
}

function isMenuItemActive(item: MenuItem) {
  return item.path === route.path || item.activePaths?.includes(route.path);
}

const activeMenuPath = computed(() => {
  for (const group of menuGroups) {
    const item = group.items.find(isMenuItemActive);
    if (item) {
      return item.path;
    }
  }
  return route.path;
});

const currentMenuTitle = computed(() => {
  for (const group of menuGroups) {
    const item = group.items.find((menuItem) => menuItem.path === route.path);
    if (item) {
      return item.label;
    }
  }
  return String(route.meta.title || '管理后台');
});

const currentModuleNavigation = computed(() => moduleNavigations.find((navigation) => navigation.paths.includes(route.path)));

const visibleModuleItems = computed(
  () => currentModuleNavigation.value?.items.filter(canSeeNavigationItem) || []
);

const visibleAdvancedItems = computed(
  () => currentModuleNavigation.value?.advancedItems?.filter(canSeeNavigationItem) || []
);

async function loadAlertSummary() {
  if (!auth.isLoggedIn) {
    return;
  }
  const { data } = await http.get<{ unhandled: number }>('/alerts/summary');
  unhandledAlerts.value = data.unhandled;
}

function logout() {
  auth.logout();
  router.push('/login');
}

function navigateTo(path: string) {
  router.push(path);
}

onMounted(() => {
  loadAlertSummary();
  const protocol = window.location.protocol === 'https:' ? 'wss' : 'ws';
  alertSocket = new WebSocket(`${protocol}://${window.location.host}/ws/alerts`);
  alertSocket.onmessage = () => loadAlertSummary();
});

onUnmounted(() => alertSocket?.close());
</script>

<template>
  <el-container class="admin-shell">
    <el-aside width="236px" class="sidebar" data-scroll-region="navigation">
      <div class="brand">
        <span class="brand-mark">SP</span>
        <span>Smart Patch Panel</span>
      </div>
      <el-menu router :default-active="activeMenuPath" class="side-menu" data-scroll-region="navigation-menu">
        <el-menu-item-group v-for="group in menuGroups" :key="group.title" :title="group.title">
          <template v-for="item in group.items" :key="item.path">
            <el-menu-item v-if="canSeeNavigationItem(item)" :index="item.path">
              <el-icon><component :is="item.icon" /></el-icon>
              <span>{{ item.label }}</span>
            </el-menu-item>
          </template>
        </el-menu-item-group>
      </el-menu>
    </el-aside>
    <el-container>
      <el-header class="topbar">
        <div class="topbar-title">
          <h1>{{ currentMenuTitle }}</h1>
        </div>
        <div class="topbar-user">
          <el-tag v-if="auth.user?.passwordChangeRequired" type="warning">需修改密码</el-tag>
          <el-badge :value="unhandledAlerts" :hidden="unhandledAlerts === 0" class="alert-badge">
            <el-button :icon="Bell" circle @click="router.push('/phase2/alerts')" />
          </el-badge>
          <span>{{ auth.user?.name || auth.user?.username }}</span>
          <el-button :icon="SwitchButton" @click="logout">退出</el-button>
        </div>
      </el-header>
      <el-main class="workspace" data-scroll-region="workspace">
        <nav v-if="currentModuleNavigation" class="module-navigation" aria-label="当前业务模块导航">
          <div class="module-navigation__items">
            <el-button
              v-for="item in visibleModuleItems"
              :key="item.path"
              :type="route.path === item.path ? 'primary' : 'default'"
              size="small"
              @click="router.push(item.path)"
            >
              {{ item.label }}
            </el-button>
          </div>
          <el-dropdown v-if="visibleAdvancedItems.length" trigger="click" @command="navigateTo">
            <el-button size="small">高级台账</el-button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item v-for="item in visibleAdvancedItems" :key="item.path" :command="item.path">
                  {{ item.label }}
                </el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </nav>
        <router-view />
      </el-main>
    </el-container>
  </el-container>
</template>
