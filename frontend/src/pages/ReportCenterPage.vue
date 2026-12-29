<script setup lang="ts">
import { useAuthStore } from '../stores/auth';
import { Download, TrendCharts } from '@element-plus/icons-vue';
import * as echarts from 'echarts';
import { ElMessage } from 'element-plus';
import { computed, nextTick, onUnmounted, reactive, ref } from 'vue';
import http, { downloadBlob } from '../api/http';
import { readApiErrorMessage } from '../utils/apiError';
import { createLatestRequestGuard, sameReportRequest, type ReportRequestSnapshot } from '../utils/reportRequestState';

const auth = useAuthStore();

function reportColumn(key: string) {
  if (key === 'count') return { width: 112, align: 'right' as const };
  if (key === 'id') return { width: 88, align: 'center' as const };
  if (key.endsWith('_at')) return { width: 180 };
  if (key === 'ip_address') return { width: 150 };
  return { minWidth: Math.max(150, key.length * 9 + 24) };
}

const reportType = ref('info-point-usage');
const rows = ref<Record<string, any>[]>([]);
const drillRows = ref<Record<string, any>[]>([]);
const chartEl = ref<HTMLElement>();
const filters = reactive({ keyword: '', startDate: '', endDate: '' });
const loading = ref(false);
const drillLoading = ref(false);
const drilldownEnabled = ref(false);
const drillTotal = ref(0);
const drillPage = ref(1);
const drillSize = 20;
const drillContext = ref<{ dimension: string; value: string }>();
let chart: echarts.ECharts | undefined;
const reportRequestGuard = createLatestRequestGuard();
const drillRequestGuard = createLatestRequestGuard();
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

const generatedRequest = ref<ReportRequestSnapshot>();
const currentRequest = computed<ReportRequestSnapshot>(() => ({
  type: reportType.value,
  label: selectedReport.value.label,
  semantics: selectedReport.value.semantics,
  params: { ...requestFilters.value }
}));
const resultDirty = computed(() => Boolean(
  generatedRequest.value
  && !sameReportRequest(generatedRequest.value, currentRequest.value)
));
const hasGeneratedResult = computed(() => Boolean(generatedRequest.value));
const showChart = computed(() => generatedRequest.value?.type !== 'devices' && rows.value.length > 0);
const generatedTitle = computed(() => generatedRequest.value
  ? `${generatedRequest.value.label}（已生成结果）`
  : '尚未生成报表');

function returnToSummary() {
  drillRequestGuard.start();
  drillContext.value = undefined;
  drillLoading.value = false;
  drillRows.value = [];
  chartEl.value?.scrollIntoView({ block: 'nearest' });
}

function reportChanged() {
  filters.startDate = '';
  filters.endDate = '';
  drillRows.value = [];
  void loadReport();
}

async function loadReport() {
  const requestId = reportRequestGuard.start();
  const request: ReportRequestSnapshot = JSON.parse(JSON.stringify(currentRequest.value));
  loading.value = true;
  rows.value = [];
  drillRows.value = [];
  drillContext.value = undefined;
  drillTotal.value = 0;
  drillLoading.value = false;
  drillRequestGuard.start();
  chart?.dispose();
  chart = undefined;
  try {
    const { data } = await http.get(`/reports/${request.type}`, { params: request.params });
    if (!reportRequestGuard.isLatest(requestId)) return;
    rows.value = data.rows;
    drilldownEnabled.value = Boolean(data.drilldownEnabled);
    generatedRequest.value = request;
    await nextTick();
    if (reportRequestGuard.isLatest(requestId) && chartEl.value && request.type !== 'devices' && rows.value.length) {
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
        chart.on('click', (params) => void openDrilldown(keys[0], String(params.name)));
      }
    }
  } catch (error) {
    if (!reportRequestGuard.isLatest(requestId)) return;
    generatedRequest.value = undefined;
    drilldownEnabled.value = false;
    ElMessage.error(readApiErrorMessage(error, '报表生成失败'));
  } finally {
    if (reportRequestGuard.isLatest(requestId)) loading.value = false;
  }
}

