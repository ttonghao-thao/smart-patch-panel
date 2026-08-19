<script setup lang="ts">
import { Refresh, Search, TrendCharts, WarningFilled } from '@element-plus/icons-vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import { computed, onMounted, reactive, ref, watch } from 'vue';
import http from '../api/http';
import { useAuthStore } from '../stores/auth';

const auth = useAuthStore();
const canOperate = computed(() => ['SUPER_ADMIN', 'ADMIN', 'OPERATOR'].includes(String(auth.user?.role || '').toUpperCase()));
const loading = ref(false);
const dashboard = ref<Record<string, any>>({});
const timelineRows = ref<Record<string, any>[]>([]);
const policyRows = ref<Record<string, any>[]>([]);
const policySwitches = ref<Record<string, any>[]>([]);
const policyPorts = ref<Record<string, any>[]>([]);
const query = reactive({ mac: '', eventType: '', status: '' });
const policy = reactive({
  switchId: undefined as number | undefined,
  devicePortId: undefined as number | undefined,
  portRole: 'NORMAL_TERMINAL',
  macPolicy: 'STRICT_SINGLE',
  macLimit: 1,
  lostGraceSeconds: 180,
  flappingWindowSeconds: 300,
  flappingThreshold: 5
});

async function loadDashboard() {
  const { data } = await http.get('/nms-mac/dashboard');
  dashboard.value = data;
  timelineRows.value = data.recentEvents || [];
}

async function loadTimeline() {
  const { data } = await http.get('/nms-mac/timeline', {
    params: {
      mac: query.mac || undefined,
      eventType: query.eventType || undefined,
      status: query.status || undefined,
      limit: 100
    }
  });
  timelineRows.value = data.records || [];
}

async function loadPolicies() {
  const { data } = await http.get('/nms-mac/policies', { params: { limit: 200 } });
  policyRows.value = data.records || [];
}

async function loadPolicySwitches() {
  const { data } = await http.get('/switches', { params: { current: 1, size: 200 } });
  policySwitches.value = data.records || [];
}

async function loadPolicyPorts() {
  policyPorts.value = [];
  policy.devicePortId = undefined;
  if (!policy.switchId) return;
  const { data } = await http.get(`/switches/${policy.switchId}/ports`);
  policyPorts.value = data.records || [];
}

async function savePolicy() {
  if (!policy.devicePortId) {
    ElMessage.warning('请先选择交换机端口');
    return;
  }
  await http.post('/nms-mac/policies', {
    devicePortId: policy.devicePortId,
    portRole: policy.portRole,
    macPolicy: policy.macPolicy,
    macLimit: policy.macLimit,
    lostGraceSeconds: policy.lostGraceSeconds,
    flappingWindowSeconds: policy.flappingWindowSeconds,
    flappingThreshold: policy.flappingThreshold
  });
  ElMessage.success('MAC 监控策略已保存');
  await Promise.all([loadPolicies(), loadDashboard()]);
}

async function analyze() {
  loading.value = true;
  try {
    const { data } = await http.post('/nms-mac/analyze');
    ElMessage.success(`MAC 分析完成：生成 ${data.events} 个事件`);
    await loadDashboard();
  } finally {
    loading.value = false;
  }
}

async function closeEvent(row: Record<string, any>) {
  try {
    await ElMessageBox.confirm('关闭后该事件不再计入未关闭事件，是否继续？', '关闭 MAC 事件', { type: 'warning' });
    await http.post(`/nms-mac/events/${row.id}/close`);
    ElMessage.success('MAC 事件已关闭');
    await loadDashboard();
  } catch (error: any) {
    if (error !== 'cancel' && error !== 'close') {
      throw error;
    }
  }
}

function eventTag(type: string) {
  const value = String(type || '').toUpperCase();
  if (['MAC_DRIFT', 'MAC_FLAPPING', 'MAC_OVER_LIMIT', 'MAC_CHANGE', 'MAC_MOVED'].includes(value)) {
    return 'danger';
  }
  if (value === 'MAC_LOST') {
    return 'warning';
  }
  return 'info';
}

function eventLabel(type: string) {
  return ({
    MAC_NEW: '新 MAC',
    MAC_LOST: 'MAC 丢失',
    MAC_CHANGE: 'MAC 变化',
    MAC_MOVED: 'MAC 移动',
    MAC_DRIFT: 'MAC 漂移',
    MAC_FLAPPING: 'MAC 震荡',
    MAC_OVER_LIMIT: 'MAC 超限'
  } as Record<string, string>)[String(type || '').toUpperCase()] || type || '-';
}

function statusLabel(status: string) {
  return ({ OPEN: '待处理', CLOSED: '已关闭', RECOVERED: '已恢复' } as Record<string, string>)[String(status || '').toUpperCase()] || status || '-';
}

