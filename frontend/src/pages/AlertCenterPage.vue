<script setup lang="ts">
import MenuLink from '../components/MenuLink.vue';
import { useAuthStore } from '../stores/auth';
import LinkHealth from '../components/operations/LinkHealth.vue';
import { formatDateTime, rs485Label } from '../utils/opsMonitor';
import { Bell, Download } from '@element-plus/icons-vue';
import { readApiErrorMessage } from '../utils/apiError';
import { ElMessage, ElMessageBox } from 'element-plus';
import { computed, onMounted, onUnmounted, ref, watch } from 'vue';
import { useRoute } from 'vue-router';
import http, { downloadBlob, listResource } from '../api/http';
import { openAuthenticatedWebSocket } from '../utils/realtime';

const auth = useAuthStore();

const alerts = ref<Record<string, any>[]>([]);
const selectedAlert = ref<Record<string, any>>();
const evidence = computed(() => {
  const payload = selectedAlert.value?.last_payload;
  const value = payload?.value ?? payload;
  try { return typeof value === 'string' ? JSON.parse(value) : value; } catch { return null; }
});
const firstHop = computed(() => evidence.value?.firstHop);
const boundary = computed(() => evidence.value?.cascadeBoundary);
const alertActions = ref<Record<string, any>[]>([]);
const alertTimeline = ref<Record<string, any>[]>([]);
const detailVisible = ref(false);
const loading = ref(false);
const route = useRoute();
const activeOnly = computed(() => route.query.active === '1');
const currentPage = ref(1);
const activeTotal = ref(0);
const pageSize = 50;
let socket: WebSocket | undefined;
let disposed = false;
let listRequest = 0;
let detailRequest = 0;

const alertStats = computed(() => {
  const records = alerts.value;
  return {
    unhandled: records.filter((item) => item.status === 'unhandled').length,
    active: activeOnly.value ? activeTotal.value : records.filter((item) => ['ACTIVE', 'ACKED', 'PROCESSING'].includes(String(item.lifecycle_status || 'ACTIVE'))).length,
    critical: records.filter((item) => item.severity === 'critical').length,
    warning: records.filter((item) => item.severity === 'warning').length,
    closed: records.filter((item) => ['RECOVERED', 'IGNORED', 'CLOSED'].includes(String(item.lifecycle_status))).length
  };
});

async function loadAlerts() {
  const request = ++listRequest;
  loading.value = true;
  try {
    const data = activeOnly.value
      ? (await http.get('/alerts', { params: { active: true, current: currentPage.value, size: pageSize } })).data
      : await listResource<Record<string, any>>('/phase2/alerts', 1, pageSize);
    if (disposed || request !== listRequest) return;
    alerts.value = data.records;
    activeTotal.value = data.total;
    const lastPage = Math.max(1, Math.ceil(activeTotal.value / pageSize));
    if (activeOnly.value && currentPage.value > lastPage && !data.records.length) {
      currentPage.value = lastPage;
      void loadAlerts();
    }
  } catch {
    if (!disposed && request === listRequest) ElMessage.error('告警列表加载失败');
  } finally {
    if (request === listRequest) loading.value = false;
  }
}

const actionLabels = { ack: '确认', process: '处理', recover: '恢复', ignore: '忽略', close: '关闭', convert: '转工单' };
const submitting = ref(false);

async function lifecycle(row: Record<string, any>, action: keyof typeof actionLabels) {
  if (submitting.value) return;
  const label = actionLabels[action];
  const confirmed = await ElMessageBox.confirm(
    [row.alert_no || '#' + row.id, row.title, row.location_summary].filter(Boolean).join(' · '),
    '告警' + label, { confirmButtonText: label, cancelButtonText: '取消', type: 'warning' }
  ).then(() => true, () => false);
  if (!confirmed || disposed) return;
  submitting.value = true;
  try {
    const converting = action === 'convert';
    const { data } = await http.post(`/alerts/${row.id}/${converting ? 'to-work-order' : action}`);
    ElMessage.success(converting ? '已关联工单 ' + data.order_no : '告警' + label + '成功');
    await loadAlerts();
    if (converting || (detailVisible.value && selectedAlert.value?.id === row.id)) await openDetail(row.id);
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, '告警' + label + '失败'));
  } finally {
    submitting.value = false;
  }
}

