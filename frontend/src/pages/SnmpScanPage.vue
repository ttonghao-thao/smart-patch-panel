<script setup lang="ts">
function exportResults() {
  const fields=['id','job_id','device_name','if_index','port_name','ip_address','mac_address','vlan','snapshot_time','source','switch_mgmt_ip','endpoint_ips','ip_conflict','network_scope','vlan_candidates','fdb_status']
  const lines=(results.data.value?.records||[]).map((row:OpsRow)=>fields.map(k=>{
    const cell=String(row[k]??'').replace(/"/g,'""').replace(/^(\s*[=+@-])/,"'$1")
    return '"'+cell+'"'
  }).join(','))
  const url=URL.createObjectURL(new Blob(['\ufeff'+[fields.join(','),...lines].join('\r\n')],{type:'text/csv;charset=utf-8'}))
  const link=document.createElement('a')
  link.href=url
  link.download='scan-'+jobId.value+'-'+resultPage.current+'.csv'
  link.click()
  setTimeout(()=>URL.revokeObjectURL(url),1000)
}
import { Plus, Refresh } from '@element-plus/icons-vue';
import { ElMessage } from 'element-plus';
import { computed, reactive, ref, shallowRef, watch } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import http from '../api/http';
import OpsWorkspace from '../components/operations/OpsWorkspace.vue';
import OpsTable from '../components/operations/OpsTable.vue';
import OpsPagination from '../components/operations/OpsPagination.vue';
import OpsSwitchSelector from '../components/operations/OpsSwitchSelector.vue';
import OpsStatus from '../components/operations/OpsStatus.vue';
import OpsTime from '../components/operations/OpsTime.vue';
import OpsError from '../components/operations/OpsError.vue';
import { activeTask, displayValue, errorText, queryId, useOpsPermissions, useOpsPolling, useOpsRequest, type OpsColumn, type OpsRow } from '../utils/operations';

const route = useRoute();
const router = useRouter();
const { canOperate } = useOpsPermissions();
const jobs = useOpsRequest();
const job = useOpsRequest();
const targets = useOpsRequest();
const results = useOpsRequest();
const preview = useOpsRequest();
const polling = useOpsPolling();
const submitted = ref(false);
const creating = ref(false);
const createError = ref('');
const filters = reactive<{ jobId?: number; ip: string; status: string; range?: [string,string] }>({ ip: '', status: '' });
const jobsPage = reactive({ current: 1, size: 20 });
const targetPage = reactive({ current: 1, size: 20 });
const resultPage = reactive({ current: 1, size: 20 });
const targetFilter = reactive({ status: '', keyword: '' });
const resultFilter = reactive<{ mac: string; endpointIp: string; port: string; vlan: string; switchId?: number }>({ mac:'', endpointIp:'', port:'', vlan:'' });
const appliedJobs = shallowRef({ ...filters });
const appliedTargets = shallowRef({ ...targetFilter });
const appliedResults = shallowRef({ ...resultFilter });
const selected = ref<OpsRow[]>([]);
const mode = ref('range');
const form = reactive({ startIp:'', endIp:'', deviceIds: [] as number[] });
const detailTab = ref('targets');
const jobId = computed(() => queryId(route.query.scanJobId));
const summary = computed(() => jobs.data.value?.summary);
const detail = computed(() => job.data.value);
const done = computed(() => (detail.value?.success_count || 0) + (detail.value?.failure_count || 0) + (detail.value?.unknown_count || 0));
const targetRows = computed(() => {
  const rank = (row: OpsRow) => ['FAILED', 'UNKNOWN'].includes(row.status) ? 0 : 1;
  return [...(targets.data.value?.records || [])].sort((a, b) => rank(a) - rank(b));
});
const retryable = (row: OpsRow) => row.device_id != null && ['FAILED','UNKNOWN'].includes(row.status);
const canRetry = computed(() => canOperate.value && detail.value?.has_target_details && !activeTask(detail.value?.status)
  && ((detail.value?.failure_count || 0) + (detail.value?.unknown_count || 0) > 0));
const showDetail = computed({
  get: () => route.query.scanJobId != null,
  set: (value: boolean) => { if (!value) openJob(undefined); }
});
const targetStates = [
  { value:'PENDING', label:'等待中' }, { value:'RUNNING', label:'执行中' }, { value:'SUCCESS', label:'成功' },
  { value:'FAILED', label:'失败' }, { value:'UNKNOWN', label:'未知' }
];
const jobStates = [...targetStates, { value:'PARTIAL_FAILED', label:'部分失败' }];
const jobColumns: OpsColumn[] = [
  {key:'id',label:'任务',width:74}, {key:'target_range',label:'目标范围',width:175},
  {key:'total_count',label:'目标',width:64}, {key:'success_count',label:'成功',width:66},
  {key:'failure_count',label:'失败',width:66}, {key:'unknown_count',label:'未知',width:66},
  {key:'result_count',label:'MAC 记录',width:88}, {key:'status',label:'状态',display:'status',width:105},
  {key:'created_at',label:'创建时间',display:'time',width:169}, {key:'actions',label:'操作',width:90}
];
const targetColumns: OpsColumn[] = [
  {key:'device_code',label:'设备',width:125}, {key:'ip_address',label:'目标 IP',width:117},
  {key:'status',label:'状态',display:'status',width:84}, {key:'duration',label:'耗时',width:74},
  {key:'mac_count',label:'MAC 数',width:74}, {key:'error_message',label:'原因',width:210}, {key:'actions',label:'操作',width:132}
];
const resultColumns: OpsColumn[] = [
  {key:'switch_mgmt_ip',label:'管理 IP',width:135},{key:'endpoint_ips',label:'终端 IP（观测）',width:190},
  {key:'network_scope',label:'网络域',width:116},{key:'vlan_candidates',label:'候选 VLAN',width:110},
  {key:'fdb_status',label:'FDB 状态码',width:108},

  {key:'device_name',label:'设备',width:135},{key:'configured_port_name',label:'配置端口',width:104},
  {key:'port_name',label:'SNMP 接口',width:105},{key:'mac_address',label:'MAC 地址',width:151},
  {key:'if_index',label:'ifIndex',width:80,wide:true},{key:'snmp_version',label:'SNMP 版本',width:93,wide:true},
  {key:'vlan',label:'VLAN',width:68},{key:'snapshot_time',label:'采集时间',display:'time',width:169},
  {key:'actions',label:'操作',width:108}
];

function loadJobs(quiet = false) {
  return jobs.run(signal => http.get('/scan-jobs', { signal, params: {
    jobId: appliedJobs.value.jobId, ip: appliedJobs.value.ip || undefined, status: appliedJobs.value.status || undefined,
    from: appliedJobs.value.range?.[0], to: appliedJobs.value.range?.[1], ...jobsPage
  } }).then(response => response.data), false, quiet);
}
function loadSubtable(quiet = false) {
  if (!jobId.value) return Promise.resolve();
  const forTargets = detailTab.value === 'targets';
  return (forTargets ? targets : results).run(signal => http.get('/scan-jobs/' + jobId.value + (forTargets ? '/targets' : '/results'), {
    signal, params: forTargets ? { ...appliedTargets.value, ...targetPage } : { ...appliedResults.value, resultId:queryId(route.query.resultId), ...resultPage }
  }).then(response => response.data), false, quiet);
}
function loadJob(quiet = false) {
  const id = jobId.value;
  return job.run(signal => {
    if (!id) throw new Error('扫描任务链接无效');
    return http.get('/scan-jobs/' + id, { signal }).then(response => response.data);
  }, false, quiet);
}
function schedule() {
  polling.stop();
  if (!activeTask(detail.value?.status) && !summary.value?.active) return;
  polling.start(async () => {
    const id = jobId.value;
    if (id && activeTask(detail.value?.status)) {
      const updated = await loadJob(true);
      if (!updated) return 'failed';
      if (id !== jobId.value) return 'stop';
      await loadSubtable(true);
    }
    if (!await loadJobs(true)) return 'failed';
    return activeTask(detail.value?.status) || summary.value?.active ? 'continue' : 'stop';
  });
}
async function refresh() {
  polling.stop();
  await Promise.all([loadJobs(), jobId.value ? loadJob() : Promise.resolve()]);
  if (jobId.value) await loadSubtable();
  schedule();
}
function apply() {
  appliedJobs.value = { ...filters };
  jobsPage.current = 1;
  void refresh();
}
function applyDetail() {
  if (detailTab.value === 'targets') {
    appliedTargets.value = { ...targetFilter };
    targetPage.current = 1;
  } else {
    appliedResults.value = { ...resultFilter };
    resultPage.current = 1;
  }
  void loadSubtable();
}
function clear() {
  Object.assign(filters, { jobId:undefined, ip:'', status:'', range:undefined });
  apply();
}
function openJob(id?: number) {
  void router.replace({ query: { ...route.query, scanJobId: id, resultId:undefined } });
}
function startCreate() {
  creating.value = true;
  createError.value = '';
  preview.cancel(true);
}
const payload = () => mode.value === 'range'
  ? { startIp:form.startIp, endIp:form.endIp }
  : { deviceIds:form.deviceIds };
function previewTargets() {
  return preview.run(signal => http.post('/scan-jobs/preview', payload(), { signal }).then(response => response.data), true);
}
async function create() {
  submitted.value = true;
  createError.value = '';
  try {
    const { data } = await http.post('/scan-jobs', payload());
    creating.value = false;
    ElMessage.success('扫描任务 #' + data.id + ' 已提交');
    openJob(data.id);
    jobsPage.current = 1;
    void loadJobs().then(schedule);
  } catch (error) {
    createError.value = errorText(error);
    void loadJobs();
  } finally {
    submitted.value = false;
  }
}
async function retry(ids?: number[]) {
  const id = jobId.value;
  if (!id || submitted.value) return;
  submitted.value = true;
  try {
    const { data } = await http.post('/scan-jobs/' + id + '/retry', ids ? { targetIds: ids } : {});
    ElMessage.success('已创建重试任务 #' + data.id);
    if (jobId.value === id) openJob(data.id);
    jobsPage.current = 1;
    void loadJobs().then(schedule);
  } catch (error) {
    ElMessage.error(errorText(error));
    void loadJobs();
  } finally {
    submitted.value = false;
  }
}

function timeSpent(row: OpsRow) {
  if (!row.started_at || !row.finished_at) return '—';
  const seconds = (Date.parse(row.finished_at) - Date.parse(row.started_at)) / 1000;
  return Number.isFinite(seconds) && seconds >= 0 ? seconds.toFixed(1) + ' s' : '—';
}
watch([() => route.query.scanJobId, () => route.query.resultId], async ([value]) => {
  polling.stop();
  for (const request of [job, targets, results]) request.cancel(true);
  selected.value = [];
  detailTab.value = queryId(route.query.resultId) ? 'results' : 'targets';
  Object.assign(targetPage, { current:1 });
  Object.assign(resultPage, { current:1 });
  Object.assign(targetFilter, { status:'', keyword:'' });
  Object.assign(resultFilter, { mac:'', endpointIp:'', port:'', vlan:'', switchId:undefined });
  appliedTargets.value = { ...targetFilter };
  appliedResults.value = { ...resultFilter };
  if (value != null) {
    const current = jobId.value;
    const row = await loadJob();
    if (row && current === jobId.value) await loadSubtable();
  }
  schedule();
}, { immediate:true });
watch(jobsPage, () => void loadJobs());
watch([targetPage, resultPage, detailTab], () => { if (detail.value) void loadSubtable(); });
watch([mode, form], () => { preview.cancel(true); createError.value = ''; });
void loadJobs().then(schedule);
</script>

<template>
  <OpsWorkspace title="SNMP MAC 扫描" description="对已登记并启用 SNMP 的交换机执行 MAC 采集，查看逐台结果。">
    <template #actions>
      <el-button :icon="Refresh" :loading="jobs.loading.value" @click="refresh">刷新</el-button>
      <el-button v-if="canOperate" type="primary" :icon="Plus" @click="startCreate">新建扫描</el-button>
    </template>
    <section class="ops-panel">
      <dl class="ops-metrics">
        <div v-for="[label,key] in [['范围内任务','total'],['进行中','active'],['成功','success'],['需关注','attention']]" :key="key">
          <dt>{{ label }}</dt><dd>{{ displayValue(summary?.[key]) }}</dd>
        </div>
      </dl>
    </section>
    <section class="ops-panel">
      <div class="ops-filters">
        <el-input-number v-model="filters.jobId" :min="1" :controls="false" placeholder="任务编号" @keyup.enter="apply" />
        <el-input v-model="filters.ip" placeholder="目标 IP" clearable @keyup.enter="apply" />
        <el-select v-model="filters.status" placeholder="任务状态" clearable><el-option v-for="item in jobStates" :key="item.value" v-bind="item" /></el-select>
        <el-date-picker v-model="filters.range" type="daterange" value-format="YYYY-MM-DD" start-placeholder="创建起日" end-placeholder="创建止日" />
        <el-button type="primary" plain @click="apply">查询</el-button><el-button @click="clear">清空筛选</el-button>
      </div>
      <OpsError :error="jobs.error.value" @retry="refresh" />
      <OpsTable fit-viewport name="scan-jobs" :rows="jobs.data.value?.records || []" :columns="jobColumns" :loading="jobs.loading.value">
        <template #id="{ row }">#{{ row.id }}</template>
        <template #unknown_count="{ row }">{{ row.has_target_details ? row.unknown_count : '—' }}</template>
        <template #actions="{ row }"><el-button type="primary" link @click="openJob(row.id)">详情</el-button></template>
        <OpsPagination v-model:current="jobsPage.current" v-model:size="jobsPage.size" :total="jobs.data.value?.total || 0" />
      </OpsTable>
    </section>
    <el-drawer v-model="creating" class="ops-drawer" title="新建扫描" size="min(650px, 100vw)" destroy-on-close>
      <el-form label-position="top">
        <el-form-item label="目标选择">
          <el-radio-group v-model="mode"><el-radio-button value="range">IPv4 范围</el-radio-button><el-radio-button value="devices">指定交换机</el-radio-button></el-radio-group>
        </el-form-item>
        <div v-if="mode === 'range'" class="ops-filters">
          <el-input v-model="form.startIp" placeholder="起始 IPv4" />
          <el-input v-model="form.endIp" placeholder="结束 IPv4" />
        </div>
        <OpsSwitchSelector v-else asset snmp-only multiple :model-value="form.deviceIds"
          @update:model-value="value => form.deviceIds = Array.isArray(value) ? value : []" />
      </el-form>
      <p class="ops-muted">每次最多 1024 台。预览与执行均校验登记状态及 SNMP 配置。</p>
      <OpsError :error="preview.error.value" @retry="previewTargets" />
      <el-alert v-if="createError" :title="createError" type="error" :closable="false" />
      <div v-if="preview.data.value">
        <h3>有效目标 · {{ preview.data.value.total }} 台</h3>
        <el-table :data="preview.data.value.records" max-height="275">
          <el-table-column label="设备编码" prop="device_id" min-width="160" show-overflow-tooltip /><el-table-column label="管理 IP" prop="ip_address" min-width="145" show-overflow-tooltip />
          <el-table-column label="SNMP" prop="snmp_version" width="85" />
        </el-table>
      </div>
      <template #footer>
        <el-button @click="creating = false">取消</el-button>
        <el-button :loading="preview.loading.value" @click="previewTargets">预览目标</el-button>
        <el-button type="primary" :loading="submitted" :disabled="!preview.data.value || preview.loading.value" @click="create">提交扫描</el-button>
      </template>
    </el-drawer>
    <el-drawer v-model="showDetail" class="ops-drawer" :title="jobId ? '扫描任务 #' + jobId : '扫描任务'" size="min(880px, 100vw)" destroy-on-close>
      <OpsError :error="job.error.value" @retry="refresh" />
      <template v-if="detail">
        <div class="ops-actions"><strong>{{ detail.target_range }}</strong><OpsStatus :value="detail.status" />
          <router-link v-if="detail.parent_job_id" :to="{ query: { scanJobId:detail.parent_job_id } }">原任务 #{{ detail.parent_job_id }}</router-link>
        </div>
        <dl class="ops-detail">
          <div><dt>创建人 / 创建时间</dt><dd>{{ displayValue(detail.operator_name) }} · <OpsTime :value="detail.created_at" /></dd></div>
          <div><dt>开始 / 结束时间</dt><dd><OpsTime :value="detail.started_at" /> / <OpsTime :value="detail.finished_at" /></dd></div>
          <div><dt>成功 / 失败 / 未知</dt><dd>{{ detail.success_count }} / {{ detail.failure_count }} / {{ detail.has_target_details ? detail.unknown_count : '—' }}</dd></div>
        </dl>
        <template v-if="detail.has_target_details">
          <p>已处理 {{ done }} / {{ detail.total_count }} 台</p>
          <el-progress :percentage="detail.total_count ? Math.round(done / detail.total_count * 100) : 0" />
        </template>
        <el-alert v-else title="旧任务缺少逐台记录，无法按目标重试" type="info" :closable="false" />
        <el-alert v-if="detail.error_message || detail.failure_count || detail.unknown_count"
          :title="detail.error_message || '有目标采集失败或结果未确认，请在扫描目标中查看逐台原因'" type="warning" :closable="false" />
        <el-tabs v-model="detailTab"><el-tab-pane name="targets" label="目标设备" /><el-tab-pane name="results" label="MAC 结果" /></el-tabs>
        <template v-if="detailTab === 'targets'">
          <div class="ops-filters">
            <el-input v-model="targetFilter.keyword" clearable placeholder="设备编码 / IP" @keyup.enter="applyDetail()" />
            <el-select v-model="targetFilter.status" placeholder="目标状态" clearable><el-option v-for="item in targetStates" :key="item.value" v-bind="item" /></el-select>
            <el-button @click="applyDetail()">查询</el-button>
            <el-button v-if="canRetry" type="primary" plain :loading="submitted" @click="retry()">重试失败 / 未知</el-button>
            <el-button v-if="canRetry" :disabled="!selected.length" :loading="submitted" @click="retry(selected.map(row => row.id))">重试所选</el-button>
          </div>
          <OpsError :error="targets.error.value" @retry="loadSubtable()" />
          <OpsTable name="scan-targets" :rows="targetRows" :columns="targetColumns"
            :selectable="canRetry ? retryable : undefined" :loading="targets.loading.value" @selection="rows => selected = rows">
            <template #duration="{row}">{{ timeSpent(row) }}</template>
            <template #actions="{row}">
              <router-link v-if="row.switch_id || row.device_id" :to="{path:'/nms/switch-ops',query:row.switch_id ? {switchId:row.switch_id} : {deviceId:row.device_id}}">交换机</router-link>
              <el-button v-if="canRetry && retryable(row)" type="primary" link :disabled="submitted" @click="retry([row.id])">重试</el-button>
            </template>
            <OpsPagination v-model:current="targetPage.current" v-model:size="targetPage.size" :total="targets.data.value?.total || 0" />
          </OpsTable>
        </template>
        <template v-else>
          <div class="ops-filters">
            <el-button v-if="route.query.resultId" @click="openJob(jobId)">查看本次全部结果</el-button>
            <OpsSwitchSelector v-model="resultFilter.switchId" />
            <el-input v-model="resultFilter.mac" placeholder="MAC 地址" clearable />
            <el-input v-model.trim="resultFilter.endpointIp" placeholder="完整终端 IP" clearable @keyup.enter="applyDetail()" />
            <el-input v-model="resultFilter.port" placeholder="端口 / 接口" clearable />
            <el-input v-model="resultFilter.vlan" placeholder="VLAN" clearable />
            <el-button @click="applyDetail()">查询</el-button>
          </div>
          <el-button v-if="canOperate" :disabled="results.loading.value || !!results.error.value || !results.data.value?.records?.length" @click="exportResults">导出本页 CSV</el-button>
          <OpsError :error="results.error.value" @retry="loadSubtable()" />
          <OpsTable name="scan-results" :rows="results.data.value?.records || []" :columns="resultColumns" :loading="results.loading.value">
            <template #endpoint_ips="{row}">{{ row.endpoint_ips || '未获取' }}{{ row.ip_conflict?' · 存在冲突':'' }}</template>
            <template #actions="{row}">
              <router-link v-if="row.switch_id" :to="{path:'/nms/switch-ops',query:{switchId:row.switch_id,devicePortId:row.device_port_id,switchPortId:row.switch_port_id}}">交换机</router-link>
              <router-link :to="{path:'/nms/mac-monitor',query:{mac:row.mac_address}}">轨迹</router-link>
            </template>
            <OpsPagination v-model:current="resultPage.current" v-model:size="resultPage.size" :total="results.data.value?.total || 0" />
          </OpsTable>
        </template>
      </template>
    </el-drawer>
  </OpsWorkspace>
</template>
