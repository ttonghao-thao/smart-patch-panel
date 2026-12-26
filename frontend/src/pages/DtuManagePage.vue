<script setup lang="ts">
import MenuLink from '../components/MenuLink.vue';
import { Delete, Edit, Monitor, Plus, Refresh, Search, Share, Upload, View } from '@element-plus/icons-vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import type { UploadRequestOptions } from 'element-plus';
import { computed, onMounted, reactive, ref } from 'vue';
import http from '../api/http';
import { canView } from '../utils/menuAccess';
import { useAuthStore } from '../stores/auth';
import {
  firmwareStats,
  formatFirmwareSize,
  otaUiStatus,
  shortChecksum,
  type FirmwarePackageInfo,
  type OtaUiStatus
} from '../utils/dtuFirmware';

type DtuRow = Record<string, any> & {
  id: number;
  code: string;
  name: string;
  ip_address?: string;
  customer_id?: string;
  display_location?: string;
  firmware_version?: string;
  hardware_version?: string;
  online_status?: string;
  heartbeat_time?: string;
  ota_status?: string;
  ota_progress?: string | number;
  target_firmware_version?: string;
};

type CustomerRow = {
  customer_code: string;
  customer_name: string;
};

type FirmwareTableRow = DtuRow & {
  uiStatus: OtaUiStatus;
  uiProgress: number;
};

const loading = ref(false);
const sideLoading = ref(false);
const saving = ref(false);
const auth = useAuthStore();
const firmwareUploading = ref(false);
const actionLoading = ref('');
const firmwareActionLoading = ref('');
const dialogVisible = ref(false);
const detailVisible = ref(false);
const editingDtuId = ref<number>();
const dtus = ref<DtuRow[]>([]);
const selectedDtuId = ref<number>();
const registers = ref<Record<string, any>[]>([]);
const statusRecords = ref<Record<string, any>[]>([]);
const envReadings = ref<Record<string, any>[]>([]);
const rs485Nodes = ref<Record<string, any>[]>([]);
const customers = ref<CustomerRow[]>([]);
const discoverCustomerId = ref('');
const firmwarePackage = ref<FirmwarePackageInfo>();
const firmwareFilter = ref<'all' | 'pending' | 'upgrading' | 'done' | 'failed'>('all');
const query = reactive({ keyword: '' });
const form = reactive({
  code: '',
  name: '',
  ipAddress: '',
  customerId: '',
  remark: ''
});

const selectedDtu = computed(() => dtus.value.find((item) => Number(item.id) === selectedDtuId.value));
const canOperate = computed(() => auth.canWrite);
const canUpgrade = computed(() => canOperate.value && canView(auth.user, '/system/firmware-upgrade'));
const firmwareRows = computed<FirmwareTableRow[]>(() =>
  dtus.value.map((row) => {
    const uiStatus = otaUiStatus(row, firmwarePackage.value);
    return {
      ...row,
      uiStatus,
      uiProgress: otaProgress(row, uiStatus)
    };
  })
);
const filteredFirmwareRows = computed(() =>
  firmwareFilter.value === 'all' ? firmwareRows.value : firmwareRows.value.filter((row) => row.uiStatus === firmwareFilter.value)
);
const stats = computed(() => firmwareStats(dtus.value, firmwarePackage.value));

async function loadDtus() {
  loading.value = true;
  try {
    const { data } = await http.get('/dtus', { params: { current: 1, size: 200, keyword: query.keyword || undefined } });
    dtus.value = data.records || [];
    if (!selectedDtuId.value || !dtus.value.some((item) => Number(item.id) === selectedDtuId.value)) {
      selectedDtuId.value = dtus.value[0] ? Number(dtus.value[0].id) : undefined;
    }
    await loadSelectedDtuData();
  } finally {
    loading.value = false;
  }
}

async function loadCustomers() {
  const { data } = await http.get<{ records: Record<string, any>[] }>('/ops-monitor/customer-options', {
    params: { current: 1, size: 500, keyword: undefined }
  });
  const records = (data.records || []).filter((item) => item.enabled === true && item.status === 'ACTIVE');
  const source = records.length ? records : data.records || [];
  customers.value = source
    .map((item) => String(item.customer_id || '').trim())
    .filter(Boolean)
    .filter((value, index, array) => array.indexOf(value) === index)
    .map((value) => ({ customer_code: value, customer_name: value }));
  if (!discoverCustomerId.value && customers.value[0]) {
    discoverCustomerId.value = customers.value[0].customer_code;
  }
  if (!form.customerId && customers.value[0]) {
    form.customerId = customers.value[0].customer_code;
  }
}

