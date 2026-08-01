<script setup lang="ts">
import { Connection, Cpu, Delete, Edit, Monitor, Plus, Refresh, Share, TrendCharts } from '@element-plus/icons-vue';
import * as echarts from 'echarts';
import { computed, nextTick, onMounted, onUnmounted, reactive, ref } from 'vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import http from '../api/http';
import { useAuthStore } from '../stores/auth';
import { readApiErrorMessage } from '../utils/apiError';
import {
  formatMonitorUptime,
  networkLabel,
  normalizeMetric,
  normalizePercent,
  rangeLabel,
  rs485Label,
  signalLevel,
  statusLabel,
  type MonitorRange
} from '../utils/opsMonitor';

type DtuOption = Record<string, any> & {
  id: number;
  code: string;
  name?: string;
  ip_address?: string;
  customer_id?: string;
  remark?: string;
  record_source?: 'CUSTOM' | 'DISCOVERED';
  discovery_request_id?: string;
};

const loading = ref(false);
const refreshing = ref(false);
const discovering = ref(false);
const saving = ref(false);
const deleting = ref(false);
const dialogVisible = ref(false);
const editingDtuId = ref<number>();
const auth = useAuthStore();
const dtus = ref<DtuOption[]>([]);
const discoverCustomerIds = ref<string[]>([]);
const hasEnabledMqttConfig = ref(false);
const selectedDtuId = ref<number>();
const snapshot = ref<Record<string, any>>({});
const trend = ref<Record<string, any>>({ hardware: [], environment: [] });
const currentRange = ref<MonitorRange>('1h');
const chartEl = ref<HTMLElement>();
const form = reactive({
  code: '',
  name: '',
  ipAddress: '',
  customerId: '',
  remark: ''
});
let chart: echarts.ECharts | undefined;
const SNAPSHOT_REFRESH_INTERVAL_MS = 5000;
const TREND_REFRESH_INTERVAL_MS = 60_000;
let snapshotTimer: number | undefined;
let trendTimer: number | undefined;

const selectedDtu = computed(() => dtus.value.find((item) => Number(item.id) === selectedDtuId.value));
const device = computed<Record<string, any>>(() => snapshot.value.device || {});
const selectedIsDiscovered = computed(() =>
  selectedDtu.value?.record_source === 'DISCOVERED' || device.value.recordSource === 'DISCOVERED'
);
const selectedIsEditable = computed(() => Boolean(selectedDtu.value) && !selectedIsDiscovered.value);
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
const deviceOnlineStatus = computed(() => String(latest.value.networkStatus || device.value.onlineStatus || '').toLowerCase());
const canOperate = computed(() => ['SUPER_ADMIN', 'ADMIN', 'OPERATOR'].includes(String(auth.user?.role || '').toUpperCase()));

const metricCards = computed(() => [
  { key: 'cpu', label: 'CPU 使用率', value: normalizePercent(latest.value.cpuUsage), unit: '%', tone: 'blue' },
  { key: 'memory', label: '内存使用率', value: normalizePercent(latest.value.memoryUsage), unit: '%', tone: 'amber' },
  { key: 'hardwareTemperature', label: '硬件温度', value: normalizeMetric(latest.value.hardwareTemperature), unit: '°C', tone: 'red' },
  { key: 'environmentTemperature', label: '环境温度', value: normalizeMetric(latest.value.environmentTemperature), unit: '°C', tone: 'orange' },
  { key: 'humidity', label: '环境湿度', value: normalizePercent(latest.value.humidity), unit: '%', tone: 'cyan' }
]);

async function loadDtus() {
  const { data } = await http.get('/ops-monitor/dtus');
  dtus.value = data.records || [];
  if (!selectedDtuId.value || !dtus.value.some((item) => Number(item.id) === selectedDtuId.value)) {
    selectedDtuId.value = dtus.value[0] ? Number(dtus.value[0].id) : undefined;
  }
}

async function loadDiscoverCustomerIds() {
  try {
    const { data } = await http.get('/system/mqtt-configs', { params: { current: 1, size: 200 } });
    const enabledConfigs = (data.records || []).filter((item: Record<string, any>) => item.enabled === true);
    hasEnabledMqttConfig.value = enabledConfigs.length > 0;
    discoverCustomerIds.value = enabledConfigs
      .map((item: Record<string, any>) => String(item.customer_id || '').trim())
      .filter((value: string, index: number, values: string[]) => Boolean(value) && values.indexOf(value) === index);
  } catch {
    hasEnabledMqttConfig.value = false;
    discoverCustomerIds.value = [];
  }
}

