<script setup lang="ts">
import MenuLink from '../components/MenuLink.vue';
import DtuPortTable from '../components/DtuPortTable.vue';
import { ArrowLeft, ArrowRight, Monitor, Refresh, Share, TrendCharts } from '@element-plus/icons-vue';
import * as echarts from 'echarts';
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue';
import { ElMessage } from 'element-plus';
import { useRoute } from 'vue-router';
import http from '../api/http';
import { useAuthStore } from '../stores/auth';
import { readApiErrorMessage } from '../utils/apiError';
import {
  alignEnd,
  formatDateTime,
  formatMonitorUptime,
  formatWindowLabel,
  networkLabel,
  normalizeMetric,
  normalizePercent,
  rangeLabel,
  rs485Label,
  signalLevel,
  statusLabel,
  stepBackward,
  stepForward,
  stepMillis,
  type MonitorRange
} from '../utils/opsMonitor';

type DtuOption = {
  online_status: string;
  monitor_hidden: boolean;
  id: number;
  code: string;
  customer_id?: string;
};

const loading = ref(false);
const loadError = ref('');
const snapshotError = ref('');
const trendError = ref('');
const trendLoading = ref(false);
const refreshing = ref(false);
const discovering = ref(false);
const auth = useAuthStore();
const route = useRoute();
const offlineOnly = computed(() => route.query.onlineStatus === 'OFFLINE');
const locations = ref<Record<number, string>>({});
const dtus = ref<DtuOption[]>([]);
const discoverCustomerIds = ref<string[]>([]);
const hasEnabledMqttConfig = ref(false);
const selectedDtuId = ref<number>();
const snapshot = ref<Record<string, any>>({});
const trend = ref<Record<string, any>>({ hardware: [], environment: [] });
const currentRange = ref<MonitorRange>('1h');
const trendEnd = ref<number | null>(null);
const chartEl = ref<HTMLElement>();
let chart: echarts.ECharts | undefined;
let chartObserver: ResizeObserver | undefined;
let snapshotRequest = 0;
let trendRequest = 0;
const SNAPSHOT_REFRESH_INTERVAL_MS = 5000;
const TREND_REFRESH_INTERVAL_MS = 60_000;
let disposed = false;
let snapshotPending = false;
let snapshotTimer: number | undefined;
let trendTimer: number | undefined;

const selectedDtu = computed(() => dtus.value.find((item) => Number(item.id) === selectedDtuId.value));
const device = computed<Record<string, any>>(() => snapshot.value.device || {});
const discoverCustomerId = computed(() => {
  const selectedCustomerId = String(selectedDtu.value?.customer_id || '').trim();
  if (selectedCustomerId && discoverCustomerIds.value.includes(selectedCustomerId)) {
    return selectedCustomerId;
  }
  return discoverCustomerIds.value[0] || '';
});
const latest = computed<Record<string, any>>(() => snapshot.value.latest || {});
const signalBars = computed(() => Array.from({ length: 5 }, (_, index) => index < signalLevel(device.value.signalStrength)));
const panelTotal = computed(() => Number(device.value.panelCount || 0));
const panelOnline = computed(() => Number(device.value.panelOnline || 0));
const panelOffline = computed(() => Number(device.value.panelOffline || 0));
const deviceOnlineStatus = computed(() => String(device.value.onlineStatus || '').toLowerCase());
const canOperate = computed(() => ['SUPER_ADMIN', 'ADMIN'].includes(String(auth.user?.role || '').toUpperCase()));

// 趋势窗口导航：7 天不支持滚动；回看历史时 trendEnd 不为 null。
const canScrollTrend = computed(() => stepMillis(currentRange.value) !== null);
const isLatestWindow = computed(() => trendEnd.value === null);
const windowLabel = computed(() => formatWindowLabel(currentRange.value, trendEnd.value));
const canStepBack = computed(() => canScrollTrend.value && selectedDtuId.value !== undefined);
const canStepForward = computed(() => canScrollTrend.value && !isLatestWindow.value);
const hasTrend = computed(() => Boolean(trend.value.hardware?.length || trend.value.environment?.length));

