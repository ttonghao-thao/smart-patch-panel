<script setup lang="ts">
import { Delete, Edit, Plus, Refresh, Setting } from '@element-plus/icons-vue';
import { computed, onMounted, ref } from 'vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import http, { listResource } from '../api/http';
import { useAuthStore } from '../stores/auth';
import { readApiErrorMessage } from '../utils/apiError';

type DeviceAsset = Record<string, any>;
type DtuGroup = {
  dtuControllerId: number;
  dtu?: DeviceAsset;
  panels: DeviceAsset[];
  defaultPanelModelId?: number;
  defaultPanelModelCode?: string;
  effectivePanelModelCode?: string;
  panelModelStatus: string;
  activePanelCount: number;
  inactivePanelCount: number;
};

const auth = useAuthStore();
const canOperate = computed(() => ['SUPER_ADMIN', 'ADMIN'].includes(String(auth.user?.role || '').toUpperCase()));
const loading = ref(false);
const saving = ref(false);
const dialogVisible = ref(false);
const modelDialogVisible = ref(false);
const viewMode = ref<'RELATION' | 'RACK'>('RELATION');
const relationTab = ref<'DTU' | 'SWITCH' | 'CABLE_MANAGER'>('DTU');
const keyword = ref('');
const customerFilter = ref('');
const rackFilter = ref<number>();
const profileFilter = ref('');
const onlineFilter = ref('');
const models = ref<any[]>([]);
const brands = ref<any[]>([]);
const racks = ref<any[]>([]);
const dtuGroups = ref<DtuGroup[]>([]);
const switches = ref<DeviceAsset[]>([]);
const cableManagers = ref<DeviceAsset[]>([]);
const orphanPanels = ref<DeviceAsset[]>([]);
const allAssets = ref<DeviceAsset[]>([]);
const summary = ref<Record<string, number>>({});
const editing = ref<DeviceAsset>();
const targetGroup = ref<DtuGroup>();
const panelModelId = ref<number>();
const form = ref(emptyForm());
const supportedSnmpVersions = ['v1', 'v2c'];

function emptyForm() {
  return {
    deviceId: '', sourceType: 'MANUAL', customerId: '', deviceType: 'SWITCH', modelId: undefined as number | undefined,
    ipAddress: '', snmpVersion: 'v2c', snmpCommunity: '', rackId: undefined as number | undefined,
    startU: undefined as number | undefined, uHeight: undefined as number | undefined, status: 'ACTIVE'
  };
}

const customers = computed(() => [...new Set(allAssets.value.map((asset) => asset.customerId).filter(Boolean))].sort());
const selectedModel = computed(() => models.value.find((item) => Number(item.id) === Number(form.value.modelId)));
const filteredModels = computed(() => models.value.filter((item) => String(item.device_category).toUpperCase() === form.value.deviceType));
const panelModels = computed(() => models.value.filter((item) => String(item.device_category).toUpperCase() === 'ELECTRONIC_PATCH_PANEL'));
const selectedPanelModel = computed(() => panelModels.value.find((item) => Number(item.id) === Number(panelModelId.value)));
const unsupportedSnmpVersion = computed(() => form.value.deviceType === 'SWITCH'
  && Boolean(form.value.snmpVersion)
  && !supportedSnmpVersions.includes(form.value.snmpVersion));
const dtuTreeRows = computed(() => dtuGroups.value.map((group) => ({
  ...group.dtu,
  treeKey: `dtu-${group.dtuControllerId}`,
  rowKind: 'DTU',
  group,
  children: group.panels.map((panel) => ({ ...panel, treeKey: `panel-${panel.id}`, rowKind: 'PANEL', group }))
})));
const rackGroups = computed(() => {
  const byRack = new Map<string, { key: string; label: string; rackId?: number; assets: DeviceAsset[] }>();
  for (const asset of allAssets.value) {
    const key = asset.rackId ? `rack-${asset.rackId}` : 'unplaced';
    if (!byRack.has(key)) byRack.set(key, {
      key,
      rackId: asset.rackId,
      label: asset.rackId ? [asset.buildingName, asset.floorName, asset.roomName, [asset.rackCode, asset.rackName].filter(Boolean).join(' / ')].filter(Boolean).join('｜') : '未上架设备',
      assets: []
    });
    byRack.get(key)!.assets.push(asset);
  }
  return [...byRack.values()].map((group) => ({
    ...group,
    assets: group.assets.sort((left, right) => Number(left.startU || 9999) - Number(right.startU || 9999))
  }));
});

