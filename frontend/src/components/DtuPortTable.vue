<script setup lang="ts">
import { computed, onUnmounted, ref, watch } from 'vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import http from '../api/http';
import { useAuthStore } from '../stores/auth';
import { formatDateTime } from '../utils/opsMonitor';

type Panel = {
  id: number; panel_id: string; panel_name: string; device_id: number; communication: string;
  confirmed_position?: number; last_success_at?: string; offline_since?: string; topology_updated_at?: string;
  status_sample_ms?: number; alert_id?: number; alert_title?: string;
};
type Bus = {
  dtuId: number; code: string; name: string; port?: number; panels: Panel[];
  state: string; online: number; offline: number; unknown: number;
};
const props = defineProps<{ dtuId?: number; keyword?: string }>();
const auth = useAuthStore();
const admin = computed(() => ['ADMIN','SUPER_ADMIN'].includes(auth.user?.role || ''));
const labels: Record<string,string> = { ONLINE: '在线', OFFLINE: '离线', UNKNOWN: '状态未知',
  UNREACHABLE: '上级不可达', PARTIAL: '部分在线', EMPTY: '未连接配线架' };
const filter = ref('');
const rows = ref<Bus[]>([]);
const stale = ref(false);
const clock = ref(Date.now());
const expanded = ref('');
const key = (b: Bus) => b.dtuId + '-' + b.port;
const groups = computed(() => rows.value.filter(b => (b.name + b.code).toLowerCase().includes(props.keyword?.trim().toLowerCase() || '')));
let request: AbortController | undefined;
async function refresh() {
  if (request) return;
  const current = new AbortController();
  request = current;
  try {
    const { data } = await http.get<Bus[]>('/dtu-ports', { params: { dtuId: props.dtuId }, signal: current.signal });
    if (current.signal.aborted) return;
    rows.value = data;
    clock.value = Date.now();
    stale.value = false;
  } catch {
    if (!current.signal.aborted) stale.value = true;
  } finally {
    if (request === current) request = undefined;
  }
}
watch(() => props.dtuId, () => {
  request?.abort();
  request = undefined;
  rows.value = [];
  void refresh();
}, { immediate: true });
const timer = window.setInterval(refresh, 15000);
onUnmounted(() => { request?.abort(); window.clearInterval(timer); });
function lastReport(bus: Bus) {
  const ms = bus.panels.reduce((latest, p) => Math.max(latest, p.status_sample_ms || 0), 0);
  return ms ? formatDateTime(new Date(ms).toISOString()) : '—';
}
function minutes(panel: Panel) {
  return panel.communication === 'OFFLINE' && panel.offline_since
    ? Math.max(0, Math.floor((clock.value - Date.parse(panel.offline_since)) / 60000)) + ' 分钟' : '—';
}
async function confirm(bus: Bus, panel?: Panel) {
  try {
    const { value } = await ElMessageBox.prompt(panel ? '输入已核实的管理口和顺序，如 2/3。只输入管理口表示顺序未知。' : '输入实际存在的管理端口编号',
      bus.code + (panel ? ' · ' + panel.panel_id : ' · 登记管理口'), {
        inputPattern: panel ? /^\d{1,3}(\/\d{1,3})?$/ : /^\d{1,3}$/, inputErrorMessage: '请核对输入',
        confirmButtonText: '确认拓扑'
      });
    const [port, position] = value.split('/').map(Number);
    await http.put('/dtu-ports/' + bus.dtuId + '/' + port, { panelRowId: panel?.id, position });
    request?.abort();
    request = undefined;
    await refresh();
  } catch (error) {
    if (error !== 'cancel' && error !== 'close') ElMessage.error('拓扑保存失败，请检查编号、设备归属与位置是否冲突');
  }
}
</script>

