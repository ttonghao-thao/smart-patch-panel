<script setup lang="ts">
import { Aim, Refresh, Search } from '@element-plus/icons-vue';
import { ElMessage } from 'element-plus';
import { computed, onMounted, onUnmounted, reactive, ref } from 'vue';
import http from '../api/http';
import { useAuthStore } from '../stores/auth';
import { readApiErrorMessage } from '../utils/apiError';
import { commandStatusBadge } from '../utils/controlInterface';
import { formatDateTime } from '../utils/opsMonitor';
import { deviceTypeLabel, peerLabel, portStateMeta, verificationReasonText } from '../utils/portOverview';

type DataRow = Record<string, any>;
type CommandResult = {
  commandId: number;
  commandNo: string;
  publish: { mqttTopic: string; mqttMsgId: string; status: string };
};

const auth = useAuthStore();
const loading = ref(false);
const detailLoading = ref(false);
const ledSubmitting = ref(false);
const drawerVisible = ref(false);
const options = reactive({ buildings: [] as DataRow[], floors: [] as DataRow[], rooms: [] as DataRow[], racks: [] as DataRow[], models: [] as DataRow[] });
const filters = reactive({
  buildingId: undefined as number | undefined,
  floorId: undefined as number | undefined,
  roomId: undefined as number | undefined,
  rackId: undefined as number | undefined,
  deviceType: '',
  modelId: undefined as number | undefined,
  state: '',
  keyword: '',
  abnormalOnly: false
});
const devices = ref<DataRow[]>([]);
const summary = ref<DataRow>({});
const refreshedAt = ref('');
const selectedPort = ref<DataRow>();
const ledMode = ref('BLINK_BLUE');
const dispatchResult = ref<CommandResult>();
const commandStatus = ref<DataRow>();
const polling = ref(false);
const pollTimedOut = ref(false);
let pollTimer: ReturnType<typeof setInterval> | undefined;
let pollStartedAt = 0;
const POLL_INTERVAL = 2000;
const POLL_TIMEOUT = 60000;

const canControlLed = computed(() =>
  ['SUPER_ADMIN', 'ADMIN', 'OPERATOR'].includes(String(auth.user?.role || '').toUpperCase())
);
const availableFloors = computed(() => options.floors.filter((item) => !filters.buildingId || Number(item.buildingId) === filters.buildingId));
const availableRooms = computed(() => options.rooms.filter((item) => !filters.floorId || Number(item.floorId) === filters.floorId));
const availableRacks = computed(() => options.racks.filter((item) => !filters.roomId || Number(item.roomId) === filters.roomId));
const availableModels = computed(() => options.models.filter((item) => !filters.deviceType || item.deviceType === filters.deviceType));
const currentCommandBadge = computed(() => commandStatusBadge(
  pollTimedOut.value ? 'timeout' : commandStatus.value?.status || (polling.value ? 'running' : 'pending')
));

function onBuildingChange() {
  filters.floorId = undefined;
  filters.roomId = undefined;
  filters.rackId = undefined;
}

function onFloorChange() {
  filters.roomId = undefined;
  filters.rackId = undefined;
}

function onRoomChange() {
  filters.rackId = undefined;
}

function onDeviceTypeChange() {
  filters.modelId = undefined;
}

async function loadOptions() {
  const { data } = await http.get('/port-overview/options');
  options.buildings = data.buildings || [];
  options.floors = data.floors || [];
  options.rooms = data.rooms || [];
  options.racks = data.racks || [];
  options.models = data.models || [];
}

async function loadOverview() {
  loading.value = true;
  try {
    const { data } = await http.get('/port-overview', { params: {
      ...filters,
      keyword: filters.keyword.trim() || undefined,
      deviceType: filters.deviceType || undefined,
      state: filters.state || undefined
    } });
    devices.value = data.devices || [];
    summary.value = data.summary || {};
    refreshedAt.value = data.refreshedAt || '';
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, '端口状态加载失败'));
  } finally {
    loading.value = false;
  }
}

async function initialize() {
  loading.value = true;
  try {
    await loadOptions();
    await loadOverview();
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, '端口管理初始化失败'));
  } finally {
    loading.value = false;
  }
}

async function openPort(port: DataRow) {
  drawerVisible.value = true;
  selectedPort.value = port;
  dispatchResult.value = undefined;
  commandStatus.value = undefined;
  pollTimedOut.value = false;
  stopPolling();
  await loadDetail(Number(port.id));
}

