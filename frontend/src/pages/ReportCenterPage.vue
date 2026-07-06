<script setup lang="ts">
import { Download, TrendCharts } from '@element-plus/icons-vue';
import * as echarts from 'echarts';
import { nextTick, onUnmounted, reactive, ref } from 'vue';
import http, { downloadBlob } from '../api/http';

const reportType = ref('info-point-usage');
const rows = ref<Record<string, any>[]>([]);
const drillRows = ref<Record<string, any>[]>([]);
const chartEl = ref<HTMLElement>();
const filters = reactive({ keyword: '', startDate: '', endDate: '' });
let chart: echarts.ECharts | undefined;
const reports = [
  { label: '信息点使用情况', value: 'info-point-usage' },
  { label: '配线架端口使用情况', value: 'patch-port-usage' },
  { label: '部门信息点情况', value: 'department-info-points' },
  { label: '指令信息查询', value: 'commands' },
  { label: '端口告警查询', value: 'port-alerts' },
  { label: '链路信息查询', value: 'links' },
  { label: '资产统计', value: 'assets' },
  { label: '设备信息表', value: 'devices' }
];

async function loadReport() {
  const { data } = await http.get(`/reports/${reportType.value}`, { params: filters });
  rows.value = data.rows;
  drillRows.value = [];
  await nextTick();
  if (chartEl.value) {
    chart?.dispose();
    chart = echarts.init(chartEl.value);
    const first = rows.value[0] || {};
    const keys = Object.keys(first);
    chart.setOption({
      tooltip: {},
      xAxis: { type: 'category', data: rows.value.map((row) => String(row[keys[0]] ?? row.status ?? row.asset ?? row.name ?? '-')) },
      yAxis: { type: 'value' },
      series: [{ type: 'bar', data: rows.value.map((row) => Number(row.count ?? row.id ?? 0)) }]
    });
    chart.off('click');
    chart.on('click', (params) => {
      void drilldown(keys[0], String(params.name));
    });
  }
}

async function exportReport() {
  await downloadBlob(`/reports/${reportType.value}/export`, `${reportType.value}.xlsx`, filters);
}

async function drilldown(dimension: string, value: string) {
  const { data } = await http.get(`/reports/${reportType.value}/drilldown`, { params: { dimension, value } });
  drillRows.value = data.rows;
}

loadReport();

onUnmounted(() => chart?.dispose());
</script>

<template>
  <section class="page-block">
    <div class="page-toolbar">
      <div>
        <h2>报表中心</h2>
        <p>所有报表支持表格、图表和 Excel 兼容导出</p>
      </div>
      <div class="toolbar-actions">
        <el-select v-model="reportType" class="map-select" @change="loadReport">
          <el-option v-for="item in reports" :key="item.value" :label="item.label" :value="item.value" />
        </el-select>
        <el-button :icon="TrendCharts" @click="loadReport">生成</el-button>
        <el-button :icon="Download" @click="exportReport">导出</el-button>
      </div>
    </div>
    <div class="report-filters">
      <el-input v-model="filters.keyword" placeholder="关键词筛选" clearable @keyup.enter="loadReport" />
      <el-date-picker v-model="filters.startDate" type="date" value-format="YYYY-MM-DD" placeholder="开始日期" />
      <el-date-picker v-model="filters.endDate" type="date" value-format="YYYY-MM-DD" placeholder="结束日期" />
    </div>
    <div ref="chartEl" class="report-chart"></div>
    <el-table :data="rows" border stripe class="data-table">
      <el-table-column v-for="key in Object.keys(rows[0] || {})" :key="key" :prop="key" :label="key" />
    </el-table>
    <el-table v-if="drillRows.length" :data="drillRows" border stripe class="data-table phase2-table">
      <el-table-column v-for="key in Object.keys(drillRows[0] || {})" :key="key" :prop="key" :label="key" />
    </el-table>
  </section>
</template>
