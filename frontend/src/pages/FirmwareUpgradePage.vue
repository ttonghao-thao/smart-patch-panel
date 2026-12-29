<script setup lang="ts">
import { Refresh, Search, Upload, View } from '@element-plus/icons-vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import type { UploadRequestOptions } from 'element-plus';
import { computed, onMounted, onUnmounted, ref } from 'vue';
import http from '../api/http';
import { useAuthStore } from '../stores/auth';
import { readApiErrorMessage } from '../utils/apiError';
import {
  formatFirmwareSize,
  otaErrorLabel,
  otaPhaseLabel,
  otaUiStatus,
  shortChecksum,
  type FirmwarePackageInfo,
  type OtaUiStatus
} from '../utils/dtuFirmware';

type DtuFirmwareRow = Record<string, any> & {
  id: number;
  code: string;
  name?: string;
  customer_id?: string;
  firmware_version?: string;
  hardware_version?: string;
  online_status?: string;
  heartbeat_time?: string;
  ota_status?: string;
  ota_progress?: string | number;
  target_firmware_version?: string;
  ota_original_msg_id?: string;
  ota_error_code?: string | number;
  ota_error_message?: string;
  ota_restart_required?: string | boolean;
  ota_status_at?: string;
  ota_response_at?: string;
  ota_command_no?: string;
  ota_command_status?: string;
  ota_published_at?: string;
};

type FirmwareViewRow = DtuFirmwareRow & {
  awaitingReport: boolean;
  uiStatus: OtaUiStatus;
  uiProgress: number;
  targetVersion: string;
  commandNo?: string;
};

const auth = useAuthStore();
const loading = ref(false);
const refreshing = ref(false);
const firmwareUploading = ref(false);
const batchLoading = ref(false);
const activeUpgradeIds = ref<number[]>([]);
const dtus = ref<DtuFirmwareRow[]>([]);
const firmwarePackage = ref<FirmwarePackageInfo>();
const forceUpgrade = ref(false);
const packageFileName = ref('');
const keyword = ref('');
const statusFilter = ref<'all' | OtaUiStatus>('all');
const selectedRows = ref<FirmwareViewRow[]>([]);
const detailId = ref<number>();
const detailRow = computed(() => firmwareRows.value.find(row => row.id === detailId.value));
const detailVisible = ref(false);
const packageVisible = ref(false);
const commandNos = ref<Record<number, string>>({});
const localTargets = ref<Record<number, string>>({});
let refreshTimer: number | undefined;

const canOperate = computed(() => ['SUPER_ADMIN', 'ADMIN'].includes(String(auth.user?.role || '').toUpperCase()));

const firmwareRows = computed<FirmwareViewRow[]>(() => dtus.value.map((row) => {
  const uploadedTarget = String(firmwarePackage.value?.firmwareVersion || '').trim();
  const reportedTarget = String(row.target_firmware_version || '').trim();
  const localTarget = localTargets.value[Number(row.id)] || '';
  let otaStatus = String(row.ota_status || '').toUpperCase();
  let otaProgress = row.ota_progress;
  let otaErrorCode = row.ota_error_code;
  let otaErrorMessage = row.ota_error_message;
  let otaRestartRequired = row.ota_restart_required;
  let otaResponseSuccess = row.ota_response_success;

  if (uploadedTarget && reportedTarget && uploadedTarget !== reportedTarget && ['SUCCESS', 'FAILED'].includes(otaStatus)) {
    otaStatus = 'IDLE';
    otaProgress = 0;
    otaErrorCode = undefined;
    otaErrorMessage = undefined;
    otaRestartRequired = undefined;
    otaResponseSuccess = undefined;
  }
  const awaitingReport = Boolean(localTarget && row.firmware_version !== localTarget
    && (reportedTarget !== localTarget || !['DOWNLOADING', 'VERIFYING', 'FLASHING', 'SUCCESS', 'FAILED'].includes(otaStatus)));
  const targetVersion = localTarget || uploadedTarget || reportedTarget;
  const normalized = {
    ...row,
    ota_status: otaStatus,
    ota_progress: otaProgress,
    ota_error_code: otaErrorCode,
    ota_error_message: otaErrorMessage,
    ota_restart_required: otaRestartRequired,
    ota_response_success: otaResponseSuccess,
    target_firmware_version: targetVersion
  };
  const uiStatus = awaitingReport ? 'upgrading' : otaUiStatus(normalized);
  return {
    ...row,
    awaitingReport,
    uiStatus,
    uiProgress: progressValue(normalized, uiStatus),
    targetVersion: targetVersion || '-',
    commandNo: commandNos.value[Number(row.id)] || row.ota_command_no || row.ota_original_msg_id
  };
}));

