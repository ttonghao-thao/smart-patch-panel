<script setup lang="ts">
import { Connection, Refresh, Search, Setting, Share, Switch } from '@element-plus/icons-vue';
import { ElMessage } from 'element-plus';
import { onMounted, reactive, ref } from 'vue';
import http from '../api/http';

type RelationRow = Record<string, any>;
type Rs485Node = Record<string, any>;

const loading = ref(false);
const overview = ref<Record<string, any>>({});
const relationRows = ref<RelationRow[]>([]);
const relationTotal = ref(0);
const rs485Nodes = ref<Rs485Node[]>([]);
const query = reactive({
  keyword: '',
  status: '',
  current: 1,
  size: 20
});

const statusOptions = [
  { label: '全部', value: '' },
  { label: '正常', value: 'NORMAL' },
  { label: '未绑定', value: 'UNBOUND' },
  { label: '计划中', value: 'PLANNED' },
  { label: '配线架断开', value: 'PANEL_DISCONNECTED' },
  { label: '非法连接', value: 'PANEL_ILLEGAL_CONNECT' },
  { label: '交换机链路断开', value: 'SWITCH_LINK_DOWN' },
  { label: '交换机管理关闭', value: 'SWITCH_ADMIN_DOWN' }
];

async function loadOverview() {
  const { data } = await http.get('/nms-topology/overview');
  overview.value = data;
}

async function loadRelations() {
  const { data } = await http.get('/nms-topology/relation-status', {
    params: {
      current: query.current,
      size: query.size,
      keyword: query.keyword || undefined,
      status: query.status || undefined
    }
  });
  relationRows.value = data.records;
  relationTotal.value = data.total;
}

async function loadRs485() {
  const { data } = await http.get('/nms-topology/rs485-topology');
  rs485Nodes.value = data;
}

async function loadAll() {
  loading.value = true;
  try {
    await Promise.all([loadOverview(), loadRelations(), loadRs485()]);
  } finally {
    loading.value = false;
  }
}

async function sendDiscover() {
  const { data } = await http.post('/mqtt/broadcast/discover');
  const requestId = String(data.requestId || data.msgId || '');
  ElMessage.info(`已发送 DTU 发现广播：${requestId}，正在等待设备注册`);
  await new Promise((resolve) => window.setTimeout(resolve, (Number(data.timeoutSeconds) || 5) * 1000 + 250));
  const { data: discovery } = await http.get(`/mqtt/broadcast/discover/${encodeURIComponent(requestId)}`);
  const responseCount = Number(discovery.responseCount || 0);
  if (responseCount > 0) {
    ElMessage.success(`DTU 发现完成：${responseCount} 台设备已响应`);
  } else {
    ElMessage.warning('DTU 发现已超时：没有设备返回 REGISTER');
  }
}

async function sendConfig() {
  const { data } = await http.post('/mqtt/broadcast/config', {
    customer_id: 'CUST_001',
    config_version: `web-${Date.now()}`,
    items: {
      heartbeat_interval: 60,
      poll_interval_ms: 500,
      mqtt_keepalive: 60
    }
  });
  ElMessage.success(`已发送 DTU 配置广播：${data.msgId}`);
}

async function pollAllSwitches() {
  const { data } = await http.post('/nms-operations/snmp/poll-all');
  ElMessage.success(`SNMP 采集完成：成功 ${data.success}，失败 ${data.failure}`);
  await loadAll();
}

async function evaluateRelations() {
  const { data } = await http.post('/nms-operations/correlation/evaluate-all');
  ElMessage.success(`关联分析完成：更新 ${data.updated} 条`);
  await loadRelations();
  await loadOverview();
}

function tagType(status: string) {
  const value = String(status || '').toUpperCase();
  if (value === 'NORMAL' || value === 'ONLINE' || value === 'CONNECTED') {
    return 'success';
  }
  if (value === 'PLANNED' || value === 'UNKNOWN') {
    return 'warning';
  }
  if (value === 'UNBOUND') {
    return 'info';
  }
  return 'danger';
}

onMounted(loadAll);
</script>

