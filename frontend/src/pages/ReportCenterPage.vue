<script setup lang="ts">
import { Download, TrendCharts } from '@element-plus/icons-vue';
import * as echarts from 'echarts';
import { ElMessage } from 'element-plus';
import { computed, nextTick, onUnmounted, reactive, ref } from 'vue';
import http, { downloadBlob } from '../api/http';
import { readApiErrorMessage } from '../utils/apiError';

const reportType = ref('info-point-usage');
const rows = ref<Record<string, any>[]>([]);
const drillRows = ref<Record<string, any>[]>([]);
const chartEl = ref<HTMLElement>();
const filters = reactive({ keyword: '', startDate: '', endDate: '' });
const loading = ref(false);
const drilldownEnabled = ref(false);
let chart: echarts.ECharts | undefined;
const reports = [
  { label: '信息点使用情况', value: 'info-point-usage', semantics: '当前信息点状态分布', keyword: true },
  { label: '配线架端口使用情况', value: 'patch-port-usage', semantics: '当前配线架配置端口状态，不含交换机端口', keyword: true },
  { label: '部门信息点情况', value: 'department-info-points', semantics: '当前信息点部门分布，未维护资料归为“未设置”', keyword: true },
  { label: '指令信息查询', value: 'commands', semantics: '按命令创建日期统计期间事件及当前处理状态', keyword: true, date: true },
  { label: '端口告警查询', value: 'port-alerts', semantics: '按首次发生日期统计期间端口告警', keyword: true, date: true },
  { label: '链路信息查询', value: 'links', semantics: '当前导入静态链路状态分布', keyword: true },
  { label: '资产统计', value: 'assets', semantics: '当前资产数量' },
  { label: '设备信息表', value: 'devices', semantics: '当前设备清单', keyword: true }
];
const selectedReport = computed(() => reports.find(item => item.value === reportType.value) || reports[0]);
const requestFilters = computed(() => ({
  keyword: selectedReport.value.keyword ? filters.keyword.trim() || undefined : undefined,
  startDate: selectedReport.value.date ? filters.startDate || undefined : undefined,
  endDate: selectedReport.value.date ? filters.endDate || undefined : undefined
}));

function reportChanged() {
  filters.startDate = '';
  filters.endDate = '';
  drillRows.value = [];
  void loadReport();
}

async function loadReport() {
  loading.value = true;
  try {
    const { data } = await http.get(`/reports/${reportType.value}`, { params: requestFilters.value });
    rows.value = data.rows;
    drillRows.value = [];
    drilldownEnabled.value = Boolean(data.drilldownEnabled);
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
        series: [{ type: 'bar', data: rows.value.map((row) => Number(row.count ?? 0)) }]
      });
      chart.off('click');
      if (drilldownEnabled.value && keys[0]) {
        chart.on('click', (params) => void drilldown(keys[0], String(params.name)));
      }
    }
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, '报表生成失败'));
  } finally {
    loading.value = false;
  }
}

async function exportReport() {
  await downloadBlob(`/reports/${reportType.value}/export`, `${reportType.value}.xlsx`, requestFilters.value);
}

async function drilldown(dimension: string, value: string) {
  const { data } = await http.get(`/reports/${reportType.value}/drilldown`, { params: { dimension, value, ...requestFilters.value } });
  drillRows.value = data.rows;
}

loadReport();

onUnmounted(() => chart?.dispose());
</script>

<template>
  <section class="page-block">
    <div class="page-toolbar">
      <div aria-hidden="true"></div>
      <div class="toolbar-actions">
        <el-select v-model="reportType" class="map-select" @change="reportChanged">
          <el-option v-for="item in reports" :key="item.value" :label="item.label" :value="item.value" />
        </el-select>
        <el-button :icon="TrendCharts" :loading="loading" @click="loadReport">生成</el-button>
        <el-button :icon="Download" @click="exportReport">导出</el-button>
      </div>
    </div>
    <el-alert :title="selectedReport.semantics" type="info" :closable="false" show-icon />
    <div class="report-filters">
      <el-input v-if="selectedReport.keyword" v-model="filters.keyword" placeholder="关键词筛选" clearable @keyup.enter="loadReport" />
      <el-date-picker v-if="selectedReport.date" v-model="filters.startDate" type="date" value-format="YYYY-MM-DD" placeholder="开始日期" />
      <el-date-picker v-if="selectedReport.date" v-model="filters.endDate" type="date" value-format="YYYY-MM-DD" placeholder="结束日期" />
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