const filteredRows = computed(() => {
  const search = keyword.value.trim().toLowerCase();
  return firmwareRows.value.filter((row) => {
    if (statusFilter.value !== 'all' && row.uiStatus !== statusFilter.value) {
      return false;
    }
    if (!search) {
      return true;
    }
    return [row.code, row.name, row.customer_id, row.firmware_version, row.targetVersion]
      .some((value) => String(value || '').toLowerCase().includes(search));
  });
});

const batchTargetCount = computed(() => batchTargets().length);

async function loadDtus(silent = false) {
  if (silent) {
    refreshing.value = true;
  } else {
    loading.value = true;
  }
  try {
    const { data } = await http.get('/ops-monitor/dtus');
    dtus.value = data.records || [];
    dtus.value.forEach((row) => {
      const target = localTargets.value[Number(row.id)];
      const status = String(row.ota_status || '').toUpperCase();
      const reportedTarget = String(row.target_firmware_version || '');
      if (target && (row.firmware_version === target || (reportedTarget === target && ['SUCCESS', 'FAILED'].includes(status)))) {
        const next = { ...localTargets.value };
        delete next[Number(row.id)];
        localTargets.value = next;
      }
    });
  } catch (error) {
    if (!silent) {
      ElMessage.error(readError(error, 'DTU 固件状态加载失败'));
    }
  } finally {
    loading.value = false;
    refreshing.value = false;
  }
}

async function uploadFirmware(options: UploadRequestOptions) {
  const file = options.file as File;
  // Protocol v3 4.9: the DTU downloads an application package holding firmware/firmware.json.
  if (!file.name.toLowerCase().endsWith('.tar.gz')) {
    const error = new Error('请上传 .tar.gz 固件包');
    options.onError?.(error as any);
    ElMessage.warning(error.message);
    return;
  }
  firmwareUploading.value = true;
  try {
    const formData = new FormData();
    formData.append('file', file);
    const { data } = await http.post('/dtus/firmware/upload', formData, {
      headers: { 'Content-Type': 'multipart/form-data' }
    });
    firmwarePackage.value = {
      firmwareVersion: data.firmwareVersion,
      firmwareUrl: data.firmwareUrl,
      fileSize: Number(data.fileSize || 0),
      checksum: data.checksum,
      checksumType: data.checksumType,
      forceUpgrade: Boolean(data.forceUpgrade)
    };
    packageFileName.value = file.name;
    statusFilter.value = 'all';
    options.onSuccess?.(data);
    ElMessage.success(`固件包校验通过：${data.firmwareVersion}`);
  } catch (error) {
    options.onError?.(error as any);
    ElMessage.error(readError(error, '固件包上传或校验失败'));
  } finally {
    firmwareUploading.value = false;
  }
}

async function confirmSingleUpgrade(row: FirmwareViewRow) {
  if (!firmwarePackage.value) {
    ElMessage.warning('请先上传并校验固件包（.tar.gz）');
    return;
  }
  if (row.uiStatus === 'upgrading') {
    ElMessage.warning('该 DTU 正在执行升级任务');
    return;
  }
  if (!forceUpgrade.value && row.firmware_version === firmwarePackage.value.firmwareVersion) {
    ElMessage.warning('当前版本已是目标版本；如需重复刷写请开启强制升级');
    return;
  }
  await ElMessageBox.confirm(
    `确认向 ${row.code}（${row.customer_id || '-'}）下发 OTA_UPGRADE，目标版本 ${firmwarePackage.value.firmwareVersion}？`,
    '下发固件升级',
    { type: 'warning', confirmButtonText: '确认下发', cancelButtonText: '取消' }
  );
  setUpgradeLoading(row.id, true);
  try {
    const data = await dispatchUpgrade(row);
    ElMessage.success(`升级任务已下发，命令号：${data.commandNo || data.publish?.mqttMsgId || '-'}`);
  } catch (error) {
    ElMessage.error(readError(error, `${row.code} 升级任务下发失败`));
  } finally {
    setUpgradeLoading(row.id, false);
  }
}

