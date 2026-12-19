<script setup lang="ts">
import { computed, onUnmounted, ref, watch } from 'vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import { readApiErrorMessage } from '../utils/apiError';
import http from '../api/http';
import { useAuthStore } from '../stores/auth';
import { formatDateTime } from '../utils/opsMonitor';

type Panel = {
  id: number | null; panel_id?: string; panel_name?: string; device_id?: number;
  runtime_missing?: boolean; can_delete?: boolean; last_online_at?: string;
  register_missing?: boolean; register_online?: boolean; communication: string;
  address?: number; management_port?: number; position?: number; confirmed_position?: number; last_success_at?: string; offline_since?: string; topology_updated_at?: string;
  status_sample_ms?: number; alert_id?: number; alert_title?: string;
};
type Bus = {
  dtuId: number; code: string; expected?: number; panels: Panel[];
  state: string; online: number; offline: number; unknown: number;
};
const props = defineProps<{ dtuId: number }>();
const emit = defineEmits<{ deleted: [] }>();
const deleting = ref(false);
const auth = useAuthStore();
const canEdit = computed(() => ['ADMIN','SUPER_ADMIN','OPERATOR'].includes(auth.user?.role || ''));
const labels: Record<string,string> = { ONLINE: '在线', OFFLINE: '离线', UNKNOWN: '状态未知',
  UNREACHABLE: '上级不可达', PARTIAL: '部分在线', EMPTY: '未连接配线架' };