async function openDetail(id: number) {
  const request = ++detailRequest;
  try {
    const [detailResponse, actionsResponse, timelineResponse] = await Promise.all([
      http.get(`/alerts/${id}/detail`),
      http.get(`/alerts/${id}/actions`),
      http.get(`/alerts/${id}/timeline`)
    ]);
    if (disposed || request !== detailRequest) return;
    selectedAlert.value = detailResponse.data;
    alertActions.value = actionsResponse.data.records;
    alertTimeline.value = timelineResponse.data.records;
    detailVisible.value = true;
  } catch {
    if (!disposed && request === detailRequest) ElMessage.error('告警详情加载失败');
  }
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

watch(activeOnly, () => {
  currentPage.value = 1;
  void loadAlerts();
});
watch(() => route.query.alertId, (value) => {
  if (typeof value !== 'string' || !/^\d+$/.test(value)) {
    detailRequest += 1;
    detailVisible.value = false;
    return;
  }
  const id = Number(value);
  if (id > 0 && Number.isSafeInteger(id)) void openDetail(id);
}, { immediate: true });

onMounted(async () => {
  loadAlerts();
  try {
    const connected = await openAuthenticatedWebSocket('/ws/alerts');
    if (disposed) {
      connected.close();
      return;
    }
    socket = connected;
    socket.onmessage = (event) => {
      const payload = JSON.parse(event.data);
      ElMessage.warning(payload.title || '收到新告警');
      loadAlerts();
    };
  } catch {
    socket = undefined;
  }
});

onUnmounted(() => {
  disposed = true;
  socket?.close();
});
</script>

<template>
  <section class="page-block">
    <div class="page-toolbar">
      <MenuLink v-if="activeOnly" to="/phase2/alerts">查看所有状态</MenuLink>
      <div v-else aria-hidden="true"></div>
      <div class="toolbar-actions">
        <el-button :icon="Bell" @click="loadAlerts">刷新</el-button>
        <el-button v-if="auth.canWrite" :icon="Download" @click="downloadBlob('/alerts/export', 'alerts-export.csv')">导出</el-button>
      </div>
    </div>
    <div class="alert-summary-grid">
      <div class="summary-tile danger"><span>活跃</span><strong>{{ alertStats.active }}</strong></div>
      <div class="summary-tile critical"><span>{{ activeOnly ? '本页严重' : '严重' }}</span><strong>{{ alertStats.critical }}</strong></div>
      <div class="summary-tile warning"><span>{{ activeOnly ? '本页警告' : '警告' }}</span><strong>{{ alertStats.warning }}</strong></div>
      <div v-if="!activeOnly" class="summary-tile success"><span>已闭环</span><strong>{{ alertStats.closed }}</strong></div>
    </div>
    <el-table v-loading="loading" :data="alerts" border stripe>
      <el-table-column prop="alert_no" label="编号" min-width="158" show-overflow-tooltip />
      <el-table-column prop="alert_type" label="类型" min-width="140" show-overflow-tooltip />
      <el-table-column prop="severity" label="级别" width="112" align="center" show-overflow-tooltip />
      <el-table-column prop="title" label="标题" min-width="210" show-overflow-tooltip />
      <el-table-column prop="lifecycle_status" label="闭环状态" width="142" align="center">
        <template #default="{ row }">
          <el-tag :type="lifecycleTag(row)">{{ row.lifecycle_status || 'ACTIVE' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="occurrence_count" label="次数" width="72" align="center" />
      <el-table-column prop="last_seen_at" label="最后出现" width="180" show-overflow-tooltip />
      <el-table-column label="操作" align="center" fixed="right" :width="auth.canWrite ? 216 : 84">
        <template #default="{ row }">
          <el-button size="small" @click="openDetail(row.id)">详情</el-button>
          <template v-if="auth.canWrite && !['IGNORED', 'CLOSED'].includes(row.lifecycle_status)">
            <el-button size="small" type="primary" :disabled="submitting" @click="lifecycle(row, 'convert')">转工单</el-button>
            <el-button v-if="row.lifecycle_status === 'RECOVERED'" size="small" :disabled="submitting" @click="lifecycle(row, 'close')">关闭</el-button>
            <el-dropdown v-else trigger="click" style="margin-left: 10px; vertical-align: middle">
              <el-button size="small" :disabled="submitting">更多</el-button>
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item v-if="!row.lifecycle_status || row.lifecycle_status === 'ACTIVE'" @click="lifecycle(row, 'ack')">确认</el-dropdown-item>
                  <el-dropdown-item v-if="row.lifecycle_status !== 'PROCESSING'" @click="lifecycle(row, 'process')">处理</el-dropdown-item>
                  <el-dropdown-item v-if="row.source_type !== 'PLANNED_LINK'" @click="lifecycle(row, 'recover')">恢复</el-dropdown-item>
                  <el-dropdown-item v-else disabled>自动验证恢复</el-dropdown-item>
                  <el-dropdown-item @click="lifecycle(row, 'ignore')">忽略</el-dropdown-item>
                  <el-dropdown-item @click="lifecycle(row, 'close')">关闭</el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
          </template>
        </template>
      </el-table-column>
      <template #empty>
        <el-empty description="暂无告警" />
      </template>
    </el-table>
    <el-pagination v-if="activeOnly && activeTotal > pageSize" v-model:current-page="currentPage"
      :page-size="pageSize" :total="activeTotal" layout="total, prev, pager, next" @current-change="loadAlerts" />

    <el-drawer destroy-on-close v-model="detailVisible" title="告警详情" :size="boundary || firstHop ? 'min(880px, 96vw)' : 'min(520px, 100vw)'">
      <template v-if="selectedAlert">
        <h3>{{ selectedAlert.title }}</h3>
        <p>{{ selectedAlert.severity }} · <el-tag :type="lifecycleTag(selectedAlert)">{{ selectedAlert.lifecycle_status || 'ACTIVE' }}</el-tag> · {{ selectedAlert.alert_no }}</p>
        <p>{{ selectedAlert.location_summary || selectedAlert.source_type || '位置未确认' }} · {{ selectedAlert.alert_type }}</p>
        <p>首次异常 {{ formatDateTime(selectedAlert.first_seen_at) }} · 最近发生 {{ formatDateTime(selectedAlert.last_seen_at) }}</p>
        <p v-if="boundary"><template v-if="boundary.lastOnline != null">最后正常 位置 {{ boundary.lastOnline }} → </template>首个异常 位置 {{ boundary.firstAffected }} · 影响至位置 {{ boundary.end }}</p>
        <el-descriptions v-if="firstHop || selectedAlert.content" :column="1" border>
          <el-descriptions-item v-if="firstHop" label="告警时 RS-485">
            {{ firstHop.status === 'unknown' ? '未知或已过期' : rs485Label(firstHop.status) }}
          </el-descriptions-item>
          <el-descriptions-item v-if="firstHop" label="排查范围">{{ firstHop.scope }}</el-descriptions-item>
          <el-descriptions-item v-else label="内容">{{ selectedAlert.content }}</el-descriptions-item>
        </el-descriptions>
        <section v-if="firstHop" class="first-hop" aria-label="首段排查建议">
          <strong>{{ firstHop.summary }}。具体故障原因需现场确认。</strong>
          <ol><li v-for="step in firstHop.steps" :key="step">{{ step }}</li></ol>
        </section>
        <p v-if="evidence?.switch_id && evidence.device_port_id">
          {{evidence.location || "物理链路未确认"}} ·
          <MenuLink :to="{path:'/nms/switch-ops',query:{switchId:evidence.switch_id,devicePortId:evidence.device_port_id}}">查看端口</MenuLink> ·
          <MenuLink :to="{path:'/nms/vct',query:{switchId:evidence.switch_id,devicePortId:evidence.device_port_id,alertId:selectedAlert?.id}}">进入 VCT 检测</MenuLink>
        </p>
        <p v-if="evidence?.jumper_event">同期跳线事件 {{ evidence.jumper_event }} · {{ formatDateTime(evidence.jumper_event_at) }}，请核实关联</p>
        <p v-if="evidence?.panel_observed_at">配线架观测 {{ evidence.panel_status }} · {{ formatDateTime(evidence.panel_observed_at) }}</p>
        <p v-if="evidence?.neighbor">LLDP 桥接邻居 {{evidence.neighbor}} · {{ evidence.unregistered ? '未匹配登记名称' : '已匹配登记名称' }}</p>
        <section v-for="bus in evidence?.ports || []" :key="bus.port">
          <h3>{{ bus.code || bus.name }} · {{ bus.port ? 'PORT-' + bus.port : '未分配管理口' }}</h3>
          <p>{{ bus.location }}</p>
          <el-table :data="bus.panels" max-height="260">
            <el-table-column label="事发机柜" min-width="120"><template #default="{row}">{{ row.panel_rack || '无位置记录' }} {{ row.start_u ? 'U'+row.start_u : '' }}</template></el-table-column>
            <el-table-column v-if="boundary" label="故障定位" width="128">
              <template #default="{row}">
                <el-tag v-if="row.position === boundary.firstAffected" type="danger">首个异常</el-tag>
                <el-tag v-else-if="row.position === boundary.lastOnline" type="success">最后正常</el-tag>
                <el-tag v-else-if="row.position > boundary.firstAffected && row.position <= boundary.end" type="warning">下游受影响</el-tag>
                <span v-else>—</span>
              </template>
            </el-table-column>
            <el-table-column label="关联设备" min-width="150">
              <template #default="{row}">{{ row.panel_id ?? '—' }}</template>
            </el-table-column>
            <el-table-column label="级联位置" align="center" width="90"><template #default="{row}">{{ row.position ?? '—' }}</template></el-table-column>
            <el-table-column label="通信地址" align="center" width="90"><template #default="{row}">{{ row.address ?? '—' }}</template></el-table-column>
            <el-table-column label="通信状态" min-width="112"><template #default="{row}">
              {{ ({ONLINE:'在线',OFFLINE:'离线',UNKNOWN:'未知',UNREACHABLE:'上级不可达'} as Record<string,string>)[row.communication] }}
              <small v-if="row.register_missing"> · 注册缺报</small>
              <small v-else-if="row.runtime_missing"> · 运行缺报</small>
            </template></el-table-column>
            <el-table-column label="最后成功心跳" min-width="150"><template #default="{row}">{{row.last_success_at ? formatDateTime(row.last_success_at) : '暂无心跳记录'}}</template></el-table-column>
          </el-table>
        </section>
        <details v-if="!boundary && !firstHop" class="detail-fold">
          <summary>链路诊断与事发快照</summary>
          <LinkHealth v-if="detailVisible" :filter="{alertId:Number(selectedAlert.id)}" />
        </details>
        <details class="detail-fold"><summary>处理记录 · {{ alertActions.length }}</summary>
        <el-timeline>
          <el-timeline-item v-for="item in alertActions" :key="`${item.action}-${item.created_at}`" :timestamp="item.created_at">
            <strong>{{ item.action }}</strong>
            <p>{{ item.operator_name || '-' }}：{{ item.message || '-' }}</p>
          </el-timeline-item>
        </el-timeline>
        <el-empty v-if="!alertActions.length" description="暂无处理记录" />
        </details>
        <details class="detail-fold"><summary>事件与证据时间线 · {{ alertTimeline.length }}</summary>
        <el-timeline>
          <el-timeline-item v-for="item in alertTimeline" :key="`${item.event_type}-${item.event_at}-${item.id}`" :timestamp="item.event_at">
            <strong>{{ item.event_type }}</strong>
            <p>{{ item.summary }}</p>
          </el-timeline-item>
        </el-timeline>
        <el-empty v-if="!alertTimeline.length" description="暂无平台时间线记录" />
        </details>
      </template>
    </el-drawer>
  </section>
</template>

<style scoped>
.first-hop {
  margin-top: 16px;
  padding: 12px 16px;
  border-left: 3px solid var(--el-color-danger);
  background: var(--el-color-danger-light-9);
  line-height: 1.7;
}
.first-hop ol { margin: 6px 0 0; padding-left: 1.4em; }
.drawer-subtitle {
  margin: 18px 0 12px;
  font-size: 15px;
}
</style>