async function confirmBatchUpgrade() {
  if (!firmwarePackage.value) {
    ElMessage.warning('请先上传并校验固件包（.tar.gz）');
    return;
  }
  const targets = batchTargets();
  if (!targets.length) {
    ElMessage.warning('当前选择中没有可升级的 DTU');
    return;
  }
  await ElMessageBox.confirm(
    `确认向 ${targets.length} 台 DTU 批量下发 OTA_UPGRADE，目标版本 ${firmwarePackage.value.firmwareVersion}，${forceUpgrade.value ? '强制升级' : '同版本跳过'}？${targets.map(row => row.code).join('、')}`,
    '批量固件升级',
    { type: 'warning', confirmButtonText: '批量下发', cancelButtonText: '取消' }
  );
  batchLoading.value = true;
  try {
    const results = await Promise.allSettled(targets.map((row) => dispatchUpgrade(row)));
    const succeeded = results.filter((result) => result.status === 'fulfilled').length;
    const failed = results.length - succeeded;
    if (failed) {
      const reasons = results.flatMap((result, index) => result.status === 'rejected'
        ? [`${targets[index].code} · ${readError(result.reason, '未能确认下发结果')}`] : []);
      await ElMessageBox.alert(reasons.join('；'), `下发成功 ${succeeded} 台，失败 ${failed} 台`, { type: 'warning' });
    } else {
      ElMessage.success(`已向 ${succeeded} 台 DTU 下发升级任务`);
    }
  } finally {
    batchLoading.value = false;
  }
}

async function dispatchUpgrade(row: FirmwareViewRow) {
  if (!firmwarePackage.value) {
    throw new Error('未选择固件包');
  }
  const targetVersion = String(firmwarePackage.value.firmwareVersion || '');
  const { data } = await http.post(`/dtus/${row.id}/ota-upgrade`, {
    firmwareUrl: firmwarePackage.value.firmwareUrl,
    firmwareVersion: targetVersion,
    fileSize: firmwarePackage.value.fileSize,
    checksum: firmwarePackage.value.checksum,
    checksumType: firmwarePackage.value.checksumType,
    forceUpgrade: forceUpgrade.value
  });
  localTargets.value = { ...localTargets.value, [Number(row.id)]: targetVersion };
  commandNos.value = {
    ...commandNos.value,
    [Number(row.id)]: data.commandNo || data.publish?.mqttMsgId || '-'
  };
  window.setTimeout(() => void loadDtus(true), 2500);
  return data;
}

function batchTargets() {
  if (!firmwarePackage.value) {
    return [];
  }
  const source = selectedRows.value.length ? selectedRows.value : filteredRows.value;
  return source.filter((row) => selectableRow(row));
}

function selectableRow(row: FirmwareViewRow) {
  if (!firmwarePackage.value || row.uiStatus === 'upgrading') {
    return false;
  }
  if (forceUpgrade.value) {
    return true;
  }
  return row.uiStatus === 'pending' || row.uiStatus === 'failed';
}

function selectionChanged(rows: FirmwareViewRow[]) {
  selectedRows.value = rows;
}

function openDetail(row: FirmwareViewRow) {
  detailId.value = row.id;
  detailVisible.value = true;
}

function setUpgradeLoading(id: number, active: boolean) {
  activeUpgradeIds.value = active
    ? [...new Set([...activeUpgradeIds.value, Number(id)])]
    : activeUpgradeIds.value.filter((item) => item !== Number(id));
}

function isUpgradeLoading(id: number) {
  return activeUpgradeIds.value.includes(Number(id));
}

function progressValue(row: DtuFirmwareRow, status: OtaUiStatus) {
  if (status === 'done') {
    return 100;
  }
  const value = Number(row.ota_progress || 0);
  return Number.isFinite(value) ? Math.max(0, Math.min(100, Math.round(value))) : 0;
}

function otaTag(status: OtaUiStatus) {
  if (status === 'done') return 'success';
  if (status === 'failed') return 'danger';
  if (status === 'upgrading') return 'primary';
  if (status === 'pending') return 'warning';
  return 'info';
}