<template>
  <section class="page-block nms-core" v-loading="loading">
    <div class="page-toolbar">
      <div aria-hidden="true"></div>
      <div class="toolbar-actions">
        <el-button :icon="Share" @click="sendDiscover">DTU 发现</el-button>
        <el-button :icon="Setting" @click="sendConfig">广播配置</el-button>
        <el-button :icon="Switch" @click="pollAllSwitches">SNMP 采集</el-button>
        <el-button :icon="Connection" @click="evaluateRelations">关联分析</el-button>
        <el-button type="primary" :icon="Refresh" @click="loadAll">刷新</el-button>
      </div>
    </div>

    <div class="metric-grid">
      <article class="metric-card">
        <el-icon><Connection /></el-icon>
        <span>端口关联</span>
        <strong>{{ overview.relations || 0 }}</strong>
      </article>
      <article class="metric-card">
        <el-icon><Switch /></el-icon>
        <span>交换机 / 端口</span>
        <strong>{{ overview.switches || 0 }} / {{ overview.switchPorts || 0 }}</strong>
      </article>
      <article class="metric-card">
        <el-icon><Connection /></el-icon>
        <span>配线架 / 端口</span>
        <strong>{{ overview.patchPanels || 0 }} / {{ overview.patchPanelPorts || 0 }}</strong>
      </article>
      <article class="metric-card danger">
        <el-icon><Search /></el-icon>
        <span>异常关联</span>
        <strong>{{ overview.abnormalRelations || 0 }}</strong>
      </article>
    </div>

    <el-tabs class="nms-tabs">
      <el-tab-pane label="端口关联状态">
        <div class="inline-toolbar">
          <el-input v-model="query.keyword" placeholder="搜索信息点、线架、交换机、跳线 UID" clearable @keyup.enter="loadRelations">
            <template #prefix>
              <el-icon><Search /></el-icon>
            </template>
          </el-input>
          <el-select v-model="query.status" placeholder="状态" clearable>
            <el-option v-for="item in statusOptions" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
          <el-button type="primary" :icon="Search" @click="loadRelations">查询</el-button>
        </div>
        <el-table :data="relationRows" border stripe table-layout="fixed">
          <el-table-column prop="relation_code" label="关联编码" min-width="130" />
          <el-table-column prop="info_point_code" label="信息点" min-width="130" />
          <el-table-column prop="panel_code" label="配线架" min-width="130" />
          <el-table-column prop="patch_port_no" label="配线架端口" width="110" />
          <el-table-column prop="switch_name" label="交换机" min-width="140" />
          <el-table-column prop="if_name" label="交换机端口" min-width="120" />
          <el-table-column prop="actual_jumper_uid" label="实际跳线" min-width="140" />
          <el-table-column prop="expected_jumper_uid" label="期望跳线" min-width="140" />
          <el-table-column prop="computed_status" label="状态" width="150">
            <template #default="{ row }">
              <el-tag :type="tagType(row.computed_status)" effect="light">{{ row.computed_status }}</el-tag>
            </template>
          </el-table-column>
        </el-table>
        <div class="pagination-row">
          <el-pagination
            v-model:current-page="query.current"
            v-model:page-size="query.size"
            :page-sizes="[20, 50, 100]"
            layout="total, sizes, prev, pager, next"
            :total="relationTotal"
            @current-change="loadRelations"
            @size-change="loadRelations"
          />
        </div>
      </el-tab-pane>

      <el-tab-pane label="DTU RS-485 链路">
        <el-table :data="rs485Nodes" border stripe table-layout="fixed">
          <el-table-column prop="dtu_code" label="DTU 编码" min-width="130" />
          <el-table-column prop="dtu_name" label="DTU 名称" min-width="130" />
          <el-table-column prop="bus_no" label="总线" width="90" />
          <el-table-column prop="chain_position" label="顺序" width="90" />
          <el-table-column prop="panel_id" label="线架 ID" min-width="130" />
          <el-table-column prop="panel_name" label="线架名称" min-width="140" />
          <el-table-column prop="modbus_address" label="RS-485 地址" width="120" />
          <el-table-column prop="rack_name" label="机柜" min-width="120" />
          <el-table-column prop="u_position" label="U 位" width="90" />
          <el-table-column prop="online" label="在线" width="100">
            <template #default="{ row }">
              <el-tag :type="row.online ? 'success' : 'danger'" effect="light">{{ row.online ? '在线' : '离线' }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="status" label="状态" width="120" />
        </el-table>
      </el-tab-pane>
    </el-tabs>
  </section>
</template>

<style scoped>
.nms-core {
  display: grid;
  gap: 16px;
}

.metric-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
}

.metric-card {
  display: grid;
  grid-template-columns: 40px 1fr;
  gap: 4px 12px;
  align-items: center;
  padding: 16px;
  border: 1px solid var(--el-border-color-light);
  border-radius: 8px;
  background: var(--el-bg-color);
}

.metric-card .el-icon {
  grid-row: span 2;
  width: 40px;
  height: 40px;
  border-radius: 8px;
  color: var(--el-color-primary);
  background: var(--el-color-primary-light-9);
}

.metric-card span {
  color: var(--el-text-color-secondary);
  font-size: 13px;
}

.metric-card strong {
  font-size: 24px;
}

.metric-card.danger .el-icon {
  color: var(--el-color-danger);
  background: var(--el-color-danger-light-9);
}

.inline-toolbar {
  display: grid;
  grid-template-columns: minmax(220px, 420px) 180px auto;
  gap: 10px;
  margin-bottom: 12px;
}

@media (max-width: 960px) {
  .metric-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .inline-toolbar {
    grid-template-columns: 1fr;
  }
}
</style>
