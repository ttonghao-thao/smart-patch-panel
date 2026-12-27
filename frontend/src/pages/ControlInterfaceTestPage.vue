<script setup lang="ts">
import { Delete, Plus, Refresh, Search, VideoPlay } from '@element-plus/icons-vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import { computed, onMounted, onUnmounted, reactive, ref, watch } from 'vue';
import http from '../api/http';
import { useAuthStore } from '../stores/auth';
import { readApiErrorMessage } from '../utils/apiError';
import { commandStatusBadge } from '../utils/controlInterface';

type CommandName =
  | 'SET_PORT_LED'
  | 'READ_PANEL_STATUS'
  | 'QUERY_JUMPER_STATUS'
  | 'QUERY_ENV_SENSOR'
  | 'SYNC_PORT_MAPPING'
  | 'SYNC_ALL_MAPPING'
  | 'QUERY_DTU_STATUS'
  | 'REBOOT';

interface CommandOption {
  value: CommandName;
  label: string;
}

interface DtuOption {
  id: number;
  dtu_id: string;
  customer_id: string;
  online_status: string;
  firmware_version?: string;
  last_register_at?: string;
}

interface PortOption {
  port_id: number;
  port_name: string;
  status?: string;
  actual_jumper_uid?: string;
  expected_jumper_uid?: string;
}

interface PanelOption {
  panel_id: string;
  address?: number;
  position?: number;
  online: boolean;
  ports: PortOption[];
}

interface MappingRow {
  panelId: string;
  portId?: number;
  jumperUid: string;
}

interface DispatchResult {
  commandId: number;
  commandNo: string;
  commandType: string;
  publish: {
    mqttTopic: string;
    mqttMsgId: string;
    status: string;
  };
}

interface CommandLogEntry {
  status: string;
  message: string | null;
  created_at: string | null;
}

interface CommandResponse {
  topic: string;
  payloadText: string;
}

interface CommandStatus {
  commandId: number;
  commandNo: string;
  commandType: string;
  status: string;
  resultMessage: string | null;
  errorCode: number | null;
  errorMessage: string | null;
  publishedAt: string | null;
  respondedAt: string | null;
  finishedAt: string | null;
  terminal: boolean;
  logs: CommandLogEntry[];
  responses: CommandResponse[];
}

const auth = useAuthStore();
const loading = ref(false);
const topologyLoading = ref(false);
const submitting = ref(false);
const mqttEnabled = ref(false);
const rootTopic = ref('线架系统');
const commands = ref<CommandOption[]>([]);
const dtus = ref<DtuOption[]>([]);
const panels = ref<PanelOption[]>([]);
const dispatchResult = ref<DispatchResult>();
const commandStatus = ref<CommandStatus>();
const polling = ref(false);
const pollTimedOut = ref(false);
const statusLoading = ref(false);
let pollTimer: ReturnType<typeof setInterval> | undefined;
let pollStartedAt = 0;
let resultVersion = 0;
const POLL_INTERVAL = 2000;
const POLL_TIMEOUT = 60000;
const form = reactive({
  dtuId: undefined as number | undefined,
  command: 'QUERY_DTU_STATUS' as CommandName,
  readPanelScope: 'panel' as 'panel' | 'all',
  panelId: '',
  portId: undefined as number | undefined,
  ledMode: 'BLINK_RED',
  jumperUid: '',
  mappings: [] as MappingRow[]
});

const canOperate = computed(() =>
  ['SUPER_ADMIN', 'ADMIN'].includes(String(auth.user?.role || '').toUpperCase())
);
const selectedDtu = computed(() => dtus.value.find((item) => Number(item.id) === form.dtuId));
const selectedPanel = computed(() => panels.value.find((item) => item.panel_id === form.panelId));
const selectedPorts = computed(() => selectedPanel.value?.ports || []);
const needsPanel = computed(() => ['SET_PORT_LED', 'SYNC_PORT_MAPPING'].includes(form.command)
  || (form.command === 'READ_PANEL_STATUS' && form.readPanelScope === 'panel'));