async function loadData() {
  loading.value = true;
  try {
    const [overview, modelData, brandData, rackData] = await Promise.all([
      http.get('/devices/management-overview', { params: {
        keyword: keyword.value || undefined, customerId: customerFilter.value || undefined, rackId: rackFilter.value,
        profileStatus: profileFilter.value || undefined, online: onlineFilter.value || undefined
      } }),
      listResource<any>('/phase2/device-models', 1, 500),
      listResource<any>('/system/device-brands', 1, 500),
      http.get('/racks/overview')
    ]);
    dtuGroups.value = overview.data.dtuGroups || [];
    switches.value = overview.data.switches || [];
    cableManagers.value = overview.data.cableManagers || [];
    orphanPanels.value = overview.data.orphanPanels || [];
    allAssets.value = overview.data.assets || [];
    summary.value = overview.data.summary || {};
    models.value = modelData.records || [];
    brands.value = brandData.records || [];
    racks.value = rackData.data.records || [];
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, '设备管理数据加载失败'));
  } finally {
    loading.value = false;
  }
}

function typeLabel(type?: string) {
  return type === 'CABLE_MANAGER' ? '理线架' : type === 'SWITCH' ? '交换机' : type === 'DTU' ? 'DTU' : type === 'ELECTRONIC_PATCH_PANEL' ? '配线架' : type || '-';
}

function modelOf(asset?: DeviceAsset) { return models.value.find((item) => Number(item.id) === Number(asset?.modelId)); }
function brandName(asset?: DeviceAsset) { return brands.value.find((item) => Number(item.id) === Number(modelOf(asset)?.brand_id))?.name || '-'; }
function rackLabel(rack: any) { return [rack.buildingName, rack.floorName, rack.roomName, [rack.code, rack.name].filter(Boolean).join(' / ')].filter(Boolean).join('｜'); }
function profileType(status?: string) { return status === 'READY' ? 'success' : 'warning'; }
function runtimeType(status?: string) { return status === 'ONLINE' ? 'success' : status === 'OFFLINE' ? 'info' : 'warning'; }
function uRange(asset: DeviceAsset) {
  if (!asset.rackId || !asset.startU) return '未上架';
  const end = Number(asset.startU) + Math.max(1, Number(asset.uHeight || 1)) - 1;
  return end === Number(asset.startU) ? `U${asset.startU}` : `U${asset.startU}-U${end}`;
}

function openCreate() {
  editing.value = undefined;
  form.value = emptyForm();
  dialogVisible.value = true;
}

function openEdit(asset: DeviceAsset) {
  editing.value = asset;
  form.value = {
    deviceId: asset.deviceId || '', sourceType: asset.sourceType || 'MANUAL', customerId: asset.customerId || '',
    deviceType: asset.deviceType || 'SWITCH', modelId: asset.modelId, ipAddress: asset.ipAddress || '',
    snmpVersion: asset.snmpVersion || 'v2c', snmpCommunity: asset.snmpCommunity || '', rackId: asset.rackId,
    startU: asset.startU, uHeight: asset.uHeight, status: asset.assetStatus || 'ACTIVE'
  };
  dialogVisible.value = true;
}

function onModelChange() { form.value.uHeight = Number(selectedModel.value?.u_height || 1); }
function onRackChange() { if (!form.value.rackId) form.value.startU = undefined; }

