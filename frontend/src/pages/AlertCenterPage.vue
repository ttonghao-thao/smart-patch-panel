<script setup lang="ts">
import { Bell, Download } from '@element-plus/icons-vue';
import { ElMessage } from 'element-plus';
import { computed, onMounted, onUnmounted, ref } from 'vue';
import { useRouter } from 'vue-router';
import http, { downloadBlob, listResource } from '../api/http';

const alerts = ref<Record<string, any>[]>([]);
const selectedAlert = ref<Record<string, any>>();
const alertActions = ref<Record<string, any>[]>([]);
const detailVisible = ref(false);
const loading = ref(false);
const converting = ref(false);
const router = useRouter();
let socket: WebSocket | undefined;

const alertStats = computed(() => {
  const records = alerts.value;
  return {
    unhandled: records.filter((item) => item.status === 'unhandled').length,
    active: records.filter((item) => ['ACTIVE', 'ACKED', 'PROCESSING'].includes(String(item.lifecycle_status || 'ACTIVE'))).length,
    critical: records.filter((item) => item.severity === 'critical').length,
    warning: records.filter((item) => item.severity === 'warning').length,
    closed: records.filter((item) => ['RECOVERED', 'IGNORED', 'CLOSED'].includes(String(item.lifecycle_status))).length
  };
});

async function loadAlerts() {
  loading.value = true;
  try {
    const data = await listResource<Record<string, any>>('/phase2/alerts', 1, 50);
    alerts.value = data.records;
  } finally {
    loading.value = false;
  }
}

async function transition(id: number, action: 'ack' | 'ignore' | 'resolve') {
  await http.post(`/alerts/${id}/${action}`);
  await loadAlerts();
}

async function lifecycle(id: number, action: 'ack' | 'process' | 'recover' | 'ignore' | 'close') {
  await http.post(`/alerts/${id}/${action}`);
  await loadAlerts();
  if (selectedAlert.value?.id === id) {
    await openDetail(id);
  }
}

async function openDetail(id: number) {
  const [detailResponse, actionsResponse] = await Promise.all([
    http.get(`/alerts/${id}/detail`),
    http.get(`/alerts/${id}/actions`)
  ]);
  selectedAlert.value = detailResponse.data;
  alertActions.value = actionsResponse.data.records;
  detailVisible.value = true;
}

async function convertToWorkOrder() {
  if (!selectedAlert.value?.id || converting.value) return;
  converting.value = true;
  try {
    const { data } = await http.post(`/alerts/${selectedAlert.value.id}/to-work-order`);
    ElMessage.success(`工单 ${data.order_no} 已关联告警`);
    await openDetail(selectedAlert.value.id);
    await loadAlerts();
  } finally { converting.value = false; }
}

async function locatePort() {
  const portId = Number(selectedAlert.value?.location?.portId);
  const deviceId = Number(selectedAlert.value?.location?.deviceId);
  if (!portId || !deviceId) return;
  detailVisible.value = false;
  await router.push({ path: '/ports', query: { deviceId: String(deviceId), portId: String(portId) } });
}

async function locateWithLed() {
  await locatePort();
  ElMessage.info('已打开对应端口；请在端口详情的“LED 定位”中下发，系统会校验当前 DTU 与配线架在线状态。');
}

function lifecycleTag(row: Record<string, any>) {
  const status = String(row.lifecycle_status || 'ACTIVE');
  if (status === 'RECOVERED' || status === 'CLOSED') {
    return 'success';
  }
  if (status === 'IGNORED') {
    return 'info';
  }
  if (status === 'ACKED' || status === 'PROCESSING') {
    return 'warning';
  }
  return 'danger';
}

onMounted(() => {
  loadAlerts();
  const protocol = window.location.protocol === 'https:' ? 'wss' : 'ws';
  socket = new WebSocket(`${protocol}://${window.location.host}/ws/alerts`);
  socket.onmessage = (event) => {
    const payload = JSON.parse(event.data);
    ElMessage.warning(payload.title || '收到新告警');
    loadAlerts();
  };
});

onUnmounted(() => socket?.close());
</script>