const needsPort = computed(() => ['SET_PORT_LED', 'SYNC_PORT_MAPPING'].includes(form.command));
const commandDescription = computed(() => ({
  SET_PORT_LED: '向真实配线架端口设置 LED 模式，通过 response 主题确认执行结果。',
  READ_PANEL_STATUS: '查询一个配线架或当前 DTU 下全部配线架状态，结果由 patchpanel/.../status 上报。',
  QUERY_JUMPER_STATUS: '查询当前 DTU 下所有配线架的跳线汇总，结果由 jumper/{dtu_id}/status 上报。',
  QUERY_ENV_SENSOR: '查询当前 DTU 环境温湿度，结果由 env/{dtu_id}/sensor 上报。',
  SYNC_PORT_MAPPING: '同步一个真实端口的期望跳线 UID；UID 留空表示清除期望映射。',
  SYNC_ALL_MAPPING: '批量同步当前 DTU 下真实配线架端口的期望映射。',
  QUERY_DTU_STATUS: '查询 DTU 当前状态，结果由 dtu/{dtu_id}/status 上报。',
  REBOOT: '重启当前 DTU。该命令会影响现场设备运行，提交前需要二次确认。'
})[form.command]);

const requestTarget = computed(() => {
  if (form.command === 'READ_PANEL_STATUS') return form.readPanelScope === 'all' ? 'all' : form.panelId;
  if (['SET_PORT_LED', 'SYNC_PORT_MAPPING'].includes(form.command)) return form.panelId;
  if (['QUERY_DTU_STATUS', 'REBOOT'].includes(form.command)) return 'dtu';
  return 'all';
});

const requestParams = computed<Record<string, unknown>>(() => {
  if (form.command === 'SET_PORT_LED') {
    return { port_id: form.portId, led_mode: form.ledMode };
  }
  if (form.command === 'SYNC_PORT_MAPPING') {
    return { port_id: form.portId, jumper_uid: form.jumperUid.trim() || null };
  }
  if (form.command === 'SYNC_ALL_MAPPING') {
    return {
      mappings: form.mappings.map((row) => ({
        panel_id: row.panelId,
        port_id: row.portId,
        jumper_uid: row.jumperUid.trim() || null
      }))
    };
  }
  return {};
});

const previewTopic = computed(() => {
  if (!selectedDtu.value) return `${rootTopic.value}/{customer_id}/dtu/{dtu_id}/control`;
  return `${rootTopic.value}/${selectedDtu.value.customer_id}/dtu/${selectedDtu.value.dtu_id}/control`;
});

const previewPayload = computed(() => JSON.stringify({
  msg_id: '<由后端生成>',
  timestamp: '<由后端生成>',
  dtu_id: selectedDtu.value?.dtu_id || '<请选择 DTU>',
  type: 'CONTROL',
  payload: {
    command: form.command,
    target: requestTarget.value || '<请选择配线架>',
    params: requestParams.value
  }
}, null, 2));

const statusBadge = computed(() => {
  if (pollTimedOut.value) return commandStatusBadge('timeout');
  return commandStatusBadge(commandStatus.value?.status || 'running');
});

async function loadCommandStatus() {
  const commandId = dispatchResult.value?.commandId;
  if (!commandId || statusLoading.value) return;
  const version = resultVersion;
  statusLoading.value = true;
  try {
    const { data } = await http.get<CommandStatus>(`/system/control-interface-test/commands/${commandId}`);
    if (version !== resultVersion) return;
    commandStatus.value = data;
    if (data.terminal) {
      pollTimedOut.value = false;
      stopPolling();
    } else if (pollStartedAt && Date.now() - pollStartedAt > POLL_TIMEOUT) {
      pollTimedOut.value = true;
      stopPolling();
    }
  } catch (error) {
    if (version !== resultVersion) return;
    stopPolling();
    ElMessage.error(readApiErrorMessage(error, 'DTU 响应结果查询失败'));
  } finally {
    if (version === resultVersion) statusLoading.value = false;
  }
}

function startPolling() {
  pollStartedAt = Date.now();
  polling.value = true;
  void loadCommandStatus();
  pollTimer = setInterval(() => void loadCommandStatus(), POLL_INTERVAL);
}

function stopPolling() {
  if (pollTimer) {
    clearInterval(pollTimer);
    pollTimer = undefined;
  }
  polling.value = false;
}

function resetCommandResult() {
  resultVersion += 1;
  stopPolling();
  dispatchResult.value = undefined;
  commandStatus.value = undefined;
  pollTimedOut.value = false;
  statusLoading.value = false;
}