async function save() {
  if (!form.value.deviceId.trim()) return ElMessage.warning('设备ID不能为空');
  if (form.value.deviceType === 'ELECTRONIC_PATCH_PANEL' && !form.value.modelId) return ElMessage.warning('请先在所属 DTU 行设置统一配线架型号');
  if (form.value.deviceType !== 'ELECTRONIC_PATCH_PANEL' && !form.value.modelId) return ElMessage.warning('请选择设备型号');
  if (form.value.rackId && !form.value.startU) return ElMessage.warning('选择所属机柜后必须选择起始 U 位');
  if (form.value.deviceType === 'SWITCH' && (!form.value.snmpVersion || !form.value.snmpCommunity.trim())) return ElMessage.warning('交换机必须填写 SNMP 配置');
  if (unsupportedSnmpVersion.value) return ElMessage.warning('当前采集器仅支持 SNMP v1 或 v2c，请修改版本后保存');
  saving.value = true;
  try {
    const payload = {
      ...form.value,
      deviceId: form.value.deviceId.trim(), ipAddress: form.value.ipAddress.trim() || null,
      snmpCommunity: form.value.snmpCommunity.trim() || null,
      rackId: form.value.rackId || null, startU: form.value.rackId ? form.value.startU : null,
      uHeight: Number(selectedModel.value?.u_height || form.value.uHeight || 1)
    };
    if (editing.value) await http.put(`/devices/${editing.value.id}`, payload);
    else await http.post('/devices', payload);
    ElMessage.success(editing.value ? '设备资料与安装位置已保存' : '交换机已新增');
    dialogVisible.value = false;
    await loadData();
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, '设备保存失败'));
  } finally { saving.value = false; }
}

async function remove(asset: DeviceAsset) {
  try {
    await ElMessageBox.confirm(`确认删除交换机「${asset.deviceId}」？此操作会清理关联端口与链路。`, '删除交换机', { type: 'warning' });
    await http.delete(`/devices/${asset.id}`);
    ElMessage.success('交换机已删除');
    await loadData();
  } catch (error) {
    if (error !== 'cancel' && error !== 'close') ElMessage.error(readApiErrorMessage(error, '交换机删除失败'));
  }
}

function openPanelModel(group: DtuGroup) {
  targetGroup.value = group;
  panelModelId.value = group.defaultPanelModelId || group.panels.find((panel) => panel.modelId)?.modelId;
  modelDialogVisible.value = true;
}

async function savePanelModel() {
  if (!targetGroup.value?.dtu?.id || !panelModelId.value) return ElMessage.warning('请选择配线架型号');
  saving.value = true;
  try {
    const result = await http.put(`/devices/dtu-groups/${targetGroup.value.dtu.id}/panel-model`, { modelId: panelModelId.value });
    ElMessage.success(`已统一更新 ${result.data.affectedCount} 台活动配线架，并将用于后续 MQTT 同步设备`);
    modelDialogVisible.value = false;
    await loadData();
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, '配线架型号批量更新失败'));
  } finally { saving.value = false; }
}

function goRack(asset: DeviceAsset) {
  if (asset.rackId) window.location.href = `/racks?rackId=${asset.rackId}`;
}

onMounted(loadData);
</script>

