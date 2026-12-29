<script setup lang="ts">
import {
  Bell,
  Box,
  Connection,
  Cpu,
  Expand,
  Fold,
  Location,
  MapLocation,
  Memo,
  Monitor,
  OfficeBuilding,
  Operation,
  SwitchButton,
  Tickets,
  TrendCharts,
  Upload,
  User
} from '@element-plus/icons-vue';
import { assignableMenus, canView, menuOptionsKey } from '../utils/menuAccess';
import { ElMessageBox } from 'element-plus';
import GlobalSearch from '../components/GlobalSearch.vue';
import { searchKey, type SearchState } from '../utils/globalSearch';
import { provide, reactive, computed, onMounted, onUnmounted, ref, watch } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import http from '../api/http';
import { useAuthStore } from '../stores/auth';
import { openAuthenticatedWebSocket } from '../utils/realtime';
import { readUiPreference, writeUiPreference } from '../utils/uiPreferences';

provide(searchKey, reactive<SearchState>({keyword:'',type:'ALL',page:1,scroll:0}));
const route = useRoute();
const router = useRouter();
const auth = useAuthStore();
const unhandledAlerts = ref(0);
const navigationCollapsed = ref(false);
const compactViewport = ref(false);
const mobileNavigationOpen = ref(false);
const navigationPreferenceKey = computed(() => `navigation.${auth.user?.id ?? 'guest'}.${route.path}`);
const sidebarCollapsed = computed(() => compactViewport.value ? !mobileNavigationOpen.value : navigationCollapsed.value);
let compactViewportQuery: MediaQueryList | undefined;
let alertSocket: WebSocket | undefined;
let disposed = false;

watch(navigationPreferenceKey, (key) => {
  navigationCollapsed.value = readUiPreference(key) === true;
  mobileNavigationOpen.value = false;
}, { immediate: true });

function syncViewport() {
  compactViewport.value = Boolean(compactViewportQuery?.matches);
  mobileNavigationOpen.value = false;
}

function toggleNavigation() {
  if (compactViewport.value) {
    mobileNavigationOpen.value = !mobileNavigationOpen.value;
    return;
  }
  navigationCollapsed.value = !navigationCollapsed.value;
  writeUiPreference(navigationPreferenceKey.value, navigationCollapsed.value);
}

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
      { path: '/screen', label: '综合运营大屏', icon: TrendCharts },
      { path: '/workbench/dtu-monitor', label: 'DTU监控大屏', icon: Monitor }
    ]
  },
  {
    title: '资源台账',
    items: [
      { path: '/building-workbench', label: '楼栋管理', icon: OfficeBuilding },
      { path: '/cad-imports/campus', label: 'GIS园区地图', icon: MapLocation },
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
        path: '/nms/topology',
        label: 'SPP 运维',
        icon: Monitor,
        activePaths: [
          '/nms/topology', '/nms/switch-ops',
          '/nms/mac-monitor', '/nms/traps', '/nms/link-health',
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
      { path: '/system/basic-data', label: '基础资料', icon: Box },
      { path: '/system/device-info', label: '设备型号管理', icon: Cpu },
      { path: '/system/firmware-upgrade', label: '固件升级', icon: Upload },
      { path: '/users', label: '用户管理', icon: User },
      { path: '/system/help', label: '帮助文档', icon: Memo, activePaths: ['/system/manual'] }
    ]
  }
];

const basicDataNavigation = [
  { path: '/system/basic-data/device-brands', label: '设备品牌' },
  { path: '/system/basic-data/device-types', label: '设备类型' },
  { path: '/system/basic-data/info-point-types', label: '信息点用途' },
  { path: '/system/basic-data/port-types', label: '端口类型' },
  { path: '/system/basic-data/room-types', label: '房间类型' }
];

