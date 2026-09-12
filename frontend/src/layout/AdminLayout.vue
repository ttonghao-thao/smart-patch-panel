<script setup lang="ts">
import {
  Bell,
  Box,
  Connection,
  Cpu,
  Location,
  Memo,
  Monitor,
  OfficeBuilding,
  Operation,
  Promotion,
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
import { openAuthenticatedWebSocket } from '../utils/realtime';

const route = useRoute();
const router = useRouter();
const auth = useAuthStore();
const unhandledAlerts = ref(0);
let alertSocket: WebSocket | undefined;
let disposed = false;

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
      { path: '/cad-imports', label: 'CAD图纸识别', icon: Upload },
      { path: '/racks', label: '机柜管理', icon: Operation },
      { path: '/devices', label: '设备管理', icon: Cpu },
      { path: '/ports', label: '端口管理', icon: Tickets },
      { path: '/info-points', label: '信息点管理', icon: Location }
    ]
  },
  {
    title: '运维闭环',
    items: [
      {
        path: '/nms/switch-ops',
        label: 'SPP 运维',
        icon: Monitor,
        activePaths: [
          '/nms/switch-ops',
          '/nms/mac-monitor',
          '/nms/vct',
          '/phase2/snmp-scan'
        ]
      },
      {
        path: '/service/commands',
        label: '服务中心',
        icon: Bell,
        activePaths: ['/service/commands', '/alarms', '/phase3/work-orders']
      },
      {
        path: '/phase2/reports',
        label: '报表中心',
        icon: TrendCharts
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
      { path: '/system/help', label: '帮助文档', icon: Memo, activePaths: ['/system/manual'] }
    ]
  }
];

const moduleNavigations: ModuleNavigation[] = [
  {
    paths: [
      '/nms/switch-ops',
      '/nms/mac-monitor',
      '/nms/vct',
      '/phase2/snmp-scan'
    ],
    items: [
      { path: '/nms/switch-ops', label: '交换机运维' },
      { path: '/phase2/snmp-scan', label: 'SNMP MAC 扫描' },
      { path: '/nms/mac-monitor', label: 'MAC 监控' },
      { path: '/nms/vct', label: 'VCT 检测' }
    ]
  },
  {
    paths: ['/service/commands', '/alarms', '/phase2/alerts', '/phase3/work-orders'],
    items: [
      { path: '/service/commands', label: '指令管理', roles: ['SUPER_ADMIN', 'ADMIN', 'OPERATOR'] },
      { path: '/phase2/alerts', label: '告警处理' },
      { path: '/phase3/work-orders', label: '工单管理' }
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
      { path: '/phase2/commands', label: '测试指令记录', roles: ['SUPER_ADMIN', 'ADMIN', 'OPERATOR'] }
    ]
  },
  {
    paths: ['/phase2/notification-configs', '/phase2/notification-events'],
    items: [
      { path: '/phase2/notification-configs', label: '邮件配置' },
      { path: '/phase2/notification-events', label: '通知事件' }
    ]
  },
  {
    paths: ['/system/help', '/system/manual'],
    items: [
      { path: '/system/help', label: '接口规范' },
      { path: '/system/manual', label: '系统操作手册' }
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

const currentModuleNavigation = computed(() => moduleNavigations.find((navigation) => navigation.paths.includes(route.path)));

const currentMenuTitle = computed(() => {
  const moduleNavigationItem = currentModuleNavigation.value?.items.find((item) => item.path === route.path);
  if (moduleNavigationItem) {
    return moduleNavigationItem.label;
  }
  for (const group of menuGroups) {
    const item = group.items.find((menuItem) => menuItem.path === route.path);
    if (item) {
      return item.label;
    }
  }
  return String(route.meta.title || '管理后台');
});

const visibleModuleItems = computed(
  () => currentModuleNavigation.value?.items.filter(canSeeNavigationItem) || []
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

onMounted(async () => {
  loadAlertSummary();
  try {
    const connected = await openAuthenticatedWebSocket('/ws/alerts');
    if (disposed) {
      connected.close();
      return;
    }
    alertSocket = connected;
    alertSocket.onmessage = () => loadAlertSummary();
  } catch {
    alertSocket = undefined;
  }
});

onUnmounted(() => {
  disposed = true;
  alertSocket?.close();
});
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
        </nav>
        <router-view />
      </el-main>
    </el-container>
  </el-container>
</template>