async function loadSnapshot() {
  if (!selectedDtuId.value) {
    snapshot.value = {};
    return;
  }
  const snapshotResult = await http.get(`/ops-monitor/dtus/${selectedDtuId.value}/snapshot`);
  snapshot.value = snapshotResult.data || {};
}

async function loadTrend() {
  if (!selectedDtuId.value) {
    trend.value = { hardware: [], environment: [] };
    renderChart();
    return;
  }
  const trendResult = await http.get(`/ops-monitor/dtus/${selectedDtuId.value}/trend`, { params: { range: currentRange.value } });
  trend.value = trendResult.data || { hardware: [], environment: [] };
  await nextTick();
  renderChart();
}

async function loadCurrentData() {
  await Promise.all([loadSnapshot(), loadTrend()]);
}

async function loadPage() {
  loading.value = true;
  try {
    await Promise.all([loadDtus(), loadDiscoverCustomerIds()]);
    await loadCurrentData();
  } finally {
    loading.value = false;
  }
}

async function discoverDtus() {
  if (!hasEnabledMqttConfig.value) {
    ElMessage.warning('请先在系统配置中启用 MQTT 客户端');
    return;
  }
  discovering.value = true;
  let published = false;
  try {
    const { data } = await http.post('/mqtt/broadcast/discover', { customerId: discoverCustomerId.value });
    published = true;
    const requestId = String(data.requestId || data.msgId || '');
    ElMessage.info(`已发布 DTU 发现广播：${requestId || 'discover'}，正在等待设备注册`);
    const timeoutMs = (Number(data.timeoutSeconds) || 5) * 1000 + 250;
    await new Promise((resolve) => window.setTimeout(resolve, timeoutMs));
    const { data: discovery } = await http.get(`/mqtt/broadcast/discover/${encodeURIComponent(requestId)}`);
    const responseCount = Number(discovery.responseCount || 0);
    if (responseCount > 0) {
      ElMessage.success(`DTU 发现完成：${responseCount} 台设备已响应`);
    } else {
      ElMessage.warning('DTU 发现已超时：没有设备返回 REGISTER');
    }
    await loadDtus();
    await loadCurrentData();
  } catch (error) {
    ElMessage.error(readApiErrorMessage(
      error,
      published ? 'DTU 发现广播已发布，但设备列表刷新失败' : 'DTU 发现广播发布失败'
    ));
  } finally {
    discovering.value = false;
  }
}

function openCreateDialog() {
  editingDtuId.value = undefined;
  Object.assign(form, {
    code: '',
    name: '',
    ipAddress: '',
    customerId: discoverCustomerId.value || String(selectedDtu.value?.customer_id || ''),
    remark: ''
  });
  dialogVisible.value = true;
}

function openEditDialog() {
  if (!selectedDtu.value) {
    ElMessage.warning('请先选择 DTU');
    return;
  }
  if (selectedIsDiscovered.value) {
    ElMessage.warning('通过 7.14 同步的 DTU 不允许编辑');
    return;
  }
  editingDtuId.value = Number(selectedDtu.value.id);
  Object.assign(form, {
    code: selectedDtu.value.code || '',
    name: selectedDtu.value.name || '',
    ipAddress: selectedDtu.value.ip_address || '',
    customerId: selectedDtu.value.customer_id || discoverCustomerId.value,
    remark: selectedDtu.value.remark || ''
  });
  dialogVisible.value = true;
}

async function saveDtu() {
  if (!form.code.trim() || !form.name.trim() || !form.customerId.trim()) {
    ElMessage.warning('请填写 DTU 编码、DTU 名称并选择租户 ID');
    return;
  }
  const currentEditingId = editingDtuId.value;
  saving.value = true;
  try {
    const payload = {
      code: form.code.trim(),
      name: form.name.trim(),
      ipAddress: form.ipAddress.trim(),
      customerId: form.customerId.trim(),
      remark: form.remark.trim()
    };
    const { data } = currentEditingId
      ? await http.put(`/dtus/${currentEditingId}`, payload)
      : await http.post('/dtus', payload);
    dialogVisible.value = false;
    selectedDtuId.value = Number(data.id);
    await loadDtus();
    await loadCurrentData();
    ElMessage.success(currentEditingId ? 'DTU 信息已更新' : '自定义 DTU 已新增');
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, currentEditingId ? 'DTU 更新失败' : 'DTU 新增失败'));
  } finally {
    saving.value = false;
  }
}