function metric(value: unknown, normalize: (value: unknown) => number) {
  return value == null || value === '' || !Number.isFinite(Number(value)) ? '—' : normalize(value);
}

const metricCards = computed(() => [
  { key: 'cpu', label: 'CPU 使用率', value: metric(latest.value.cpuUsage, normalizePercent), unit: '%', tone: 'blue' },
  { key: 'memory', label: '内存使用率', value: metric(latest.value.memoryUsage, normalizePercent), unit: '%', tone: 'amber' },
  { key: 'hardwareTemperature', label: '硬件温度', value: metric(latest.value.hardwareTemperature, normalizeMetric), unit: '°C', tone: 'red' },
  { key: 'environmentTemperature', label: '环境温度', value: metric(latest.value.environmentTemperature, normalizeMetric), unit: '°C', tone: 'orange' },
  { key: 'humidity', label: '环境湿度', value: metric(latest.value.humidity, normalizePercent), unit: '%', tone: 'cyan' }
]);

async function loadDtus() {
  const { data } = await http.get<{ records: DtuOption[] }>('/ops-monitor/dtus', { params: { view: 'monitor' } });
  const records = (data.records || []).filter(item => !item.monitor_hidden);
  dtus.value = offlineOnly.value ? records.filter((item) => String(item.online_status).toUpperCase() !== 'ONLINE') : records;
  if (!selectedDtuId.value || !dtus.value.some((item) => Number(item.id) === selectedDtuId.value)) {
    selectedDtuId.value = dtus.value[0] ? Number(dtus.value[0].id) : undefined;
  }
}

async function loadDiscoverCustomerIds() {
  try {
    const { data } = await http.get('/ops-monitor/customer-options', { params: { current: 1, size: 200 } });
    const enabledConfigs = (data.records || []).filter((item: Record<string, any>) => item.enabled === true);
    hasEnabledMqttConfig.value = enabledConfigs.length > 0;
    discoverCustomerIds.value = enabledConfigs
      .map((item: Record<string, any>) => String(item.customer_id || '').trim())
      .filter((value: string, index: number, values: string[]) => Boolean(value) && values.indexOf(value) === index);
  } catch (error) {
    const message = '读取 MQTT 客户端配置失败';
    if (!disposed) ElMessage.error(readApiErrorMessage(error, { fallback: message, serverError: message }));
    return false;
  }
  return true;
}

async function loadSnapshot() {
  const id = selectedDtuId.value;
  const request = ++snapshotRequest;
  snapshotPending = !!id;
  if (!id) {
    snapshot.value = {};
    snapshotError.value = '';
    return;
  }
  try {
    const { data } = await http.get(`/ops-monitor/dtus/${id}/snapshot`);
    if (request !== snapshotRequest) return;
    snapshot.value = data || {};
    snapshotError.value = '';
  } catch (error) {
    if (request === snapshotRequest) snapshotError.value = readApiErrorMessage(error, '设备指标读取失败');
  } finally {
    if (request === snapshotRequest) snapshotPending = false;
  }
}

async function loadTrend() {
  const id = selectedDtuId.value;
  const request = ++trendRequest;
  if (!id) {
    trend.value = { hardware: [], environment: [] };
    trendError.value = '';
    trendLoading.value = false;
    return;
  }
  trendLoading.value = true;
  try {
    const trendResult = await http.get(`/ops-monitor/dtus/${id}/trend`, { params: { range: currentRange.value, end: trendEnd.value } });
    if (request !== trendRequest) return;
    trend.value = trendResult.data || { hardware: [], environment: [] };
    trendError.value = '';
    await nextTick();
    if (request === trendRequest) renderChart();
  } catch (error) {
    if (request === trendRequest) trendError.value = readApiErrorMessage(error, '趋势读取失败');
  } finally {
    if (request === trendRequest) trendLoading.value = false;
  }
}

