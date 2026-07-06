<script setup lang="ts">
import { Refresh, TrendCharts } from '@element-plus/icons-vue';
import * as echarts from 'echarts';
import { nextTick, onMounted, onUnmounted, ref } from 'vue';
import http from '../api/http';
import CrudPage from '../components/CrudPage.vue';
import { resourceConfigs } from './resourceConfigs';

const reportType = ref('rack-u-usage-trend');
const rows = ref<Record<string, any>[]>([]);
const chartEl = ref<HTMLElement>();
let chart: echarts.ECharts | undefined;
const reports = [
  { label: '信息点使用趋势', value: 'info-point-trend' },
  { label: '端口使用趋势', value: 'port-usage-trend' },
  { label: '机柜 U 位使用趋势', value: 'rack-u-usage-trend' },
  { label: 'DTU 离线统计', value: 'dtu-offline' },
  { label: '告警 Top 分析', value: 'alert-top' },
  { label: '部门资源占用分析', value: 'department-resources' },
  { label: '扩容建议', value: 'capacity-suggestions' }
];

async function loadAnalysis() {
  const { data } = await http.get(`/analysis/${reportType.value}`);
  rows.value = data.rows || [];
  await nextTick();
  renderChart();
}

async function rebuild() {
  await http.post('/analysis/rebuild-snapshots');
  await loadAnalysis();
}

function renderChart() {
  chart?.dispose();
  if (!chartEl.value) {
    return;
  }
  chart = echarts.init(chartEl.value);
  chart.setOption({
    tooltip: {},
    xAxis: { type: 'category', data: rows.value.map((row) => String(row.name ?? row.title ?? row.metric_key ?? '-')) },
    yAxis: { type: 'value' },
    series: [{ type: 'bar', data: rows.value.map((row) => Number(row.value ?? row.metric_value ?? row.id ?? 0)) }]
  });
}

onMounted(loadAnalysis);
onUnmounted(() => chart?.dispose());
</script>

<template>
  <section class="page-block">
    <div class="page-toolbar">
      <div>
        <h2>智能分析</h2>
        <p>趋势、离线、告警 Top、部门资源和扩容建议</p>
      </div>
      <div class="toolbar-actions">
        <el-select v-model="reportType" class="map-select" @change="loadAnalysis">
          <el-option v-for="item in reports" :key="item.value" :label="item.label" :value="item.value" />
        </el-select>
        <el-button :icon="TrendCharts" @click="loadAnalysis">生成</el-button>
        <el-button :icon="Refresh" @click="rebuild">重算快照</el-button>
      </div>
    </div>
    <div ref="chartEl" class="report-chart"></div>
    <el-table :data="rows" border stripe class="data-table">
      <el-table-column v-for="key in Object.keys(rows[0] || {})" :key="key" :prop="key" :label="key" />
    </el-table>
  </section>

  <CrudPage :config="resourceConfigs.analysisSnapshots" />
  <CrudPage :config="resourceConfigs.capacitySuggestions" />
</template>
