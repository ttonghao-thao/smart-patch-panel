<script setup lang="ts">
import { Connection, Delete, Edit, Monitor, Plus, Refresh, Search, Share } from '@element-plus/icons-vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import { computed, onMounted, reactive, ref } from 'vue';
import http from '../api/http';

type DtuRow = Record<string, any> & {
  id: number;
  code: string;
  name: string;
  ip_address?: string;
  customer_id?: string;
  display_location?: string;
  building_name?: string;
  floor_name?: string;
  room_name?: string;
  rack_name?: string;
  u_position?: number;
  online_status?: string;
};
type CustomerRow = {
  customer_code: string;
  customer_name: string;
};

const loading = ref(false);
const sideLoading = ref(false);
const saving = ref(false);
const actionLoading = ref('');
const dialogVisible = ref(false);
const editingDtuId = ref<number>();
const dtus = ref<DtuRow[]>([]);
const selectedDtuId = ref<number>();
const registers = ref<Record<string, any>[]>([]);
const statusRecords = ref<Record<string, any>[]>([]);
const envReadings = ref<Record<string, any>[]>([]);
const rs485Nodes = ref<Record<string, any>[]>([]);
const customers = ref<CustomerRow[]>([]);
const discoverCustomerId = ref('');
const query = reactive({ keyword: '' });
const form = reactive({
  code: '',
  name: '',
  ipAddress: '',
  customerId: '',
  remark: ''
});

const selectedDtu = computed(() => dtus.value.find((item) => Number(item.id) === selectedDtuId.value));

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
  const { data } = await http.get<{ records: Record<string, any>[] }>('/phase2/mqtt-configs', {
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
    ElMessage.success(`已发布 DTU 发现广播：${data.msgId || data.mqttMsgId || 'discover'}`);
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
        <p>配置 DTU 基础信息，查看注册详情、状态上报、环境传感器和 RS-485 链路</p>
      </div>
      <div class="toolbar-actions">
        <el-input v-model="query.keyword" class="toolbar-input" placeholder="搜索 DTU 编码 / 名称 / IP / 租户 / 位置" clearable @keyup.enter="loadDtus">
          <template #prefix>
            <el-icon><Search /></el-icon>
          </template>
        </el-input>
        <el-button :icon="Search" @click="loadDtus">搜索</el-button>
        <el-button :icon="Refresh" @click="loadDtus">刷新</el-button>
        <el-button type="primary" :icon="Plus" @click="openCreateDialog">新增 DTU</el-button>
        <el-button type="danger" :icon="Delete" :disabled="!selectedDtu" :loading="actionLoading === 'delete'" @click="deleteSelectedDtu">删除 DTU</el-button>
      </div>
    </div>

    <section class="plain-panel">
      <div class="panel-heading">
        <h3>DTU 属性列表</h3>
        <div class="discover-actions">
          <el-select v-model="discoverCustomerId" class="customer-select" placeholder="选择 customer_id">
            <el-option
              v-for="customer in customers"
              :key="customer.customer_code"
              :label="`${customer.customer_code} · ${customer.customer_name}`"
              :value="customer.customer_code"
            />
          </el-select>
          <el-button :icon="Share" :loading="actionLoading === 'discover'" :disabled="!discoverCustomerId" @click="discoverDtus">主动发现 DTU</el-button>
        </div>
      </div>
      <el-table :data="dtus" border stripe table-layout="fixed" highlight-current-row :current-row-key="selectedDtuId" row-key="id" @row-click="selectDtu">
        <el-table-column prop="code" label="DTU 编码" min-width="140" />
        <el-table-column prop="name" label="DTU 名称" min-width="150" />
        <el-table-column prop="ip_address" label="DTU IP 地址" min-width="140" />
        <el-table-column prop="customer_id" label="租户 ID" min-width="130" />
        <el-table-column prop="display_location" label="位置信息" min-width="260">
          <template #default="{ row }">{{ row.display_location || '-' }}</template>
        </el-table-column>
        <el-table-column prop="online_status" label="在线状态" width="110">
          <template #default="{ row }">
            <el-tag :type="statusTag(row.online_status)">{{ row.online_status || 'UNKNOWN' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="heartbeat_time" label="心跳时间" min-width="170" />
        <el-table-column label="操作" width="340" fixed="right">
          <template #default="{ row }">
            <el-button size="small" :icon="Edit" @click.stop="openEditDialog(row)">编辑</el-button>
            <el-button size="small" :icon="Monitor" :loading="actionLoading === 'status' && selectedDtuId === Number(row.id)" @click.stop="sendDtuCommand('status', row)">查状态</el-button>
            <el-button size="small" :icon="Monitor" :loading="actionLoading === 'env' && selectedDtuId === Number(row.id)" @click.stop="sendDtuCommand('env', row)">环境</el-button>
            <el-button size="small" :icon="Connection" :loading="actionLoading === 'jumpers' && selectedDtuId === Number(row.id)" @click.stop="sendDtuCommand('jumpers', row)">跳线</el-button>
          </template>
        </el-table-column>
      </el-table>
    </section>

    <section class="plain-panel" v-loading="sideLoading">
      <el-tabs>
        <el-tab-pane label="DTU 详细信息">
          <el-table :data="registers" border stripe table-layout="fixed" max-height="360">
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
        <el-tab-pane label="DTU 状态信息">
          <el-table :data="statusRecords" border stripe table-layout="fixed" max-height="360">
            <el-table-column prop="received_at" label="上报时间" min-width="170" />
            <el-table-column prop="network_status" label="网络状态" width="110">
              <template #default="{ row }">
                <el-tag :type="statusTag(row.network_status)">{{ row.network_status || row.online || '-' }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="mqtt_connected" label="MQTT" width="100">
              <template #default="{ row }">
                <el-tag :type="statusTag(row.mqtt_connected)">{{ row.mqtt_connected || '-' }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="rs485_status" label="RS-485" width="110" />
            <el-table-column prop="panel_online" label="在线线架" width="100" />
            <el-table-column prop="panel_offline" label="离线线架" width="100" />
            <el-table-column prop="reason" label="原因" min-width="160" />
          </el-table>
        </el-tab-pane>
        <el-tab-pane label="环境信息">
          <el-table :data="envReadings" border stripe table-layout="fixed" max-height="360">
            <el-table-column prop="sensor_update_time" label="采集时间" min-width="170" />
            <el-table-column prop="temperature" label="温度(℃)" width="120" />
            <el-table-column prop="humidity" label="湿度(%)" width="120" />
            <el-table-column prop="created_at" label="入库时间" min-width="170" />
          </el-table>
        </el-tab-pane>
        <el-tab-pane label="RS-485 链路">
          <el-table :data="rs485Nodes" border stripe table-layout="fixed" max-height="360">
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

.plain-panel {
  display: grid;
  gap: 12px;
}

.panel-heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.discover-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}

.customer-select {
  width: 240px;
}

.panel-heading h3 {
  margin: 0;
  font-size: 16px;
}

</style>