async function loadCurrentData() {
  await Promise.all([loadSnapshot(), loadTrend()]);
}

async function loadPage() {
  loading.value = true;
  try {
    const previous = selectedDtuId.value;
    await loadDtus();
    if (disposed) return;
    if (previous !== selectedDtuId.value) void changeDtu();
    else void loadCurrentData();
    loadError.value = '';
  } catch (error) {
    loadError.value = readApiErrorMessage(error, 'DTU 列表读取失败');
  } finally {
    loading.value = false;
  }
}

async function discoverDtus() {
  if (discovering.value) return;
  discovering.value = true;
  let published = false;
  try {
    const id = selectedDtuId.value;
    if (!await loadDiscoverCustomerIds() || disposed) return;
    if (id !== selectedDtuId.value) {
      ElMessage.warning('监控设备已切换，请重新发起发现');
      return;
    }
    if (!hasEnabledMqttConfig.value) {
      ElMessage.warning('请先在系统配置中启用 MQTT 客户端');
      return;
    }
    const { data } = await http.post('/mqtt/broadcast/discover', { customerId: discoverCustomerId.value });
    published = true;
    const requestId = String(data.requestId || data.msgId || '');
    ElMessage.info(`已发布 DTU 发现广播：${requestId || 'discover'}，正在等待设备注册`);
    const timeoutMs = (Number(data.timeoutSeconds) || 5) * 1000 + 250;
    await new Promise((resolve) => window.setTimeout(resolve, timeoutMs));
    if (disposed) return;
    const { data: discovery } = await http.get(`/mqtt/broadcast/discover/${encodeURIComponent(requestId)}`);
    const responseCount = Number(discovery.responseCount || 0);
    if (responseCount > 0) {
      ElMessage.success(`DTU 发现完成：${responseCount} 台设备已响应`);
    } else {
      ElMessage.warning('DTU 发现已超时：没有设备返回 REGISTER');
    }
    await loadDtus();
    if (!disposed) await loadCurrentData();
  } catch (error) {
    ElMessage.error(readApiErrorMessage(
      error,
      published ? 'DTU 发现广播已发布，但设备列表刷新失败' : 'DTU 发现广播发布失败'
    ));
  } finally {
    discovering.value = false;
  }
}

async function changeDtu() {
  // 切换 DTU 回到最新窗口并恢复趋势自动轮询
  trendEnd.value = null;
  snapshot.value = {};
  trend.value = { hardware: [], environment: [] };
  renderChart();
  await loadCurrentData();
}

async function changeRange(range: MonitorRange) {
  currentRange.value = range;
  // 切换范围回到最新窗口并恢复趋势自动轮询
  trendEnd.value = null;
  await loadTrend();
}

async function trendStepBack() {
  if (!canStepBack.value || !selectedDtuId.value) return;
  const base = trendEnd.value ?? alignEnd(currentRange.value, Date.now());
  trendEnd.value = stepBackward(currentRange.value, base);
  await loadTrend();
}

async function trendStepForward() {
  if (!canStepForward.value || trendEnd.value === null) return;
  const next = stepForward(currentRange.value, trendEnd.value);
  if (next === null) {
    await trendBackToLatest();
    return;
  }
  trendEnd.value = next;
  await loadTrend();
}

async function trendBackToLatest() {
  trendEnd.value = null;
  await loadTrend();
}

async function refreshDtu() {
  if (!selectedDtuId.value) {
    ElMessage.warning('请先选择 DTU');
    return;
  }
  refreshing.value = true;
  try {
    const { data } = await http.post(`/ops-monitor/dtus/${selectedDtuId.value}/refresh`);
    const statusCommandNo = data.statusCommand?.commandNo || data.statusCommand?.publish?.mqttMsgId || '-';
    const envCommandNo = data.envCommand?.commandNo || data.envCommand?.publish?.mqttMsgId || '-';
    ElMessage.success(`已下发 DTU 状态与环境查询指令：${statusCommandNo} / ${envCommandNo}`);
    window.setTimeout(() => {
      void loadCurrentData();
    }, 2500);
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, 'DTU 刷新指令下发失败'));
  } finally {
    refreshing.value = false;
  }
}

