<script setup lang="ts">
import { Refresh, Search, View } from '@element-plus/icons-vue';
import { computed, onMounted, reactive, ref, watch } from 'vue';
import { useRoute } from 'vue-router';
import http from '../api/http';

type Row = Record<string, any>;

const route = useRoute();
const loading = ref(false);
const optionsLoading = ref(false);
const rows = ref<Row[]>([]);
const total = ref(0);
const selected = ref<Row>();
const detailVisible = ref(false);
const current = ref(1);
const size = ref(20);
const dateRange = ref<string[]>([]);
const query = reactive({
  keyword: typeof route.query.keyword === 'string' ? route.query.keyword : '', targetKind: '', commandType: '', status: '',
  buildingId: undefined as number | undefined,
  floorId: undefined as number | undefined,
  roomId: undefined as number | undefined,
  rackId: undefined as number | undefined,
  timeField: 'createdAt'
});
const options = reactive({
  buildings: [] as Row[], floors: [] as Row[], rooms: [] as Row[], racks: [] as Row[], commandTypes: [] as string[]
});

const floorOptions = computed(() => options.floors.filter((row) => !query.buildingId || Number(row.building_id) === Number(query.buildingId)));
const roomOptions = computed(() => options.rooms.filter((row) => !query.floorId || Number(row.floor_id) === Number(query.floorId)));
const rackOptions = computed(() => options.racks.filter((row) => !query.roomId || Number(row.room_id) === Number(query.roomId)));

watch(() => query.buildingId, () => { query.floorId = undefined; query.roomId = undefined; query.rackId = undefined; });
watch(() => query.floorId, () => { query.roomId = undefined; query.rackId = undefined; });
watch(() => query.roomId, () => { query.rackId = undefined; });

function statusType(status: string) {
  const value = String(status || '').toUpperCase();
  if (['SUCCESS', 'COMPLETED', 'RESPONDED', 'APPLIED', 'NORMAL'].includes(value)) return 'success';
  if (['FAILED', 'TIMED_OUT', 'PARTIAL_TIMEOUT', 'ERROR'].includes(value)) return 'danger';
  if (['PENDING', 'PUBLISHING', 'PUBLISHED', 'RUNNING'].includes(value)) return 'warning';
  return 'info';
}

function commandStatusType(row: Row) {
  if (row.result_kind === 'RESPONSE_PROGRESS' && Number(row.failure_count || 0) > 0) return 'danger';
  return statusType(row.status);
}

function locationLabel(row: Row) {
  return [row.building_name, row.floor_name || (row.floor_no == null ? '' : `${row.floor_no} 层`), row.room_name, row.rack_name || row.rack_code]
    .filter(Boolean).join(' / ') || '不适用';
}