async function loadSelectedDtuData() {
  if (!selectedDtuId.value) {
    registers.value = [];
    statusRecords.value = [];
    envReadings.value = [];
    rs485Nodes.value = [];
    return;
  }
  sideLoading.value = true;
  try {
    const [registerResult, statusResult, envResult, rs485Result] = await Promise.all([
      http.get(`/dtus/${selectedDtuId.value}/registers`, { params: { size: 50 } }),
      http.get(`/dtus/${selectedDtuId.value}/status-records`, { params: { size: 50 } }),
      http.get(`/dtus/${selectedDtuId.value}/env-readings`, { params: { size: 50 } }),
      http.get(`/dtus/${selectedDtuId.value}/rs485-chain`)
    ]);
    registers.value = registerResult.data.records || [];
    statusRecords.value = statusResult.data.records || [];
    envReadings.value = envResult.data.records || [];
    rs485Nodes.value = rs485Result.data.records || [];
  } finally {
    sideLoading.value = false;
  }
}

async function selectDtu(row: DtuRow) {
  selectedDtuId.value = Number(row.id);
  await loadSelectedDtuData();
}

function openCreateDialog() {
  editingDtuId.value = undefined;
  Object.assign(form, {
    code: '',
    name: '',
    ipAddress: '',
    customerId: discoverCustomerId.value || customers.value[0]?.customer_code || '',
    remark: ''
  });
  dialogVisible.value = true;
}

function openEditDialog(row: DtuRow) {
  editingDtuId.value = Number(row.id);
  Object.assign(form, {
    code: row.code || '',
    name: row.name || '',
    ipAddress: row.ip_address || '',
    customerId: row.customer_id || discoverCustomerId.value || customers.value[0]?.customer_code || '',
    remark: row.remark || ''
  });
  dialogVisible.value = true;
}

async function saveDtu() {
  if (saving.value) {
    return;
  }
  if (!form.code.trim() || !form.name.trim() || !form.customerId.trim()) {
    ElMessage.warning('请填写 DTU 编码、DTU 名称并选择租户 ID');
    return;
  }
  saving.value = true;
  try {
    const payload = {
      code: form.code.trim(),
      name: form.name.trim(),
      ipAddress: form.ipAddress.trim(),
      customerId: form.customerId.trim(),
      remark: form.remark.trim()
    };
    const { data } = editingDtuId.value
      ? await http.put(`/dtus/${editingDtuId.value}`, payload)
      : await http.post('/dtus', payload);
    dialogVisible.value = false;
    selectedDtuId.value = Number(data.id);
    ElMessage.success(editingDtuId.value ? 'DTU 信息已更新' : 'DTU 信息已新增');
    await loadDtus();
  } finally {
    saving.value = false;
  }
}

async function deleteSelectedDtu() {
  if (!selectedDtu.value) {
    ElMessage.warning('请先选择一个 DTU');
    return;
  }
  await ElMessageBox.confirm(`确认删除 ${selectedDtu.value.code}？相关面板、端口状态和环境记录会随 DTU 一并清理。`, '删除 DTU', {
    type: 'warning',
    confirmButtonText: '删除',
    cancelButtonText: '取消'
  });
  actionLoading.value = 'delete';
  try {
    await http.delete(`/dtus/${selectedDtu.value.id}`);
    ElMessage.success('DTU 已删除');
    selectedDtuId.value = undefined;
    await loadDtus();
  } finally {
    actionLoading.value = '';
  }
}

async function discoverDtus() {
  if (!discoverCustomerId.value) {
    ElMessage.warning('请先在系统配置中创建并选择 customer_id');
    return;
  }
  actionLoading.value = 'discover';
  try {
    const { data } = await http.post('/mqtt/broadcast/discover', { customerId: discoverCustomerId.value });
    const requestId = String(data.requestId || data.msgId || data.mqttMsgId || '');
    ElMessage.info(`已发布 DTU 发现广播：${requestId || 'discover'}，正在等待设备注册`);
    await new Promise((resolve) => window.setTimeout(resolve, (Number(data.timeoutSeconds) || 5) * 1000 + 250));
    const { data: discovery } = await http.get(`/mqtt/broadcast/discover/${encodeURIComponent(requestId)}`);
    const responseCount = Number(discovery.responseCount || 0);
    if (responseCount > 0) {
      ElMessage.success(`DTU 发现完成：${responseCount} 台设备已响应`);
    } else {
      ElMessage.warning('DTU 发现已超时：没有设备返回 REGISTER');
    }
    await loadDtus();
  } finally {
    actionLoading.value = '';
  }
}