function renderChart() {
  if (!chartEl.value) {
    return;
  }
  if (!chart) {
    chart = echarts.init(chartEl.value);
  }
  const style = getComputedStyle(chartEl.value);
  const token = (name: string) => style.getPropertyValue(name).trim();
  const hardware = trend.value.hardware || [];
  const environment = trend.value.environment || [];
  const labels: string[] = [];
  [...hardware, ...environment].forEach((item: Record<string, any>) => {
    const label = formatAxisTime(item.sample_time);
    if (!labels.includes(label)) {
      labels.push(label);
    }
  });
  const hardwareByTime = new Map<string, Record<string, any>>(hardware.map((item: Record<string, any>) => [formatAxisTime(item.sample_time), item]));
  const envByTime = new Map<string, Record<string, any>>(environment.map((item: Record<string, any>) => [formatAxisTime(item.sample_time), item]));
  chart.setOption({
    color: ['cpu', 'memory', 'humidity', 'hardware', 'temperature'].map((metric) => token(`--spp-chart-${metric}`)),
    textStyle: { fontFamily: token('--spp-font'), color: token('--spp-text-muted'), fontSize: 12 },
    animation: false,
    tooltip: { trigger: 'axis' },
    legend: {
      top: 0,
      data: ['CPU', '内存', '环境湿度', '硬件温度', '环境温度']
    },
    grid: { left: 42, right: 48, top: 46, bottom: 34 },
    xAxis: {
      type: 'category',
      boundaryGap: false,
      data: labels
    },
    yAxis: [
      { type: 'value', min: 0, max: 100, axisLabel: { formatter: '{value}%' }, splitLine: { lineStyle: { color: token('--spp-border-subtle') } } },
      { type: 'value', min: 0, max: 90, axisLabel: { formatter: '{value}°C' }, splitLine: { show: false } }
    ],
    series: [
      { name: 'CPU', type: 'line', smooth: true, yAxisIndex: 0, data: labels.map((label) => valueAt(hardwareByTime, label, 'cpu_usage')) },
      { name: '内存', type: 'line', smooth: true, yAxisIndex: 0, data: labels.map((label) => valueAt(hardwareByTime, label, 'memory_usage')) },
      { name: '环境湿度', type: 'line', smooth: true, yAxisIndex: 0, lineStyle: { type: 'dashed' }, data: labels.map((label) => valueAt(envByTime, label, 'humidity')) },
      { name: '硬件温度', type: 'line', smooth: true, yAxisIndex: 1, data: labels.map((label) => valueAt(hardwareByTime, label, 'hardware_temperature')) },
      { name: '环境温度', type: 'line', smooth: true, yAxisIndex: 1, lineStyle: { type: 'dotted' }, data: labels.map((label) => valueAt(envByTime, label, 'environment_temperature')) }
    ]
  });
  chart.resize();
}

function valueAt(map: Map<string, any>, label: string, key: string) {
  const value = map.get(label)?.[key];
  return value === undefined || value === null ? null : Number(value);
}

function formatAxisTime(value: unknown) {
  if (!value) {
    return '-';
  }
  const date = new Date(String(value));
  if (Number.isNaN(date.getTime())) {
    return String(value);
  }
  if (currentRange.value === '7d') {
    return `${date.getMonth() + 1}/${date.getDate()} ${String(date.getHours()).padStart(2, '0')}:00`;
  }
  if (currentRange.value === '24h') {
    return `${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')} ${String(date.getHours()).padStart(2, '0')}:00`;
  }
  return `${String(date.getHours()).padStart(2, '0')}:${String(date.getMinutes()).padStart(2, '0')}`;
}

function statusClass(value?: string) {
  const status = String(value || '').toLowerCase();
  if (status === 'online' || status === 'normal') return 'is-online';
  if (status === 'weak' || status === 'busy') return 'is-warning';
  return 'is-offline';
}