<template>
  <section class="page-block device-page" v-loading="loading">
    <div class="summary-grid">
      <div class="summary-card"><span>DTU</span><strong>{{ summary.dtus || 0 }}</strong></div>
      <div class="summary-card"><span>配线架</span><strong>{{ summary.panels || 0 }}</strong></div>
      <div class="summary-card"><span>交换机</span><strong>{{ summary.switches || 0 }}</strong></div>
      <div class="summary-card"><span>理线架</span><strong>{{ summary.cableManagers || 0 }}</strong></div>
      <div class="summary-card warning"><span>待完善型号</span><strong>{{ summary.pendingProfiles || 0 }}</strong></div>
      <div class="summary-card"><span>未上架</span><strong>{{ summary.unplaced || 0 }}</strong></div>
    </div>

    <div class="toolbar">
      <div class="filters">
        <el-input v-model="keyword" clearable placeholder="搜索设备ID / 型号 / 机柜" @keyup.enter="loadData" />
        <el-select v-model="customerFilter" clearable filterable placeholder="全部租户" @change="loadData"><el-option v-for="customer in customers" :key="customer" :label="customer" :value="customer" /></el-select>
        <el-select v-model="rackFilter" clearable filterable placeholder="全部机柜" @change="loadData"><el-option v-for="rack in racks" :key="rack.id" :label="rackLabel(rack)" :value="rack.id" /></el-select>
        <el-select v-model="profileFilter" clearable placeholder="配置状态" @change="loadData"><el-option label="已完善" value="READY" /><el-option label="待完善" value="PENDING_MODEL" /></el-select>
        <el-select v-model="onlineFilter" clearable placeholder="运行状态" @change="loadData"><el-option label="在线" value="ONLINE" /><el-option label="离线" value="OFFLINE" /></el-select>
      </div>
      <div class="actions"><el-button v-if="canOperate" type="primary" :icon="Plus" @click="openCreate">新增设备</el-button><el-button :icon="Refresh" @click="loadData">刷新</el-button></div>
    </div>

    <el-radio-group v-model="viewMode" class="view-switch"><el-radio-button value="RELATION">设备关系</el-radio-button><el-radio-button value="RACK">机柜位置</el-radio-button></el-radio-group>

    <template v-if="viewMode === 'RELATION'">
      <el-tabs v-model="relationTab">
        <el-tab-pane label="DTU 与配线架" name="DTU">
          <el-table class="asset-table" :data="dtuTreeRows" row-key="treeKey" border table-layout="fixed" default-expand-all :tree-props="{ children: 'children' }">
            <el-table-column label="设备 / 归属" min-width="230" show-overflow-tooltip><template #default="{ row }">{{ row.rowKind === 'DTU' ? `${row.deviceId} · ${row.customerId || '-'}` : row.deviceId }}</template></el-table-column>
            <el-table-column label="型号" min-width="150" show-overflow-tooltip><template #default="{ row }">{{ row.modelCode || (row.rowKind === 'DTU' ? '待完善' : '继承待设置') }}</template></el-table-column>
            <el-table-column label="配线架" min-width="180" show-overflow-tooltip><template #default="{ row }"><template v-if="row.rowKind === 'DTU'">{{ row.group.activePanelCount }} 台活动配线架<span v-if="row.group.inactivePanelCount">，{{ row.group.inactivePanelCount }} 台非活动</span></template><template v-else>位置 {{ row.chainPosition ?? '-' }} · 地址 {{ row.modbusAddress ?? '-' }}</template></template></el-table-column>
            <el-table-column label="安装位置" min-width="300" show-overflow-tooltip><template #default="{ row }">{{ row.locationLabel }}</template></el-table-column>
            <el-table-column label="配置" width="90" show-overflow-tooltip><template #default="{ row }"><el-tag :type="profileType(row.profileStatus)">{{ row.profileStatus === 'READY' ? '已完善' : '待完善' }}</el-tag></template></el-table-column>
            <el-table-column label="运行" width="80" show-overflow-tooltip><template #default="{ row }"><el-tag :type="runtimeType(row.runtimeStatus)">{{ row.runtimeStatus === 'ONLINE' ? '在线' : row.runtimeStatus === 'OFFLINE' ? '离线' : '-' }}</el-tag></template></el-table-column>
            <el-table-column v-if="canOperate" label="操作" width="320" fixed="right"><template #default="{ row }"><div class="operation-cell"><el-button link type="primary" :icon="Edit" @click="openEdit(row)">编辑</el-button><el-button v-if="row.rowKind === 'DTU'" link type="primary" :icon="Setting" @click="openPanelModel(row.group)">统一配线架型号</el-button><el-button v-if="row.rackId" link @click="goRack(row)">查看机柜</el-button></div></template></el-table-column>
          </el-table>
          <el-alert v-if="orphanPanels.length" class="orphan-alert" type="error" :closable="false" title="发现未关联 DTU 的配线架资产"><template #default>{{ orphanPanels.map((panel) => panel.deviceId).join('、') }}。请检查 MQTT REGISTER 与 dtu_panels 关系数据。</template></el-alert>
        </el-tab-pane>
        <el-tab-pane v-for="tab in [{ label: '交换机', name: 'SWITCH' }, { label: '理线架', name: 'CABLE_MANAGER' }]" :key="tab.name" :label="tab.label" :name="tab.name">
          <el-table class="asset-table" :data="tab.name === 'SWITCH' ? switches : cableManagers" border table-layout="fixed">
            <el-table-column prop="deviceId" label="设备ID" min-width="160" show-overflow-tooltip />
            <el-table-column label="厂商 / 型号" min-width="190" show-overflow-tooltip><template #default="{ row }">{{ brandName(row) }} / {{ row.modelCode || '待完善' }}</template></el-table-column>
            <el-table-column v-if="tab.name === 'SWITCH'" label="端口数" width="90" show-overflow-tooltip><template #default="{ row }">{{ row.portCount ?? '-' }}</template></el-table-column>
            <el-table-column v-if="tab.name === 'SWITCH'" prop="ipAddress" label="管理IP" min-width="140" show-overflow-tooltip><template #default="{ row }">{{ row.ipAddress || '-' }}</template></el-table-column>
            <el-table-column label="安装位置" min-width="300" show-overflow-tooltip><template #default="{ row }">{{ row.locationLabel }}</template></el-table-column>
            <el-table-column label="高度" width="90" show-overflow-tooltip><template #default="{ row }">{{ row.uHeight }}U</template></el-table-column>
            <el-table-column label="配置" width="90" show-overflow-tooltip><template #default="{ row }"><el-tag :type="profileType(row.profileStatus)">{{ row.profileStatus === 'READY' ? '已完善' : '待完善' }}</el-tag></template></el-table-column>
            <el-table-column v-if="canOperate" label="操作" width="240" fixed="right"><template #default="{ row }"><div class="operation-cell"><el-button link type="primary" :icon="Edit" @click="openEdit(row)">编辑</el-button><el-button v-if="row.rackId" link @click="goRack(row)">查看机柜</el-button><el-button link type="danger" :icon="Delete" @click="remove(row)">删除</el-button></div></template></el-table-column>
          </el-table>
        </el-tab-pane>
      </el-tabs>
    </template>

    <template v-else>
      <el-empty v-if="!rackGroups.length" description="暂无设备资产" />
      <div v-for="group in rackGroups" :key="group.key" class="rack-group">
        <div class="rack-group-title"><div><strong>{{ group.label }}</strong><span>{{ group.assets.length }} 台设备</span></div><el-button v-if="group.rackId" link type="primary" @click="goRack({ rackId: group.rackId })">进入机柜管理</el-button></div>
        <el-table class="asset-table" :data="group.assets" border size="small" table-layout="fixed">
          <el-table-column label="U位" width="110" show-overflow-tooltip><template #default="{ row }">{{ uRange(row) }}</template></el-table-column>
          <el-table-column prop="deviceId" label="设备ID" min-width="170" show-overflow-tooltip />
          <el-table-column label="设备类型" width="110" show-overflow-tooltip><template #default="{ row }">{{ typeLabel(row.deviceType) }}</template></el-table-column>
          <el-table-column label="所属 DTU / RS485" min-width="210" show-overflow-tooltip><template #default="{ row }"><template v-if="row.deviceType === 'ELECTRONIC_PATCH_PANEL'">{{ row.parentDtuDeviceId || '-' }} · 位置 {{ row.chainPosition ?? '-' }}</template><template v-else>-</template></template></el-table-column>
          <el-table-column label="型号" min-width="170" show-overflow-tooltip><template #default="{ row }">{{ row.modelCode || '待完善' }}</template></el-table-column>
          <el-table-column label="运行" width="95" show-overflow-tooltip><template #default="{ row }"><el-tag v-if="row.runtimeStatus" :type="runtimeType(row.runtimeStatus)">{{ row.runtimeStatus === 'ONLINE' ? '在线' : '离线' }}</el-tag><span v-else>-</span></template></el-table-column>
          <el-table-column v-if="canOperate" label="操作" width="100" fixed="right"><template #default="{ row }"><div class="operation-cell"><el-button link type="primary" :icon="Edit" @click="openEdit(row)">编辑</el-button></div></template></el-table-column>
        </el-table>
      </div>
    </template>

    <el-dialog v-model="dialogVisible" :title="editing ? `编辑${typeLabel(form.deviceType)}` : '新增设备'" width="min(760px, calc(100vw - 32px))">
      <el-form label-width="118px">
        <el-divider content-position="left">设备身份</el-divider>
        <el-form-item label="设备ID" required><el-input v-model="form.deviceId" maxlength="32" :disabled="form.sourceType === 'MQTT'" /></el-form-item>
        <el-form-item v-if="form.sourceType === 'MQTT'" label="租户ID"><el-input :model-value="form.customerId" disabled /></el-form-item>
        <el-form-item label="设备类型"><el-input v-if="editing" :model-value="typeLabel(form.deviceType)" disabled /><el-select v-else v-model="form.deviceType" @change="form.modelId = undefined; form.uHeight = undefined"><el-option label="交换机" value="SWITCH" /><el-option label="理线架" value="CABLE_MANAGER" /></el-select></el-form-item>
        <el-divider content-position="left">型号与管理资料</el-divider>
        <el-form-item label="设备型号" required><template v-if="form.deviceType === 'ELECTRONIC_PATCH_PANEL'"><el-input :model-value="editing?.group?.effectivePanelModelCode || editing?.modelCode || '由所属 DTU 的统一配线架型号管理'" disabled /><div class="field-tip">请在所属 DTU 行使用“统一配线架型号”修改。</div></template><el-select v-else v-model="form.modelId" class="full" filterable @change="onModelChange"><el-option v-for="model in filteredModels" :key="model.id" :label="model.model_code" :value="model.id" /></el-select></el-form-item>
        <el-form-item label="厂商"><el-input :model-value="brandName({ modelId: form.modelId })" disabled /></el-form-item>
        <el-form-item v-if="form.deviceType !== 'CABLE_MANAGER'" label="管理IP"><el-input v-model="form.ipAddress" placeholder="选填" /></el-form-item>
        <template v-if="form.deviceType === 'SWITCH'">
          <el-form-item label="SNMP版本" required>
            <el-select v-model="form.snmpVersion" class="full">
              <el-option v-if="unsupportedSnmpVersion" :label="`${form.snmpVersion}（当前不支持，请改为 v1/v2c）`" :value="form.snmpVersion" disabled />
              <el-option label="v1" value="v1" />
              <el-option label="v2c" value="v2c" />
            </el-select>
            <div v-if="unsupportedSnmpVersion" class="field-tip">旧配置仍可查看；当前采集器无法使用该版本，保存前必须改为 v1 或 v2c。</div>
          </el-form-item>
          <el-form-item label="SNMP团体字" required><el-input v-model="form.snmpCommunity" /></el-form-item>
        </template>
        <el-divider content-position="left">安装位置</el-divider>
        <el-form-item label="所属机柜"><el-select v-model="form.rackId" class="full" clearable filterable placeholder="选择配线间机柜" @change="onRackChange"><el-option v-for="rack in racks" :key="rack.id" :label="rackLabel(rack)" :value="rack.id" /></el-select></el-form-item>
        <el-form-item label="起始U位"><el-input-number v-model="form.startU" :min="1" :disabled="!form.rackId" /></el-form-item>
        <el-form-item label="设备高度"><el-tag>{{ selectedModel?.u_height || form.uHeight || '-' }}U</el-tag></el-form-item>
      </el-form>
      <template #footer><el-button @click="dialogVisible = false">取消</el-button><el-button type="primary" :loading="saving" @click="save">保存</el-button></template>
    </el-dialog>

    <el-dialog v-model="modelDialogVisible" title="统一 DTU 配线架型号" width="min(700px, calc(100vw - 32px))">
      <el-descriptions :column="1" border><el-descriptions-item label="所属 DTU">{{ targetGroup?.dtu?.deviceId }}</el-descriptions-item><el-descriptions-item label="租户">{{ targetGroup?.dtu?.customerId || '-' }}</el-descriptions-item><el-descriptions-item label="活动配线架">{{ targetGroup?.activePanelCount || 0 }} 台</el-descriptions-item></el-descriptions>
      <el-form class="model-form" label-width="112px"><el-form-item label="目标配线架型号" required><el-select v-model="panelModelId" class="full" filterable><el-option v-for="model in panelModels" :key="model.id" :label="`${model.model_code} · ${model.port_count}口 · ${model.u_height}U`" :value="model.id" /></el-select></el-form-item><el-form-item label="影响说明"><div>将以一个事务更新所有活动配线架，并作为该 DTU 后续 MQTT 同步配线架的默认型号。</div><div v-if="selectedPanelModel" class="field-tip">目标：{{ selectedPanelModel.model_code }}，{{ selectedPanelModel.port_count }}口，{{ selectedPanelModel.u_height }}U。若造成机柜 U 位冲突或减少已关联端口，系统会拒绝提交。</div></el-form-item></el-form>
      <el-table :data="targetGroup?.panels || []" size="small" border><el-table-column prop="deviceId" label="配线架" /><el-table-column label="RS485" width="150"><template #default="{ row }">位置 {{ row.chainPosition ?? '-' }} / 地址 {{ row.modbusAddress ?? '-' }}</template></el-table-column><el-table-column label="当前型号"><template #default="{ row }">{{ row.modelCode || '待完善' }}</template></el-table-column><el-table-column label="状态" width="90"><template #default="{ row }"><el-tag :type="row.panelActive ? 'success' : 'info'">{{ row.panelActive ? '活动' : '非活动' }}</el-tag></template></el-table-column></el-table>
      <template #footer><el-button @click="modelDialogVisible = false">取消</el-button><el-button type="primary" :loading="saving" @click="savePanelModel">确认批量更新</el-button></template>
    </el-dialog>
  </section>