const filter = ref('');
const rows = ref<Bus[]>([]);
const stale = ref(false);
const clock = ref(Date.now());
const warning = ref('');
const editing = ref<Panel>();
const port = ref<number>();
const position = ref<number>();
const saving = ref(false);
let request: AbortController | undefined;
async function refresh() {
  if (request) return;
  const current = new AbortController();
  request = current;
  try {
    const { data } = await http.get<{ summary: Bus; warning?: string }>(`/dtu-ports/${props.dtuId}/cascade`, { signal: current.signal });
    if (current.signal.aborted) return;
    rows.value = [data.summary];
    warning.value = data.warning || '';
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
  warning.value = '';
  editing.value = undefined;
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
async function deleteOffline(bus: Bus, panel: Panel) {
  if (deleting.value || !panel.device_id || !panel.can_delete || stale.value) return;
  deleting.value = true;
  try {
    await ElMessageBox.confirm(
      `确认删除 ${bus.code} 的 ${panel.address} 号配线架（${panel.panel_id}）？将清理该资产、端口和关联链路，并复核离线告警。设备再次上报后可能重新登记。`,
      '删除离线配线架', { type: 'warning', confirmButtonText: '确认删除', cancelButtonText: '取消' }
    );
    if (bus.dtuId !== props.dtuId) return;
    await http.delete(`/devices/${panel.device_id}/offline`);
    ElMessage.success('已删除离线配线架');
    emit('deleted');
    request?.abort();
    request = undefined;
    await refresh();
  } catch (error) {
    if (error !== 'cancel' && error !== 'close') {
      ElMessage.error(readApiErrorMessage(error, '删除失败，请核对配线架通信状态和归属'));
      await refresh();
    }
  } finally {
    deleting.value = false;
  }
}
function edit(panel: Panel) {
  editing.value = panel;
  port.value = panel.management_port ?? undefined;
  position.value = panel.confirmed_position ?? undefined;
}
async function save() {
  const panel = editing.value;
  if (!panel?.id || saving.value) return;
  saving.value = true;
  try {
    await http.put(`/dtu-ports/${props.dtuId}/panels/${panel.id}`, {
      port: port.value ?? null, position: position.value ?? null
    });
    if (editing.value !== panel) return;
    editing.value = undefined;
    ElMessage.success('已保存，通信状态仍按设备上报判断');
    request?.abort();
    request = undefined;
    await refresh();
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, '保存失败，请核对设备归属和位置'));
  } finally {
    saving.value = false;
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
      <span v-else>按地址排序 · 管理口和安装位置选填</span>
    </header>
    <el-alert v-if="warning" type="warning" :closable="false" :title="warning" />
    <div class="bus-scroll">
      <table>
        <thead><tr><th>所属 DTU</th><th>管理口</th><th>级联地址</th><th>安装位置</th><th>配线架 / 编号</th><th>通信状态</th><th>最近上报 / 最后在线</th><th>离线时长</th><th>活跃告警</th><th v-if="canEdit">操作</th></tr></thead>
        <tbody v-for="bus in rows" :key="bus.dtuId">
          <tr class="summary">
            <td>{{ bus.code }}</td>
            <td colspan="3">预期 {{ bus.expected ?? '—' }} 台 · 已关联 {{ bus.panels.filter(p => p.id != null).length }} 台</td>
            <td>在线 {{ bus.online }} · 离线 {{ bus.offline }} · 未知 {{ bus.unknown }}</td>
            <td :class="bus.state">{{ ['ONLINE','OFFLINE'].includes(bus.state) ? '全部' : '' }}{{ labels[bus.state] }}</td>
            <td><span title="配线架最近状态上报">{{ lastReport(bus) }}</span></td>
            <td colspan="2">{{ bus.panels.filter(p => p.alert_id).length }} 台涉及告警</td>
            <td v-if="canEdit"></td>
          </tr>
          <tr v-for="p in bus.panels.filter(item => !filter || item.communication === filter)" :key="p.id ?? 'gap-' + p.address">
            <td>{{ bus.code }}</td><td>{{ p.management_port ?? '—' }}</td><td>{{ p.address ?? '—' }}</td>
            <td>{{ p.confirmed_position ?? p.position ?? '—' }}{{ p.confirmed_position ? ' · 已确认' : '' }}</td>
            <td><RouterLink v-if="p.device_id" :to="{ path:'/devices', query:{ dtuId:bus.dtuId, panelId:p.device_id } }">{{ p.panel_name && p.panel_name !== p.panel_id ? p.panel_name + ' · ' : '' }}{{ p.panel_id }}</RouterLink>
              <span v-else>{{ p.panel_id || p.address + '号配线架（注册缺报）' }}</span>
            </td>
            <td :class="p.communication">{{ labels[p.communication] }}<small v-if="p.runtime_missing"> · 运行缺报</small><small v-else-if="p.register_missing || p.register_online"> · {{ p.register_missing ? '注册缺报' : '注册上报' }}</small></td>
            <td>{{ p.last_online_at ? formatDateTime(p.last_online_at) : '暂无心跳记录' }}</td><td>{{ minutes(p) }}</td>
            <td><RouterLink v-if="p.alert_id" :title="p.alert_title" class="alert-title" :to="'/phase2/alerts?alertId=' + p.alert_id">{{ p.alert_title }}</RouterLink><span v-else>—</span></td>
            <td v-if="canEdit">
              <button v-if="p.id != null" :title="p.topology_updated_at" @click="edit(p)">调整</button>
              <button v-if="p.can_delete && p.device_id && p.communication === 'OFFLINE'" class="delete-panel"
                :disabled="deleting || stale" @click="deleteOffline(bus, p)">删除</button>
            </td>
          </tr>
        </tbody>
      </table>
    </div>
    <el-dialog :model-value="!!editing" title="调整配线架安装信息" width="390px" @close="editing = undefined">
      <p>{{ editing?.panel_id }} · 级联地址 {{ editing?.address }} · 上报位置 {{ editing?.position ?? '—' }}</p>
      <el-form label-width="100px">
        <el-form-item label="管理口"><el-input-number v-model="port" :min="1" :max="128" :precision="0" placeholder="未配置" /></el-form-item>
        <el-form-item label="安装位置"><el-input-number v-model="position" :min="1" :max="128" :precision="0" placeholder="沿用上报位置" /></el-form-item>
      </el-form>
      <p>均可留空。清空安装位置后恢复显示设备上报值。</p>
      <template #footer>
        <el-button @click="editing = undefined">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </template>
    </el-dialog>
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
.delete-panel { margin-left: 12px; color: var(--spp-negative); }
.OFFLINE { color: #be263c; }
.PARTIAL { color: #ad5103; }
.EMPTY { color: #69737c; }
.UNKNOWN, .UNREACHABLE { color: #456682; }
</style>