function statusTag(status: string) {
  const value = String(status || '').toUpperCase();
  if (value === 'OPEN') return 'danger';
  if (value === 'RECOVERED') return 'success';
  if (value === 'CLOSED') return 'info';
  return 'warning';
}

function formatTime(value: unknown) {
  return value ? String(value) : '暂无';
}

function detailText(row: Record<string, any>) {
  if (row.info_point_code) return row.info_point_code;
  return '未绑定信息点';
}

watch(() => policy.switchId, loadPolicyPorts);

onMounted(async () => {
  await Promise.all([loadDashboard(), loadPolicies(), loadPolicySwitches()]);
});
</script>

<template>
  <section class="page-block mac-monitor" v-loading="loading">
    <div class="page-toolbar">
      <div aria-hidden="true"></div>
      <div class="toolbar-actions">
        <el-input v-model="query.mac" class="map-select" placeholder="输入 MAC 过滤时间线" clearable @keyup.enter="loadTimeline">
          <template #prefix>
            <el-icon><Search /></el-icon>
          </template>
        </el-input>
        <el-select v-model="query.eventType" class="event-filter" placeholder="事件类型" clearable @change="loadTimeline">
          <el-option label="新 MAC" value="MAC_NEW" />
          <el-option label="MAC 丢失" value="MAC_LOST" />
          <el-option label="MAC 变化" value="MAC_CHANGE" />
          <el-option label="MAC 移动" value="MAC_MOVED" />
          <el-option label="MAC 漂移" value="MAC_DRIFT" />
          <el-option label="MAC 震荡" value="MAC_FLAPPING" />
          <el-option label="MAC 超限" value="MAC_OVER_LIMIT" />
        </el-select>
        <el-select v-model="query.status" class="status-filter" placeholder="事件状态" clearable @change="loadTimeline">
          <el-option label="待处理" value="OPEN" />
          <el-option label="已恢复" value="RECOVERED" />
          <el-option label="已关闭" value="CLOSED" />
        </el-select>
        <el-button :icon="Search" @click="loadTimeline">查询</el-button>
        <el-button v-if="canOperate" type="primary" :icon="TrendCharts" @click="analyze">立即分析</el-button>
        <el-button :icon="Refresh" @click="loadDashboard">刷新</el-button>
      </div>
    </div>

    <div class="metric-grid">
      <article class="metric-card tone-neutral">
        <span>活跃 MAC</span>
        <strong>{{ dashboard.activeMacs || 0 }}</strong>
      </article>
      <article class="metric-card tone-danger">
        <span>未关闭事件</span>
        <strong>{{ dashboard.openEvents || 0 }}</strong>
      </article>
      <article class="metric-card tone-danger">
        <span>漂移类事件</span>
        <strong>{{ dashboard.driftEvents || 0 }}</strong>
      </article>
      <article class="metric-card tone-warning">
        <span>超限事件</span>
        <strong>{{ dashboard.overLimitEvents || 0 }}</strong>
      </article>
      <article class="metric-card tone-success">
        <span>监控交换机</span>
        <strong>{{ dashboard.onlineSwitches || 0 }}<small>/{{ dashboard.monitoredSwitches || 0 }}</small></strong>
      </article>
      <article class="metric-card tone-primary">
        <span>基线端口</span>
        <strong>{{ dashboard.baselinePorts || 0 }}</strong>
      </article>
    </div>

    <div class="freshness-panel">
      <span>最近快照：{{ formatTime(dashboard.latestSnapshotAt) }}</span>
      <span>最近分析：{{ formatTime(dashboard.latestAnalysisAt) }}</span>
      <span>基线来自已生效的规划链路和信息点登记 MAC</span>
    </div>

    <section class="policy-panel">
      <div class="policy-heading">
        <div>
          <span class="panel-eyebrow">端口策略</span>
          <div class="policy-title">MAC 监控策略</div>
        </div>
        <span class="policy-hint">普通终端默认 1 个 MAC，AP/下联设备请按现场用途配置</span>
      </div>
      <div class="policy-form">
        <el-select v-model="policy.switchId" placeholder="选择交换机" clearable>
          <el-option v-for="row in policySwitches" :key="row.id" :label="`${row.switch_name || row.switch_code} · ${row.mgmt_ip}`" :value="row.id" />
        </el-select>
        <el-select v-model="policy.devicePortId" placeholder="选择端口" clearable :disabled="!policy.switchId">
          <el-option
            v-for="row in policyPorts"
            :key="row.device_port_id"
            :label="`${row.port_name || `端口 ${row.port_id}`}${row.nms_switch_port_id ? ` · ${row.if_name || '已绑定'}` : ' · 未采集'}`"
            :value="row.device_port_id"
          />
        </el-select>
        <el-select v-model="policy.portRole" placeholder="端口角色">
          <el-option label="普通终端" value="NORMAL_TERMINAL" />
          <el-option label="AP/桥接" value="AP_BRIDGE" />
          <el-option label="上联/聚合" value="UPLINK" />
        </el-select>
        <el-select v-model="policy.macPolicy" placeholder="MAC 策略">
          <el-option label="严格单 MAC" value="STRICT_SINGLE" />
          <el-option label="AP/桥接多 MAC" value="AP_BRIDGE" />
        </el-select>
        <el-input-number v-model="policy.macLimit" :min="1" :max="4096" controls-position="right" />
        <el-button v-if="canOperate" type="primary" @click="savePolicy">保存策略</el-button>
      </div>
      <el-table :data="policyRows" border stripe table-layout="fixed" max-height="240">
        <el-table-column prop="switch_name" label="交换机" min-width="150" />
        <el-table-column prop="if_name" label="端口" min-width="130" />
        <el-table-column prop="port_role" label="角色" min-width="120" />
        <el-table-column prop="mac_policy" label="策略" min-width="130" />
        <el-table-column prop="mac_limit" label="MAC 上限" width="100" />
      </el-table>
    </section>

    <el-table :data="timelineRows" border stripe table-layout="fixed">
      <el-table-column prop="event_time" label="时间" min-width="160" />
      <el-table-column prop="event_type" label="事件" min-width="130">
        <template #default="{ row }">
          <el-tag :type="eventTag(row.event_type)">
            <el-icon v-if="eventTag(row.event_type) === 'danger'"><WarningFilled /></el-icon>
            {{ eventLabel(row.event_type) }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="mac_address" label="MAC" min-width="160" />
      <el-table-column prop="switch_name" label="交换机" min-width="140" />
      <el-table-column prop="if_name" label="端口" min-width="130" />
      <el-table-column label="信息点" min-width="130">
        <template #default="{ row }">{{ detailText(row) }}</template>
      </el-table-column>
      <el-table-column prop="message" label="说明" min-width="260" show-overflow-tooltip />
      <el-table-column prop="status" label="状态" width="100">
        <template #default="{ row }">
          <el-tag size="small" :type="statusTag(row.status)">{{ statusLabel(row.status) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column v-if="canOperate" label="操作" width="90" fixed="right">
        <template #default="{ row }">
          <el-button v-if="row.status === 'OPEN'" text type="danger" size="small" @click="closeEvent(row)">关闭</el-button>
        </template>
      </el-table-column>
    </el-table>
  </section>
</template>

<style scoped>
.mac-monitor {
  display: grid;
  gap: 16px;
}

.metric-grid {
  display: grid;
  grid-template-columns: repeat(6, minmax(0, 1fr));
  gap: 12px;
}

.metric-card {
  min-width: 0;
  min-height: 96px;
  padding: 16px 20px;
  display: grid;
  align-content: center;
  gap: 8px;
  border: 1px solid var(--el-border-color-lighter);
  border-left: 5px solid var(--el-text-color-placeholder);
  border-radius: 10px;
  background: var(--el-bg-color);
}

.metric-card span {
  color: var(--el-text-color-secondary);
  font-size: 14px;
  line-height: 1.2;
}

.metric-card strong {
  color: var(--el-text-color-primary);
  font-size: 30px;
  font-weight: 700;
  line-height: 1;
}

.metric-card.tone-danger { border-left-color: var(--el-color-danger); }
.metric-card.tone-warning { border-left-color: var(--el-color-warning); }
.metric-card.tone-success { border-left-color: var(--el-color-success); }
.metric-card.tone-primary { border-left-color: var(--el-color-primary); }

.event-filter {
  width: 130px;
}

.status-filter {
  width: 110px;
}

.freshness-panel {
  display: flex;
  flex-wrap: wrap;
  gap: 18px;
  padding: 11px 14px;
  color: var(--el-text-color-secondary);
  font-size: 13px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
  background: var(--el-fill-color-lighter);
}

.policy-panel {
  display: grid;
  gap: 12px;
  padding: 14px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
  background: #fbfcfe;
}

.policy-heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
}

.policy-title {
  margin-top: 3px;
  color: var(--el-text-color-primary);
  font-size: 15px;
  font-weight: 650;
}

.policy-hint {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}

.policy-form {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
}

.policy-form .el-select {
  min-width: 180px;
}

.metric-card small {
  margin-left: 3px;
  color: var(--el-text-color-secondary);
  font-size: 14px;
  font-weight: 500;
}

@media (max-width: 1280px) {
  .metric-grid {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }
}

@media (max-width: 900px) {
  .metric-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .event-filter,
  .status-filter {
    width: 100%;
  }

  .policy-heading {
    align-items: flex-start;
    flex-direction: column;
  }

  .policy-form .el-select,
  .policy-form .el-input-number {
    width: 100%;
  }
}

@media (max-width: 560px) {
  .metric-grid {
    grid-template-columns: 1fr;
  }
}
</style>