async function loadOptions() {
  loading.value = true;
  try {
    const { data } = await http.get('/system/control-interface-test/options');
    mqttEnabled.value = Boolean(data.mqttEnabled);
    rootTopic.value = data.rootTopic || '线架系统';
    commands.value = data.commands || [];
    dtus.value = data.dtus || [];
    if (!form.dtuId || !dtus.value.some((item) => Number(item.id) === form.dtuId)) {
      form.dtuId = dtus.value[0] ? Number(dtus.value[0].id) : undefined;
    }
    await loadTopology(form.dtuId);
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, '控制接口测试数据加载失败'));
  } finally {
    loading.value = false;
  }
}

async function loadTopology(dtuId?: number) {
  panels.value = [];
  resetPanelSelection();
  if (!dtuId) return;
  topologyLoading.value = true;
  try {
    const { data } = await http.get(`/system/control-interface-test/dtus/${dtuId}/topology`);
    panels.value = data.panels || [];
    form.panelId = panels.value[0]?.panel_id || '';
    form.portId = panels.value[0]?.ports?.[0]?.port_id;
    if (form.command === 'SYNC_ALL_MAPPING') resetMappings();
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, 'DTU 配线架与端口加载失败'));
  } finally {
    topologyLoading.value = false;
  }
}

function resetPanelSelection() {
  form.panelId = '';
  form.portId = undefined;
  form.mappings = [];
  resetCommandResult();
}

function selectPanel(panelId: string) {
  const panel = panels.value.find((item) => item.panel_id === panelId);
  form.portId = panel?.ports?.[0]?.port_id;
}

function portsFor(panelId: string) {
  return panels.value.find((item) => item.panel_id === panelId)?.ports || [];
}

function addMapping() {
  const panel = panels.value[0];
  form.mappings.push({
    panelId: panel?.panel_id || '',
    portId: panel?.ports?.[0]?.port_id,
    jumperUid: ''
  });
}

function resetMappings() {
  form.mappings = [];
  addMapping();
}

function selectMappingPanel(row: MappingRow) {
  row.portId = portsFor(row.panelId)[0]?.port_id;
}

function validateForm() {
  if (!form.dtuId) return '请选择真实 DTU';
  if (needsPanel.value && !form.panelId) return '请选择当前 DTU 下的真实配线架';
  if (needsPort.value && !form.portId) return '请选择真实配线架端口';
  if (form.command === 'SYNC_ALL_MAPPING') {
    if (!form.mappings.length) return '请至少添加一条端口映射';
    if (form.mappings.some((row) => !row.panelId || !row.portId)) return '请完整选择每条映射的真实配线架和端口';
  }
  return '';
}

async function submitCommand() {
  const validationMessage = validateForm();
  if (validationMessage) {
    ElMessage.warning(validationMessage);
    return;
  }
  if (['REBOOT', 'SET_PORT_LED', 'SYNC_PORT_MAPPING', 'SYNC_ALL_MAPPING'].includes(form.command)) {
    try {
      await ElMessageBox.confirm(
        `确认向 ${selectedDtu.value?.dtu_id} 下发 ${form.command}？请核对当前目标与报文预览。`,
        '确认设备操作',
        { type: 'warning', confirmButtonText: '确认下发', cancelButtonText: '取消' }
      );
    } catch {
      return;
    }
  }
  submitting.value = true;
  resetCommandResult();
  const version = resultVersion;
  try {
    const { data } = await http.post<DispatchResult>('/system/control-interface-test/commands', {
      dtuId: form.dtuId,
      command: form.command,
      target: requestTarget.value,
      params: requestParams.value
    });
    if (version !== resultVersion) return;
    dispatchResult.value = data;
    ElMessage.success(`命令 ${data.commandNo} 已下发，等待 DTU 响应`);
    startPolling();
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, {
      fallback: '控制指令下发失败',
      forbidden: '当前账号没有执行控制接口测试的权限'
    }));
  } finally {
    submitting.value = false;
  }
}

watch(() => form.command, () => {
  resetCommandResult();
  if (form.command === 'SYNC_ALL_MAPPING' && !form.mappings.length) resetMappings();
});

onMounted(loadOptions);
onUnmounted(resetCommandResult);
</script>