async function sendDtuCommand(type: 'status' | 'env' | 'jumpers', row?: DtuRow) {
  const targetDtu = row || selectedDtu.value;
  if (!targetDtu) {
    ElMessage.warning('请先选择一个 DTU');
    return;
  }
  selectedDtuId.value = Number(targetDtu.id);
  const apiMap = {
    status: `/dtus/${targetDtu.id}/query-status`,
    env: `/dtus/${targetDtu.id}/query-env-sensor`,
    jumpers: `/dtus/${targetDtu.id}/query-jumpers`
  };
  const labelMap = {
    status: 'DTU 状态查询',
    env: '环境传感器查询',
    jumpers: '跳线状态查询'
  };
  actionLoading.value = type;
  try {
    const { data } = await http.post(apiMap[type]);
    ElMessage.success(`已下发${labelMap[type]}：${data.commandNo}`);
    await loadSelectedDtuData();
    await loadDtus();
    window.setTimeout(() => {
      void loadDtus();
    }, 2500);
  } finally {
    actionLoading.value = '';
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
    options.onSuccess?.(data);
    ElMessage.success(`固件包解析成功：${data.firmwareVersion}`);
  } catch (error) {
    options.onError?.(error as any);
    throw error;
  } finally {
    firmwareUploading.value = false;
  }
}

async function startOtaUpgrade(row: FirmwareTableRow) {
  if (!firmwarePackage.value) {
    ElMessage.warning('请先上传并解析固件包');
    return;
  }
  if (row.uiStatus === 'upgrading') {
    ElMessage.warning('该 DTU 正在升级中');
    return;
  }
  if (!firmwarePackage.value.forceUpgrade && row.firmware_version === firmwarePackage.value.firmwareVersion) {
    ElMessage.warning('当前固件版本已等于目标版本，未开启强制升级时不会重复下发');
    return;
  }
  await ElMessageBox.confirm(
    `确认向 ${row.code} 下发 OTA_UPGRADE，目标版本 ${firmwarePackage.value.firmwareVersion}？`,
    '固件升级',
    { type: 'warning', confirmButtonText: '下发升级', cancelButtonText: '取消' }
  );
  await dispatchOtaUpgrade(row);
}

async function dispatchOtaUpgrade(row: FirmwareTableRow) {
  if (!firmwarePackage.value) {
    return;
  }
  firmwareActionLoading.value = `upgrade-${row.id}`;
  try {
    const { data } = await http.post(`/dtus/${row.id}/ota-upgrade`, {
      firmwareUrl: firmwarePackage.value.firmwareUrl,
      firmwareVersion: firmwarePackage.value.firmwareVersion,
      fileSize: firmwarePackage.value.fileSize,
      checksum: firmwarePackage.value.checksum,
      checksumType: firmwarePackage.value.checksumType,
      forceUpgrade: firmwarePackage.value.forceUpgrade
    });
    row.ota_status = 'DOWNLOADING';
    row.ota_progress = 0;
    row.target_firmware_version = firmwarePackage.value.firmwareVersion;
    ElMessage.success(`已下发固件升级指令：${data.commandNo}`);
    window.setTimeout(() => {
      void loadDtus();
    }, 2500);
  } finally {
    firmwareActionLoading.value = '';
  }
}