async function deleteSelectedDtu() {
  if (!selectedDtu.value) {
    ElMessage.warning('请先选择 DTU');
    return;
  }
  if (selectedIsDiscovered.value) {
    ElMessage.warning('通过 7.14 同步的 DTU 不允许删除');
    return;
  }
  const target = selectedDtu.value;
  await ElMessageBox.confirm(
    `确认删除自定义 DTU「${target.code}」？相关面板、端口状态和环境记录会随 DTU 一并清理。`,
    '删除 DTU',
    {
      type: 'warning',
      confirmButtonText: '删除',
      cancelButtonText: '取消'
    }
  );
  deleting.value = true;
  try {
    await http.delete(`/dtus/${target.id}`);
    selectedDtuId.value = undefined;
    await loadDtus();
    await loadCurrentData();
    ElMessage.success('自定义 DTU 已删除');
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, 'DTU 删除失败'));
  } finally {
    deleting.value = false;
  }
}

async function changeDtu() {
  await loadCurrentData();
}

async function changeRange(range: MonitorRange) {
  currentRange.value = range;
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
    color: ['#2563eb', '#d97706', '#06b6d4', '#dc2626', '#ea580c'],
    tooltip: { trigger: 'axis' },
    legend: {
      top: 0,
      data: ['CPU', '内存', '环境湿度', '硬件温度', '环境温度']
    },
    grid: { left: 48, right: 66, top: 44, bottom: 36 },
    xAxis: {
      type: 'category',
      boundaryGap: false,
      data: labels
    },
    yAxis: [
      { type: 'value', min: 0, max: 100, axisLabel: { formatter: '{value}%' } },
      { type: 'value', min: 0, max: 90, axisLabel: { formatter: '{value}°C' } }
    ],
    series: [
      { name: 'CPU', type: 'line', smooth: true, yAxisIndex: 0, data: labels.map((label) => valueAt(hardwareByTime, label, 'cpu_usage')) },
      { name: '内存', type: 'line', smooth: true, yAxisIndex: 0, data: labels.map((label) => valueAt(hardwareByTime, label, 'memory_usage')) },
      { name: '环境湿度', type: 'line', smooth: true, yAxisIndex: 0, lineStyle: { type: 'dashed' }, data: labels.map((label) => valueAt(envByTime, label, 'humidity')) },
      { name: '硬件温度', type: 'line', smooth: true, yAxisIndex: 1, data: labels.map((label) => valueAt(hardwareByTime, label, 'hardware_temperature')) },
      { name: '环境温度', type: 'line', smooth: true, yAxisIndex: 1, lineStyle: { type: 'dotted' }, data: labels.map((label) => valueAt(envByTime, label, 'environment_temperature')) }
    ]
  }, true);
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
    return `${date.getMonth() + 1}/${date.getDate()}`;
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

function resizeChart() {
  chart?.resize();
}

onMounted(async () => {
  await loadPage();
  window.addEventListener('resize', resizeChart);
  snapshotTimer = window.setInterval(() => {
    void loadSnapshot();
  }, SNAPSHOT_REFRESH_INTERVAL_MS);
  trendTimer = window.setInterval(() => {
    void loadTrend();
  }, TREND_REFRESH_INTERVAL_MS);
});