watch(chartEl, (target) => {
  chartObserver?.disconnect();
  chart?.dispose();
  chart = undefined;
  if (!target) return;
  chartObserver = new ResizeObserver(() => chart?.resize());
  chartObserver.observe(target);
  renderChart();
}, { flush: 'post' });

watch(offlineOnly, () => { void loadPage(); });

onMounted(() => {
  void loadPage();
  snapshotTimer = window.setInterval(() => {
    if (!snapshotPending) void loadSnapshot();
  }, SNAPSHOT_REFRESH_INTERVAL_MS);
  trendTimer = window.setInterval(async () => {
    const previous = selectedDtuId.value;
    try {
      await loadDtus();
      if (disposed) return;
      if (previous !== selectedDtuId.value) {
        await changeDtu();
        return;
      }
    } catch (error) {
      ElMessage.warning(readApiErrorMessage(error, '监控列表更新失败'));
    }
    // 回看历史窗口时暂停自动轮询，避免把窗口拉回最新；回到最新后恢复。
    if (trendEnd.value !== null) return;
    void loadTrend();
  }, TREND_REFRESH_INTERVAL_MS);
});

onUnmounted(() => {
  disposed = true;
  snapshotRequest += 1;
  trendRequest += 1;
  chartObserver?.disconnect();
  if (snapshotTimer) {
    window.clearInterval(snapshotTimer);
  }
  if (trendTimer) {
    window.clearInterval(trendTimer);
  }
  chart?.dispose();
});
</script>

