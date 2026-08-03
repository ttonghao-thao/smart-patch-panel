<script setup lang="ts">
import { Delete, Edit, Plus, Refresh } from '@element-plus/icons-vue';
import { computed, onMounted, ref } from 'vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import http, { listResource } from '../api/http';
import { useAuthStore } from '../stores/auth';
import { readApiErrorMessage } from '../utils/apiError';

const auth = useAuthStore();
const canOperate = computed(() => ['SUPER_ADMIN', 'ADMIN'].includes(String(auth.user?.role || '').toUpperCase()));
const loading = ref(false);
const saving = ref(false);
const dialogVisible = ref(false);
const devices = ref<any[]>([]);
const models = ref<any[]>([]);
const brands = ref<any[]>([]);
const racks = ref<any[]>([]);
const keyword = ref('');
const typeFilter = ref('');
const editingId = ref<number>();
const form = ref(emptyForm());

function emptyForm() {
  return {
    deviceId: '', sourceType: 'MANUAL', customerId: '', deviceType: 'SWITCH', modelId: undefined as number | undefined,
    ipAddress: '', snmpVersion: 'v2c', snmpCommunity: 'public', rackId: undefined as number | undefined,
    startU: undefined as number | undefined, uHeight: undefined as number | undefined, status: 'ACTIVE'
  };
}

const selectedModel = computed(() => models.value.find((item) => Number(item.id) === Number(form.value.modelId)));
const filteredModels = computed(() => models.value.filter((item) => String(item.device_category).toUpperCase() === form.value.deviceType));
const filteredDevices = computed(() => devices.value.filter((item) => {
  const matchesType = !typeFilter.value || item.deviceType === typeFilter.value;
  const text = `${item.deviceId || ''} ${item.customerId || ''} ${modelOf(item)?.model_code || ''}`.toLowerCase();
  return matchesType && text.includes(keyword.value.trim().toLowerCase());
}));

async function loadData() {
  loading.value = true;
  try {
    const [deviceResponse, modelData, brandData, rackData] = await Promise.all([
      http.get('/devices', { params: { current: 1, size: 2000 } }),
      listResource<any>('/phase2/device-models', 1, 500),
      listResource<any>('/system/device-brands', 1, 500),
      listResource<any>('/racks', 1, 1000)
    ]);
    devices.value = deviceResponse.data.records || [];
    models.value = modelData.records || [];
    brands.value = brandData.records || [];
    racks.value = rackData.records || [];
  } finally {
    loading.value = false;
  }
}

function modelOf(device: any) {
  return models.value.find((item) => Number(item.id) === Number(device.modelId));
}

function brandOfModel(model: any) {
  return brands.value.find((item) => Number(item.id) === Number(model?.brand_id));
}

function rackLabel(device: any) {
  const rack = racks.value.find((item) => Number(item.id) === Number(device.rackId));
  return rack ? [rack.code, rack.name].filter(Boolean).join(' / ') : '未上架';
}

function typeLabel(type: string) {
  return type === 'SWITCH' ? '交换机' : type === 'DTU' ? 'DTU设备' : type === 'ELECTRONIC_PATCH_PANEL' ? '配线架' : type || '-';
}

function openCreate() {
  editingId.value = undefined;
  form.value = emptyForm();
  dialogVisible.value = true;
}

function openEdit(device: any) {
  editingId.value = Number(device.id);
  form.value = {
    deviceId: device.deviceId || '', sourceType: device.sourceType || 'MANUAL', customerId: device.customerId || '',
    deviceType: device.deviceType || 'SWITCH', modelId: device.modelId, ipAddress: device.ipAddress || '',
    snmpVersion: device.snmpVersion || 'v2c', snmpCommunity: device.snmpCommunity || '', rackId: device.rackId,
    startU: device.startU, uHeight: device.uHeight, status: device.status || 'ACTIVE'
  };
  dialogVisible.value = true;
}

function onModelChange() {
  form.value.uHeight = Number(selectedModel.value?.u_height || 1);
}

function onRackChange() {
  if (!form.value.rackId) form.value.startU = undefined;
}

async function save() {
  if (!form.value.deviceId.trim() || !form.value.modelId) {
    ElMessage.warning('请填写设备ID并选择设备型号');
    return;
  }
  if (form.value.rackId && !form.value.startU) {
    ElMessage.warning('选择所属机柜后必须选择起始 U');
    return;
  }
  if (form.value.deviceType === 'SWITCH' && (!form.value.snmpVersion || !form.value.snmpCommunity.trim())) {
    ElMessage.warning('交换机必须选择 SNMP 版本并填写 SNMP 团体字');
    return;
  }
  saving.value = true;
  try {
    const payload = {
      ...form.value,
      deviceId: form.value.deviceId.trim(), ipAddress: form.value.ipAddress.trim() || null,
      snmpCommunity: form.value.snmpCommunity.trim() || null,
      rackId: form.value.rackId || null, startU: form.value.rackId ? form.value.startU : null,
      uHeight: Number(selectedModel.value?.u_height || form.value.uHeight || 1)
    };
    editingId.value ? await http.put(`/devices/${editingId.value}`, payload) : await http.post('/devices', payload);
    dialogVisible.value = false;
    ElMessage.success(editingId.value ? '设备信息已保存' : '交换机已新增');
    await loadData();
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, '设备保存失败'));
  } finally {
    saving.value = false;
  }
}

async function remove(device: any) {
  await ElMessageBox.confirm(`确认删除交换机「${device.deviceId}」？`, '删除设备', { type: 'warning' });
  try {
    await http.delete(`/devices/${device.id}`);
    ElMessage.success('交换机已删除');
    await loadData();
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, '设备删除失败'));
  }
}