onUnmounted(() => {
  window.removeEventListener('resize', resizeChart);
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
  <section class="page-block ops-monitor-page" v-loading="loading">
    <div class="ops-monitor-header">
      <div aria-hidden="true"></div>
      <div class="ops-monitor-actions">
        <el-select v-model="selectedDtuId" class="dtu-select" placeholder="选择 DTU" filterable @change="changeDtu">
          <el-option v-for="item in dtus" :key="item.id" :label="`${item.code} · ${item.name || item.code}`" :value="Number(item.id)" />
        </el-select>
        <el-button v-if="canOperate" :icon="Plus" @click="openCreateDialog">新增DTU</el-button>
        <el-tooltip v-if="canOperate" :disabled="!selectedIsDiscovered" content="通过 7.14 同步的 DTU 不允许编辑" placement="top">
          <span class="action-button-wrap">
            <el-button :icon="Edit" :disabled="!selectedIsEditable" @click="openEditDialog">编辑DTU</el-button>
          </span>
        </el-tooltip>
        <el-tooltip v-if="canOperate" :disabled="!selectedIsDiscovered" content="通过 7.14 同步的 DTU 不允许删除" placement="top">
          <span class="action-button-wrap">
            <el-button type="danger" plain :icon="Delete" :disabled="!selectedIsEditable" :loading="deleting" @click="deleteSelectedDtu">删除DTU</el-button>
          </span>
        </el-tooltip>
        <el-button v-if="canOperate" type="primary" :icon="Refresh" :loading="refreshing" @click="refreshDtu">刷新</el-button>
        <el-button v-if="canOperate" :icon="Share" :loading="discovering" @click="discoverDtus">DTU发现</el-button>
      </div>
    </div>

    <el-empty v-if="!selectedDtu" description="暂无 DTU 数据" />

    <template v-else>
      <div class="ops-device-panel">
        <div class="device-title-row">
          <div>
            <h3>
              <el-icon><Monitor /></el-icon>
              设备详情
              <span>DTU ID: {{ device.deviceId || selectedDtu.code }}</span>
              <el-tag :type="selectedIsDiscovered ? 'info' : 'success'" size="small">
                {{ selectedIsDiscovered ? '7.14 同步' : '自定义' }}
              </el-tag>
            </h3>
            <p>最后心跳：{{ device.heartbeatTime || '-' }}</p>
          </div>
          <el-tag :class="statusClass(deviceOnlineStatus)" effect="plain">{{ statusLabel(deviceOnlineStatus) }}</el-tag>
        </div>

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
          <div class="device-info-item">
            <span>配线架数量</span>
            <strong>{{ panelTotal }} 台 · 在线 {{ panelOnline }} · 离线 {{ panelOffline }}</strong>
          </div>
          <div class="device-info-item"><span>RS-485 状态</span><strong>{{ rs485Label(device.rs485Status) }}</strong></div>
          <div class="device-info-item"><span>设备运行时间</span><strong>{{ formatMonitorUptime(device.uptimeMs) }}</strong></div>
          <div class="device-info-item"><span>租户 ID</span><strong>{{ device.customerId || '-' }}</strong></div>
          <div class="device-info-item">
            <span>数据来源</span>
            <strong>{{ selectedIsDiscovered ? `7.14 DTU 发现（${selectedDtu.discovery_request_id || device.discoveryRequestId || '-'}）` : 'Web 自定义' }}</strong>
          </div>
        </div>
      </div>

      <div class="metric-grid">
        <div v-for="card in metricCards" :key="card.key" class="metric-card" :class="`tone-${card.tone}`">
          <span>{{ card.label }}</span>
          <strong>{{ card.value }}<em>{{ card.unit }}</em></strong>
        </div>
      </div>

      <div class="trend-panel">
        <div class="trend-header">
          <h3><el-icon><TrendCharts /></el-icon> 指标趋势</h3>
          <el-segmented v-model="currentRange" :options="[
            { label: rangeLabel('1h'), value: '1h' },
            { label: rangeLabel('24h'), value: '24h' },
            { label: rangeLabel('7d'), value: '7d' }
          ]" @change="changeRange(currentRange)" />
        </div>
        <div ref="chartEl" class="trend-chart"></div>
        <div class="trend-legend-note">
          <span><el-icon><Cpu /></el-icon> 实线为硬件指标</span>
          <span><el-icon><Connection /></el-icon> 虚线/点线为环境指标</span>
        </div>
      </div>
    </template>

    <el-dialog v-model="dialogVisible" :title="editingDtuId ? '编辑自定义 DTU' : '新增自定义 DTU'" width="560px" destroy-on-close>
      <el-alert
        title="自定义 DTU 可在本页面更新或删除；通过 7.14 发现同步的 DTU 为只读。"
        type="info"
        :closable="false"
        show-icon
        class="dtu-form-alert"
      />
      <el-form label-width="112px" @submit.prevent>
        <el-form-item label="DTU 编码" required>
          <el-input v-model="form.code" placeholder="对应接口文档中的 dtu_id" :disabled="Boolean(editingDtuId)" />
        </el-form-item>
        <el-form-item label="DTU 名称" required>
          <el-input v-model="form.name" placeholder="例如 研发楼弱电间 DTU" />
        </el-form-item>
        <el-form-item label="DTU IP 地址">
          <el-input v-model="form.ipAddress" placeholder="例如 192.168.1.200" />
        </el-form-item>
        <el-form-item label="租户 ID" required>
          <el-select v-model="form.customerId" placeholder="选择已启用 MQTT 配置的 customer_id" filterable>
            <el-option v-for="customerId in discoverCustomerIds" :key="customerId" :label="customerId" :value="customerId" />
          </el-select>
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="form.remark" type="textarea" :rows="3" maxlength="500" show-word-limit />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveDtu">保存</el-button>
      </template>
    </el-dialog>
  </section>
</template>

<style scoped>
.ops-monitor-page {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.ops-monitor-header,
.ops-device-panel,
.trend-panel {
  border: 1px solid #e5e7eb;
  border-radius: 8px;
  background: #fff;
}

.ops-monitor-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 18px 20px;
}

.ops-monitor-header h2,
.device-title-row h3,
.trend-header h3 {
  margin: 0;
  color: #111827;
}

.ops-monitor-header p,
.device-title-row p {
  margin: 4px 0 0;
  color: #64748b;
}

.ops-monitor-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px;
}