<template>
  <section class="bus-panel ui-surface">
    <header>
      <strong>RS-485 级联状态</strong>
      <select v-model="filter" aria-label="配线架状态">
        <option value="">全部状态</option>
        <option v-for="state in ['ONLINE','OFFLINE','UNKNOWN','UNREACHABLE']" :key="state" :value="state">{{ labels[state] }}</option>
      </select>
      <span v-if="stale" role="alert">读取失败，数据可能已过期</span>
      <span v-else>管理口按已确认拓扑统计 · 非电气状态</span>
    </header>
    <div class="bus-scroll">
      <table>
        <thead><tr><th>所属 DTU</th><th>管理口</th><th>级联顺序</th><th>配线架 / 编号</th><th>通信状态</th><th>最近上报 / 最后心跳</th><th>离线时长</th><th>活跃告警</th><th v-if="admin">拓扑</th></tr></thead>
        <tbody v-for="bus in groups" :key="key(bus)">
          <tr class="summary">
            <td>{{ bus.name }} · {{ bus.code }}</td>
            <td colspan="2"><button @click="expanded = expanded === key(bus) ? '' : key(bus)">{{ bus.port ? 'PORT-' + bus.port : '管理口待确认' }} ▾</button></td>
            <td>关联 {{ bus.panels.length }} · 在线 {{ bus.online }} · 离线 {{ bus.offline }} · 未知 {{ bus.unknown }}</td>
            <td :class="bus.state">{{ ['ONLINE','OFFLINE'].includes(bus.state) ? '全部' : '' }}{{ labels[bus.state] }}</td>
            <td><span title="端口下设备最近状态上报">{{ lastReport(bus) }}</span></td>
            <td colspan="2">{{ bus.panels.filter(p => p.alert_id).length }} 台涉及告警</td>
            <td v-if="admin"><button @click="confirm(bus)">登记管理口</button></td>
          </tr>
          <template v-if="dtuId || expanded === key(bus)">
            <tr v-for="p in bus.panels.filter(item => !filter || item.communication === filter)" :key="p.id">
              <td>{{ bus.code }}</td><td>{{ bus.port ?? '待确认' }}</td><td>{{ p.confirmed_position ?? '未知' }}</td>
              <td><RouterLink :to="{ path:'/devices', query:{ dtuId:bus.dtuId, panelId:p.device_id } }">{{ p.panel_name }} · {{ p.panel_id }}</RouterLink></td>
              <td :class="p.communication">{{ labels[p.communication] }}</td>
              <td>{{ p.last_success_at ? formatDateTime(p.last_success_at) : '暂无心跳记录' }}</td><td>{{ minutes(p) }}</td>
              <td><RouterLink v-if="p.alert_id" :title="p.alert_title" class="alert-title" :to="'/phase2/alerts?alertId=' + p.alert_id">{{ p.alert_title }}</RouterLink><span v-else>—</span></td>
              <td v-if="admin"><button :title="p.topology_updated_at" @click="confirm(bus,p)">确认位置</button></td>
            </tr>
          </template>
        </tbody>
      </table>
    </div>
  </section>
</template>

<style scoped>
.bus-panel { min-width: 0; padding: 12px; font-size: 13px; }
header { display: flex; align-items: center; gap: 14px; margin-bottom: 10px; }
header span { color: var(--spp-text-muted); }
select { padding: 4px; border: 1px solid var(--spp-border); border-radius: 5px; }
.bus-scroll { max-height: 320px; overflow: auto; }
table { width: 100%; border-spacing: 0; white-space: nowrap; }
td, th { text-align: left; padding: 9px; border-bottom: 1px solid var(--spp-border); }
th { position: sticky; top: 0; background: var(--spp-surface-muted); z-index: 1; }
.summary { background: var(--spp-accent-soft); }
.alert-title { display:inline-block; max-width: 180px; overflow: hidden; white-space: nowrap; text-overflow:ellipsis; vertical-align:middle; }
button, a { cursor: pointer; color: var(--spp-accent); border: none; background: none; padding: 0; }
.ONLINE { color: #00724c; }
.OFFLINE { color: #be263c; }
.PARTIAL { color: #ad5103; }
.EMPTY { color: #69737c; }
.UNKNOWN, .UNREACHABLE { color: #456682; }
</style>