<template>
  <section class="page-block control-test-page" v-loading="loading">
    <el-alert
      type="info"
      :closable="false"
      show-icon
      title="本页面只使用数据库中的真实 DTU、MQTT 注册配线架和已配置或已上报端口；下发成功不代表 DTU 已执行成功。"
    />

    <div class="control-test-toolbar">
      <div>
        <strong>MQTT v3 第 4 章下行控制指令</strong>
        <span>OTA_UPGRADE 请在“固件升级”菜单操作</span>
      </div>
      <el-button :icon="Refresh" :loading="loading" @click="loadOptions">刷新真实数据</el-button>
    </div>

    <el-alert
      v-if="!mqttEnabled"
      type="warning"
      :closable="false"
      show-icon
      title="当前没有启用的 MQTT 客户端配置，指令无法发布；请先在系统配置中启用配置。"
    />

    <div class="control-test-grid">
      <el-form label-position="top" class="command-form" @submit.prevent>
        <el-form-item label="DTU">
          <el-select
            v-model="form.dtuId"
            filterable
            placeholder="选择真实 DTU"
            class="full-input"
            @change="loadTopology(form.dtuId)"
          >
            <el-option
              v-for="item in dtus"
              :key="item.id"
              :value="Number(item.id)"
              :label="`${item.dtu_id} · ${item.customer_id} · ${item.online_status}`"
            />
          </el-select>
        </el-form-item>

        <el-form-item label="Command">
          <el-select v-model="form.command" class="full-input">
            <el-option v-for="item in commands" :key="item.value" :label="`${item.value} · ${item.label}`" :value="item.value" />
          </el-select>
          <p class="command-help">{{ commandDescription }}</p>
        </el-form-item>

        <el-form-item v-if="form.command === 'READ_PANEL_STATUS'" label="查询范围">
          <el-radio-group v-model="form.readPanelScope">
            <el-radio-button value="panel">指定配线架</el-radio-button>
            <el-radio-button value="all">全部配线架</el-radio-button>
          </el-radio-group>
        </el-form-item>

        <template v-if="form.command !== 'SYNC_ALL_MAPPING'">
          <el-form-item v-if="needsPanel" label="配线架 ID">
            <el-select
              v-model="form.panelId"
              :loading="topologyLoading"
              class="full-input"
              placeholder="选择当前 DTU 下的真实配线架"
              @change="selectPanel"
            >
              <el-option
                v-for="panel in panels"
                :key="panel.panel_id"
                :value="panel.panel_id"
                :label="`${panel.panel_id} · ${panel.online ? '在线' : '离线'}`"
              />
            </el-select>
          </el-form-item>

          <el-form-item v-if="needsPort" label="配线架端口">
            <el-select v-model="form.portId" class="full-input" placeholder="选择真实端口">
              <el-option
                v-for="port in selectedPorts"
                :key="port.port_id"
                :value="Number(port.port_id)"
                :label="`${port.port_name || `P${port.port_id}`} · port_id=${port.port_id}${port.status ? ` · ${port.status}` : ''}`"
              />
            </el-select>
            <p v-if="form.panelId && !selectedPorts.length" class="field-warning">该配线架暂无已配置或已上报的真实端口，不能执行端口级命令。</p>
          </el-form-item>
        </template>

        <el-form-item v-if="form.command === 'SET_PORT_LED'" label="LED 模式">
          <el-select v-model="form.ledMode" class="full-input">
            <el-option label="OFF · 灭" value="OFF" />
            <el-option label="BLINK_RED · 红灯闪烁" value="BLINK_RED" />
            <el-option label="BLINK_GREEN · 绿灯闪烁" value="BLINK_GREEN" />
            <el-option label="BLINK_BLUE · 蓝灯闪烁" value="BLINK_BLUE" />
          </el-select>
        </el-form-item>

        <el-form-item v-if="form.command === 'SYNC_PORT_MAPPING'" label="期望 jumper_uid">
          <el-input v-model="form.jumperUid" clearable placeholder="留空表示清除该端口期望映射" />
        </el-form-item>

        <section v-if="form.command === 'SYNC_ALL_MAPPING'" class="mapping-editor">
          <div class="mapping-heading">
            <strong>Mappings</strong>
            <el-button :icon="Plus" @click="addMapping">添加映射</el-button>
          </div>
          <div v-for="(row, index) in form.mappings" :key="index" class="mapping-row">
            <el-select v-model="row.panelId" placeholder="真实配线架" @change="selectMappingPanel(row)">
              <el-option v-for="panel in panels" :key="panel.panel_id" :label="panel.panel_id" :value="panel.panel_id" />
            </el-select>
            <el-select v-model="row.portId" placeholder="真实端口">
              <el-option
                v-for="port in portsFor(row.panelId)"
                :key="port.port_id"
                :label="`${port.port_name || `P${port.port_id}`} · ${port.port_id}`"
                :value="Number(port.port_id)"
              />
            </el-select>
            <el-input v-model="row.jumperUid" clearable placeholder="jumper_uid；留空表示清除" />
            <el-button :icon="Delete" circle plain type="danger" @click="form.mappings.splice(index, 1)" />
          </div>
        </section>

        <el-button
          v-if="canOperate"
          type="primary"
          :icon="VideoPlay"
          :loading="submitting"
          :disabled="!mqttEnabled || topologyLoading"
          @click="submitCommand"
        >
          下发测试指令
        </el-button>
        <el-alert v-else type="warning" :closable="false" title="当前账号没有执行控制接口测试的权限" />
      </el-form>

      <section class="payload-preview">
        <div class="preview-block">
          <span>下行 Topic 预览</span>
          <code>{{ previewTopic }}</code>
        </div>
        <div class="preview-block">
          <span>Payload 预览</span>
          <pre>{{ previewPayload }}</pre>
        </div>
        <section v-if="dispatchResult" class="dispatch-card">
          <div class="dispatch-card__head">
            <div class="dispatch-card__title">
              <strong>指令已发布</strong>
              <el-tag :type="statusBadge.type" effect="dark" size="small">{{ statusBadge.label }}</el-tag>
              <span v-if="polling" class="dispatch-card__hint">每 2 秒自动查询，最长等待 60 秒</span>
            </div>
            <el-button :icon="Search" size="small" :loading="statusLoading" @click="loadCommandStatus">查询结果</el-button>
          </div>
          <p class="dispatch-card__note">下发成功不代表 DTU 已执行成功，最终结果以 response / status 主题上报为准。</p>
          <dl class="dispatch-result">
            <div><dt>命令号</dt><dd>{{ dispatchResult.commandNo }}</dd></div>
            <div><dt>MQTT Msg ID</dt><dd>{{ dispatchResult.publish.mqttMsgId }}</dd></div>
            <div><dt>实际 Topic</dt><dd>{{ dispatchResult.publish.mqttTopic }}</dd></div>
            <div><dt>发布状态</dt><dd>{{ dispatchResult.publish.status }}</dd></div>
            <div v-if="commandStatus"><dt>DTU 执行结果</dt><dd>{{ commandStatus.resultMessage || '—' }}</dd></div>
            <div v-if="commandStatus?.errorCode != null"><dt>错误码</dt><dd>{{ commandStatus.errorCode }}</dd></div>
            <div v-if="commandStatus?.errorMessage"><dt>错误信息</dt><dd>{{ commandStatus.errorMessage }}</dd></div>
            <div v-if="commandStatus?.respondedAt"><dt>响应时间</dt><dd>{{ commandStatus.respondedAt }}</dd></div>
            <div v-if="commandStatus?.finishedAt"><dt>完成时间</dt><dd>{{ commandStatus.finishedAt }}</dd></div>
          </dl>
          <div v-if="pollTimedOut" class="dispatch-card__timeout">
            等待 DTU 响应超时（60 秒），命令仍在后端记录中，可点击“查询结果”继续确认。
          </div>
          <section v-if="commandStatus?.responses?.length" class="preview-block">
            <span id="control-test-responses-title">MQTT 回包（{{ commandStatus.responses.length }} 条）</span>
            <div class="response-list" aria-labelledby="control-test-responses-title" role="region" tabindex="0">
              <div v-for="(response, index) in commandStatus.responses" :key="index" class="response-list__item">
                <details><summary>{{ response.topic }}</summary>
                  <pre>{{ response.payloadText }}</pre>
                </details>
              </div>
            </div>
          </section>
          <p v-else-if="commandStatus?.terminal" class="dispatch-card__hint">暂无可展示的 MQTT 回包</p>
          <div v-if="commandStatus?.logs?.length" class="dispatch-logs">
            <span class="dispatch-logs__title">响应时间线</span>
            <ol class="dispatch-logs__list">
              <li v-for="(log, index) in [...commandStatus.logs].reverse()" :key="index">
                <el-tag :type="commandStatusBadge(log.status).type" size="small" effect="plain">{{ commandStatusBadge(log.status).label }}</el-tag>
                <span class="dispatch-logs__message">{{ log.message || '—' }}</span>
                <span v-if="log.created_at" class="dispatch-logs__time">{{ log.created_at }}</span>
              </li>
            </ol>
          </div>
        </section>
      </section>
    </div>
  </section>
