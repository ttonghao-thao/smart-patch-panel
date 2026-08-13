<script setup lang="ts">
import { Refresh, Search, TrendCharts, WarningFilled } from '@element-plus/icons-vue';
import { ElMessage } from 'element-plus';
import { computed, onMounted, reactive, ref } from 'vue';
import http from '../api/http';
import { useAuthStore } from '../stores/auth';

const auth = useAuthStore();
const canOperate = computed(() => ['SUPER_ADMIN', 'ADMIN', 'OPERATOR'].includes(String(auth.user?.role || '').toUpperCase()));
const loading = ref(false);
const dashboard = ref<Record<string, any>>({});
const timelineRows = ref<Record<string, any>[]>([]);
const query = reactive({ mac: '' });

async function loadDashboard() {
  const { data } = await http.get('/nms-mac/dashboard');
  dashboard.value = data;
  timelineRows.value = data.recentEvents || [];
}

async function loadTimeline() {
  const { data } = await http.get('/nms-mac/timeline', { params: { mac: query.mac || undefined, limit: 100 } });
  timelineRows.value = data.records || [];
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

function eventTag(type: string) {
  const value = String(type || '').toUpperCase();
  if (['MAC_DRIFT', 'MAC_OVER_LIMIT', 'MAC_CHANGE'].includes(value)) {
    return 'danger';
  }
  if (value === 'MAC_LOST') {
    return 'warning';
  }
  return 'info';
}

onMounted(loadDashboard);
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
        <el-button :icon="Search" @click="loadTimeline">查询</el-button>
        <el-button v-if="canOperate" type="primary" :icon="TrendCharts" @click="analyze">立即分析</el-button>
        <el-button :icon="Refresh" @click="loadDashboard">刷新</el-button>
      </div>
    </div>

    <div class="metric-grid">
      <article class="metric-card">
        <span>活跃 MAC</span>
        <strong>{{ dashboard.activeMacs || 0 }}</strong>
      </article>
      <article class="metric-card danger">
        <span>未关闭事件</span>
        <strong>{{ dashboard.openEvents || 0 }}</strong>
      </article>
      <article class="metric-card danger">
        <span>漂移事件</span>
        <strong>{{ dashboard.driftEvents || 0 }}</strong>
      </article>
      <article class="metric-card warning">
        <span>超限事件</span>
        <strong>{{ dashboard.overLimitEvents || 0 }}</strong>
      </article>
    </div>

    <el-table :data="timelineRows" border stripe table-layout="fixed">
      <el-table-column prop="event_time" label="时间" min-width="160" />
      <el-table-column prop="event_type" label="事件" min-width="130">
        <template #default="{ row }">
          <el-tag :type="eventTag(row.event_type)">
            <el-icon v-if="eventTag(row.event_type) === 'danger'"><WarningFilled /></el-icon>
            {{ row.event_type }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="mac_address" label="MAC" min-width="160" />
      <el-table-column prop="switch_name" label="交换机" min-width="140" />
      <el-table-column prop="if_name" label="端口" min-width="130" />
      <el-table-column prop="message" label="说明" min-width="260" show-overflow-tooltip />
      <el-table-column prop="status" label="状态" width="100" />
    </el-table>
  </section>
</template>

<style scoped>
.mac-monitor {
  display: grid;
  gap: 16px;
}
</style>