onMounted(loadData);
</script>

<template>
  <section class="page-block device-page" v-loading="loading">
    <div class="toolbar">
      <div class="filters">
        <el-input v-model="keyword" clearable placeholder="搜索设备ID / customer_id / 型号" />
        <el-select v-model="typeFilter" clearable placeholder="全部设备类型">
          <el-option label="交换机" value="SWITCH" /><el-option label="DTU设备" value="DTU" />
          <el-option label="配线架" value="ELECTRONIC_PATCH_PANEL" />
        </el-select>
      </div>
      <div><el-button v-if="canOperate" type="primary" :icon="Plus" @click="openCreate">新增交换机</el-button><el-button :icon="Refresh" @click="loadData">刷新</el-button></div>
    </div>
    <el-table :data="filteredDevices" border>
      <el-table-column prop="deviceId" label="设备ID" min-width="150" />
      <el-table-column label="设备类型" width="120"><template #default="{ row }">{{ typeLabel(row.deviceType) }}</template></el-table-column>
      <el-table-column label="厂商" min-width="120"><template #default="{ row }">{{ brandOfModel(modelOf(row))?.name || '-' }}</template></el-table-column>
      <el-table-column label="设备型号" min-width="140"><template #default="{ row }">{{ modelOf(row)?.model_code || '待完善' }}</template></el-table-column>
      <el-table-column label="端口数" width="90"><template #default="{ row }">{{ modelOf(row)?.port_count ?? '-' }}</template></el-table-column>
      <el-table-column prop="ipAddress" label="IP地址" min-width="130"><template #default="{ row }">{{ row.ipAddress || '-' }}</template></el-table-column>
      <el-table-column label="所属机柜 / U位" min-width="180"><template #default="{ row }">{{ rackLabel(row) }}<span v-if="row.rackId"> · U{{ row.startU }} / {{ row.uHeight }}U</span></template></el-table-column>
      <el-table-column label="配置状态" width="100"><template #default="{ row }"><el-tag :type="row.profileStatus === 'READY' ? 'success' : 'warning'">{{ row.profileStatus === 'READY' ? '已完善' : '待完善' }}</el-tag></template></el-table-column>
      <el-table-column v-if="canOperate" label="操作" width="150" fixed="right"><template #default="{ row }">
        <el-button link type="primary" :icon="Edit" @click="openEdit(row)">编辑</el-button>
        <el-button v-if="row.sourceType === 'MANUAL' && row.deviceType === 'SWITCH'" link type="danger" :icon="Delete" @click="remove(row)">删除</el-button>
      </template></el-table-column>
    </el-table>

    <el-dialog v-model="dialogVisible" :title="editingId ? '编辑设备' : '新增交换机'" width="min(720px, calc(100vw - 32px))">
      <el-form label-width="110px">
        <el-form-item label="设备ID" required><el-input v-model="form.deviceId" maxlength="32" :disabled="form.sourceType === 'MQTT'" /></el-form-item>
        <el-form-item label="租户ID" v-if="form.sourceType === 'MQTT'"><el-input v-model="form.customerId" disabled /></el-form-item>
        <el-form-item label="设备类型" required><el-input :model-value="typeLabel(form.deviceType)" disabled /></el-form-item>
        <el-form-item label="设备型号" required><el-select v-model="form.modelId" class="full" filterable @change="onModelChange"><el-option v-for="model in filteredModels" :key="model.id" :label="model.model_code" :value="model.id" /></el-select></el-form-item>
        <el-form-item label="厂商"><el-input :model-value="brandOfModel(selectedModel)?.name || '-'" disabled /></el-form-item>
        <el-form-item label="端口数量"><el-input :model-value="selectedModel?.port_count ?? '-'" disabled /></el-form-item>
        <el-form-item label="IP地址"><el-input v-model="form.ipAddress" placeholder="选填" /></el-form-item>
        <template v-if="form.deviceType === 'SWITCH'"><el-form-item label="SNMP版本" required><el-select v-model="form.snmpVersion" class="full"><el-option label="v1" value="v1" /><el-option label="v2c" value="v2c" /><el-option label="v3" value="v3" /></el-select></el-form-item><el-form-item label="SNMP团体字" required><el-input v-model="form.snmpCommunity" /></el-form-item></template>
        <el-form-item label="所属机柜"><el-select v-model="form.rackId" class="full" clearable filterable @change="onRackChange"><el-option v-for="rack in racks" :key="rack.id" :label="[rack.code, rack.name].filter(Boolean).join(' / ')" :value="rack.id" /></el-select></el-form-item>
        <el-form-item label="起始U"><el-input-number v-model="form.startU" :min="1" :disabled="!form.rackId" /></el-form-item>
        <el-form-item label="高度U"><el-tag>{{ selectedModel?.u_height || '-' }}U</el-tag></el-form-item>
      </el-form>
      <div v-if="selectedModel?.panel_image_url" class="preview"><img :src="selectedModel.panel_image_url" alt="设备型号样张" /></div>
      <template #footer><el-button @click="dialogVisible=false">取消</el-button><el-button type="primary" :loading="saving" @click="save">保存</el-button></template>
    </el-dialog>
  </section>
</template>

<style scoped>
.device-page{display:flex;flex-direction:column;gap:16px}.toolbar,.filters{display:flex;align-items:center;justify-content:space-between;gap:12px}.filters{justify-content:flex-start}.filters .el-input{width:320px}.filters .el-select{width:180px}.full{width:100%}.preview{display:flex;justify-content:center;padding:12px}.preview img{max-width:100%;max-height:240px;object-fit:contain;border-radius:8px;background:#0f172a}
</style>