</template>

<style scoped>
.control-test-page {
  display: grid;
  gap: 18px;
}

.control-test-toolbar,
.mapping-heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
}

.control-test-toolbar > div {
  display: grid;
  gap: 4px;
}

.control-test-toolbar strong {
  font-size: 18px;
}

.control-test-toolbar span,
.command-help,
.field-warning {
  margin: 0;
  color: #69758a;
  font-size: 13px;
  line-height: 1.6;
}

.field-warning {
  color: var(--el-color-warning);
}

.control-test-grid {
  display: grid;
  grid-template-columns: minmax(360px, 0.9fr) minmax(420px, 1.1fr);
  gap: 20px;
  align-items: start;
}

.command-form,
.payload-preview {
  min-width: 0;
}

.mapping-editor {
  display: grid;
  gap: 12px;
  margin-bottom: 20px;
}

.mapping-row {
  display: grid;
  grid-template-columns: minmax(140px, 1fr) minmax(130px, 0.8fr) minmax(180px, 1.2fr) auto;
  gap: 10px;
}

.payload-preview,
.preview-block {
  display: grid;
  gap: 10px;
}

.preview-block {
  padding: 16px;
  border: 1px solid #dfe5ee;
  border-radius: 8px;
  background: #f8fafc;
}

.preview-block span {
  color: #526078;
  font-weight: 700;
}