function formatDateTime(value: unknown) {
  if (!value) return '-';
  const date = new Date(String(value));
  if (Number.isNaN(date.getTime())) return String(value).replace('T', ' ').replace(/\.\d+/, '');
  const pad = (number: number) => String(number).padStart(2, '0');
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`;
}

function detailPayload(row: Row) {
  const value = row.detail_payload;
  if (!value) return '-';
  try { return JSON.stringify(typeof value === 'string' ? JSON.parse(value) : value, null, 2); } catch { return String(value); }
}

function timeEntries(row: Row) {
  return [
    { label: '创建', value: row.created_at },
    { label: '发布', value: row.published_at },
    { label: ['DTU_BROADCAST', 'DTU_DISCOVERY'].includes(String(row.record_source)) ? '最近响应' : '响应', value: row.responded_at },
    { label: '完成', value: row.finished_at }
  ].filter((item) => item.value).map((item) => ({ ...item, value: formatDateTime(item.value) }));
}

function resultLabel(row: Row) {
  return row.result_kind === 'RESPONSE_PROGRESS' ? '响应进度' : '执行结果';
}

function resultText(row: Row) {
  if (row.result_kind !== 'RESPONSE_PROGRESS' || row.target_count == null) return row.result_message || '-';
  return `已响应 ${Number(row.response_count || 0)} / 目标 DTU ${Number(row.target_count || 0)}（成功 ${Number(row.success_count || 0)} / 失败 ${Number(row.failure_count || 0)}）`;
}

function resultNote(row: Row) {
  if (row.record_source === 'DTU_BROADCAST') return '目标 DTU 是广播创建时该租户已注册且未归档的 MQTT DTU 数量；成功和失败响应都会计入已响应。';
  if (row.record_source === 'DTU_DISCOVERY') return '发现请求未保存目标总数，仅展示实际返回 REGISTER 的 DTU 数量。';
  return '';
}

async function loadOptions() {
  optionsLoading.value = true;
  try {
    const { data } = await http.get('/service/commands/options');
    options.buildings = data.buildings || []; options.floors = data.floors || [];
    options.rooms = data.rooms || []; options.racks = data.racks || []; options.commandTypes = data.commandTypes || [];
  } finally { optionsLoading.value = false; }
}

async function load() {
  loading.value = true;
  try {
    const { data } = await http.get('/service/commands', { params: {
      current: current.value, size: size.value, keyword: query.keyword || undefined,
      targetKind: query.targetKind || undefined, commandType: query.commandType || undefined, status: query.status || undefined,
      buildingId: query.buildingId, floorId: query.floorId, roomId: query.roomId, rackId: query.rackId,
      timeField: query.timeField, start: dateRange.value?.[0], end: dateRange.value?.[1]
    } });
    rows.value = data.records || []; total.value = Number(data.total || 0);
  } finally { loading.value = false; }
}

function search() { current.value = 1; load(); }
function reset() {
  query.keyword = ''; query.targetKind = ''; query.commandType = ''; query.status = '';
  query.buildingId = undefined; query.floorId = undefined; query.roomId = undefined; query.rackId = undefined;
  query.timeField = 'createdAt'; dateRange.value = []; search();
}
function showDetail(row: Row) { selected.value = row; detailVisible.value = true; }

watch(() => route.query.keyword, (value) => {
  query.keyword = typeof value === 'string' ? value : '';
  search();
});
onMounted(async () => { await loadOptions(); await load(); });
</script>

<template>
  <section class="page-block service-command-page" v-loading="optionsLoading">
    <div class="command-filter-grid">
      <el-input v-model="query.keyword" clearable placeholder="指令号、类型、目标、租户或操作人" @keyup.enter="search"><template #prefix><el-icon><Search /></el-icon></template></el-input>
      <el-select v-model="query.targetKind" clearable placeholder="指令对象">
        <el-option label="DTU 指令" value="DTU" /><el-option label="DTU 广播" value="DTU_BROADCAST" />
        <el-option label="交换机指令" value="SWITCH" /><el-option label="交换机端口指令" value="SWITCH_PORT" />
      </el-select>
      <el-select v-model="query.commandType" clearable filterable placeholder="指令类型"><el-option v-for="item in options.commandTypes" :key="item" :label="item" :value="item" /></el-select>
      <el-select v-model="query.status" clearable placeholder="执行状态">
        <el-option label="成功" value="SUCCESS" /><el-option label="失败" value="FAILED" /><el-option label="处理中" value="PUBLISHED" /><el-option label="超时" value="TIMED_OUT" />
      </el-select>
      <el-select v-model="query.buildingId" clearable filterable placeholder="楼栋"><el-option v-for="item in options.buildings" :key="item.id" :label="`${item.code || ''} ${item.name}`.trim()" :value="item.id" /></el-select>
      <el-select v-model="query.floorId" clearable filterable placeholder="楼层"><el-option v-for="item in floorOptions" :key="item.id" :label="item.name || `${item.floor_no} 层`" :value="item.id" /></el-select>
      <el-select v-model="query.roomId" clearable filterable placeholder="房间"><el-option v-for="item in roomOptions" :key="item.id" :label="`${item.code || ''} ${item.name}`.trim()" :value="item.id" /></el-select>
      <el-select v-model="query.rackId" clearable filterable placeholder="机柜"><el-option v-for="item in rackOptions" :key="item.id" :label="`${item.code || ''} ${item.name}`.trim()" :value="item.id" /></el-select>
      <el-select v-model="query.timeField" class="time-field-select"><el-option label="创建时间" value="createdAt" /><el-option label="发布时间" value="publishedAt" /><el-option label="响应时间" value="respondedAt" /><el-option label="完成时间" value="finishedAt" /></el-select>
      <el-date-picker v-model="dateRange" class="time-range" type="datetimerange" value-format="YYYY-MM-DD HH:mm:ss" start-placeholder="开始时间" end-placeholder="结束时间" />
      <div class="command-filter-actions"><el-button type="primary" :icon="Search" @click="search">查询</el-button><el-button @click="reset">重置</el-button><el-button :icon="Refresh" @click="load">刷新</el-button></div>
    </div>

    <el-table :data="rows" v-loading="loading" class="command-table" empty-text="暂无符合条件的指令记录">
      <el-table-column label="指令号" min-width="190"><template #default="{ row }"><div class="command-no">{{ row.command_no }}</div></template></el-table-column>
      <el-table-column prop="command_type" label="指令类型" min-width="150" show-overflow-tooltip />
      <el-table-column label="对象" min-width="180" show-overflow-tooltip><template #default="{ row }"><div class="target-name">{{ row.target_name || '-' }}</div></template></el-table-column>
      <el-table-column label="位置" min-width="210" show-overflow-tooltip><template #default="{ row }">{{ locationLabel(row) }}</template></el-table-column>
      <el-table-column prop="execution_channel" label="通道" width="80" />
      <el-table-column label="状态" width="116"><template #default="{ row }"><el-tag :type="commandStatusType(row)">{{ row.status || '-' }}</el-tag></template></el-table-column>
      <el-table-column prop="issued_by" label="操作人" min-width="110" show-overflow-tooltip />
      <el-table-column label="创建时间" min-width="168"><template #default="{ row }">{{ formatDateTime(row.created_at) }}</template></el-table-column>
      <el-table-column label="操作" width="76" fixed="right"><template #default="{ row }"><el-button link type="primary" :icon="View" @click="showDetail(row)">详情</el-button></template></el-table-column>
    </el-table>
    <div class="command-pagination"><span>共 {{ total }} 条</span><el-pagination v-model:current-page="current" v-model:page-size="size" :total="total" :page-sizes="[20, 50, 100]" layout="sizes, prev, pager, next" @current-change="load" @size-change="search" /></div>
  </section>

  <el-drawer v-model="detailVisible" title="指令详情" size="560px">
    <el-descriptions v-if="selected" :column="1" border>
      <el-descriptions-item label="指令号">{{ selected.command_no }}</el-descriptions-item><el-descriptions-item label="指令类型">{{ selected.command_type }}</el-descriptions-item>
      <el-descriptions-item label="指令对象">{{ selected.target_name || '-' }}</el-descriptions-item><el-descriptions-item label="位置">{{ locationLabel(selected) }}</el-descriptions-item>
      <el-descriptions-item label="租户 ID">{{ selected.customer_id || '-' }}</el-descriptions-item><el-descriptions-item label="执行状态"><el-tag :type="commandStatusType(selected)">{{ selected.status || '-' }}</el-tag></el-descriptions-item>
      <el-descriptions-item label="操作人">{{ selected.issued_by || '-' }}</el-descriptions-item>
      <el-descriptions-item label="时间记录"><div class="command-times"><span v-for="item in timeEntries(selected)" :key="item.label"><b>{{ item.label }}</b>{{ item.value }}</span></div></el-descriptions-item>
      <el-descriptions-item :label="resultLabel(selected)"><div>{{ resultText(selected) }}</div><small v-if="resultNote(selected)" class="result-note">{{ resultNote(selected) }}</small></el-descriptions-item><el-descriptions-item label="错误信息">{{ selected.error_code ? `${selected.error_code}：` : '' }}{{ selected.error_message || '-' }}</el-descriptions-item>
      <el-descriptions-item label="请求内容"><pre class="command-payload">{{ detailPayload(selected) }}</pre></el-descriptions-item>
    </el-descriptions>
  </el-drawer>
</template>

<style scoped>
.service-command-page { display: flex; flex-direction: column; gap: 16px; min-height: 0; }
.command-filter-grid { display: grid; grid-template-columns: repeat(4, minmax(150px, 1fr)); gap: 12px; align-items: center; }
.time-field-select { min-width: 150px; }.time-range { grid-column: span 2; width: 100%; }.command-filter-actions { display: flex; justify-content: flex-end; gap: 8px; grid-column: span 2; }
.command-table { width: 100%; }.command-table :deep(.cell),.command-table :deep(.el-tag) { font-size: 14px; }.command-no { font: inherit; }.target-name { color: var(--el-text-color-regular); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.command-pagination { display: flex; justify-content: flex-end; align-items: center; gap: 14px; color: var(--el-text-color-secondary); }.command-payload { margin: 0; max-height: 260px; overflow: auto; white-space: pre-wrap; word-break: break-word; }
.command-times { display: flex; flex-wrap: wrap; gap: 8px 18px; }.command-times span { display: inline-flex; gap: 6px; white-space: nowrap; }.command-times b { color: var(--el-text-color-secondary); }.result-note { display: block; margin-top: 5px; color: var(--el-text-color-secondary); line-height: 1.5; }
@media (max-width: 1280px) { .command-filter-grid { grid-template-columns: repeat(3, minmax(150px, 1fr)); } }
@media (max-width: 900px) { .command-filter-grid { grid-template-columns: repeat(2, minmax(140px, 1fr)); } .time-range, .command-filter-actions { grid-column: span 2; } }
</style>