async function loadDetail(portId = Number(selectedPort.value?.id)) {
  if (!portId) return;
  detailLoading.value = true;
  try {
    const { data } = await http.get(`/port-overview/ports/${portId}`);
    selectedPort.value = data;
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, '端口详情加载失败'));
  } finally {
    detailLoading.value = false;
  }
}

async function submitLed() {
  if (!selectedPort.value?.id) return;
  ledSubmitting.value = true;
  dispatchResult.value = undefined;
  commandStatus.value = undefined;
  pollTimedOut.value = false;
  stopPolling();
  try {
    const { data } = await http.post<CommandResult>(`/port-overview/ports/${selectedPort.value.id}/led`, { ledMode: ledMode.value });
    dispatchResult.value = data;
    ElMessage.success(`LED 指令 ${data.commandNo} 已发布，等待 DTU 7.11 response`);
    startPolling(data.commandId);
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, { fallback: 'LED 指令下发失败', forbidden: '当前账号没有 LED 定位权限' }));
  } finally {
    ledSubmitting.value = false;
  }
}

async function loadCommandStatus() {
  if (!dispatchResult.value?.commandId) return;
  try {
    const { data } = await http.get(`/port-overview/commands/${dispatchResult.value.commandId}`);
    commandStatus.value = data;
    if (data.terminal) {
      stopPolling();
      await loadDetail();
    } else if (Date.now() - pollStartedAt > POLL_TIMEOUT) {
      pollTimedOut.value = true;
      stopPolling();
    }
  } catch (error) {
    stopPolling();
    ElMessage.error(readApiErrorMessage(error, 'LED 指令状态查询失败'));
  }
}

function startPolling(commandId: number) {
  if (!commandId) return;
  stopPolling();
  polling.value = true;
  pollTimedOut.value = false;
  pollStartedAt = Date.now();
  void loadCommandStatus();
  pollTimer = setInterval(() => void loadCommandStatus(), POLL_INTERVAL);
}

function stopPolling() {
  if (pollTimer) clearInterval(pollTimer);
  pollTimer = undefined;
  polling.value = false;
}

function portGridStyle(device: DataRow) {
  return { gridTemplateColumns: `repeat(${Math.max(1, Number(device.columnCount || 12))}, minmax(112px, 1fr))` };
}

function portPosition(port: DataRow, index: number) {
  const style: Record<string, string> = {};
  if (port.colNo) style.gridColumn = String(port.colNo);
  if (port.rowNo) style.gridRow = String(port.rowNo);
  if (!port.colNo && !port.rowNo) style.order = String(index);
  return style;
}

function stateClass(state: unknown) {
  return `state-${String(state || 'UNKNOWN').toLowerCase()}`;
}

function deviceRuntime(device: DataRow) {
  if (device.deviceType === 'ELECTRONIC_PATCH_PANEL') return device.panelOnline ? '在线' : '离线';
  return device.snmpOnlineStatus === 'ONLINE' ? 'SNMP 在线' : `SNMP ${device.snmpOnlineStatus || '未知'}`;
}

function locationLabel(item: DataRow) {
  return [item.buildingName, item.floorName, item.roomName, item.rackCode, item.startU ? `U${item.startU}` : ''].filter(Boolean).join(' / ') || '未上架';
}

function resetFilters() {
  Object.assign(filters, { buildingId: undefined, floorId: undefined, roomId: undefined, rackId: undefined, deviceType: '', modelId: undefined, state: '', keyword: '', abnormalOnly: false });
  void loadOverview();
}

onMounted(initialize);
onUnmounted(stopPolling);
</script>