async function batchUpgrade() {
  if (!firmwarePackage.value) {
    ElMessage.warning('请先上传并解析固件包');
    return;
  }
  const targets = firmwareRows.value.filter((row) => row.uiStatus === 'pending' || row.uiStatus === 'failed');
  if (!targets.length) {
    ElMessage.warning('没有需要升级的 DTU');
    return;
  }
  await ElMessageBox.confirm(`确认向 ${targets.length} 台 DTU 批量下发 OTA_UPGRADE？`, '批量固件升级', {
    type: 'warning',
    confirmButtonText: '批量下发',
    cancelButtonText: '取消'
  });
  firmwareActionLoading.value = 'batch';
  try {
    const commandNos: string[] = [];
    for (const row of targets) {
      const { data } = await http.post(`/dtus/${row.id}/ota-upgrade`, {
        firmwareUrl: firmwarePackage.value.firmwareUrl,
        firmwareVersion: firmwarePackage.value.firmwareVersion,
        fileSize: firmwarePackage.value.fileSize,
        checksum: firmwarePackage.value.checksum,
        checksumType: firmwarePackage.value.checksumType,
        forceUpgrade: firmwarePackage.value.forceUpgrade
      });
      if (data.commandNo) {
        commandNos.push(data.commandNo);
      }
    }
    ElMessage.success(`已下发 ${targets.length} 条固件升级指令${commandNos.length ? `：${commandNos.join('，')}` : ''}`);
    await loadDtus();
  } finally {
    firmwareActionLoading.value = '';
  }
}

function openDetail(row: DtuRow) {
  selectedDtuId.value = Number(row.id);
  detailVisible.value = true;
  void loadSelectedDtuData();
}

function otaProgress(row: DtuRow, uiStatus: OtaUiStatus) {
  if (uiStatus === 'done') {
    return 100;
  }
  const progress = Number(row.ota_progress);
  return Number.isFinite(progress) ? Math.max(0, Math.min(100, Math.round(progress))) : 0;
}

function targetFirmware(row?: DtuRow) {
  return firmwarePackage.value?.firmwareVersion || row?.target_firmware_version || '-';
}

