<script setup lang="ts">
import {
  Connection,
  Cpu,
  DataBoard,
  House,
  Location,
  MapLocation,
  OfficeBuilding,
  Operation,
  SwitchButton,
  Tickets,
  User,
  Grid
} from '@element-plus/icons-vue';
import { useRoute, useRouter } from 'vue-router';
import { useAuthStore } from '../stores/auth';

const route = useRoute();
const router = useRouter();
const auth = useAuthStore();

const menus = [
  { path: '/dashboard', label: '首页统计', icon: DataBoard },
  { path: '/users', label: '用户管理', icon: User },
  { path: '/buildings', label: '楼栋管理', icon: OfficeBuilding },
  { path: '/floors', label: '楼层管理', icon: Grid },
  { path: '/rooms', label: '房间管理', icon: House },
  { path: '/racks', label: '机柜管理', icon: Operation },
  { path: '/devices', label: '设备管理', icon: Cpu },
  { path: '/ports', label: '端口管理', icon: Tickets },
  { path: '/info-points', label: '信息点管理', icon: Location },
  { path: '/links', label: '链路管理', icon: Connection },
  { path: '/maps', label: '地图标注', icon: MapLocation }
];

function logout() {
  auth.logout();
  router.push('/login');
}
</script>

<template>
  <el-container class="admin-shell">
    <el-aside width="236px" class="sidebar">
      <div class="brand">
        <span class="brand-mark">SP</span>
        <span>Smart Patch Panel</span>
      </div>
      <el-menu router :default-active="route.path" class="side-menu">
        <el-menu-item v-for="item in menus" :key="item.path" :index="item.path">
          <el-icon><component :is="item.icon" /></el-icon>
          <span>{{ item.label }}</span>
        </el-menu-item>
      </el-menu>
    </el-aside>
    <el-container>
      <el-header class="topbar">
        <div>
          <h1>{{ route.meta.title || '管理后台' }}</h1>
          <p>综合布线资源、端口和链路管理</p>
        </div>
        <div class="topbar-user">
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