<template>
  <section class="port-overview-page" v-loading="loading">
    <div class="overview-heading">
      <div>
        <div class="heading-line"><strong>具体设备实例端口状态与定位</strong><el-tag type="info" effect="plain">数据只读 · LED 定位受控</el-tag></div>
        <span>端口布局来源于设备型号模板；规划链路通过配线架 RFID 与交换机 SNMP 两路证据联合核验。</span>
      </div>
      <div class="refresh-box"><span>上次读取：{{ formatDateTime(refreshedAt) }}</span><el-button :icon="Refresh" :loading="loading" @click="loadOverview">刷新数据</el-button></div>
    </div>

    <div class="summary-grid">
      <div class="summary-card"><span>配线架</span><strong>{{ summary.patchPanels || 0 }}</strong></div>
      <div class="summary-card"><span>交换机</span><strong>{{ summary.switches || 0 }}</strong></div>
      <div class="summary-card"><span>端口总数</span><strong>{{ summary.ports || 0 }}</strong></div>
      <div class="summary-card correct"><span>核验通过</span><strong>{{ summary.correct || 0 }}</strong></div>
      <div class="summary-card error"><span>错误</span><strong>{{ summary.error || 0 }}</strong></div>
      <div class="summary-card unknown"><span>未知</span><strong>{{ summary.unknown || 0 }}</strong></div>
      <div class="summary-card pending"><span>核验中</span><strong>{{ summary.pending || 0 }}</strong></div>
      <div class="summary-card idle"><span>空闲</span><strong>{{ summary.idle || 0 }}</strong></div>
    </div>

    <section class="filters-panel">
      <div class="filter-row">
        <el-select v-model="filters.buildingId" clearable filterable placeholder="楼栋" @change="onBuildingChange"><el-option v-for="item in options.buildings" :key="item.id" :label="`${item.code} / ${item.name}`" :value="Number(item.id)" /></el-select>
        <el-select v-model="filters.floorId" clearable filterable placeholder="楼层" :disabled="!filters.buildingId" @change="onFloorChange"><el-option v-for="item in availableFloors" :key="item.id" :label="item.name" :value="Number(item.id)" /></el-select>
        <el-select v-model="filters.roomId" clearable filterable placeholder="配线间" :disabled="!filters.floorId" @change="onRoomChange"><el-option v-for="item in availableRooms" :key="item.id" :label="`${item.code} / ${item.name}`" :value="Number(item.id)" /></el-select>
        <el-select v-model="filters.rackId" clearable filterable placeholder="机柜" :disabled="!filters.roomId"><el-option v-for="item in availableRacks" :key="item.id" :label="`${item.code} / ${item.name}`" :value="Number(item.id)" /></el-select>
      </div>
      <div class="filter-row">
        <el-select v-model="filters.deviceType" clearable placeholder="设备类型" @change="onDeviceTypeChange"><el-option label="配线架" value="ELECTRONIC_PATCH_PANEL" /><el-option label="交换机" value="SWITCH" /></el-select>
        <el-select v-model="filters.modelId" clearable filterable placeholder="设备型号" :disabled="!filters.deviceType"><el-option v-for="item in availableModels" :key="item.id" :label="item.modelCode" :value="Number(item.id)" /></el-select>
        <el-select v-model="filters.state" clearable placeholder="综合状态"><el-option label="核验通过" value="CORRECT" /><el-option label="错误" value="ERROR" /><el-option label="未知" value="UNKNOWN" /><el-option label="核验中" value="PENDING" /><el-option label="空闲" value="IDLE" /></el-select>
        <el-input v-model="filters.keyword" clearable :prefix-icon="Search" placeholder="设备ID / 端口 / 信息点" @keyup.enter="loadOverview" />
        <el-checkbox v-model="filters.abnormalOnly">只看异常</el-checkbox>
        <el-button type="primary" @click="loadOverview">查询</el-button>
        <el-button @click="resetFilters">重置</el-button>
      </div>
    </section>

    <el-empty v-if="!devices.length && !loading" description="当前筛选范围内没有具体设备端口" />
    <section v-for="device in devices" :key="device.deviceDbId" class="device-panel">
      <header class="device-header">
        <div class="device-identity">
          <strong>{{ deviceTypeLabel(device.deviceType) }} · {{ device.deviceId }}</strong>
          <el-tag size="small" :type="deviceRuntime(device).includes('在线') ? 'success' : 'warning'">{{ deviceRuntime(device) }}</el-tag>
          <span>{{ device.modelCode || '未配置型号' }} · {{ device.portCount }} 口</span>
        </div>
        <div class="device-runtime">
          <span>{{ locationLabel(device) }}</span>
          <template v-if="device.deviceType === 'ELECTRONIC_PATCH_PANEL'">
            <span>DTU {{ device.dtuCode || '—' }} · address={{ device.panelAddress ?? '—' }} · position={{ device.panelPosition ?? '—' }}</span>
            <span>最后 MQTT：{{ formatDateTime(device.panelLastSeenAt) }}</span>
          </template>
          <template v-else><span>最后 SNMP：{{ formatDateTime(device.switchLastPollTime) }}</span></template>
        </div>
      </header>
      <div class="port-grid-scroll">
        <div class="port-grid" :style="portGridStyle(device)">
          <button v-for="(port, index) in device.ports" :key="port.id" type="button" class="port-card" :class="stateClass(port.state)" :style="portPosition(port, index)" @click="openPort(port)">
            <div class="port-card__title"><strong>{{ port.businessPortId }}</strong><span>{{ port.portName }}</span><i /></div>
            <template v-if="device.deviceType === 'ELECTRONIC_PATCH_PANEL'">
              <span>信息点：{{ port.infoPointCode || '—' }}</span>
              <span>交换机：{{ peerLabel(port) }}</span>
            </template>
            <template v-else><span>配线架：{{ peerLabel(port) }}</span><span>SNMP：{{ port.adminStatus || 'UNKNOWN' }} / {{ port.operStatus || 'UNKNOWN' }}</span></template>
            <el-tag size="small" :type="portStateMeta(port.state).type" effect="dark">{{ portStateMeta(port.state).label }}</el-tag>
          </button>
        </div>
      </div>
    </section>

    <el-drawer v-model="drawerVisible" size="620px" destroy-on-close title="端口详情" @closed="stopPolling">
      <section v-if="selectedPort" class="detail-drawer" v-loading="detailLoading">
        <div class="detail-title"><div><strong>{{ selectedPort.deviceId }} / {{ selectedPort.portName }}</strong><span>端口号 {{ selectedPort.businessPortId }}</span></div><el-tag :type="portStateMeta(selectedPort.state).type" effect="dark">{{ portStateMeta(selectedPort.state).label }}</el-tag></div>

        <section class="detail-section"><h3>基本信息</h3><dl class="detail-list"><div><dt>设备类型</dt><dd>{{ deviceTypeLabel(selectedPort.deviceType) }}</dd></div><div><dt>设备型号</dt><dd>{{ selectedPort.modelCode || '—' }}</dd></div><div><dt>端口类型 / 速率</dt><dd>{{ selectedPort.portType || '—' }} / {{ selectedPort.speed || selectedPort.speedMbps || '—' }}</dd></div><div><dt>完整位置</dt><dd>{{ locationLabel(selectedPort) }}</dd></div><div><dt>模板位置</dt><dd>第 {{ selectedPort.rowNo || '—' }} 行 / 第 {{ selectedPort.colNo || '—' }} 列</dd></div></dl><p class="section-note">端口位置来自【系统 > 设备端口管理】中的型号模板，本页不能修改。</p></section>

        <section class="detail-section"><h3>规划与核验证据</h3><div class="relation-grid"><div><strong>规划关系 · {{ selectedPort.plannedStatus }}</strong><span>来源：{{ selectedPort.plannedSource || '—' }}</span><span>对端：{{ peerLabel(selectedPort) }}</span><span>信息点：{{ selectedPort.infoPointCode || '—' }}</span></div><div><strong>联合核验 · {{ portStateMeta(selectedPort.state).label }}</strong><span>原因：{{ verificationReasonText(selectedPort.verificationReasonCode) }}</span><span>原因码：{{ selectedPort.verificationReasonCode || '—' }}</span><span>证据级别：{{ selectedPort.verificationLevel || '—' }}</span><span>jumper_uid：{{ selectedPort.jumperUid || '—' }}</span><span>核验时间：{{ formatDateTime(selectedPort.verifiedAt) }}</span></div></div><p class="section-note">“核验通过”表示规划配线架端口检测到有效 RFID，且规划交换机端口的 SNMP operStatus=UP；交换机不识别跳线 UID，因此两条跳线交叉时仍可能同时通过，不能视为精确实际链路。</p></section>

        <section class="detail-section"><h3>原始状态</h3><dl class="detail-list"><div><dt>MQTT</dt><dd>{{ selectedPort.mqttStatus || '—' }}</dd></div><div><dt>SNMP admin / oper</dt><dd>{{ selectedPort.adminStatus || '—' }} / {{ selectedPort.operStatus || '—' }}</dd></div><div><dt>活动端口告警</dt><dd>{{ selectedPort.activeAlarmType || '—' }}</dd></div><div><dt>最后 MQTT</dt><dd>{{ formatDateTime(selectedPort.mqttLastSeenAt) }}</dd></div><div><dt>最后 SNMP</dt><dd>{{ formatDateTime(selectedPort.portLastPollTime || selectedPort.switchLastPollTime) }}</dd></div></dl></section>

        <section v-if="selectedPort.deviceType === 'ELECTRONIC_PATCH_PANEL'" class="detail-section led-section"><h3>LED 定位</h3><p class="section-note">只控制当前真实配线架端口。发布成功不等于设备执行成功，最终以 7.11 response 为准。</p><div v-if="canControlLed" class="led-actions"><el-select v-model="ledMode"><el-option label="蓝灯闪烁" value="BLINK_BLUE" /><el-option label="红灯闪烁" value="BLINK_RED" /><el-option label="绿灯闪烁" value="BLINK_GREEN" /><el-option label="关闭" value="OFF" /></el-select><el-button type="primary" :icon="Aim" :loading="ledSubmitting" :disabled="!selectedPort.ledAvailable" @click="submitLed">下发 LED 定位</el-button></div><el-alert v-if="canControlLed && !selectedPort.ledAvailable" type="warning" :closable="false" title="DTU 或配线架离线，当前不能下发 LED 指令" /><el-alert v-else-if="!canControlLed" type="warning" :closable="false" title="当前账号只可查看，没有 LED 定位权限" />
          <div v-if="dispatchResult" class="command-result"><div><strong>{{ dispatchResult.commandNo }}</strong><el-tag :type="currentCommandBadge.type">{{ currentCommandBadge.label }}</el-tag></div><span>MQTT Msg ID：{{ dispatchResult.publish.mqttMsgId }}</span><span>Topic：{{ dispatchResult.publish.mqttTopic }}</span><span v-if="commandStatus">结果：{{ commandStatus.resultMessage || commandStatus.errorMessage || '等待响应' }}</span><span v-if="commandStatus?.errorCode != null">错误码：{{ commandStatus.errorCode }}</span><span v-if="commandStatus?.publishedAt">发布时间：{{ formatDateTime(commandStatus.publishedAt) }}</span><span v-if="commandStatus?.respondedAt">响应时间：{{ formatDateTime(commandStatus.respondedAt) }}</span><span v-if="commandStatus?.finishedAt">完成时间：{{ formatDateTime(commandStatus.finishedAt) }}</span><span v-if="pollTimedOut">前端等待已满 60 秒，可继续手动查询后端命令记录。</span><ol v-if="commandStatus?.logs?.length" class="command-logs"><li v-for="(log, index) in commandStatus.logs" :key="index"><el-tag size="small" :type="commandStatusBadge(log.status).type">{{ commandStatusBadge(log.status).label }}</el-tag><span>{{ log.message || '—' }} · {{ formatDateTime(log.created_at) }}</span></li></ol><el-button size="small" @click="loadCommandStatus">查询结果</el-button></div>
          <el-table v-if="selectedPort.ledCommands?.length" :data="selectedPort.ledCommands" size="small" empty-text="暂无 LED 命令"><el-table-column prop="commandNo" label="最近命令" min-width="170" /><el-table-column prop="issuedBy" label="操作人" width="100" /><el-table-column prop="status" label="状态" width="90" /><el-table-column label="时间" min-width="150"><template #default="scope">{{ formatDateTime(scope.row.createdAt) }}</template></el-table-column></el-table>
        </section>

        <section class="detail-section"><h3>事件</h3><el-table :data="selectedPort.events || []" size="small" empty-text="暂无 CONNECT / DISCONNECT / MOVE 事件"><el-table-column prop="eventType" label="类型" width="110" /><el-table-column prop="jumperUid" label="jumper_uid" min-width="150" /><el-table-column label="时间" min-width="160"><template #default="scope">{{ formatDateTime(scope.row.receivedAt) }}</template></el-table-column></el-table></section>
        <section class="detail-section"><h3>告警</h3><el-table :data="selectedPort.alarms || []" size="small" empty-text="暂无端口级告警"><el-table-column prop="severity" label="级别" width="90" /><el-table-column prop="title" label="告警" min-width="160" /><el-table-column prop="status" label="状态" width="100" /><el-table-column label="最近发生" min-width="160"><template #default="scope">{{ formatDateTime(scope.row.lastSeenAt) }}</template></el-table-column></el-table></section>
      </section>
    </el-drawer>
  </section>