function statusTag(status?: string) {
  const value = String(status || '').toUpperCase();
  if (value === 'ONLINE' || value === 'NORMAL' || value === 'TRUE') {
    return 'success';
  }
  if (value === 'OFFLINE' || value === 'ALARM' || value === 'WARNING' || value === 'FALSE') {
    return 'danger';
  }
  return 'warning';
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

onMounted(async () => {
  await loadCustomers();
  await loadDtus();
});
</script>

<template>
  <section class="page-block dtu-page" v-loading="loading">
    <div class="page-toolbar">
      <div>
        <h2>DTU 管理</h2>
        <p>展示 DTU 当前硬件和固件版本，并通过 MQTT OTA_UPGRADE 完成固件升级</p>
      </div>
      <div class="toolbar-actions">
        <el-input v-model="query.keyword" class="toolbar-input" placeholder="搜索 DTU 编码 / 名称 / IP / 租户 / 位置" clearable @keyup.enter="loadDtus">
          <template #prefix>
            <el-icon><Search /></el-icon>
          </template>
        </el-input>
        <el-button :icon="Search" @click="loadDtus">搜索</el-button>
        <el-button :icon="Refresh" @click="loadDtus">刷新</el-button>
        <el-button v-if="canOperate" type="primary" :icon="Plus" @click="openCreateDialog">新增 DTU</el-button>
        <el-button v-if="canOperate" type="danger" :icon="Delete" :disabled="!selectedDtu" :loading="actionLoading === 'delete'" @click="deleteSelectedDtu">删除 DTU</el-button>
      </div>
    </div>

    <section class="firmware-upload-panel">
      <div class="firmware-upload-left">
        <el-upload v-if="canUpgrade" :show-file-list="false" accept=".tar.gz,.gz,application/gzip" :http-request="uploadFirmware">
          <el-button type="primary" :icon="Upload" :loading="firmwareUploading">上传固件包</el-button>
        </el-upload>
        <div class="firmware-package-info">
          <strong>{{ firmwarePackage?.firmwareVersion || '未选择固件包' }}</strong>
          <span v-if="firmwarePackage">
            {{ formatFirmwareSize(firmwarePackage.fileSize) }} · {{ firmwarePackage.checksumType }} · {{ firmwarePackage.forceUpgrade ? '强制升级' : '同版本跳过' }}
          </span>
          <span v-else>上传 DTU 应用包 .tar.gz（内含 firmware/firmware.json）</span>
        </div>
      </div>
      <div class="firmware-upload-actions">
        <el-select v-model="discoverCustomerId" class="customer-select" placeholder="选择 customer_id">
          <el-option
            v-for="customer in customers"
            :key="customer.customer_code"
            :label="`${customer.customer_code} · ${customer.customer_name}`"
            :value="customer.customer_code"
          />
        </el-select>
        <el-button v-if="canOperate" :icon="Share" :loading="actionLoading === 'discover'" :disabled="!discoverCustomerId" @click="discoverDtus">发现 DTU</el-button>
        <el-switch
          v-if="canUpgrade && firmwarePackage"
          v-model="firmwarePackage.forceUpgrade"
          active-text="强制升级"
          inactive-text="同版本跳过"
        />
        <el-button v-if="canUpgrade" type="success" :icon="Upload" :disabled="!firmwarePackage" :loading="firmwareActionLoading === 'batch'" @click="batchUpgrade">批量升级</el-button>
      </div>
    </section>

    <section class="firmware-stats">
      <div class="firmware-stat">
        <span>总设备</span>
        <strong>{{ stats.total }}</strong>
      </div>
      <div class="firmware-stat warning">
        <span>待升级</span>
        <strong>{{ stats.pending }}</strong>
      </div>
      <div class="firmware-stat primary">
        <span>升级中</span>
        <strong>{{ stats.upgrading }}</strong>
      </div>
      <div class="firmware-stat success">
        <span>已升级</span>
        <strong>{{ stats.done }}</strong>
      </div>
      <div class="firmware-stat danger">
        <span>失败</span>
        <strong>{{ stats.failed }}</strong>
      </div>
    </section>

    <section class="plain-panel">
      <div class="panel-heading">
        <h3>DTU 固件版本与升级</h3>
        <el-radio-group v-model="firmwareFilter" size="small">
          <el-radio-button label="all">全部</el-radio-button>
          <el-radio-button label="pending">待升级</el-radio-button>
          <el-radio-button label="upgrading">升级中</el-radio-button>
          <el-radio-button label="done">已升级</el-radio-button>
          <el-radio-button label="failed">失败</el-radio-button>
        </el-radio-group>
      </div>
      <el-table :data="filteredFirmwareRows" border stripe table-layout="fixed" highlight-current-row :current-row-key="selectedDtuId" row-key="id" @row-click="selectDtu">
        <el-table-column label="DTU" min-width="220">
          <template #default="{ row }">
            <div class="dtu-name-cell">
              <strong>{{ row.code }}</strong>
              <span>{{ row.name || '-' }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column prop="hardware_version" label="硬件版本" width="120">
          <template #default="{ row }">{{ row.hardware_version || '-' }}</template>
        </el-table-column>
        <el-table-column prop="firmware_version" label="当前固件" width="130">
          <template #default="{ row }">
            <el-tag type="info">{{ row.firmware_version || '-' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="目标固件" width="130">
          <template #default="{ row }">
            <el-tag :type="targetFirmware(row) !== '-' ? 'warning' : 'info'">{{ targetFirmware(row) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="固件包" min-width="210">
          <template #default>
            <div class="firmware-meta">
              <span>{{ formatFirmwareSize(firmwarePackage?.fileSize) }}</span>
              <span>{{ firmwarePackage?.checksumType || '-' }}</span>
              <span :title="firmwarePackage?.checksum">{{ shortChecksum(firmwarePackage?.checksum) }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="OTA 状态" min-width="170">
          <template #default="{ row }">
            <div class="ota-status-cell">
              <el-tag :type="otaTag(row.uiStatus)">{{ otaLabel(row.uiStatus) }}</el-tag>
              <el-progress :percentage="row.uiProgress" :stroke-width="7" :show-text="false" />
            </div>
          </template>
        </el-table-column>
        <el-table-column prop="online_status" label="在线" width="110">
          <template #default="{ row }">
            <el-tag :type="statusTag(row.online_status)">{{ row.online_status || 'UNKNOWN' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="heartbeat_time" label="心跳时间" min-width="170" />
        <el-table-column label="操作" width="390" fixed="right">
          <template #default="{ row }">
            <el-button size="small" :icon="View" @click.stop="openDetail(row)">详情</el-button>
            <el-button v-if="canOperate" size="small" :icon="Edit" @click.stop="openEditDialog(row)">编辑</el-button>
            <el-button v-if="canOperate" size="small" :icon="Monitor" :loading="actionLoading === 'status' && selectedDtuId === Number(row.id)" @click.stop="sendDtuCommand('status', row)">查状态</el-button>
            <el-button
              v-if="canUpgrade"
              size="small"
              type="primary"
              :icon="Upload"
              :disabled="!firmwarePackage || row.uiStatus === 'upgrading'"
              :loading="firmwareActionLoading === `upgrade-${row.id}`"
              @click.stop="startOtaUpgrade(row)"
            >
              升级
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </section>

    <section class="plain-panel" v-loading="sideLoading">
      <el-tabs>
        <el-tab-pane label="DTU 注册版本">
          <el-table :data="registers" border stripe table-layout="fixed" max-height="320">
            <el-table-column prop="received_at" label="注册时间" min-width="170" />
            <el-table-column prop="customer_id" label="租户 ID" min-width="120" />
            <el-table-column prop="dtu_code" label="DTU 编码" min-width="130" />
            <el-table-column prop="firmware_version" label="固件版本" min-width="120" />
            <el-table-column prop="hardware_version" label="硬件版本" min-width="120" />
            <el-table-column prop="panel_count" label="配线架数量" width="110" />
            <el-table-column prop="network_type" label="网络类型" width="110" />
            <el-table-column prop="signal_strength" label="信号" width="90" />
            <el-table-column prop="uptime" label="运行时长 ms" min-width="130" />
          </el-table>
        </el-tab-pane>
        <el-tab-pane label="DTU 状态与 OTA">
          <el-table :data="statusRecords" border stripe table-layout="fixed" max-height="320">
            <el-table-column prop="received_at" label="上报时间" min-width="170" />
            <el-table-column prop="network_status" label="网络状态" width="110">
              <template #default="{ row }">
                <el-tag :type="statusTag(row.network_status)">{{ row.network_status || row.online || '-' }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="ota_status" label="OTA 状态" width="130" />
            <el-table-column prop="ota_progress" label="OTA 进度" width="110" />
            <el-table-column prop="firmware_version" label="上报固件" width="120" />
            <el-table-column prop="mqtt_connected" label="MQTT" width="100">
              <template #default="{ row }">
                <el-tag :type="statusTag(row.mqtt_connected)">{{ row.mqtt_connected || '-' }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="rs485_status" label="RS-485" width="110" />
            <el-table-column prop="panel_online" label="在线线架" width="100" />
            <el-table-column prop="panel_offline" label="离线线架" width="100" />
          </el-table>
        </el-tab-pane>
        <el-tab-pane label="环境信息">
          <el-table :data="envReadings" border stripe table-layout="fixed" max-height="320">
            <el-table-column prop="sensor_update_time" label="采集时间" min-width="170" />
            <el-table-column prop="temperature" label="温度(℃)" width="120" />
            <el-table-column prop="humidity" label="湿度(%)" width="120" />
            <el-table-column prop="created_at" label="入库时间" min-width="170" />
          </el-table>
        </el-tab-pane>
        <el-tab-pane label="RS-485 链路">
          <el-table :data="rs485Nodes" border stripe table-layout="fixed" max-height="320">
            <el-table-column prop="bus_no" label="总线" width="72" />
            <el-table-column prop="chain_position" label="顺序" width="72" />
            <el-table-column prop="panel_id" label="线架 ID" min-width="130" />
            <el-table-column prop="panel_name" label="线架名称" min-width="140" />
            <el-table-column prop="modbus_address" label="地址" width="80" />
            <el-table-column prop="online" label="在线" width="90">
              <template #default="{ row }">
                <el-tag :type="row.online ? 'success' : 'danger'">{{ row.online ? '在线' : '离线' }}</el-tag>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>
      </el-tabs>
    </section>
  </section>

  <el-dialog v-model="detailVisible" title="DTU 固件详情" width="720px" destroy-on-close>
    <el-descriptions v-if="selectedDtu" :column="2" border>
      <el-descriptions-item label="DTU ID">{{ selectedDtu.code }}
        <MenuLink :to="{path:'/racks',query:{view:'cascade',scope:'1',dtuId:selectedDtu.id}}">管理范围</MenuLink></el-descriptions-item>
      <el-descriptions-item label="DTU 名称">{{ selectedDtu.name || '-' }}</el-descriptions-item>
      <el-descriptions-item label="硬件版本">{{ selectedDtu.hardware_version || '-' }}</el-descriptions-item>
      <el-descriptions-item label="当前固件">{{ selectedDtu.firmware_version || '-' }}</el-descriptions-item>
      <el-descriptions-item label="目标固件">{{ targetFirmware(selectedDtu) }}</el-descriptions-item>
      <el-descriptions-item label="文件大小">{{ formatFirmwareSize(firmwarePackage?.fileSize) }}</el-descriptions-item>
      <el-descriptions-item label="校验算法">{{ firmwarePackage?.checksumType || '-' }}</el-descriptions-item>
      <el-descriptions-item label="强制升级">{{ firmwarePackage?.forceUpgrade ? '是' : '否' }}</el-descriptions-item>
      <el-descriptions-item label="下载地址" :span="2">{{ firmwarePackage?.firmwareUrl || '-' }}</el-descriptions-item>
      <el-descriptions-item label="校验值" :span="2">{{ firmwarePackage?.checksum || '-' }}</el-descriptions-item>
    </el-descriptions>
  </el-dialog>

  <el-dialog v-model="dialogVisible" :title="editingDtuId ? '编辑 DTU' : '新增 DTU'" width="560px" destroy-on-close>
    <el-form label-width="112px" @submit.prevent>
      <el-form-item label="DTU 编码" required>
        <el-input v-model="form.code" placeholder="即接口文档里的 dtu_id" :disabled="Boolean(editingDtuId)" />
      </el-form-item>
      <el-form-item label="DTU 名称" required>
        <el-input v-model="form.name" placeholder="例如 研发楼弱电间 DTU" />
      </el-form-item>
      <el-form-item label="DTU IP 地址">
        <el-input v-model="form.ipAddress" placeholder="例如 192.168.1.200" />
      </el-form-item>
      <el-form-item label="租户 ID">
        <el-select v-model="form.customerId" placeholder="选择系统配置中的 customer_id" filterable>
          <el-option
            v-for="customer in customers"
            :key="customer.customer_code"
            :label="`${customer.customer_code} · ${customer.customer_name}`"
            :value="customer.customer_code"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="备注">
        <el-input v-model="form.remark" type="textarea" :rows="3" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="dialogVisible = false">取消</el-button>
      <el-button type="primary" :loading="saving" @click="saveDtu">保存</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.dtu-page {
  display: grid;
  gap: 16px;
}

.toolbar-input {
  width: 300px;
}

.plain-panel,
.firmware-upload-panel {
  display: grid;
  gap: 12px;
}

.firmware-upload-panel {
  grid-template-columns: minmax(360px, 1fr) auto;
  align-items: center;
  padding: 14px;
  border: 1px solid #dfe7f2;
  border-radius: 8px;
  background: #f8fafc;
}

.firmware-upload-left,
.firmware-upload-actions,
.panel-heading {
  display: flex;
  align-items: center;
  gap: 12px;
}

.firmware-upload-actions,
.panel-heading {
  justify-content: space-between;
}

.firmware-package-info {
  display: grid;
  gap: 3px;
  color: #64748b;
  font-size: 13px;
}

.firmware-package-info strong {
  color: #172033;
  font-size: 15px;
}

.firmware-stats {
  display: grid;
  grid-template-columns: repeat(5, minmax(120px, 1fr));
  gap: 12px;
}

.firmware-stat {
  padding: 14px 16px;
  border: 1px solid #e3e8f0;
  border-radius: 8px;
  background: #ffffff;
}

.firmware-stat span {
  display: block;
  color: #64748b;
  font-size: 13px;
}

.firmware-stat strong {
  display: block;
  margin-top: 6px;
  color: #172033;
  font-size: 24px;
  line-height: 1;
}

.firmware-stat.warning strong {
  color: #d97706;
}

.firmware-stat.primary strong {
  color: #2563eb;
}

.firmware-stat.success strong {
  color: #16a34a;
}

.firmware-stat.danger strong {
  color: #dc2626;
}

.panel-heading h3 {
  margin: 0;
  font-size: 16px;
}

.customer-select {
  width: 240px;
}

.dtu-name-cell,
.firmware-meta,
.ota-status-cell {
  display: grid;
  gap: 4px;
}

.dtu-name-cell span,
.firmware-meta {
  color: #64748b;
  font-size: 12px;
}

.firmware-meta {
  grid-template-columns: auto auto 1fr;
  align-items: center;
}

@media (max-width: 1100px) {
  .firmware-upload-panel,
  .firmware-stats {
    grid-template-columns: 1fr;
  }

  .firmware-upload-actions,
  .panel-heading {
    align-items: flex-start;
    flex-direction: column;
  }
}
</style>
