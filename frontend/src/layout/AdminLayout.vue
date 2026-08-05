<script setup lang="ts">
import {
  Bell,
  Box,
  Compass,
  Connection,
  Cpu,
  Grid,
  House,
  Location,
  Memo,
  Monitor,
  OfficeBuilding,
  Operation,
  Promotion,
  Search,
  SetUp,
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

const menuGroups = [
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
      { path: '/phase2/search', label: '快速查询', icon: Search }
    ]
  },
  {
    title: 'NMS 核心',
    items: [
      { path: '/nms/health', label: '运维健康', icon: Monitor },
      { path: '/nms/core', label: '核心闭环', icon: Monitor },
      { path: '/nms/switch-ops', label: '交换机运维', icon: Cpu },
      { path: '/nms/switches', label: '交换机', icon: Cpu },
      { path: '/nms/switch-ports', label: '交换机端口', icon: Tickets },
      { path: '/nms/patch-panels', label: '电子配线架', icon: SetUp },
      { path: '/nms/patch-panel-ports', label: '配线架端口', icon: Grid },
      { path: '/nms/rs485-nodes', label: 'RS-485 链路', icon: Connection },
      { path: '/nms/port-relations', label: '端口关联', icon: Connection },
      { path: '/nms/mib-profiles', label: 'MIB 模板', icon: Memo },
      { path: '/nms/mac-monitor', label: 'MAC 监控', icon: Search },
      { path: '/nms/terminal-macs', label: '终端 MAC', icon: Search },
      { path: '/nms/mac-events', label: 'MAC 事件', icon: Bell },
      { path: '/nms/vct', label: 'VCT 线缆检测', icon: Tools },
      { path: '/nms/vct-tests', label: 'VCT 检测', icon: Tools }
    ]
  },
  {
    title: '链路运维',
    items: [
      { path: '/links', label: '链路管理', icon: Connection },
      { path: '/phase2/static-links', label: '静态链接', icon: Connection },
      { path: '/phase2/dynamic-patch', label: '智能跳线', icon: SetUp },
      { path: '/phase3/fibers', label: '光缆纤芯', icon: Connection },
      { path: '/phase3/three-room', label: '3D 机房', icon: Box },
      { path: '/phase3/gis', label: 'GIS 园区', icon: Compass },
      { path: '/phase3/cad-imports', label: 'CAD/DXF 导入', icon: Upload }
    ]
  },
  {
    title: '自动化',
    items: [
      { path: '/phase2/imports', label: '批量运维', icon: Upload },
      { path: '/phase2/commands', label: '指令管理', icon: Memo },
      { path: '/phase2/snmp-scan', label: 'SNMP 扫描', icon: Search }
    ]
  },
  {
    title: '服务闭环',
    items: [
      { path: '/phase2/alerts', label: '告警中心', icon: Bell },
      { path: '/phase3/work-orders', label: '工单管理', icon: Tickets },
      { path: '/phase3/inspections', label: '巡检管理', icon: Tools }
    ]
  },
  {
    title: '分析集成',
    items: [
      { path: '/phase2/reports', label: '报表中心', icon: TrendCharts },
      { path: '/phase3/analysis', label: '智能分析', icon: TrendCharts },
      { path: '/phase3/integrations', label: '系统集成', icon: Promotion }
    ]
  },
  {
    title: '系统',
    items: [
      { path: '/system/config', label: '系统配置', icon: Connection },
      { path: '/system/device-brands', label: '设备品牌', icon: Box },
      { path: '/system/device-info', label: '设备型号管理', icon: Cpu },
      { path: '/system/device-ports', label: '设备端口管理', icon: Cpu },
      {
        path: '/system/control-interface-test',
        label: '控制接口测试',
        icon: Tools,
        roles: ['SUPER_ADMIN', 'ADMIN', 'OPERATOR']
      },
      { path: '/system/firmware-upgrade', label: '固件升级', icon: Upload },
      { path: '/users', label: '用户管理', icon: User },
      { path: '/phase2/notification-configs', label: '邮件通知', icon: Promotion },
      { path: '/system/help', label: '帮助文档', icon: Memo }
    ]
  }
];

function canSeeMenuItem(item: { roles?: string[] }) {
  const role = String(auth.user?.role || '').toUpperCase();
  return !item.roles?.length || item.roles.includes(role);
}

const currentMenuTitle = computed(() => {
  for (const group of menuGroups) {
    const item = group.items.find((menuItem) => menuItem.path === route.path);
    if (item) {
      return item.label;
    }
  }
  return String(route.meta.title || '管理后台');
});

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
      <el-menu router :default-active="route.path" class="side-menu" data-scroll-region="navigation-menu">
        <el-menu-item-group v-for="group in menuGroups" :key="group.title" :title="group.title">
          <template v-for="item in group.items" :key="item.path">
            <el-menu-item v-if="canSeeMenuItem(item)" :index="item.path">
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
        <router-view />
      </el-main>
    </el-container>
  </el-container>
</template>
