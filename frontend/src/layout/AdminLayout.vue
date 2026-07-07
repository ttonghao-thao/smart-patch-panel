<script setup lang="ts">
import {
  Connection,
  Cpu,
  DataBoard,
  House,
  Location,
  OfficeBuilding,
  Operation,
  Search,
  SwitchButton,
  Tickets,
  User,
  Grid,
  Bell,
  Upload,
  TrendCharts,
  Monitor,
  Memo,
  SetUp,
  Box,
  Compass,
  Tools,
  Promotion
} from '@element-plus/icons-vue';
import { onMounted, onUnmounted, ref } from 'vue';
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
      { path: '/dashboard', label: '首页工作台', icon: DataBoard },
      { path: '/phase2/search', label: '快速查询', icon: Search },
      { path: '/phase2/alerts', label: '告警中心', icon: Bell },
      { path: '/screen', label: '运营大屏', icon: Monitor }
    ]
  },
  {
    title: '资源台账',
    items: [
      {
        path: '/building-workbench',
        label: '楼栋管理',
        icon: OfficeBuilding,
        children: [
          { path: '/building-workbench', label: '楼栋工作台', icon: OfficeBuilding },
          { path: '/buildings', label: '楼栋列表', icon: OfficeBuilding },
          { path: '/floors', label: '楼层列表', icon: Grid },
          { path: '/rooms', label: '房间列表', icon: House }
        ]
      },
      { path: '/racks', label: '机柜管理', icon: Operation },
      { path: '/devices', label: '设备管理', icon: Cpu },
      { path: '/ports', label: '端口管理', icon: Tickets },
      { path: '/info-points', label: '信息点管理', icon: Location }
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
      { path: '/phase2/device-templates', label: '设备模板', icon: Cpu },
      { path: '/phase2/snmp-scan', label: 'SNMP 扫描', icon: Search }
    ]
  },
  {
    title: '服务闭环',
    items: [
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
      { path: '/system/ops-monitor', label: '综合运维大屏', icon: TrendCharts },
      { path: '/system/dtus', label: 'DTU 管理', icon: Monitor },
      { path: '/users', label: '用户管理', icon: User },
      { path: '/phase2/notification-configs', label: '邮件通知', icon: Promotion },
      { path: '/phase2/notification-events', label: '通知事件', icon: Bell },
      { path: '/phase2/help-documents', label: '帮助文档', icon: Memo }
    ]
  }
];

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
    <el-aside width="236px" class="sidebar">
      <div class="brand">
        <span class="brand-mark">SP</span>
        <span>Smart Patch Panel</span>
      </div>
      <el-menu router :default-active="route.path" class="side-menu">
        <el-menu-item-group v-for="group in menuGroups" :key="group.title" :title="group.title">
          <template v-for="item in group.items" :key="item.path">
            <el-sub-menu v-if="'children' in item" :index="item.path">
              <template #title>
                <el-icon><component :is="item.icon" /></el-icon>
                <span>{{ item.label }}</span>
              </template>
              <el-menu-item v-for="child in item.children" :key="child.path" :index="child.path">
                <el-icon><component :is="child.icon" /></el-icon>
                <span>{{ child.label }}</span>
              </el-menu-item>
            </el-sub-menu>
            <el-menu-item v-else :index="item.path">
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
          <h1>{{ route.meta.title || '管理后台' }}</h1>
          <p>综合布线资源、端口和链路管理</p>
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
      <el-main class="workspace">
        <router-view />
      </el-main>
    </el-container>
  </el-container>
</template>