const moduleNavigations: ModuleNavigation[] = [
  { paths: basicDataNavigation.map((item) => item.path), items: basicDataNavigation },
  {
    paths: [
      '/nms/topology', '/nms/switch-ops',
      '/nms/mac-monitor', '/nms/traps', '/nms/link-health',
      '/nms/vct',
      '/phase2/snmp-scan'
    ],
    items: [
      { path: '/nms/topology', label: '网络拓扑' },
      { path: '/nms/switch-ops', label: '交换机运维' },
      { path: '/phase2/snmp-scan', label: 'SNMP MAC 扫描' },
      { path: '/nms/mac-monitor', label: 'MAC 监控' },
      { path: '/nms/traps', label: 'Trap 事件' },
      { path: '/nms/link-health', label: '链路诊断' },
      { path: '/nms/vct', label: 'VCT 检测' }
    ]
  },
  {
    paths: ['/service/commands', '/alarms', '/phase2/alerts', '/phase3/work-orders'],
    items: [
      { path: '/service/commands', label: '指令管理', roles: ['SUPER_ADMIN', 'ADMIN', 'VIEWER'] },
      { path: '/phase2/alerts', label: '告警处理' },
      { path: '/phase3/work-orders', label: '工单管理' }
    ]
  },
  {
    paths: ['/system/config'],
    items: [
      { path: '/system/config/mqtt', label: 'MQTT配置' },
      { path: '/system/config/dtu', label: 'DTU参数配置', roles: ['SUPER_ADMIN', 'ADMIN'] },
      { path: '/system/config/mail', label: '邮件配置' },
      { path: '/system/config/notifications', label: '通知记录' },
      { path: '/system/config/control-test', label: '控制接口测试', roles: ['SUPER_ADMIN', 'ADMIN'] },
      { path: '/system/config/test-commands', label: '测试指令记录', roles: ['SUPER_ADMIN', 'ADMIN'] }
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

provide(menuOptionsKey, menuGroups.flatMap(group => group.items)
  .filter(item => assignableMenus.includes(item.path))
  .map(({ path, label }) => ({ value: path, label })));

const visibleGroups = computed(() => menuGroups.filter(group => group.items.some(canSeeNavigationItem)));
const showAlerts = computed(() => canView(auth.user, '/phase2/alerts'));

function canSeeNavigationItem(item: NavigationItem) {
  if (!canView(auth.user, item.path)) return false;
  const role = String(auth.user?.role || '').toUpperCase();
  return !item.roles?.length || item.roles.includes(role);
}

function routeMatches(path: string) {
  return route.path === path || route.path.startsWith(path + '/');
}

function isMenuItemActive(item: MenuItem) {
  return routeMatches(item.path) || item.activePaths?.includes(route.path);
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

const currentModuleNavigation = computed(() => moduleNavigations.find((navigation) => navigation.paths.some(routeMatches)));

const currentMenuTitle = computed(() => {
  const moduleNavigationItem = currentModuleNavigation.value?.items.find((item) => routeMatches(item.path));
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

// Element Plus 的溢出提示依赖悬停。触屏只处理被截断的文本，保留按钮及选行交互。
function readClippedCell(event: PointerEvent) {
  if (event.pointerType !== 'touch' || !(event.target instanceof Element)) return;
  const cell = event.target.closest<HTMLElement>('td .cell.el-tooltip');
  if (!cell || cell.scrollWidth <= cell.clientWidth || cell.querySelector('button, a, input, [role="button"]')) return;
  void ElMessageBox.alert(cell.innerText, '完整内容', {
    customClass: 'table-cell-preview', confirmButtonText: '知道了'
  }).catch(() => {});
}

onMounted(async () => {
  document.addEventListener('pointerup', readClippedCell);
  compactViewportQuery = window.matchMedia('(max-width: 760px)');
  syncViewport();
  compactViewportQuery.addEventListener('change', syncViewport);
  if (!showAlerts.value) return;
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
  document.removeEventListener('pointerup', readClippedCell);
  disposed = true;
  compactViewportQuery?.removeEventListener('change', syncViewport);
  alertSocket?.close();
});
</script>

<template>
  <el-container class="admin-shell" :class="{ 'has-navigation-overlay': mobileNavigationOpen }">
    <el-aside
      id="primary-navigation"
      :width="sidebarCollapsed ? 'var(--spp-nav-collapsed)' : 'var(--spp-nav-width)'"
      class="sidebar"
      :class="{ 'is-collapsed': sidebarCollapsed }"
      data-scroll-region="navigation"
      aria-label="主导航"
      @keydown.esc="mobileNavigationOpen = false"
    >
      <div class="brand">
        <span class="brand-mark">SP</span>
        <span v-if="!sidebarCollapsed" class="brand-wordmark">Smart Patch Panel</span>
      </div>
      <el-menu
        router
        :default-active="activeMenuPath"
        :collapse="sidebarCollapsed"
        :collapse-transition="false"
        class="side-menu"
        data-scroll-region="navigation-menu"
      >
        <el-menu-item-group v-for="group in visibleGroups" :key="group.title" :title="group.title">
          <template v-for="item in group.items" :key="item.path">
            <el-menu-item
              v-if="canSeeNavigationItem(item)"
              :index="item.path"
              :aria-label="item.label"
              :aria-current="activeMenuPath === item.path ? 'page' : undefined"
              @click="mobileNavigationOpen = false"
            >
              <el-icon><component :is="item.icon" /></el-icon>
              <template #title>{{ item.label }}</template>
            </el-menu-item>
          </template>
        </el-menu-item-group>
      </el-menu>
    </el-aside>
    <button
      v-if="mobileNavigationOpen"
      type="button"
      class="navigation-scrim"
      aria-label="关闭主导航"
      @click="mobileNavigationOpen = false"
    />
    <el-container class="admin-content">
      <el-header class="topbar">
        <div class="topbar-title">
          <el-button
            text
            class="navigation-toggle"
            :icon="sidebarCollapsed ? Expand : Fold"
            :aria-label="sidebarCollapsed ? '展开主导航' : '折叠主导航'"
            :aria-expanded="!sidebarCollapsed"
            :title="sidebarCollapsed ? '展开主导航' : '折叠主导航'"
            aria-controls="primary-navigation"
            @click="toggleNavigation"
          />
          <h1>{{ currentMenuTitle }}</h1>
        </div>
        <GlobalSearch v-if="canView(auth.user, '/phase2/search')" />
        <div class="topbar-user">
          <el-tag v-if="auth.user?.passwordChangeRequired" type="warning">需修改密码</el-tag>
          <el-badge v-if="showAlerts" :value="unhandledAlerts" :hidden="unhandledAlerts === 0" class="alert-badge">
            <el-button :icon="Bell" text aria-label="查看告警" title="查看告警" @click="router.push('/phase2/alerts')" />
          </el-badge>
          <span class="topbar-username">{{ auth.user?.name || auth.user?.username }}</span>
          <el-button :icon="SwitchButton" text aria-label="退出" title="退出" @click="logout" />
        </div>
      </el-header>
      <el-main class="workspace" data-scroll-region="workspace">
        <nav v-if="currentModuleNavigation" class="module-navigation" aria-label="当前业务模块导航">
          <div class="module-navigation__items">
            <el-button
              v-for="item in visibleModuleItems"
              :key="item.path"
              :type="routeMatches(item.path) ? 'primary' : 'default'"
              size="small"
              :aria-current="routeMatches(item.path) ? 'page' : undefined"
              @click="router.push(item.path)"
            >
              {{ item.label }}
            </el-button>
          </div>
        </nav>
        <router-view :key="['/devices','/racks','/building-workbench'].includes(route.path) ? String(route.query.locate || '') : undefined" />
      </el-main>
    </el-container>
  </el-container>
</template>
