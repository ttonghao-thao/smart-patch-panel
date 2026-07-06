<script setup lang="ts">
import {
  Bell,
  Connection,
  Cpu,
  DataBoard,
  House,
  Location,
  MapLocation,
  OfficeBuilding,
  Operation,
  Search,
  Tickets,
  Grid
} from '@element-plus/icons-vue';
import { computed, onMounted, ref } from 'vue';
import { useRouter } from 'vue-router';
import http from '../api/http';

interface Summary {
  buildings: number;
  floors: number;
  rooms: number;
  racks: number;
  devices: number;
  ports: number;
  infoPoints: number;
  links: number;
}

interface Phase2Summary {
  unhandledAlerts: number;
  dtuOnlineRate: number;
  abnormalPorts: number;
  patchExceptions: number;
  pendingCommands: number;
  importFailures: number;
}

const loading = ref(false);
const router = useRouter();
const summary = ref<Summary>({
  buildings: 0,
  floors: 0,
  rooms: 0,
  racks: 0,
  devices: 0,
  ports: 0,
  infoPoints: 0,
  links: 0
});
const phase2 = ref<Phase2Summary>({
  unhandledAlerts: 0,
  dtuOnlineRate: 0,
  abnormalPorts: 0,
  patchExceptions: 0,
  pendingCommands: 0,
  importFailures: 0
});

const capacityCards = [
  { key: 'buildings', label: '楼栋', icon: OfficeBuilding, color: '#2f6fed' },
  { key: 'floors', label: '楼层', icon: Grid, color: '#14a06f' },
  { key: 'rooms', label: '房间', icon: House, color: '#b56a00' },
  { key: 'racks', label: '机柜', icon: Operation, color: '#7b4cc2' },
  { key: 'devices', label: '设备', icon: Cpu, color: '#c24168' },
  { key: 'ports', label: '端口', icon: Tickets, color: '#0f7490' },
  { key: 'infoPoints', label: '信息点', icon: Location, color: '#4d7c0f' },
  { key: 'links', label: '链路', icon: Connection, color: '#9a3412' }
] as const;

const riskCards = [
  { key: 'unhandledAlerts', label: '未处理告警', icon: Bell, color: '#dc2626', suffix: '', path: '/phase2/alerts' },
  { key: 'patchExceptions', label: '跳线异常', icon: Connection, color: '#c24168', suffix: '', path: '/phase2/dynamic-patch' },
  { key: 'abnormalPorts', label: '端口异常', icon: Tickets, color: '#b56a00', suffix: '', path: '/ports' },
  { key: 'pendingCommands', label: '待处理指令', icon: Operation, color: '#2f6fed', suffix: '', path: '/phase2/commands' },
  { key: 'dtuOnlineRate', label: 'DTU 在线率', icon: DataBoard, color: '#14a06f', suffix: '%', path: '/system/dtus' },
  { key: 'importFailures', label: '导入失败', icon: Operation, color: '#7b4cc2', suffix: '', path: '/phase2/imports' }
] as const;

const quickActions = [
  { label: '快速查询', path: '/phase2/search', icon: Search },
  { label: '地图定位', path: '/maps', icon: MapLocation },
  { label: '机柜视图', path: '/racks', icon: Operation },
  { label: '告警处理', path: '/phase2/alerts', icon: Bell },
  { label: '工单管理', path: '/phase3/work-orders', icon: Tickets },
  { label: '报表中心', path: '/phase2/reports', icon: DataBoard },
  { label: '运营大屏', path: '/screen', icon: DataBoard }
];

const usedPortRate = computed(() => {
  if (!summary.value.ports) {
    return 0;
  }
  return Math.min(100, Math.round((summary.value.links / summary.value.ports) * 100));
});

const rackDeviceDensity = computed(() => {
  if (!summary.value.racks) {
    return 0;
  }
  return Math.min(100, Math.round((summary.value.devices / summary.value.racks) * 10));
});

async function loadSummary() {
  loading.value = true;
  try {
    const { data } = await http.get<Summary>('/dashboard/summary');
    summary.value = data;
    const phase2Response = await http.get<Phase2Summary>('/dashboard/phase2-summary');
    phase2.value = phase2Response.data;
  } finally {
    loading.value = false;
  }
}

function go(path: string) {
  router.push(path);
}

onMounted(loadSummary);
</script>

<template>
  <section class="page-block dashboard-workbench" v-loading="loading">
    <div class="page-toolbar">
      <div>
        <h2>首页工作台</h2>
        <p>风险、资源容量、链路状态和常用入口</p>
      </div>
      <el-button @click="loadSummary">刷新</el-button>
    </div>

    <div class="section-label">今日风险</div>
    <div class="stats-grid risk-grid">
      <button v-for="card in riskCards" :key="card.key" class="stat-card stat-button" @click="go(card.path)">
        <el-icon :style="{ color: card.color }"><component :is="card.icon" /></el-icon>
        <div>
          <span>{{ card.label }}</span>
          <strong>{{ phase2[card.key] }}{{ card.suffix || '' }}</strong>
        </div>
      </button>
    </div>

    <div class="section-label">资源容量</div>
    <div class="stats-grid capacity-grid">
      <button v-for="card in capacityCards" :key="card.key" class="stat-card stat-button" @click="go(`/${card.key === 'infoPoints' ? 'info-points' : card.key}`)">
        <el-icon :style="{ color: card.color }"><component :is="card.icon" /></el-icon>
        <div>
          <span>{{ card.label }}</span>
          <strong>{{ summary[card.key] }}</strong>
        </div>
      </button>
    </div>

    <div class="quick-actions">
      <el-button v-for="action in quickActions" :key="action.path" :icon="action.icon" @click="go(action.path)">
        {{ action.label }}
      </el-button>
    </div>

    <div class="dashboard-split">
      <section class="dashboard-panel">
        <h3>运维健康</h3>
        <div class="health-stack">
          <div>
            <span>DTU 在线率</span>
            <el-progress :percentage="phase2.dtuOnlineRate" color="#14a06f" />
          </div>
          <div>
            <span>端口占用估算</span>
            <el-progress :percentage="usedPortRate" color="#2f6fed" />
          </div>
        </div>
        <p>优先处理未确认告警、跳线异常和待执行指令。</p>
      </section>
      <section class="dashboard-panel">
        <h3>资源密度</h3>
        <div class="health-stack">
          <div>
            <span>机柜设备密度</span>
            <el-progress :percentage="rackDeviceDensity" color="#b56a00" />
          </div>
          <div>
            <span>链路覆盖</span>
            <el-progress :percentage="Math.min(100, summary.links * 10)" color="#14a06f" />
          </div>
        </div>
        <p>容量变化可进入报表中心和智能分析查看趋势。</p>
      </section>
    </div>
  </section>
</template>
