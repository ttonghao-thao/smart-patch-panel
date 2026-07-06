<script setup lang="ts">
import { DataBoard, FullScreen } from '@element-plus/icons-vue';
import * as echarts from 'echarts';
import { nextTick, onMounted, onUnmounted, ref } from 'vue';
import { useRouter } from 'vue-router';
import http from '../api/http';

const router = useRouter();
const loading = ref(false);
const overview = ref<Record<string, any>>({});
const portChartEl = ref<HTMLElement>();
const departmentChartEl = ref<HTMLElement>();
let portChart: echarts.ECharts | undefined;
let departmentChart: echarts.ECharts | undefined;

async function loadOverview() {
  loading.value = true;
  try {
    const { data } = await http.get('/screen/overview');
    overview.value = data;
    await nextTick();
    renderCharts();
  } finally {
    loading.value = false;
  }
}

function renderCharts() {
  portChart?.dispose();
  departmentChart?.dispose();
  const portUsage = overview.value.portUsage || [];
  const departments = overview.value.topDepartments || [];
  if (portChartEl.value) {
    portChart = echarts.init(portChartEl.value);
    portChart.setOption({
      color: ['#2f6fed', '#14a06f', '#c24168', '#f59e0b'],
      tooltip: {},
      series: [{ type: 'pie', radius: ['42%', '72%'], data: portUsage }]
    });
  }
  if (departmentChartEl.value) {
    departmentChart = echarts.init(departmentChartEl.value);
    departmentChart.setOption({
      color: ['#2f6fed'],
      tooltip: {},
      grid: { left: 36, right: 10, top: 18, bottom: 34 },
      xAxis: {
        type: 'category',
        data: departments.map((item: Record<string, unknown>) => item.name),
        axisLabel: { color: '#cbd5e1' },
        axisLine: { lineStyle: { color: '#475569' } }
      },
      yAxis: {
        type: 'value',
        axisLabel: { color: '#cbd5e1' },
        splitLine: { lineStyle: { color: 'rgba(148, 163, 184, 0.18)' } }
      },
      series: [{ type: 'bar', data: departments.map((item: Record<string, unknown>) => Number(item.value || 0)) }]
    });
  }
}

function assetValue(key: string) {
  return overview.value.assets?.[key] ?? 0;
}

function linkValue(key: string) {
  return overview.value.links?.[key] ?? 0;
}

function toggleFullscreen() {
  if (document.fullscreenElement) {
    document.exitFullscreen();
    return;
  }
  document.documentElement.requestFullscreen();
}

function resizeCharts() {
  portChart?.resize();
  departmentChart?.resize();
}

onMounted(() => {
  loadOverview();
  window.addEventListener('resize', resizeCharts);
});
onUnmounted(() => {
  window.removeEventListener('resize', resizeCharts);
  portChart?.dispose();
  departmentChart?.dispose();
});
</script>

<template>
  <main class="screen-page" v-loading="loading">
    <header class="screen-header">
      <div>
        <h1>综合布线运营大屏</h1>
        <p>楼栋、信息点、端口、设备、链路、告警、DTU、资产与容量态势</p>
      </div>
      <div class="screen-actions">
        <el-button :icon="FullScreen" @click="toggleFullscreen">全屏</el-button>
        <el-button type="primary" :icon="DataBoard" @click="router.push('/dashboard')">后台管理</el-button>
      </div>
    </header>

    <section class="screen-grid">
      <div class="screen-panel">
        <h2>资产统计</h2>
        <div class="screen-metrics">
          <span><strong>{{ assetValue('buildings') }}</strong>楼栋</span>
          <span><strong>{{ assetValue('infoPoints') }}</strong>信息点</span>
          <span><strong>{{ assetValue('ports') }}</strong>端口</span>
          <span><strong>{{ assetValue('devices') }}</strong>设备</span>
        </div>
      </div>

      <button class="screen-cube" @click="router.push('/dashboard')">
        <span>SPP</span>
        <strong>进入后台</strong>
      </button>

      <div class="screen-panel">
        <h2>运行态势</h2>
        <div class="screen-metrics">
          <span><strong>{{ overview.alerts?.unhandled || 0 }}</strong>未处理告警</span>
          <span><strong>{{ overview.dtu?.online || 0 }}/{{ overview.dtu?.total || 0 }}</strong>DTU 在线</span>
          <span><strong>{{ linkValue('staticLinks') }}</strong>静态链路</span>
          <span><strong>{{ linkValue('usedFiberCores') }}</strong>已用纤芯</span>
        </div>
      </div>

      <div class="screen-panel wide">
        <h2>端口使用</h2>
        <div ref="portChartEl" class="screen-chart"></div>
      </div>

      <div class="screen-panel wide">
        <h2>部门信息点</h2>
        <div ref="departmentChartEl" class="screen-chart"></div>
      </div>

      <div class="screen-panel">
        <h2>最新告警</h2>
        <ul class="screen-list">
          <li v-for="item in overview.recentAlerts || []" :key="item.id">
            <span>{{ item.severity }}</span>
            <strong>{{ item.title }}</strong>
          </li>
        </ul>
      </div>

      <div class="screen-panel">
        <h2>扩容建议</h2>
        <ul class="screen-list">
          <li v-for="item in overview.capacitySuggestions || []" :key="item.id">
            <span>{{ item.severity }}</span>
            <strong>{{ item.title }}</strong>
          </li>
        </ul>
      </div>
    </section>
  </main>
</template>