.preview-block code,
.preview-block pre {
  margin: 0;
  overflow: auto;
  color: #183153;
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
  font-size: 13px;
  line-height: 1.6;
  white-space: pre-wrap;
  word-break: break-all;
}

.response-list {
  max-height: 28rem;
  overflow: auto;
}

.response-list__item {
  display: grid;
  gap: 6px;
}

.response-list__item code,
.response-list__item pre {
  overflow-wrap: anywhere;
  word-break: normal;
}

.response-list__item + .response-list__item {
  margin-top: 12px;
  padding-top: 12px;
  border-top: 1px solid #dfe5ee;
}

.dispatch-result {
  display: grid;
  gap: 8px;
  width: 100%;
  margin: 0;
  text-align: left;
}

.dispatch-result div {
  display: grid;
  grid-template-columns: 110px minmax(0, 1fr);
  gap: 12px;
}

.dispatch-result dt {
  color: #69758a;
}

.dispatch-result dd {
  margin: 0;
  overflow-wrap: anywhere;
}

.dispatch-card {
  display: grid;
  gap: 12px;
  padding: 16px;
  border: 1px solid #dfe5ee;
  border-radius: 8px;
  background: #ffffff;
}

.dispatch-card__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.dispatch-card__title {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.dispatch-card__title strong {
  font-size: 15px;
}

.dispatch-card__hint,
.dispatch-card__note {
  margin: 0;
  color: #69758a;
  font-size: 13px;
  line-height: 1.6;
}

.dispatch-card__timeout {
  padding: 8px 12px;
  border-radius: 6px;
  background: var(--el-color-warning-light-9);
  color: var(--el-color-warning);
  font-size: 13px;
  line-height: 1.6;
}

.dispatch-logs {
  display: grid;
  gap: 8px;
}

.dispatch-logs__title {
  color: #526078;
  font-weight: 700;
  font-size: 13px;
}

.dispatch-logs__list {
  display: grid;
  gap: 6px;
  margin: 0;
  padding-left: 16px;
}

.dispatch-logs__list li {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  font-size: 13px;
  color: #183153;
}

.dispatch-logs__message {
  flex: 1;
  min-width: 0;
  overflow-wrap: anywhere;
}

.dispatch-logs__time {
  color: #8a94a6;
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
}

@media (max-width: 1100px) {
  .control-test-grid {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 720px) {
  .mapping-row {
    grid-template-columns: 1fr;
  }
}
</style>
