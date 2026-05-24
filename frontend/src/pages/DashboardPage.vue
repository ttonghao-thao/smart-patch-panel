<script setup lang="ts">
import { Connection, Cpu, House, Location, OfficeBuilding, Operation, Tickets, Grid } from '@element-plus/icons-vue';
import { onMounted, ref } from 'vue';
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

const loading = ref(false);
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

const cards = [
  { key: 'buildings', label: '楼栋', icon: OfficeBuilding, color: '#2f6fed' },
  { key: 'floors', label: '楼层', icon: Grid, color: '#14a06f' },
  { key: 'rooms', label: '房间', icon: House, color: '#b56a00' },
  { key: 'racks', label: '机柜', icon: Operation, color: '#7b4cc2' },
  { key: 'devices', label: '设备', icon: Cpu, color: '#c24168' },
  { key: 'ports', label: '端口', icon: Tickets, color: '#0f7490' },
  { key: 'infoPoints', label: '信息点', icon: Location, color: '#4d7c0f' },
  { key: 'links', label: '链路', icon: Connection, color: '#9a3412' }
] as const;

async function loadSummary() {
  loading.value = true;
  try {
    const { data } = await http.get<Summary>('/dashboard/summary');
    summary.value = data;
  } finally {
    loading.value = false;
  }
}

onMounted(loadSummary);
</script>

<template>
  <section class="page-block" v-loading="loading">
    <div class="page-toolbar">
      <div>
        <h2>首页统计仪表盘</h2>
        <p>基础资源、连接对象和链路规模总览</p>
      </div>
      <el-button @click="loadSummary">刷新</el-button>
    </div>

    <div class="stats-grid">
      <div v-for="card in cards" :key="card.key" class="stat-card">
        <el-icon :style="{ color: card.color }"><component :is="card.icon" /></el-icon>
        <div>
          <span>{{ card.label }}</span>
          <strong>{{ summary[card.key] }}</strong>
        </div>
      </div>
    </div>

    <div class="dashboard-split">
      <section class="dashboard-panel">
        <h3>资产概览</h3>
        <el-progress :percentage="Math.min(100, summary.devices * 10)" color="#2f6fed" />
        <p>设备数量与机柜资源可在机柜管理和设备管理中维护。</p>
      </section>
      <section class="dashboard-panel">
        <h3>链路概览</h3>
        <el-progress :percentage="Math.min(100, summary.links * 10)" color="#14a06f" />
        <p>链路追踪支持从信息点或端口出发查找相连路径。</p>
      </section>
    </div>
  </section>
</template>
