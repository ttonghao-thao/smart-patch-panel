<script setup lang="ts">
import { Search } from '@element-plus/icons-vue';
import { ElMessage } from 'element-plus';
import { computed, onMounted, onUnmounted, reactive, ref } from 'vue';
import http from '../api/http';
import { useAuthStore } from '../stores/auth';

interface ScanJob {
  id: number;
  start_ip: string;
  end_ip: string;
  status: string;
  total_count: number;
  success_count: number;
  failure_count: number;
  result_count: number;
  operator_name?: string;
  error_message?: string;
  started_at?: string;
  finished_at?: string;
  created_at: string;
}

interface ScanResult {
  id: number;
  device_id?: string;
  switch_name?: string;
  ip_address: string;
  resolved_port_name?: string;
  if_index?: number;
  mac_address: string;
  vlan?: string;
  snmp_version?: string;
  snapshot_time: string;
}

const auth = useAuthStore();
const form = reactive({ startIp: '', endIp: '' });
const jobs = ref<ScanJob[]>([]);
const results = ref<ScanResult[]>([]);
const selectedJob = ref<ScanJob>();
const loading = ref(false);
const jobsLoading = ref(false);
const resultsLoading = ref(false);
const jobPage = reactive({ current: 1, size: 20, total: 0 });
const resultPage = reactive({ current: 1, size: 100, total: 0 });
let pollingTimer: number | undefined;

const canScan = computed(() => ['SUPER_ADMIN', 'ADMIN', 'OPERATOR'].includes(String(auth.user?.role || '').toUpperCase()));
const isRunning = (job?: ScanJob) => ['PENDING', 'RUNNING'].includes(String(job?.status || '').toUpperCase());

function statusType(status: string) {
  const normalized = String(status || '').toUpperCase();
  if (normalized === 'SUCCESS') return 'success';
  if (normalized === 'FAILED') return 'danger';
  if (normalized === 'PARTIAL_FAILED') return 'warning';
  return 'info';
}

async function loadJobs() {
  jobsLoading.value = true;
  try {
    const { data } = await http.get('/scan-jobs', { params: { current: jobPage.current, size: jobPage.size } });
    jobs.value = data.records || [];
    jobPage.total = Number(data.total || 0);
    if (selectedJob.value) {
      selectedJob.value = jobs.value.find((job) => job.id === selectedJob.value?.id) || selectedJob.value;
    }
  } finally {
    jobsLoading.value = false;
  }
}

async function loadResults() {
  if (!selectedJob.value) {
    results.value = [];
    resultPage.total = 0;
    return;
  }
  resultsLoading.value = true;
  try {
    const { data } = await http.get(`/scan-jobs/${selectedJob.value.id}/results`, {
      params: { current: resultPage.current, size: resultPage.size }
    });
    results.value = data.records || [];
    resultPage.total = Number(data.total || 0);
  } finally {
    resultsLoading.value = false;
  }
}

async function selectJob(job: ScanJob) {
  selectedJob.value = job;
  resultPage.current = 1;
  await loadResults();
  schedulePolling();
}

async function startScan() {
  if (!form.startIp.trim() || !form.endIp.trim()) {
    ElMessage.warning('请输入起始和结束 IPv4 地址');
    return;
  }
  loading.value = true;
  try {
    const { data } = await http.post('/scan-jobs', {
      startIp: form.startIp.trim(),
      endIp: form.endIp.trim()
    });
    selectedJob.value = data;
    ElMessage.success(`扫描任务已创建，将采集 ${data.total_count} 台已配置交换机`);
    jobPage.current = 1;
    await Promise.all([loadJobs(), loadResults()]);
    schedulePolling();
  } finally {
    loading.value = false;
  }
}

function schedulePolling() {
  if (pollingTimer) window.clearTimeout(pollingTimer);
  if (!isRunning(selectedJob.value)) return;
  pollingTimer = window.setTimeout(async () => {
    if (!selectedJob.value) return;
    const { data } = await http.get(`/scan-jobs/${selectedJob.value.id}`);
    selectedJob.value = data;
    await Promise.all([loadJobs(), loadResults()]);
    schedulePolling();
  }, 2000);
}

function formatTime(value?: string) {
  return value ? new Date(value).toLocaleString() : '-';
}

onMounted(loadJobs);
onUnmounted(() => {
  if (pollingTimer) window.clearTimeout(pollingTimer);
});
</script>