<template>
  <section class="ops-monitor-page" v-loading="loading">
    <div class="ops-monitor-header ui-surface ui-action-row">
      <div class="ops-dtu-selection ui-action-row">
        <span>监控设备</span>
        <el-select v-model="selectedDtuId" class="dtu-select" placeholder="选择 DTU" filterable @change="changeDtu">
          <el-option v-for="item in dtus" :key="item.id" :label="item.code" :value="Number(item.id)" />
        </el-select>
        <MenuLink v-if="offlineOnly" to="/workbench/dtu-monitor">离线 · 查看全部</MenuLink>
      </div>
      <div v-if="canOperate" class="ops-monitor-actions ui-action-row">
        <el-button type="primary" :icon="Refresh" :loading="refreshing" @click="refreshDtu">刷新</el-button>
        <el-button :icon="Share" :loading="discovering" @click="discoverDtus">DTU发现</el-button>
      </div>
    </div>

    <div v-if="loadError" class="ops-load-error ui-surface ui-action-row">
      <el-alert :title="loadError" type="error" :closable="false" />
      <el-button :icon="Refresh" @click="loadPage">重新加载</el-button>
    </div>
    <el-empty v-if="!selectedDtu && !loading && !loadError" class="ui-surface" :description="offlineOnly ? '暂无离线 DTU' : '暂无 DTU 数据'" />

    <template v-if="selectedDtu">
      <el-alert v-if="snapshotError" :title="snapshotError" type="warning" :closable="false" />
      <div class="ui-metric-grid">
        <div v-for="card in metricCards" :key="card.key" class="ui-metric" :class="`tone-${card.tone}`">
          <span>{{ card.label }}</span>
          <strong>{{ card.value }}<em v-if="card.value !== '—'">{{ card.unit }}</em></strong>
        </div>
      </div>

      <div class="ops-monitor-grid">
        <div class="trend-panel ui-surface">
          <div class="trend-header">
            <div class="trend-header__left">
              <h3><el-icon><TrendCharts /></el-icon> 指标趋势</h3>
              <div v-if="canScrollTrend" class="trend-nav">
                <el-button :icon="ArrowLeft" size="small" :disabled="!canStepBack" title="后退" aria-label="后退" @click="trendStepBack" />
                <span class="trend-window-label">{{ windowLabel }}</span>
                <el-button :icon="ArrowRight" size="small" :disabled="!canStepForward" title="前进" aria-label="前进" @click="trendStepForward" />
                <el-button v-if="!isLatestWindow" size="small" type="primary" link @click="trendBackToLatest">回到最新</el-button>
              </div>
              <span v-else class="trend-window-label">{{ windowLabel }}</span>
            </div>
            <el-segmented v-model="currentRange" :options="[
              { label: rangeLabel('1h'), value: '1h' },
              { label: rangeLabel('24h'), value: '24h' },
              { label: rangeLabel('7d'), value: '7d' }
            ]" @change="changeRange(currentRange)" />
          </div>
          <el-alert v-if="trendError" :title="trendError" type="warning" :closable="false" />
          <div class="trend-chart-frame" v-loading="trendLoading">
            <div ref="chartEl" class="trend-chart" role="img" aria-label="DTU 硬件与环境指标趋势"></div>
            <el-empty v-if="!hasTrend && !trendLoading && !trendError" class="trend-empty" :image-size="62" description="所选时间范围内暂无指标样本" />
          </div>
        </div>
        <div class="ops-device-panel ui-surface">
          <div class="device-title-row">
            <div>
              <h3>
                <el-icon><Monitor /></el-icon>
                {{ device.deviceId || selectedDtu.code }}
              </h3>
              <p>最后心跳：{{ formatDateTime(device.heartbeatTime) }}</p>
            </div>
            <el-tag :class="statusClass(deviceOnlineStatus)" effect="plain">{{ statusLabel(deviceOnlineStatus) }}</el-tag>
          </div>

          <div class="device-grid">
            <div class="device-info-item device-info-item--wide"><span>安装位置</span><strong>{{ locations[selectedDtu.id] || '位置未获取' }}</strong></div>
            <strong v-if="device.offlineReason" class="device-info-item--wide">{{ device.offlineReason }}</strong>
            <template v-if="device.id">
            <div class="device-info-item device-info-item--wide">
              <span>配线架数量</span>
              <strong>{{ panelTotal }} 台 · 在线 {{ panelOnline }} · 离线 {{ panelOffline }} · {{ device.onlineStatus === 'OFFLINE' ? '不可达' : '未知' }} {{ device.panelUnknown ?? '—' }}</strong>
            </div>
            <div class="device-info-item device-info-item--wide"><span>RS-485 状态</span><strong>{{ rs485Label(device.rs485Status) }}</strong></div>
            </template>
          </div>
          <MenuLink :to="{ path: '/devices', query: { dtuId: selectedDtuId } }">查看设备台账</MenuLink>
          <details :key="selectedDtu.id" class="detail-fold">
            <summary>设备参数</summary>
            <div class="device-grid">
            <div class="device-info-item"><span>固件版本</span><strong>{{ device.firmwareVersion || '-' }}</strong></div>
            <div class="device-info-item"><span>硬件版本</span><strong>{{ device.hardwareVersion || '-' }}</strong></div>
            <div class="device-info-item"><span>网络类型</span><strong>{{ networkLabel(device.networkType) }}</strong></div>
            <div class="device-info-item">
              <span>无线信号强度</span>
              <strong class="signal-cell">
                <i v-for="(active, index) in signalBars" :key="index" :class="{ active }"></i>
                {{ device.signalStrength ?? 'N/A' }}<em v-if="device.signalStrength"> dBm</em>
              </strong>
            </div>
            <div class="device-info-item device-info-item--wide"><span>设备运行时间</span><strong>{{ device.uptimeInvalid ? '运行时间数据异常' : formatMonitorUptime(device.uptimeMs) }}</strong></div>
            <div class="device-info-item"><span>租户 ID</span><strong>{{ device.customerId || '-' }}</strong></div>
            </div>
          </details>
        </div>
      </div>
      <DtuPortTable @locations="locations = $event" :offline-only="offlineOnly" @deleted="loadPage" />
    </template>

  </section>
</template>

<style scoped>
.ops-monitor-page {
  display: flex;
  flex-direction: column;
  gap: var(--spp-section-gap);
  min-width: 0;
}