function otaLabel(status: OtaUiStatus) {
  return {
    idle: '未选择固件',
    pending: '待升级',
    upgrading: '升级中',
    done: '已升级',
    failed: '失败'
  }[status];
}

function progressStatus(status: OtaUiStatus) {
  if (status === 'done') return 'success';
  if (status === 'failed') return 'exception';
  return undefined;
}

function onlineTag(value?: string) {
  return String(value || '').toUpperCase() === 'ONLINE' ? 'success' : 'info';
}

function formatDate(value?: string) {
  if (!value) return '-';
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? String(value) : date.toLocaleString('zh-CN', { hour12: false });
}

function readError(error: unknown, fallback: string) {
  return readApiErrorMessage(error, {
    fallback,
    forbidden: '当前账号没有执行固件升级的权限'
  });
}

onMounted(async () => {
  await loadDtus();
  refreshTimer = window.setInterval(() => void loadDtus(true), 5000);
});

onUnmounted(() => {
  if (refreshTimer) {
    window.clearInterval(refreshTimer);
  }
});
</script>

<template>
  <section class="page-block firmware-upgrade-page" v-loading="loading">
    <section class="firmware-upload-section">
      <div class="upload-main">
        <el-upload v-if="canOperate" :show-file-list="false" accept=".tar.gz,.gz,application/gzip" :http-request="uploadFirmware">
          <el-button type="primary" :icon="Upload" :loading="firmwareUploading">选择固件包</el-button>
        </el-upload>
        <div class="package-summary">
          <strong>{{ firmwarePackage?.firmwareVersion || '上传固件包 (.tar.gz)' }}</strong>
          <span v-if="firmwarePackage">
            {{ packageFileName }} · {{ formatFirmwareSize(firmwarePackage.fileSize) }} · {{ firmwarePackage.checksumType }}
          </span>
          <span v-else>上传 DTU 应用包 .tar.gz（内含 firmware/firmware.json），平台读取版本并计算 SHA-256，设备端负责解包校验</span>
        </div>
      </div>
      <div class="upload-actions">
        <el-switch
          v-if="canOperate"
          v-model="forceUpgrade"
          :disabled="!firmwarePackage"
          active-text="强制升级"
          inactive-text="同版本跳过"
        />
        <el-button v-if="firmwarePackage" :icon="View" @click="packageVisible = true">固件详情</el-button>
        <el-button
          v-if="canOperate"
          type="success"
          :icon="Upload"
          :loading="batchLoading"
          :disabled="!firmwarePackage || batchTargetCount === 0"
          @click="confirmBatchUpgrade"
        >
          批量升级{{ batchTargetCount ? ` (${batchTargetCount})` : '' }}
        </el-button>
      </div>
    </section>

    <section class="firmware-toolbar">
      <el-radio-group v-model="statusFilter" size="small">
        <el-radio-button label="all">全部</el-radio-button>
        <el-radio-button label="pending">待升级</el-radio-button>
        <el-radio-button label="upgrading">升级中</el-radio-button>
        <el-radio-button label="done">已完成</el-radio-button>
        <el-radio-button label="failed">失败</el-radio-button>
      </el-radio-group>
      <div class="toolbar-right">
        <span class="selection-note">已选 {{ selectedRows.length }} 台；未选择时批量处理当前筛选结果</span>
        <el-input v-model="keyword" class="firmware-search" clearable placeholder="搜索 DTU / customer_id / 版本">
          <template #prefix><el-icon><Search /></el-icon></template>
        </el-input>
        <el-button :icon="Refresh" :loading="refreshing" @click="loadDtus(true)">刷新状态</el-button>
      </div>
    </section>

    <section class="firmware-table-wrapper">
      <el-table :data="filteredRows" row-key="id" stripe @selection-change="selectionChanged">
        <el-table-column v-if="canOperate" type="selection" width="48" :selectable="selectableRow" />
        <el-table-column label="设备" min-width="190" fixed="left">
          <template #default="{ row }">
            <div class="device-cell">
              <span class="device-avatar">{{ String(row.code || 'DTU').slice(-3) }}</span>
              <el-tooltip :content="[row.code, row.name].filter(Boolean).join(' · ')" :show-after="350">
                <span class="device-identity"><strong>{{ row.code }}</strong><small>{{ row.name || '未命名 DTU' }}</small></span>
              </el-tooltip>
            </div>
          </template>
        </el-table-column>
        <el-table-column prop="customer_id" label="customer_id" min-width="140" show-overflow-tooltip>
          <template #default="{ row }"><code>{{ row.customer_id || '-' }}</code></template>
        </el-table-column>
        <el-table-column label="在线" align="center" width="108">
          <template #default="{ row }"><el-tag :type="onlineTag(row.online_status)" size="small">{{ row.online_status || 'UNKNOWN' }}</el-tag></template>
        </el-table-column>
        <el-table-column label="当前版本" min-width="120">
          <template #default="{ row }"><el-tag type="info" effect="light">{{ row.firmware_version || '-' }}</el-tag></template>
        </el-table-column>
        <el-table-column label="目标版本" min-width="120">
          <template #default="{ row }"><el-tag :type="row.targetVersion !== '-' ? 'warning' : 'info'" effect="light">{{ row.targetVersion }}</el-tag></template>
        </el-table-column>
        <el-table-column label="文件大小" width="110">
          <template #default>{{ formatFirmwareSize(firmwarePackage?.fileSize) }}</template>
        </el-table-column>
        <el-table-column label="校验值" min-width="150">
          <template #default><span class="checksum" :title="firmwarePackage?.checksum">{{ shortChecksum(firmwarePackage?.checksum) }}</span></template>
        </el-table-column>
        <el-table-column label="强制" align="center" width="75">
          <template #default>{{ forceUpgrade ? '是' : '否' }}</template>
        </el-table-column>
        <el-table-column label="状态" align="center" min-width="190">
          <template #default="{ row }">
            <div class="ota-state-cell">
              <span><el-tag :type="otaTag(row.uiStatus)" size="small">{{ row.awaitingReport ? '已下发，等待设备上报' : otaLabel(row.uiStatus) }}</el-tag></span>
              <el-progress v-if="!row.awaitingReport" :percentage="row.uiProgress" :status="progressStatus(row.uiStatus)" :stroke-width="6" />
            </div>
          </template>
        </el-table-column>
        <el-table-column label="操作" align="center" :width="canOperate ? 164 : 96" fixed="right">
          <template #default="{ row }">
            <div class="row-actions">
              <el-button size="small" :icon="View" @click="openDetail(row)">详情</el-button>
              <el-button
                v-if="canOperate"
                size="small"
                type="primary"
                :loading="isUpgradeLoading(row.id)"
                :disabled="!selectableRow(row)"
                @click="confirmSingleUpgrade(row)"
              >升级</el-button>
            </div>
          </template>
        </el-table-column>
      </el-table>
      <footer>共 {{ filteredRows.length }} 台设备 · 状态每 5 秒自动刷新</footer>
    </section>
  </section>

  <el-dialog v-model="packageVisible" title="固件包详情" width="620px">
    <el-descriptions class="detail-fields" :column="2" border>
      <el-descriptions-item label="文件名">{{ packageFileName || '-' }}</el-descriptions-item>
      <el-descriptions-item label="目标版本">{{ firmwarePackage?.firmwareVersion || '-' }}</el-descriptions-item>
      <el-descriptions-item label="文件大小">{{ formatFirmwareSize(firmwarePackage?.fileSize) }}</el-descriptions-item>
      <el-descriptions-item label="校验算法">{{ firmwarePackage?.checksumType || '-' }}</el-descriptions-item>
      <el-descriptions-item label="强制升级">{{ forceUpgrade ? '是' : '否' }}</el-descriptions-item>
      <el-descriptions-item label="校验值" :span="2"><code class="break-code">{{ firmwarePackage?.checksum || '-' }}</code></el-descriptions-item>
    </el-descriptions>
    <details v-if="firmwarePackage?.firmwareUrl" class="detail-fold"><summary>下载地址</summary>{{ firmwarePackage.firmwareUrl }}</details>
  </el-dialog>

  <el-dialog destroy-on-close v-model="detailVisible" title="DTU 升级详情" width="680px">
    <el-empty v-if="!detailRow" description="设备已不在当前监控列表中" />
    <el-descriptions v-else class="detail-fields" :column="2" border>
      <el-descriptions-item label="DTU ID">{{ detailRow.code }}</el-descriptions-item>
      <el-descriptions-item label="设备名称">{{ detailRow.name || '—' }}</el-descriptions-item>

      <el-descriptions-item label="当前版本">{{ detailRow.firmware_version || '-' }}</el-descriptions-item>
      <el-descriptions-item label="目标版本">{{ localTargets[detailRow.id] || detailRow.target_firmware_version || '未上报' }}</el-descriptions-item>
      <el-descriptions-item label="OTA 阶段">{{ detailRow.awaitingReport ? '已下发，等待设备上报' : otaPhaseLabel(detailRow.ota_status) }}</el-descriptions-item>
      <el-descriptions-item label="升级进度">{{ detailRow.awaitingReport || detailRow.ota_progress == null ? '未上报' : detailRow.uiProgress + '%' }}</el-descriptions-item>

      <el-descriptions-item label="需要重启">{{ detailRow.ota_restart_required == null ? '未上报' : String(detailRow.ota_restart_required).toLowerCase() === 'true' ? '是' : '否' }}</el-descriptions-item>
      <el-descriptions-item label="状态时间">{{ formatDate(detailRow.ota_status_at) }}</el-descriptions-item>

      <el-descriptions-item label="最近上报结果" :span="2">{{ otaErrorLabel(detailRow.ota_error_code, detailRow.ota_error_message, detailRow.ota_status) }}</el-descriptions-item>
    </el-descriptions>
    <details v-if="detailRow" class="detail-fold">
      <summary>命令与响应</summary>
      <p>租户 {{ detailRow.customer_id || '—' }} · 命令号 {{ detailRow.commandNo || '—' }}</p>
      <p>响应时间 {{ formatDate(detailRow.ota_response_at) }}</p>
    </details>
  </el-dialog>
