<script setup lang="ts">
import { computed, onUnmounted, ref } from 'vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import { readApiErrorMessage } from '../utils/apiError';
import http from '../api/http';
import { useAuthStore } from '../stores/auth';
import { formatDateTime } from '../utils/opsMonitor';

type Panel = {
  id: number | null; panel_id?: string; device_id?: number;
  runtime_missing?: boolean; can_delete?: boolean; last_online_at?: string;
  register_missing?: boolean; communication: string;
  address?: number; position?: number; confirmed_position?: number;
};
type Bus = {
  dtuId: number; code: string; panels: Panel[]; dtuStatus: string;
  online: number; offline: number; unknown: number;
  controller: {
    customerId: string; deviceId?: number; rack?: string; startU?: number;
    lastOnlineAt?: string; canDelete: boolean;
  };
};
type Cascade = { summary: Bus; warning?: string };
const props = defineProps<{ offlineOnly: boolean }>();
const emit = defineEmits<{ deleted: [] }>();
const auth = useAuthStore();
const canEdit = computed(() => ['ADMIN', 'SUPER_ADMIN', 'OPERATOR'].includes(auth.user?.role || ''));
const labels: Record<string, string> = { ONLINE: '在线', OFFLINE: '离线', UNKNOWN: '未知', UNREACHABLE: '上级不可达' };
const filter = ref('');
const cascades = ref<Cascade[]>([]);
const rows = computed(() => cascades.value.filter(({ summary }) => !props.offlineOnly || summary.dtuStatus === 'OFFLINE'));
const expanded = ref(new Set<number>());
const stale = ref(false);
const deleting = ref(false);
const editing = ref<{ bus: Bus; panel: Panel }>();
const position = ref<number>();
const saving = ref(false);
let request: AbortController | undefined;
async function refresh(force = false) {
  if (request && !force) return;
  request?.abort();
  const current = new AbortController();
  request = current;
  try {
    const { data } = await http.get<Cascade[]>('/dtu-ports/cascades', { signal: current.signal });
    if (current.signal.aborted) return;
    cascades.value = data;
    stale.value = false;
  } catch {
    if (!current.signal.aborted) stale.value = true;
  } finally {
    if (request === current) request = undefined;
  }
}
void refresh();
const timer = window.setInterval(() => refresh(), 15000);
onUnmounted(() => { request?.abort(); window.clearInterval(timer); });
function toggle(id: number) {
  if (expanded.value.has(id)) expanded.value.delete(id);
  else expanded.value.add(id);
}
function visiblePanels(bus: Bus) {
  return bus.panels.filter(p => !filter.value || p.communication === filter.value);
}
async function deleteOffline(bus: Bus, panel?: Panel) {
  const id = panel ? panel.device_id : bus.controller.deviceId;
  if (!id || deleting.value || stale.value || !canEdit.value) return;
  const target = panel ? '配线架 ' + panel.panel_id : 'DTU ' + bus.code;
  const scope = panel ? '该配线架' : '该 DTU 和全部归属配线架';
  deleting.value = true;
  try {
    await ElMessageBox.confirm(
      `确认删除 ${target}（客户 ${bus.controller.customerId}）？将清理${scope}、端口和关联链路。设备再次上报后可能重新登记。`,
      panel ? '删除离线配线架' : '删除离线 DTU', { type: 'warning', confirmButtonText: '确认删除', cancelButtonText: '取消' }
    );
    await http.delete(`/devices/${id}/offline`);
    ElMessage.success('已删除' + target);
    emit('deleted');
    await refresh(true);
  } catch (error) {
    if (error !== 'cancel' && error !== 'close') {
      ElMessage.error(readApiErrorMessage(error, '删除失败，请核对通信状态和归属'));
      await refresh(true);
    }
  } finally {
    deleting.value = false;
  }
}
function edit(bus: Bus, panel: Panel) {
  editing.value = { bus, panel };
  position.value = panel.confirmed_position ?? undefined;
}
async function save() {
  const item = editing.value;
  if (!item?.panel.id || saving.value) return;
  saving.value = true;
  try {
    await http.put(`/dtu-ports/${item.bus.dtuId}/panels/${item.panel.id}`, {
      port: 1, position: position.value ?? null
    });
    if (editing.value === item) editing.value = undefined;
    ElMessage.success('已保存安装位置');
    await refresh(true);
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
        <option v-for="(label, state) in labels" :key="state" :value="state">{{ label }}</option>
      </select>
      <span v-if="stale" role="alert">读取失败，数据可能已过期</span>
    </header>
    <div class="bus-scroll">
      <table>
        <thead><tr><th>序号</th><th>DTU_ID</th><th>安装位置</th><th>配线架信息</th><th>通信状态</th><th>最后在线</th><th v-if="canEdit">操作</th></tr></thead>
        <tbody v-for="({ summary: bus, warning }, index) in rows" :key="bus.dtuId">
          <tr class="summary">
            <td>{{ index + 1 }}</td>
            <td><button :aria-expanded="expanded.has(bus.dtuId)" :title="bus.controller.customerId" @click="toggle(bus.dtuId)">
              <span aria-hidden="true">{{ expanded.has(bus.dtuId) ? '▾' : '▸' }}</span> {{ bus.code }}
            </button></td>
            <td>{{ bus.controller.rack || '—' }}{{ bus.controller.startU ? ' · ' + bus.controller.startU + 'U' : '' }}</td>
            <td>在线 {{ bus.online }} · 离线 {{ bus.offline }} · 未知 {{ bus.unknown }}</td>
            <td :class="bus.dtuStatus">{{ labels[bus.dtuStatus] || '未知' }}</td>
            <td>{{ bus.controller.lastOnlineAt ? formatDateTime(bus.controller.lastOnlineAt) : '—' }}</td>
            <td v-if="canEdit"><button v-if="bus.dtuStatus === 'OFFLINE' && bus.controller.canDelete && bus.controller.deviceId"
              class="delete" :disabled="deleting || stale" @click="deleteOffline(bus)">删除</button></td>
          </tr>
          <tr v-if="expanded.has(bus.dtuId)">
            <td class="details" :colspan="canEdit ? 7 : 6">
              <el-alert v-if="warning" type="warning" :closable="false" :title="warning" />
              <table>
                <thead><tr><th>配线架编号</th><th>级联地址</th><th>安装位置</th><th>通信状态</th><th>最后在线</th><th v-if="canEdit">操作</th></tr></thead>
                <tbody>
                  <tr v-for="p in visiblePanels(bus)" :key="p.id ?? 'gap-' + p.address">
                    <td><RouterLink v-if="p.device_id" :to="{ path:'/devices', query:{ dtuId:bus.dtuId, panelId:p.device_id } }">{{ p.panel_id }}</RouterLink>
                      <span v-else>{{ p.panel_id || p.address + '号配线架（注册缺报）' }}</span></td>
                    <td>{{ p.address ?? '—' }}</td>
                    <td><button v-if="canEdit && p.id" title="调整安装位置" :disabled="stale" @click="edit(bus, p)">
                      {{ p.confirmed_position ?? p.position ?? '—' }}{{ p.confirmed_position ? ' · 已确认' : '' }}
                    </button><span v-else>{{ p.confirmed_position ?? p.position ?? '—' }}</span></td>
                    <td :class="p.communication">{{ labels[p.communication] || '未知' }}<small v-if="p.runtime_missing"> · 运行缺报</small></td>
                    <td>{{ p.last_online_at ? formatDateTime(p.last_online_at) : '—' }}</td>
                    <td v-if="canEdit"><button v-if="p.can_delete && p.device_id && p.communication === 'OFFLINE'"
                      class="delete" :disabled="deleting || stale" @click="deleteOffline(bus, p)">删除</button></td>
                  </tr>
                  <tr v-if="!visiblePanels(bus).length"><td :colspan="canEdit ? 6 : 5">{{ filter ? '无匹配配线架' : '暂无配线架' }}</td></tr>
                </tbody>
              </table>
            </td>
          </tr>
        </tbody>
      </table>
    </div>
    <el-dialog :model-value="!!editing" title="调整配线架安装位置" width="390px" @close="editing = undefined">
      <p>{{ editing?.panel.panel_id }} · 级联地址 {{ editing?.panel.address }} · 上报位置 {{ editing?.panel.position ?? '—' }}</p>
      <el-input-number v-model="position" :min="1" :max="128" :precision="0" placeholder="沿用上报位置" />
      <p>清空后恢复显示设备上报位置。</p>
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
select { padding: 4px; border: 1px solid var(--spp-border); border-radius: 5px; }
.bus-scroll { max-height: 440px; overflow: auto; }
table { width: 100%; border-spacing: 0; white-space: nowrap; }
td, th { text-align: left; padding: 9px; border-bottom: 1px solid var(--spp-border); }
th { background: var(--spp-surface-muted); }
.bus-scroll > table > thead th { position: sticky; top: 0; z-index: 1; }
.summary { background: var(--spp-accent-soft); }
.details { padding: 8px 12px 12px 36px; }
button, a { cursor: pointer; color: var(--spp-accent); border: none; background: none; padding: 0; font: inherit; }
button:disabled { opacity: .5; cursor: not-allowed; }
.ONLINE { color: #00724c; }
.delete, .OFFLINE { color: #be263c; }
.UNKNOWN, .UNREACHABLE { color: #456682; }
</style>