<template>
  <section class="page-block">
    <div class="page-toolbar">
      <div aria-hidden="true"></div>
      <div class="toolbar-actions">
        <el-button :icon="Bell" @click="loadAlerts">刷新</el-button>
        <el-button :icon="Download" @click="downloadBlob('/alerts/export', 'alerts-export.csv')">导出</el-button>
      </div>
    </div>
    <div class="alert-summary-grid">
      <div class="summary-tile danger"><span>活跃</span><strong>{{ alertStats.active }}</strong></div>
      <div class="summary-tile critical"><span>严重</span><strong>{{ alertStats.critical }}</strong></div>
      <div class="summary-tile warning"><span>警告</span><strong>{{ alertStats.warning }}</strong></div>
      <div class="summary-tile success"><span>已闭环</span><strong>{{ alertStats.closed }}</strong></div>
    </div>
    <el-table v-loading="loading" :data="alerts" border stripe>
      <el-table-column prop="alert_no" label="编号" />
      <el-table-column prop="alert_type" label="类型" />
      <el-table-column prop="severity" label="级别" />
      <el-table-column prop="title" label="标题" />
      <el-table-column prop="lifecycle_status" label="闭环状态">
        <template #default="{ row }">
          <el-tag :type="lifecycleTag(row)">{{ row.lifecycle_status || 'ACTIVE' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="occurrence_count" label="次数" width="80" />
      <el-table-column prop="last_seen_at" label="最后出现" min-width="160" />
      <el-table-column label="操作" width="360">
        <template #default="{ row }">
          <el-button size="small" @click="openDetail(row.id)">详情</el-button>
          <el-button size="small" @click="lifecycle(row.id, 'ack')">确认</el-button>
          <el-button size="small" type="warning" @click="lifecycle(row.id, 'process')">处理</el-button>
          <el-button size="small" type="success" @click="lifecycle(row.id, 'recover')">恢复</el-button>
          <el-button size="small" type="info" @click="lifecycle(row.id, 'ignore')">忽略</el-button>
          <el-button size="small" type="primary" @click="lifecycle(row.id, 'close')">关闭</el-button>
        </template>
      </el-table-column>
      <template #empty>
        <el-empty description="暂无告警" />
      </template>
    </el-table>

    <el-drawer v-model="detailVisible" title="告警详情" size="520px">
      <template v-if="selectedAlert">
        <el-descriptions :column="1" border>
          <el-descriptions-item label="编号">{{ selectedAlert.alert_no }}</el-descriptions-item>
          <el-descriptions-item label="类型">{{ selectedAlert.alert_type }}</el-descriptions-item>
          <el-descriptions-item label="级别">{{ selectedAlert.severity }}</el-descriptions-item>
          <el-descriptions-item label="状态">{{ selectedAlert.lifecycle_status || 'ACTIVE' }}</el-descriptions-item>
          <el-descriptions-item label="定位">{{ selectedAlert.location_summary || '-' }}</el-descriptions-item>
          <el-descriptions-item label="标题">{{ selectedAlert.title }}</el-descriptions-item>
          <el-descriptions-item label="内容">{{ selectedAlert.content }}</el-descriptions-item>
          <el-descriptions-item label="期望 / 实际 UID">{{ selectedAlert.last_payload?.expected_jumper_uid || '—' }} / {{ selectedAlert.last_payload?.actual_jumper_uid || '—' }}</el-descriptions-item>
        </el-descriptions>
        <div v-if="selectedAlert.location" class="drawer-actions"><el-button @click="locatePort">定位到端口</el-button><el-button type="primary" @click="locateWithLed">前往 LED 定位</el-button><el-button type="success" :loading="converting" @click="convertToWorkOrder">一键转工单</el-button></div>
        <section v-if="selectedAlert.workOrders?.length" class="detail-section"><h3>关联工单</h3><el-table :data="selectedAlert.workOrders" size="small"><el-table-column prop="order_no" label="工单编号" /><el-table-column prop="status" label="进度" /><el-table-column prop="assignee" label="处理人" /><el-table-column prop="close_result" label="恢复/关闭结果" /></el-table></section>
        <section v-if="selectedAlert.relatedEvents?.length" class="detail-section"><h3>关联 EVENT 时间线</h3><el-table :data="selectedAlert.relatedEvents" size="small"><el-table-column prop="event_type" label="事件" /><el-table-column prop="event_id" label="event_id" /><el-table-column prop="jumper_uid" label="jumper_uid" /><el-table-column prop="payload_timestamp" label="源时间" /></el-table></section>
        <section v-if="selectedAlert.ruleHits?.length" class="detail-section"><h3>平台规则证据</h3><el-timeline><el-timeline-item v-for="hit in selectedAlert.ruleHits" :key="`${hit.rule_code}-${hit.created_at}`" :timestamp="hit.created_at"><strong>{{ hit.rule_code }}</strong><p>窗口：{{ hit.window_started_at || '—' }} ～ {{ hit.window_ended_at || '—' }}</p><p>原因：{{ JSON.stringify(hit.evidence || {}) }}</p></el-timeline-item></el-timeline></section>
        <h3 class="drawer-subtitle">处理记录</h3>
        <el-timeline>
          <el-timeline-item v-for="item in alertActions" :key="`${item.action}-${item.created_at}`" :timestamp="item.created_at">
            <strong>{{ item.action }}</strong>
            <p>{{ item.operator_name || '-' }}：{{ item.message || '-' }}</p>
          </el-timeline-item>
        </el-timeline>
        <el-empty v-if="!alertActions.length" description="暂无处理记录" />
      </template>
    </el-drawer>
  </section>
</template>

<style scoped>
.drawer-subtitle {
  margin: 18px 0 12px;
  font-size: 15px;
}
.drawer-actions{display:flex;gap:8px;flex-wrap:wrap;margin-top:14px}.detail-section{margin-top:18px}.detail-section h3{font-size:15px}
</style>
