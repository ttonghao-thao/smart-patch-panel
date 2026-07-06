<script setup lang="ts">
import { Refresh, WarningFilled } from '@element-plus/icons-vue';
import { computed, onMounted, ref } from 'vue';
import http from '../api/http';

const loading = ref(false);
const overview = ref<Record<string, any>>({});
const components = ref<Record<string, any>[]>([]);
const schedulerRuns = ref<Record<string, any>[]>([]);

const healthRatio = computed(() => {
  const total = Number(overview.value.total || 0);
  if (!total) {
    return 0;
  }
  return Math.round((Number(overview.value.healthy || 0) / total) * 100);
});

async function loadHealth() {
  loading.value = true;
  try {
    const [overviewResponse, componentResponse, schedulerResponse] = await Promise.all([
      http.get('/nms-health/overview'),
      http.get('/nms-health/components'),
      http.get('/nms-health/scheduler-runs', { params: { limit: 30 } })
    ]);
    overview.value = overviewResponse.data;
    components.value = componentResponse.data;
    schedulerRuns.value = schedulerResponse.data;
  } finally {
    loading.value = false;
  }
}

function statusTag(status: string) {
  const value = String(status || '').toUpperCase();
  if (value === 'HEALTHY' || value === 'SUCCESS') {
    return 'success';
  }
  if (value === 'DEGRADED' || value === 'FAILED' || value === 'PARTIAL_FAILED') {
    return 'danger';
  }
  return 'warning';
}

onMounted(loadHealth);
</script>

<template>
  <section class="page-block nms-health" v-loading="loading">
    <div class="page-toolbar">
      <div>
        <h2>运维健康</h2>
        <p>监控 MQTT、SNMP、关联分析、MAC 分析、VCT 和调度任务运行状态</p>
      </div>
      <div class="toolbar-actions">
        <el-button type="primary" :icon="Refresh" @click="loadHealth">刷新</el-button>
      </div>
    </div>

    <div class="metric-grid">
      <article class="metric-card">
        <span>健康率</span>
        <strong>{{ healthRatio }}%</strong>
      </article>
      <article class="metric-card">
        <span>健康组件</span>
        <strong>{{ overview.healthy || 0 }}</strong>
      </article>
      <article class="metric-card danger">
        <span>异常组件</span>
        <strong>{{ overview.degraded || 0 }}</strong>
      </article>
      <article class="metric-card warning">
        <span>未知组件</span>
        <strong>{{ overview.unknown || 0 }}</strong>
      </article>
    </div>

    <el-row :gutter="16">
      <el-col :span="14">
        <section class="plain-panel">
          <div class="panel-heading">
            <h3>服务组件</h3>
          </div>
          <el-table :data="components" border stripe table-layout="fixed">
            <el-table-column prop="display_name" label="组件" min-width="150" />
            <el-table-column prop="component" label="编码" min-width="150" />
            <el-table-column prop="enabled" label="启用" width="80">
              <template #default="{ row }">
                <el-tag :type="row.enabled ? 'success' : 'info'">{{ row.enabled ? '是' : '否' }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="status" label="状态" width="110">
              <template #default="{ row }">
                <el-tag :type="statusTag(row.status)">{{ row.status }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="last_success_at" label="最后成功" min-width="160" />
            <el-table-column prop="last_failure_at" label="最后失败" min-width="160" />
            <el-table-column prop="last_error" label="最近错误" min-width="180">
              <template #default="{ row }">
                <span class="table-muted">{{ row.last_error || '-' }}</span>
              </template>
            </el-table-column>
          </el-table>
        </section>
      </el-col>
      <el-col :span="10">
        <section class="plain-panel">
          <div class="panel-heading">
            <h3>调度记录</h3>
          </div>
          <el-timeline>
            <el-timeline-item
              v-for="run in schedulerRuns"
              :key="run.id"
              :type="statusTag(run.status)"
              :timestamp="run.started_at"
            >
              <div class="run-item">
                <strong>{{ run.job_name }}</strong>
                <el-tag size="small" :type="statusTag(run.status)">{{ run.status }}</el-tag>
              </div>
              <p v-if="run.error_message" class="run-error">
                <el-icon><WarningFilled /></el-icon>
                {{ run.error_message }}
              </p>
              <p class="table-muted">耗时 {{ run.duration_ms || 0 }} ms</p>
            </el-timeline-item>
          </el-timeline>
          <el-empty v-if="!schedulerRuns.length" description="暂无调度记录" />
        </section>
      </el-col>
    </el-row>
  </section>
</template>

<style scoped>
.nms-health {
  display: grid;
  gap: 16px;
}

.plain-panel {
  display: grid;
  gap: 12px;
}

.panel-heading h3 {
  margin: 0;
  font-size: 16px;
}

.table-muted {
  color: var(--el-text-color-secondary);
}

.run-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.run-error {
  display: flex;
  align-items: center;
  gap: 6px;
  margin: 6px 0;
  color: var(--el-color-danger);
}
</style>