.ops-monitor-header {
  justify-content: space-between;
  padding: 8px 10px;
}

.ops-dtu-selection > span {
  color: var(--spp-text-secondary);
  font-weight: 650;
}

.dtu-select {
  width: min(50vw, 232px);
}

.ops-load-error {
  padding: 8px;
}

.ops-load-error :deep(.el-alert) {
  flex: 1;
}

.ops-monitor-grid {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(234px, 280px);
  align-items: start;
  gap: var(--spp-section-gap);
}

.ops-device-panel { overflow-wrap: anywhere; }
.ops-device-panel,
.trend-panel {
  min-width: 0;
  padding: 12px;
}

.device-title-row {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: var(--spp-gap);
  padding-bottom: var(--spp-gap);
  border-bottom: 1px solid var(--spp-border-subtle);
}

.device-title-row h3,
.trend-header h3 {
  display: flex;
  align-items: center;
  gap: 6px;
  margin: 0;
  font-size: var(--spp-heading-size);
}

.device-title-row p {
  margin: 4px 0 0;
  color: var(--spp-text-muted);
  font-size: 11px;
}

.device-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: var(--spp-section-gap) var(--spp-gap);
  padding-top: var(--spp-section-gap);
}

.device-info-item {
  display: flex;
  flex-direction: column;
  gap: 2px;
  overflow-wrap: anywhere;
}

.device-info-item--wide {
  grid-column: 1 / -1;
}

.device-info-item span {
  color: var(--spp-text-muted);
  font-size: var(--spp-caption-size);
}

.device-info-item strong {
  color: var(--spp-text);
  font-variant-numeric: tabular-nums;
}

.signal-cell {
  display: flex;
  align-items: flex-end;
  gap: 2px;
}

.signal-cell i {
  display: inline-block;
  width: 3px;
  margin-bottom: 4px;
  border-radius: 2px;
  background: var(--spp-border);
}

.signal-cell i:nth-child(1) { height: 4px; }
.signal-cell i:nth-child(2) { height: 6px; }
.signal-cell i:nth-child(3) { height: 8px; }
.signal-cell i:nth-child(4) { height: 10px; }
.signal-cell i:nth-child(5) { height: 12px; }

.signal-cell i.active {
  background: var(--spp-positive);
}

.signal-cell em,
.ui-metric em {
  margin-inline-start: 2px;
  color: var(--spp-text-muted);
  font-size: var(--spp-caption-size);
  font-style: normal;
  font-weight: 500;
}

.ui-metric.tone-blue { --metric-color: var(--spp-chart-cpu); }
.ui-metric.tone-amber { --metric-color: var(--spp-chart-memory); }
.ui-metric.tone-red { --metric-color: var(--spp-chart-hardware); }
.ui-metric.tone-orange { --metric-color: var(--spp-chart-temperature); }
.ui-metric.tone-cyan { --metric-color: var(--spp-chart-humidity); }

.trend-header,
.trend-header__left,
.trend-nav {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--spp-gap);
}

.trend-header {
  justify-content: space-between;
}

.trend-window-label {
  color: var(--spp-text-muted);
  font-family: var(--spp-font-mono);
  font-size: var(--spp-caption-size);
  white-space: nowrap;
}

.trend-chart-frame {
  position: relative;
}

.trend-chart {
  width: 100%;
  height: clamp(300px, 48dvh, 530px);
  margin-top: var(--spp-section-gap);
}

.trend-empty {
  position: absolute;
  inset: 30px 0 0;
  pointer-events: none;
}

.is-online { --device-status: var(--spp-positive); }
.is-warning { --device-status: var(--spp-caution); }
.is-offline { --device-status: var(--spp-negative); }

.device-title-row :deep(.el-tag) {
  --el-tag-text-color: var(--device-status);
  --el-tag-border-color: color-mix(in srgb, var(--device-status) 28%, white);
  --el-tag-bg-color: color-mix(in srgb, var(--device-status) 8%, white);
}

@media (max-width: 970px) {
  .ops-monitor-grid {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