<template>
  <section class="page-block scan-intro">
    <div>
      <p>仅扫描设备管理中处于启用状态、IP 位于输入范围内，且已明确配置 SNMP v1/v2c 和团体字的交换机。</p>
      <p>未配置设备和范围内不存在的 IP 不会探测或落库；无响应交换机只计入任务失败数，不生成 MAC 结果。</p>
    </div>
    <div class="scan-form">
      <el-input v-model="form.startIp" placeholder="起始 IPv4，例如 192.168.1.1" clearable />
      <span>至</span>
      <el-input v-model="form.endIp" placeholder="结束 IPv4，例如 192.168.1.254" clearable />
      <el-button
        type="primary"
        :icon="Search"
        :loading="loading"
        :disabled="!canScan"
        @click="startScan"
      >启动扫描</el-button>
    </div>
    <el-alert v-if="!canScan" title="当前账号只有查看权限，需 SUPER_ADMIN、ADMIN 或 OPERATOR 才能启动扫描。" type="info" :closable="false" />
  </section>

  <section v-if="selectedJob" class="page-block current-job">
    <div class="section-heading">
      <h3>当前任务 #{{ selectedJob.id }}</h3>
      <el-tag :type="statusType(selectedJob.status)">{{ selectedJob.status }}</el-tag>
    </div>
    <el-progress
      :percentage="selectedJob.total_count ? Math.round(((selectedJob.success_count + selectedJob.failure_count) / selectedJob.total_count) * 100) : 0"
      :status="selectedJob.status === 'FAILED' ? 'exception' : selectedJob.status === 'SUCCESS' ? 'success' : undefined"
    />
    <div class="job-summary">
      <span>目标 {{ selectedJob.total_count }}</span>
      <span>成功 {{ selectedJob.success_count }}</span>
      <span>失败 {{ selectedJob.failure_count }}</span>
      <span>MAC {{ selectedJob.result_count || 0 }}</span>
    </div>
    <el-alert v-if="selectedJob.error_message" :title="selectedJob.error_message" type="warning" :closable="false" />
  </section>

  <section class="page-block">
    <div class="section-heading"><h3>扫描任务</h3></div>
    <el-table v-loading="jobsLoading" :data="jobs" highlight-current-row @current-change="selectJob">
      <el-table-column prop="id" label="任务" width="80" />
      <el-table-column label="IP 范围" min-width="230">
        <template #default="scope">{{ scope.row.start_ip }} - {{ scope.row.end_ip }}</template>
      </el-table-column>
      <el-table-column prop="status" label="状态" width="140">
        <template #default="scope"><el-tag :type="statusType(scope.row.status)">{{ scope.row.status }}</el-tag></template>
      </el-table-column>
      <el-table-column prop="total_count" label="目标" width="80" />
      <el-table-column prop="success_count" label="成功" width="80" />
      <el-table-column prop="failure_count" label="失败" width="80" />
      <el-table-column prop="result_count" label="MAC" width="80" />
      <el-table-column prop="operator_name" label="操作人" width="130" />
      <el-table-column prop="error_message" label="失败原因" min-width="180" show-overflow-tooltip />
      <el-table-column label="创建时间" width="180"><template #default="scope">{{ formatTime(scope.row.created_at) }}</template></el-table-column>
    </el-table>
    <el-pagination
      v-model:current-page="jobPage.current"
      v-model:page-size="jobPage.size"
      layout="total, prev, pager, next"
      :total="jobPage.total"
      @current-change="loadJobs"
    />
  </section>

  <section class="page-block">
    <div class="section-heading"><h3>MAC 结果{{ selectedJob ? ` · 任务 #${selectedJob.id}` : '' }}</h3></div>
    <el-empty v-if="!selectedJob" description="请选择一条扫描任务" />
    <template v-else>
      <el-table v-loading="resultsLoading" :data="results">
        <el-table-column prop="device_id" label="设备编号" min-width="130" />
        <el-table-column prop="switch_name" label="交换机" min-width="150" />
        <el-table-column prop="ip_address" label="管理 IP" width="145" />
        <el-table-column prop="resolved_port_name" label="端口" min-width="130" />
        <el-table-column prop="if_index" label="ifIndex" width="90" />
        <el-table-column prop="mac_address" label="MAC 地址" width="180" />
        <el-table-column prop="vlan" label="VLAN" width="90" />
        <el-table-column prop="snmp_version" label="SNMP" width="90" />
        <el-table-column label="采集时间" width="180"><template #default="scope">{{ formatTime(scope.row.snapshot_time) }}</template></el-table-column>
      </el-table>
      <el-pagination
        v-model:current-page="resultPage.current"
        v-model:page-size="resultPage.size"
        layout="total, prev, pager, next"
        :total="resultPage.total"
        @current-change="loadResults"
      />
    </template>
  </section>
</template>

<style scoped>
.scan-intro { display: grid; gap: 16px; }
.section-heading h3 { margin: 0; }
.scan-intro p { margin: 6px 0 0; color: var(--el-text-color-secondary); }
.scan-form { display: grid; grid-template-columns: minmax(210px, 1fr) auto minmax(210px, 1fr) auto; gap: 12px; align-items: center; }
.section-heading { display: flex; align-items: center; justify-content: space-between; margin-bottom: 16px; }
.job-summary { display: flex; flex-wrap: wrap; gap: 24px; margin-top: 12px; color: var(--el-text-color-regular); }
.el-pagination { justify-content: flex-end; margin-top: 16px; }
@media (max-width: 900px) { .scan-form { grid-template-columns: 1fr; } .scan-form > span { display: none; } }
</style>