</template>

<style scoped>
.port-overview-page{display:flex;flex-direction:column;gap:16px;min-width:0}.overview-heading,.heading-line,.refresh-box,.filter-row,.device-header,.device-identity,.device-runtime,.port-card__title,.detail-title,.led-actions,.command-result>div{display:flex;align-items:center;gap:10px}.overview-heading,.device-header,.detail-title{justify-content:space-between}.overview-heading>div:first-child{display:grid;gap:5px}.heading-line strong{font-size:18px}.overview-heading span,.refresh-box span,.device-runtime span,.section-note{color:var(--el-text-color-secondary);font-size:12px}.summary-grid{display:grid;grid-template-columns:repeat(7,minmax(100px,1fr));gap:10px}.summary-card{padding:12px 14px;border:1px solid var(--el-border-color-light);border-radius:8px;background:var(--el-bg-color);display:flex;justify-content:space-between;align-items:center}.summary-card strong{font-size:22px}.summary-card.correct strong{color:var(--el-color-success)}.summary-card.error strong{color:var(--el-color-danger)}.summary-card.unknown strong{color:var(--el-color-warning)}.summary-card.idle strong{color:var(--el-text-color-secondary)}.filters-panel{padding:14px;border:1px solid var(--el-border-color-light);border-radius:8px;background:var(--el-fill-color-blank);display:grid;gap:10px}.filter-row{flex-wrap:wrap}.filter-row .el-select{width:150px}.filter-row .el-input{width:250px}.device-panel{border:1px solid var(--el-border-color);border-radius:10px;background:var(--el-bg-color);overflow:hidden}.device-header{padding:13px 16px;background:var(--el-fill-color-lighter)}.device-identity strong{font-size:16px}.device-runtime{justify-content:flex-end;flex-wrap:wrap}.port-grid-scroll{overflow-x:auto;padding:14px}.port-grid{display:grid;gap:8px;min-width:max-content}.port-card{appearance:none;text-align:left;border:1px solid var(--el-border-color);border-left-width:4px;border-radius:7px;background:#fff;padding:9px;display:grid;gap:5px;min-height:112px;color:var(--el-text-color-primary);cursor:pointer}.port-card:hover{box-shadow:0 3px 12px rgba(31,45,61,.13);transform:translateY(-1px)}.port-card span{font-size:11px;color:var(--el-text-color-secondary);overflow:hidden;text-overflow:ellipsis;white-space:nowrap}.port-card__title strong{font-size:17px}.port-card__title span{flex:1}.port-card__title i{width:8px;height:8px;border-radius:50%;background:currentColor}.state-correct{border-left-color:var(--el-color-success);color:var(--el-color-success)}.state-error{border-left-color:var(--el-color-danger);color:var(--el-color-danger);background:var(--el-color-danger-light-9)}.state-unknown{border-left-color:var(--el-color-warning);color:var(--el-color-warning)}.state-idle{border-left-color:var(--el-text-color-placeholder);color:var(--el-text-color-placeholder)}.detail-drawer{display:grid;gap:14px}.detail-title>div{display:grid;gap:3px}.detail-title strong{font-size:18px}.detail-title span{font-size:12px;color:var(--el-text-color-secondary)}.detail-section{padding:14px;border:1px solid var(--el-border-color-light);border-radius:8px}.detail-section h3{margin:0 0 12px;font-size:15px}.detail-list{display:grid;grid-template-columns:1fr 1fr;gap:10px;margin:0}.detail-list div{display:grid;gap:3px}.detail-list dt{font-size:12px;color:var(--el-text-color-secondary)}.detail-list dd{margin:0;font-size:13px}.section-note{margin:10px 0 0;line-height:1.6}.relation-grid{display:grid;grid-template-columns:1fr 1fr;gap:10px}.relation-grid>div,.command-result{padding:11px;border-radius:7px;background:var(--el-fill-color-lighter);display:grid;gap:6px}.relation-grid span,.command-result span{font-size:12px;color:var(--el-text-color-secondary);word-break:break-all}.led-section{display:grid;gap:10px}.led-actions{align-items:stretch}.led-actions .el-select{flex:1}.command-result>div{justify-content:space-between}.command-result .el-button{justify-self:start}.command-logs{display:grid;gap:6px;margin:2px 0;padding:0;list-style:none}.command-logs li{display:flex;align-items:center;gap:8px}@media(max-width:1100px){.summary-grid{grid-template-columns:repeat(4,minmax(100px,1fr))}.overview-heading,.device-header{align-items:flex-start;flex-direction:column}.device-runtime{justify-content:flex-start}}@media(max-width:700px){.summary-grid{grid-template-columns:repeat(2,minmax(100px,1fr))}.filter-row .el-select,.filter-row .el-input{width:100%}.detail-list,.relation-grid{grid-template-columns:1fr}}
.state-pending{border-left-color:var(--el-color-primary);color:var(--el-color-primary)}
</style>