</template>

<style scoped>
.device-page{display:flex;flex-direction:column;gap:16px}.summary-grid{display:grid;grid-template-columns:repeat(6,minmax(110px,1fr));gap:12px}.summary-card{padding:14px 16px;border:1px solid var(--el-border-color-light);border-radius:8px;background:var(--el-bg-color);display:flex;justify-content:space-between;align-items:center}.summary-card span,.rack-group-title span,small,.field-tip{color:var(--el-text-color-secondary);font-size:12px}.summary-card strong{font-size:24px}.summary-card.warning strong{color:var(--el-color-warning)}.toolbar,.filters,.actions{display:flex;align-items:center;gap:10px}.toolbar{justify-content:space-between}.filters{flex-wrap:wrap}.filters .el-input{width:260px}.filters .el-select{width:150px}.view-switch{align-self:flex-start}.asset-table :deep(.el-table__body .cell){white-space:nowrap}.operation-cell{display:flex;align-items:center;flex-wrap:nowrap;white-space:nowrap}.operation-cell .el-button{flex:0 0 auto}.operation-cell .el-button+.el-button{margin-left:10px}.orphan-alert{margin-top:16px}.rack-group{border:1px solid var(--el-border-color-light);border-radius:8px;overflow:hidden;margin-bottom:14px}.rack-group-title{display:flex;justify-content:space-between;align-items:center;padding:12px 16px;background:var(--el-fill-color-lighter)}.rack-group-title div{display:flex;gap:10px;align-items:baseline}.full{width:100%}.field-tip{margin-top:5px;line-height:1.55}.model-form{margin:16px 0}@media (max-width:900px){.summary-grid{grid-template-columns:repeat(2,minmax(120px,1fr))}.toolbar{align-items:flex-start;flex-direction:column}.filters .el-input,.filters .el-select{width:min(100%,260px)}}
</style>