async function exportReport() {
  const request = generatedRequest.value;
  if (!request || resultDirty.value) {
    ElMessage.warning('筛选条件已变化，请重新生成报表后再导出');
    return;
  }
  await downloadBlob(`/reports/${request.type}/export`, `${request.type}.xlsx`, request.params);
}

async function openDrilldown(dimension: string, value: string) {
  drillContext.value = { dimension, value };
  drillPage.value = 1;
  await loadDrilldown();
}

async function loadDrilldown() {
  const request = generatedRequest.value;
  const context = drillContext.value;
  if (!request || !context || resultDirty.value) {
    ElMessage.warning('筛选条件已变化，请重新生成报表后再查看明细');
    return;
  }
  const requestId = drillRequestGuard.start();
  drillLoading.value = true;
  try {
    const { data } = await http.get(`/reports/${request.type}/drilldown`, {
      params: { ...context, ...request.params, page: drillPage.value, size: drillSize }
    });
    if (!drillRequestGuard.isLatest(requestId)) return;
    drillRows.value = data.rows;
    drillTotal.value = Number(data.total || 0);
  } catch (error) {
    if (!drillRequestGuard.isLatest(requestId)) return;
    drillRows.value = [];
    drillTotal.value = 0;
    ElMessage.error(readApiErrorMessage(error, '报表明细加载失败'));
  } finally {
    if (drillRequestGuard.isLatest(requestId)) drillLoading.value = false;
  }
}

function changeDrillPage(page: number) {
  drillPage.value = page;
  void loadDrilldown();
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
        <el-button v-if="auth.canWrite" :icon="Download" :disabled="!hasGeneratedResult || resultDirty || loading" @click="exportReport">导出</el-button>
      </div>
    </div>

    <div class="report-filters">
      <el-input v-if="selectedReport.keyword" v-model="filters.keyword" placeholder="关键词筛选" clearable @keyup.enter="loadReport" />
      <el-date-picker v-if="selectedReport.date" v-model="filters.startDate" type="date" value-format="YYYY-MM-DD" placeholder="开始日期" />
      <el-date-picker v-if="selectedReport.date" v-model="filters.endDate" type="date" value-format="YYYY-MM-DD" placeholder="结束日期" />
    </div>
    <el-alert
      v-if="resultDirty"
      title="筛选条件已变化，当前结果仍属于上次生成条件；请重新生成后再导出或查看明细。"
      type="warning"
      :closable="false"
      show-icon
    />
    <h3>{{ generatedTitle }}</h3>
    <p v-if="generatedRequest">筛选范围 {{ Object.values(generatedRequest.params).filter(Boolean).join(' · ') || '全部' }}</p>
    <details class="detail-fold"><summary>统计口径</summary>{{ generatedRequest?.semantics || selectedReport.semantics }}</details>
    <div v-show="showChart" ref="chartEl" class="report-chart"></div>
    <el-table :data="rows" border stripe class="data-table">
      <el-table-column v-for="key in Object.keys(rows[0] || {})" :key="key" :prop="key" :label="key" v-bind="reportColumn(key)" show-overflow-tooltip />
    </el-table>
    <h3 v-if="drillContext">{{ drillContext.value }} · 明细 <el-button link type="primary" @click="returnToSummary">返回汇总</el-button></h3>
    <el-table v-if="drillContext" v-loading="drillLoading" :data="drillRows" border stripe class="data-table phase2-table">
      <el-table-column v-for="key in Object.keys(drillRows[0] || {})" :key="key" :prop="key" :label="key" v-bind="reportColumn(key)" show-overflow-tooltip />
    </el-table>
    <el-pagination
      v-if="drillContext && drillTotal > drillSize"
      background
      layout="total, prev, pager, next"
      :total="drillTotal"
      :page-size="drillSize"
      :current-page="drillPage"
      @current-change="changeDrillPage"
    />
  </section>
</template>