</template>

<style scoped>
.firmware-upgrade-page {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 16px;
  color: #1e293b;
}

.firmware-upload-section,
.firmware-toolbar,
.firmware-table-wrapper {
  border: 1px solid #e2e8f0;
  border-radius: 12px;
  background: #fff;
  box-shadow: 0 4px 24px rgba(15, 23, 42, 0.05);
}

.firmware-upload-section,
.firmware-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 18px 22px;
}

.upload-main,
.upload-actions,
.toolbar-right,
.device-cell,
.row-actions {
  display: flex;
  align-items: center;
  gap: 12px;
}

.firmware-upload-section:hover {
  border-color: #4f6ef7;
}

.package-summary {
  display: grid;
  gap: 4px;
}

.package-summary strong {
  color: #0f172a;
}

.package-summary span,
.selection-note,
.firmware-table-wrapper footer {
  color: #64748b;
  font-size: 12px;
}

.firmware-search {
  width: min(280px, 100%);
}

.firmware-table-wrapper {
  overflow: hidden;
}

.firmware-table-wrapper footer {
  padding: 12px 18px;
  text-align: center;
  border-top: 1px solid #f1f5f9;
}

.device-avatar {
  display: grid;
  width: 36px;
  height: 36px;
  place-items: center;
  flex: 0 0 auto;
  border-radius: 9px;
  background: #e8ecff;
  color: #4f6ef7;
  font-size: 11px;
  font-weight: 700;
}

.device-identity {
  display: grid;
  min-width: 0;
  line-height: 18px;
}

.device-identity > * {
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.row-actions {
  justify-content: center;
  gap: 8px;
}

.row-actions .el-button + .el-button { margin-left: 0; }

.device-cell small {
  color: #94a3b8;
}

.checksum,
code {
  color: #475569;
  font-family: Consolas, monospace;
  font-size: 12px;
}

.ota-state-cell {
  display: grid;
  gap: 7px;
}

.ota-state-cell > span {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.ota-state-cell small {
  color: #64748b;
}

.break-code {
  word-break: break-all;
}

@media (max-width: 1180px) {
  .firmware-upload-section,
  .firmware-toolbar {
    align-items: flex-start;
    flex-direction: column;
  }

  .toolbar-right,
  .upload-actions {
    width: 100%;
    flex-wrap: wrap;
  }
}
@media (max-width: 600px) {
  .upload-main { flex-direction: column; align-items: flex-start; overflow-wrap: anywhere; }
}
</style>