.action-button-wrap {
  display: inline-flex;
}

.dtu-select {
  width: 280px;
}

.dtu-form-alert {
  margin-bottom: 18px;
}

.ops-device-panel {
  padding: 18px 20px 20px;
  border-top: 4px solid #2563eb;
}

.device-title-row {
  display: flex;
  justify-content: space-between;
  gap: 16px;
  padding-bottom: 14px;
  border-bottom: 1px solid #edf2f7;
}

.device-title-row h3 {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 18px;
}

.device-title-row h3 span {
  font-size: 13px;
  color: #64748b;
  background: #f1f5f9;
  border-radius: 999px;
  padding: 2px 10px;
}

.device-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(180px, 1fr));
  gap: 14px 24px;
  padding-top: 16px;
}

.device-info-item {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.device-info-item span {
  color: #64748b;
  font-size: 12px;
}

.device-info-item strong {
  color: #111827;
  font-size: 15px;
}

.signal-cell {
  display: flex;
  align-items: flex-end;
  gap: 3px;
}

.signal-cell i {
  display: inline-block;
  width: 4px;
  height: 16px;
  border-radius: 2px;
  background: #d1d5db;
}

.signal-cell i:nth-child(1) { height: 6px; }
.signal-cell i:nth-child(2) { height: 9px; }
.signal-cell i:nth-child(3) { height: 12px; }
.signal-cell i:nth-child(4) { height: 15px; }
.signal-cell i:nth-child(5) { height: 18px; }

.signal-cell i.active {
  background: #16a34a;
}

.signal-cell em,
.metric-card em {
  font-style: normal;
  color: #64748b;
  font-weight: 500;
}

.metric-grid {
  display: grid;
  grid-template-columns: repeat(5, minmax(140px, 1fr));
  gap: 14px;
}

.metric-card {
  border-left: 4px solid #2563eb;
  border-radius: 8px;
  background: #fff;
  padding: 16px;
  box-shadow: 0 1px 4px rgba(15, 23, 42, 0.04);
}

.metric-card span {
  display: block;
  color: #64748b;
  font-size: 13px;
  margin-bottom: 6px;
}

.metric-card strong {
  color: #111827;
  font-size: 28px;
}

.metric-card.tone-amber { border-left-color: #d97706; }
.metric-card.tone-red { border-left-color: #dc2626; }
.metric-card.tone-orange { border-left-color: #ea580c; }
.metric-card.tone-cyan { border-left-color: #06b6d4; }

.trend-panel {
  padding: 18px 20px 12px;
}

.trend-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
}

.trend-header h3 {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 17px;
}

.trend-chart {
  width: 100%;
  height: 390px;
  margin-top: 12px;
}

.trend-legend-note {
  display: flex;
  justify-content: flex-end;
  gap: 18px;
  color: #64748b;
  font-size: 12px;
  padding-top: 2px;
}

.trend-legend-note span {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

:deep(.is-online) {
  color: #15803d;
  border-color: #86efac;
  background: #f0fdf4;
}

:deep(.is-warning) {
  color: #b45309;
  border-color: #fcd34d;
  background: #fffbeb;
}

:deep(.is-offline) {
  color: #b91c1c;
  border-color: #fecaca;
  background: #fef2f2;
}

@media (max-width: 1180px) {
  .metric-grid {
    grid-template-columns: repeat(2, minmax(180px, 1fr));
  }

  .ops-monitor-header {
    align-items: flex-start;
    flex-direction: column;
  }
}
</style>
