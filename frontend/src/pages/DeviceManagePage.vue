<script setup lang="ts">
import { canView } from '../utils/menuAccess';
import MenuLink from '../components/MenuLink.vue';
import TypeIcon from "../icons/TypeIcon.vue"
import AccessDevices from '../components/AccessDevices.vue';
import { useRoute } from 'vue-router';
import { Delete, Edit, Filter, Plus, Refresh, Search, Setting } from '@element-plus/icons-vue';
import { computed, onMounted, onUnmounted, ref } from 'vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import http, { listResource } from '../api/http';
import { useAuthStore } from '../stores/auth';
import { readApiErrorMessage } from '../utils/apiError';
import { useBasicData } from '../composables/useBasicData';

type DeviceAsset = Record<string, any>;
type DtuGroup = {
  dtuControllerId: number;
  dtu?: DeviceAsset;
  panels: DeviceAsset[];
  positionAbnormal?: boolean;
  defaultPanelModelId?: number;
  defaultPanelModelCode?: string;
  effectivePanelModelCode?: string;
  panelModelStatus: string;
  activePanelCount: number;
  inactivePanelCount: number;
};

const auth = useAuthStore();
const canOpenRack = computed(() => canView(auth.user, '/racks'));
const deviceCatalog = useBasicData('device-types');
const otherTypeFilter = ref('');
const manualTypes = computed(() => deviceCatalog.options().filter(({ code }) => !['DTU', 'ELECTRONIC_PATCH_PANEL'].includes(code)));
const selectedDeviceType = computed(() => deviceCatalog.entries.value.find(({ code }) => code === form.value.deviceType));
const passivePanels = computed(() => allAssets.value.filter(asset => asset.deviceType === 'PASSIVE_PATCH_PANEL'));
const otherDevices = computed(() => allAssets.value.filter(({ deviceType }) =>
  !['DTU', 'ELECTRONIC_PATCH_PANEL', 'PASSIVE_PATCH_PANEL', 'SWITCH'].includes(deviceType)));
const otherAssets = computed(() => otherDevices.value.filter(({ deviceType }) =>
  !otherTypeFilter.value || deviceType === otherTypeFilter.value));
const canOperate = computed(() => ['SUPER_ADMIN', 'ADMIN'].includes(String(auth.user?.role || '').toUpperCase()));
const canRemoveOffline = computed(() => canOperate.value);
const loading = ref(false);
const hasOverview = ref(false);
const saving = ref(false);
const dialogVisible = ref(false);
const modelDialogVisible = ref(false);
const viewMode = ref<'RELATION' | 'RACK'>('RELATION');
const relationTab = ref<'DTU' | 'SWITCH' | 'PASSIVE_PATCH_PANEL' | 'OTHER'>('DTU');
const keyword = ref('');
const customerFilter = ref('');
const rackFilter = ref<number>();
const profileFilter = ref('');
const onlineFilter = ref('');
const models = ref<any[]>([]);
const brands = ref<any[]>([]);
const racks = ref<any[]>([]);
const dtuGroups = ref<DtuGroup[]>([]);
const collapsedDtuKeys = ref(new Set<string>());
const switches = ref<DeviceAsset[]>([]);
const orphanPanels = ref<DeviceAsset[]>([]);
const allAssets = ref<DeviceAsset[]>([]);
const summary = ref<Record<string, number>>({});
const route = useRoute();
const focusDtu = ref(Number(route.query.dtuId) || undefined);
const detailAssetId = ref<number | undefined>(Number(route.query.deviceId || route.query.panelId) || undefined);
const editing = ref<DeviceAsset>();
const targetGroup = ref<DtuGroup>();
const panelModelId = ref<number>();
const form = ref(emptyForm());
const supportedSnmpVersions = ['v1', 'v2c'];

function emptyForm() {
  return {
    deviceId: '', sourceType: 'MANUAL', customerId: '', deviceType: 'SWITCH', modelId: undefined as number | undefined,
    ipAddress: '', snmpVersion: '', snmpCommunity: '', rackId: undefined as number | undefined,
    startU: undefined as number | undefined, uHeight: undefined as number | undefined, status: 'ACTIVE'
  };
}

const customers = computed(() => [...new Set(allAssets.value.map((asset) => asset.customerId).filter(Boolean))].sort());
const detailGroup = computed(() => dtuGroups.value.find(group => group.dtu?.id === detailAssetId.value));
const detailAsset = computed(() => detailAssetId.value === undefined ? undefined : allAssets.value.find((asset) => asset.id === detailAssetId.value));
const advancedFilterCount = computed(() => Number(Boolean(profileFilter.value)) + Number(Boolean(onlineFilter.value)));
const selectedModel = computed(() => models.value.find((item) => Number(item.id) === Number(form.value.modelId)));
const filteredModels = computed(() => models.value.filter((item) => String(item.device_category).toUpperCase() === form.value.deviceType));
const panelModels = computed(() => models.value.filter((item) => String(item.device_category).toUpperCase() === 'ELECTRONIC_PATCH_PANEL'));
const selectedPanelModel = computed(() => panelModels.value.find((item) => Number(item.id) === Number(panelModelId.value)));
const unsupportedSnmpVersion = computed(() => form.value.deviceType === 'SWITCH'
  && Boolean(form.value.snmpVersion)
  && !supportedSnmpVersions.includes(form.value.snmpVersion));
const missingSnmpFields = computed(() => {
  if (form.value.deviceType !== 'SWITCH') return [];
  const missing: string[] = [];
  if (!form.value.ipAddress.trim()) missing.push('管理 IP');
  if (!form.value.snmpVersion || unsupportedSnmpVersion.value) missing.push('SNMP 版本（v1 或 v2c）');
  if (!form.value.snmpCommunity.trim()) missing.push('SNMP 团体字');
  return missing;
});
const dtuTreeRows = computed(() => dtuGroups.value.filter(group => !focusDtu.value || group.dtuControllerId === focusDtu.value).map((group) => ({
  ...group.dtu,
  treeKey: `dtu-${group.dtuControllerId}`,
  rowKind: 'DTU',
  group,
  children: group.panels.map((panel) => ({ ...panel, treeKey: `panel-${panel.id}`, rowKind: 'PANEL', group }))
})));
const expandedDtuKeys = computed(() => dtuTreeRows.value.map((row) => row.treeKey)
  .filter((key) => !collapsedDtuKeys.value.has(key)));
const rackGroups = computed(() => {
  const byRack = new Map<string, { key: string; label: string; rackId?: number; assets: DeviceAsset[] }>();
  for (const asset of allAssets.value) {
    const key = asset.rackId ? `rack-${asset.rackId}` : 'unplaced';
    if (!byRack.has(key)) byRack.set(key, {
      key,
      rackId: asset.rackId,
      label: asset.rackId ? [asset.buildingName, asset.floorName, asset.roomName, [asset.rackName, asset.rackCode].filter(Boolean).join(' · ')].filter(Boolean).join('｜') : '未上架设备',
      assets: []
    });
    byRack.get(key)!.assets.push(asset);
  }
  return [...byRack.values()].map((group) => ({
    ...group,
    assets: group.assets.sort((left, right) => Number(left.startU || 9999) - Number(right.startU || 9999))
  }));
});

let refreshTimer: number | undefined;
let refreshRequest: AbortController | undefined;
let appliedFilters = overviewFilters();

function overviewFilters() {
  return {
    keyword: keyword.value || undefined,
    customerId: customerFilter.value || undefined,
    rackId: rackFilter.value,
    profileStatus: profileFilter.value || undefined,
    online: onlineFilter.value || undefined
  };
}

async function loadOverview(signal: AbortSignal) {
  const overview = await http.get('/devices/management-overview', { params: appliedFilters, signal });
  if (signal.aborted) return;
  dtuGroups.value = overview.data.dtuGroups || [];
  switches.value = overview.data.switches || [];
  orphanPanels.value = overview.data.orphanPanels || [];
  allAssets.value = overview.data.assets || [];
  summary.value = overview.data.summary || {};
  hasOverview.value = true;
}

async function loadReferenceData(signal: AbortSignal) {
  const [modelData, brandData, rackData] = await Promise.all([
    listResource<any>('/phase2/device-models', 1, 500),
    listResource<any>('/system/device-brands', 1, 500),
    http.get('/racks/overview', { signal })
  ]);
  if (signal.aborted) return;
  models.value = (modelData.records || []).filter(model => model.panel_medium !== 'FIBER');
  brands.value = brandData.records || [];
  racks.value = rackData.data.records || [];
}

async function refresh(background: boolean) {
  if (refreshTimer === undefined || (background && refreshRequest)) return;
  if (!background) {
    appliedFilters = overviewFilters();
    loading.value = true;
  }
  refreshRequest?.abort();
  const request = new AbortController();
  refreshRequest = request;
  const tasks = [loadOverview(request.signal)];
  if (!background) tasks.push(loadReferenceData(request.signal));
  const results = await Promise.allSettled(tasks);
  if (request.signal.aborted) return;
  refreshRequest = undefined;
  loading.value = false;
  const failure = results.find((result) => result.status === 'rejected');
  if (!background && failure?.status === 'rejected') {
    ElMessage.error(readApiErrorMessage(failure.reason, '设备管理数据加载失败'));
  }
}

function loadData() { return refresh(false); }

function onDtuExpandChange(row: { treeKey: string }, expanded: boolean) {
  if (expanded) collapsedDtuKeys.value.delete(row.treeKey);
  else collapsedDtuKeys.value.add(row.treeKey);
}

function typeLabel(type?: string) {
  if (type === 'ELECTRONIC_PATCH_PANEL') return '电子配线架';
  if (type === 'PASSIVE_PATCH_PANEL') return '普通铜缆配线架';
  return deviceCatalog.label(type);
}

function modelOf(asset?: DeviceAsset) { return models.value.find((item) => Number(item.id) === Number(asset?.modelId)); }
function brandName(asset?: DeviceAsset) { return brands.value.find((item) => Number(item.id) === Number(modelOf(asset)?.brand_id))?.name || '-'; }
function rackLabel(rack: any) { return [rack.buildingName, rack.floorName, rack.roomName, [rack.name, rack.code].filter(Boolean).join(' · ')].filter(Boolean).join('｜'); }
function profileType(status?: string) { return status === 'READY' ? 'success' : 'warning'; }
function runtimeType(status?: string) { return status === 'ONLINE' ? 'success' : status === 'OFFLINE' ? 'info' : 'warning'; }
function installation(asset: DeviceAsset) {
  if (!asset.rackId || !asset.rackName || !asset.startU) return asset.locationLabel || '未上架';
  const rack = [asset.rackName, asset.rackCode].filter(Boolean).join(' · ');
  return [asset.buildingName, asset.floorName, asset.roomName, rack, uRange(asset)].filter(Boolean).join(' / ');
}

function uRange(asset: DeviceAsset) {
  if (!asset.rackId || !asset.startU) return '未上架';
  const end = Number(asset.startU) + Math.max(1, Number(asset.uHeight || 1)) - 1;
  return end === Number(asset.startU) ? `U${asset.startU}` : `U${asset.startU}-U${end}`;
}

function openCreate() {
  editing.value = undefined;
  form.value = emptyForm();
  if (relationTab.value === 'PASSIVE_PATCH_PANEL') form.value.deviceType = relationTab.value;
  dialogVisible.value = true;
}

function openEdit(asset: DeviceAsset) {
  editing.value = asset;
  form.value = {
    deviceId: asset.deviceId || '', sourceType: asset.sourceType || 'MANUAL', customerId: asset.customerId || '',
    deviceType: asset.deviceType || 'SWITCH', modelId: asset.modelId, ipAddress: asset.ipAddress || '',
    snmpVersion: asset.snmpVersion || '', snmpCommunity: asset.snmpCommunity || '', rackId: asset.rackId,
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
  if (unsupportedSnmpVersion.value) return ElMessage.warning('请选择 SNMP v1、v2c 或清空版本后保存');
  saving.value = true;
  try {
    const payload = {
      ...form.value,
      deviceId: form.value.deviceId.trim(), ipAddress: form.value.ipAddress.trim() || null,
      snmpVersion: form.value.snmpVersion || null,
      snmpCommunity: form.value.snmpCommunity.trim() || null,
      rackId: form.value.rackId || null, startU: form.value.rackId ? form.value.startU : null,
      uHeight: Number(selectedModel.value?.u_height || form.value.uHeight || 1)
    };
    if (editing.value) await http.put(`/devices/${editing.value.id}`, payload);
    else await http.post('/devices', payload);
    if (!editing.value) {
      const type = payload.deviceType;
      relationTab.value = type === 'PASSIVE_PATCH_PANEL' || type === 'SWITCH' ? type : 'OTHER';
      if (relationTab.value === 'OTHER') otherTypeFilter.value = '';
    }
    ElMessage.success(editing.value ? '设备资料与安装位置已保存' : `${typeLabel(payload.deviceType)}已新增`);
    dialogVisible.value = false;
    await loadData();
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, '设备保存失败'));
  } finally { saving.value = false; }
}

async function remove(asset: DeviceAsset) {
  const offline = ['DTU', 'ELECTRONIC_PATCH_PANEL'].includes(asset.deviceType);
  const cascade = asset.deviceType === 'DTU';
  const label = typeLabel(asset.deviceType);
  const impact = cascade ? '将一并删除全部归属配线架（包括筛选隐藏项）、控制器运行记录、端口及链路。' : '将清理关联端口与链路。';
  try {
    await ElMessageBox.confirm(`确认删除${label}「${asset.deviceId}」？${impact}${offline ? '设备再次上报后可能重新登记。' : ''}`, `删除${label}`, { type: 'warning', confirmButtonText: '确认删除', cancelButtonText: '取消' });
    const { data } = await http.delete(`/devices/${asset.id}${offline ? '/offline' : ''}`);
    ElMessage.success(cascade ? `已删除 DTU 和 ${data.deletedPanels} 台配线架` : `${label}已删除`);
    await loadData();
  } catch (error) {
    if (error !== 'cancel' && error !== 'close') ElMessage.error(readApiErrorMessage(error, `${label}删除失败`));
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
  if (!canOpenRack.value) return;
  if (asset.rackId) window.location.href = `/racks?rackId=${asset.rackId}`;
}

onMounted(() => {
  refreshTimer = window.setInterval(() => void refresh(true), 10_000);
  void loadData();
});
onUnmounted(() => {
  window.clearInterval(refreshTimer);
  refreshTimer = undefined;
  refreshRequest?.abort();
});
</script>

<template>
  <section class="device-page" v-loading="loading && !hasOverview">
    <div class="ui-metric-grid asset-metrics">
      <div class="ui-metric"><span>{{ deviceCatalog.label('DTU') }}</span><strong>{{ summary.dtus || 0 }}</strong></div>
      <div class="ui-metric"><span>{{ typeLabel('ELECTRONIC_PATCH_PANEL') }}</span><strong>{{ summary.panels || 0 }}</strong></div>
      <div class="ui-metric"><span>{{ deviceCatalog.label('SWITCH') }}</span><strong>{{ summary.switches || 0 }}</strong></div>
      <div v-if="summary.passivePanels" class="ui-metric"><span>普通配线架</span><strong>{{ summary.passivePanels }}</strong></div>
      <div class="ui-metric"><span>其他设备</span><strong>{{ otherDevices.length }}</strong></div>
      <div class="ui-metric warning"><span>待完善型号</span><strong>{{ summary.pendingProfiles || 0 }}</strong></div>
      <div class="ui-metric"><span>未上架</span><strong>{{ summary.unplaced || 0 }}</strong></div>
    </div>

    <div class="asset-surface ui-surface">
      <div class="asset-toolbar">
        <el-radio-group v-model="viewMode" size="small" aria-label="设备组织方式">
          <el-radio-button value="RELATION">设备关系</el-radio-button>
          <el-radio-button value="RACK">机柜位置</el-radio-button>
        </el-radio-group>
        <div class="ui-action-row">
          <AccessDevices />
          <el-button :icon="Refresh" :loading="loading" @click="loadData">刷新</el-button>
          <el-button v-if="canOperate" type="primary" :icon="Plus" @click="openCreate">新增设备</el-button>
        </div>
      </div>
      <div class="asset-filters ui-action-row">
        <el-input v-model="keyword" clearable :prefix-icon="Search" placeholder="搜索设备ID / 型号 / 机柜" @keyup.enter="loadData" @clear="loadData" />
        <el-select v-model="customerFilter" clearable filterable placeholder="全部租户" @change="loadData">
          <el-option v-for="customer in customers" :key="customer" :label="customer" :value="customer" />
        </el-select>
        <el-select v-model="rackFilter" clearable filterable placeholder="全部机柜" @change="loadData">
          <el-option v-for="rack in racks" :key="rack.id" :label="rackLabel(rack)" :value="rack.id" />
        </el-select>
        <el-popover trigger="click" placement="bottom-start" :width="240">
          <template #reference>
            <el-button :icon="Filter" :type="advancedFilterCount ? 'primary' : 'default'" :plain="advancedFilterCount > 0">
              更多筛选{{ advancedFilterCount ? ` · ${advancedFilterCount}` : '' }}
            </el-button>
          </template>
          <div class="ui-filter-stack">
            <label>
              配置状态
              <el-select v-model="profileFilter" aria-label="配置状态" clearable placeholder="全部配置状态" @change="loadData">
                <el-option label="已完善" value="READY" />
                <el-option label="待完善" value="PENDING_MODEL" />
              </el-select>
            </label>
            <label>
              运行状态
              <el-select v-model="onlineFilter" aria-label="运行状态" clearable placeholder="全部运行状态" @change="loadData">
                <el-option label="在线" value="ONLINE" />
                <el-option label="离线" value="OFFLINE" />
              </el-select>
            </label>
          </div>
        </el-popover>
      </div>

      <template v-if="viewMode === 'RELATION'">
        <el-tabs v-model="relationTab" class="asset-tabs">
          <el-tab-pane label="DTU 与配线架" name="DTU">
            <el-button v-if="focusDtu" link type="primary" @click="focusDtu = undefined">显示全部 DTU</el-button>
            <el-table class="asset-table ui-table" :data="dtuTreeRows" row-key="treeKey" table-layout="fixed"
              :expand-row-keys="expandedDtuKeys" :tree-props="{ children: 'children' }" @expand-change="onDtuExpandChange">
              <el-table-column label="设备 / 归属" min-width="178" show-overflow-tooltip>
                <template #default="{ row }">
                  <TypeIcon :code="row.deviceType" />
                  <el-button v-if="row.id" link type="primary" class="asset-link" @click="detailAssetId = row.id">{{ row.deviceId }}</el-button>
                  <span v-else>{{ row.deviceId }}</span>
                  <span v-if="row.rowKind === 'DTU'" class="asset-tenant"> · {{ row.customerId || '—' }}</span>
                </template>
              </el-table-column>
              <el-table-column label="型号" min-width="115" show-overflow-tooltip><template #default="{ row }">{{ row.modelCode || (row.rowKind === 'DTU' ? '待完善' : '继承待设置') }}</template></el-table-column>
              <el-table-column label="配线架" min-width="205" show-overflow-tooltip>
                <template #default="{ row }">
                  <template v-if="row.rowKind === 'DTU'">
                    {{ row.group.panels.length }} 台配线架
                    <el-tooltip v-if="row.group.positionAbnormal" content="请核对级联位置是否从 1 开始连续编号，未处理也可正常操作。">
                      <el-tag type="warning" size="small">位置数据异常</el-tag>
                    </el-tooltip>
                  </template>
                  <template v-else>级联位置 {{ row.chainPosition ?? '未上报' }} · 地址 {{ row.modbusAddress ?? '-' }}</template>
                </template>
              </el-table-column>
              <el-table-column label="安装位置" min-width="194" show-overflow-tooltip><template #default="{ row }">{{ installation(row) }}</template></el-table-column>
              <el-table-column label="配置" align="center" width="82"><template #default="{ row }"><el-tag :type="profileType(row.profileStatus)" size="small">{{ row.profileStatus === 'READY' ? '已完善' : '待完善' }}</el-tag></template></el-table-column>
              <el-table-column label="运行" align="center" width="86"><template #default="{ row }"><el-tag :type="runtimeType(row.runtimeStatus)" size="small">{{ row.runtimeStatus === 'ONLINE' ? '在线' : row.runtimeStatus === 'OFFLINE' ? '离线' : row.runtimeStatus === 'UNREACHABLE' ? '不可达' : '未知' }}</el-tag></template></el-table-column>
              <el-table-column v-if="canRemoveOffline" label="操作" align="center" :width="canOpenRack ? 272 : 248" fixed="right">
                <template #default="{ row }">
                  <div v-if="row.id" class="operation-cell">
                    <el-button link type="primary" :icon="Edit" @click="openEdit(row)">编辑</el-button>
                    <el-button v-if="row.rowKind === 'DTU'" link type="primary" :icon="Setting" @click="openPanelModel(row.group)">统一配线架型号</el-button>
                    <el-dropdown v-if="row.rowKind === 'DTU' && canOpenRack && row.rackId && row.runtimeStatus === 'OFFLINE'" trigger="click">
                      <el-button link>更多</el-button>
                      <template #dropdown>
                        <el-dropdown-menu>
                          <el-dropdown-item @click="goRack(row)">查看机柜</el-dropdown-item>
                          <el-dropdown-item @click="remove(row)">删除</el-dropdown-item>
                        </el-dropdown-menu>
                      </template>
                    </el-dropdown>
                    <template v-else>
                      <el-button v-if="canOpenRack && row.rackId" link @click="goRack(row)">查看机柜</el-button>
                      <el-button v-if="row.runtimeStatus === 'OFFLINE'" link type="danger" :icon="Delete" @click="remove(row)">删除</el-button>
                    </template>
                  </div>
                </template>
              </el-table-column>
            </el-table>
            <el-alert v-if="orphanPanels.length" class="orphan-alert" type="error" :closable="false" title="发现未关联 DTU 的配线架资产"><template #default>{{ orphanPanels.map((panel) => panel.deviceId).join('、') }}。请检查 MQTT REGISTER 与 dtu_panels 关系数据。</template></el-alert>
          </el-tab-pane>
          <el-tab-pane v-for="tab in [{ label: typeLabel('SWITCH'), name: 'SWITCH' }, { label: '普通配线架', name: 'PASSIVE_PATCH_PANEL' }, { label: '其他设备', name: 'OTHER' }]" :key="tab.name" :label="tab.label" :name="tab.name">
            <el-select v-if="tab.name === 'OTHER'" v-model="otherTypeFilter" placeholder="设备类型" clearable>
              <el-option v-for="type in deviceCatalog.entries.value.filter(({ code }) => !['DTU', 'ELECTRONIC_PATCH_PANEL', 'PASSIVE_PATCH_PANEL', 'SWITCH'].includes(code))" :key="type.code" :label="type.name" :value="type.code" />
            </el-select>
            <el-table class="asset-table ui-table" :data="tab.name === 'SWITCH' ? switches : tab.name === 'PASSIVE_PATCH_PANEL' ? passivePanels : otherAssets" table-layout="fixed">
              <el-table-column label="设备ID" min-width="155" show-overflow-tooltip>
                <template #default="{ row }">
                  <TypeIcon :code="row.deviceType" />
                  <el-button link type="primary" class="asset-link" @click="detailAssetId = row.id">{{ row.deviceId }}</el-button>
                </template>
              </el-table-column>
              <el-table-column v-if="tab.name==='SWITCH'" label="默认管理域" min-width="120"><template #default="{row}">{{ row.rackId ? row.defaultDomain : '未上架' }}</template></el-table-column>
              <el-table-column v-if="tab.name !== 'SWITCH'" label="设备类型" min-width="140" show-overflow-tooltip><template #default="{ row }">{{ typeLabel(row.deviceType) }}</template></el-table-column>
              <el-table-column label="厂商 / 型号" min-width="190" show-overflow-tooltip><template #default="{ row }">{{ brandName(row) }} / {{ row.modelCode || '待完善' }}</template></el-table-column>
              <el-table-column v-if="tab.name !== 'OTHER'" label="端口数" align="center" width="90" show-overflow-tooltip><template #default="{ row }">{{ row.portCount ?? '-' }}</template></el-table-column>
              <el-table-column v-if="tab.name === 'SWITCH'" prop="ipAddress" label="管理IP" min-width="140" show-overflow-tooltip><template #default="{ row }">{{ row.ipAddress || '-' }}</template></el-table-column>
              <el-table-column label="安装位置" min-width="194" show-overflow-tooltip><template #default="{ row }">{{ installation(row) }}</template></el-table-column>
              <el-table-column label="高度" align="center" width="90" show-overflow-tooltip><template #default="{ row }">{{ row.uHeight }}U</template></el-table-column>
              <el-table-column label="配置" align="center" width="82"><template #default="{ row }"><el-tag :type="profileType(row.profileStatus)" size="small">{{ row.profileStatus === 'READY' ? '已完善' : '待完善' }}</el-tag></template></el-table-column>
              <el-table-column v-if="canOperate" label="操作" align="center" :width="canOpenRack ? 218 : 144" fixed="right"><template #default="{ row }"><div class="operation-cell"><el-button link type="primary" :icon="Edit" @click="openEdit(row)">编辑</el-button><el-button v-if="canOpenRack && row.rackId" link @click="goRack(row)">查看机柜</el-button><el-button link type="danger" :icon="Delete" @click="remove(row)">删除</el-button></div></template></el-table-column>
            </el-table>
          </el-tab-pane>
        </el-tabs>
      </template>

      <template v-else>
        <el-empty v-if="!rackGroups.length" description="暂无设备资产" />
        <div v-for="group in rackGroups" :key="group.key" class="rack-group">
          <div class="rack-group-title"><div><strong>{{ group.label }}</strong><span>{{ group.assets.length }} 台设备</span></div><el-button v-if="canOpenRack && group.rackId" link type="primary" @click="goRack({ rackId: group.rackId })">进入机柜管理</el-button></div>
          <el-table class="asset-table ui-table" :data="group.assets" table-layout="fixed">
            <el-table-column label="U位" width="110" show-overflow-tooltip><template #default="{ row }">{{ uRange(row) }}</template></el-table-column>
            <el-table-column label="设备ID" min-width="155" show-overflow-tooltip>
                <template #default="{ row }">
                  <TypeIcon :code="row.deviceType" />
                  <el-button link type="primary" class="asset-link" @click="detailAssetId = row.id">{{ row.deviceId }}</el-button>
                </template>
              </el-table-column>
            <el-table-column label="设备类型" width="110" show-overflow-tooltip><template #default="{ row }">{{ typeLabel(row.deviceType) }}</template></el-table-column>
            <el-table-column label="所属 DTU / RS485" min-width="210" show-overflow-tooltip><template #default="{ row }"><template v-if="row.deviceType === 'ELECTRONIC_PATCH_PANEL'">{{ row.parentDtuDeviceId || '-' }} · 位置 {{ row.chainPosition ?? '未上报' }}</template><template v-else>-</template></template></el-table-column>
            <el-table-column label="型号" min-width="170" show-overflow-tooltip><template #default="{ row }">{{ row.modelCode || '待完善' }}</template></el-table-column>
            <el-table-column label="运行" align="center" width="95" show-overflow-tooltip><template #default="{ row }"><el-tag v-if="row.runtimeStatus" :type="runtimeType(row.runtimeStatus)">{{ row.runtimeStatus === 'ONLINE' ? '在线' : row.runtimeStatus === 'OFFLINE' ? '离线' : row.runtimeStatus === 'UNREACHABLE' ? '不可达' : '未知' }}</el-tag><span v-else>-</span></template></el-table-column>
            <el-table-column v-if="canOperate" label="操作" align="center" width="100" fixed="right"><template #default="{ row }"><div class="operation-cell"><el-button link type="primary" :icon="Edit" @click="openEdit(row)">编辑</el-button></div></template></el-table-column>
          </el-table>
        </div>
      </template>
    </div>

    <el-drawer
      :model-value="Boolean(detailAsset)"
      title="设备详情"
      size="min(520px, 100vw)"
      @update:model-value="detailAssetId = undefined"
    >
      <template #header>
        <div v-if="detailAsset" class="asset-detail-title">
          <strong>{{ detailAsset.deviceId }}</strong>
          <el-tag v-if="detailAsset.runtimeStatus" :type="runtimeType(detailAsset.runtimeStatus)" effect="plain">
            {{ detailAsset.runtimeStatus === 'ONLINE' ? '在线' : detailAsset.runtimeStatus === 'OFFLINE' ? '离线' : detailAsset.runtimeStatus === 'UNREACHABLE' ? '上级不可达' : '未知' }}
          </el-tag>
        </div>
      </template>
      <template v-if="detailAsset">
        <TypeIcon :code="detailAsset.deviceType" /> {{ typeLabel(detailAsset.deviceType) }}
        <p><strong>安装位置</strong> {{ installation(detailAsset) }}</p>
        <template v-if="detailAsset.deviceType === 'ELECTRONIC_PATCH_PANEL'">
          <p>实际控制 DTU {{ detailAsset.controllingDtuCode || '归属未确认' }}</p>
          <p>级联位置 {{ detailAsset.chainPosition ?? '未上报' }} · 通信地址 {{ detailAsset.modbusAddress ?? '未上报' }}</p>
        </template>
        <template v-else-if="detailAsset.deviceType === 'SWITCH'">
          <p>管理 IP {{ detailAsset.ipAddress || '未配置' }}</p>
          <p v-if="!detailAsset.ipAddress || !supportedSnmpVersions.includes(detailAsset.snmpVersion) || !detailAsset.snmpCommunity">
            采集配置待完善 {{ [!detailAsset.ipAddress && '管理 IP', !supportedSnmpVersions.includes(detailAsset.snmpVersion) && 'SNMP 版本', !detailAsset.snmpCommunity && 'SNMP 团体字'].filter(Boolean).join('、') }}
          </p>
          <p>采集状态 {{ detailAsset.collectionStatus === 'FAILED' ? '最近采集失败' : detailAsset.collectionStatus === 'PARTIAL' ? '不完整' : detailAsset.lastSuccessfulPollAt ? '已采集' : '暂无成功记录' }}</p>
          <p v-if="detailAsset.lastSuccessfulPollAt">最近成功 {{ new Date(detailAsset.lastSuccessfulPollAt).toLocaleString() }}</p>
        </template>
        <section v-else-if="detailGroup">
          <strong>所管配线架 {{ detailGroup.panels.length }}</strong>
          <p v-for="panel in detailGroup.panels" :key="panel.id">{{ panel.deviceId }} · 位置 {{ panel.chainPosition ?? '未上报' }} · 地址 {{ panel.modbusAddress ?? '未上报' }}</p>
        </section>
        <p v-if="detailAsset.rackId">机柜管理域 {{ detailAsset.managementDomains || '未关联' }}<span v-if="detailAsset.managementDomains"> · 默认 {{ detailAsset.defaultDomain || '待指定' }}</span></p>
        <details class="detail-fold" :key="detailAsset.id">
          <summary>型号与厂商</summary>
          {{ detailAsset.modelCode || '型号待完善' }} · {{ brandName(detailAsset) }}
        </details>
        <MenuLink v-if="detailAsset.dtuControllerId" :to="{path:'/racks',query:{view:'cascade',scope:'1',dtuId:detailAsset.dtuControllerId}}">查看管理范围</MenuLink>
        <el-button v-if="canOpenRack && detailAsset.rackId" class="asset-detail-link" type="primary" plain @click="goRack(detailAsset)">查看机柜</el-button>
      </template>
    </el-drawer>

    <el-dialog v-model="dialogVisible" :title="editing ? `编辑${typeLabel(form.deviceType)}` : '新增设备'" width="min(760px, calc(100vw - 32px))">
      <el-form label-width="118px">
        <el-divider content-position="left">设备身份</el-divider>
        <el-form-item label="设备ID" required><el-input v-model="form.deviceId" maxlength="32" :disabled="form.sourceType === 'MQTT'" /></el-form-item>
        <el-form-item v-if="form.sourceType === 'MQTT'" label="租户ID"><el-input :model-value="form.customerId" disabled /></el-form-item>
        <el-form-item label="设备类型"><el-input v-if="editing" :model-value="typeLabel(form.deviceType)" disabled /><el-select v-else v-model="form.deviceType" @change="form.modelId = undefined; form.uHeight = undefined"><el-option v-for="type in manualTypes" :key="type.code" :label="typeLabel(type.code)" :value="type.code" /></el-select></el-form-item>
        <el-divider content-position="left">型号与管理资料</el-divider>
        <el-form-item label="设备型号" required><template v-if="form.deviceType === 'ELECTRONIC_PATCH_PANEL'"><el-input :model-value="editing?.group?.effectivePanelModelCode || editing?.modelCode || '由所属 DTU 的统一配线架型号管理'" disabled /><div class="field-tip">请在所属 DTU 行使用“统一配线架型号”修改。</div></template><el-select v-else v-model="form.modelId" class="full" filterable @change="onModelChange"><el-option v-for="model in filteredModels" :key="model.id" :label="model.model_code" :value="model.id" /></el-select></el-form-item>
        <el-form-item label="厂商"><el-input :model-value="brandName({ modelId: form.modelId })" disabled /></el-form-item>
        <el-form-item v-if="selectedDeviceType?.supports_ip" label="管理IP"><el-input v-model="form.ipAddress" placeholder="选填" /></el-form-item>
        <template v-if="form.deviceType === 'SWITCH'">
          <el-form-item label="SNMP版本">
            <el-select v-model="form.snmpVersion" class="full" clearable placeholder="选填">
              <el-option v-if="unsupportedSnmpVersion" :label="`${form.snmpVersion}（采集器不支持）`" :value="form.snmpVersion" disabled />
              <el-option label="v1" value="v1" />
              <el-option label="v2c" value="v2c" />
            </el-select>
            <div v-if="unsupportedSnmpVersion" class="field-tip">保存前请选择 v1、v2c 或清空版本。</div>
          </el-form-item>
          <el-form-item label="SNMP团体字">
            <el-input v-model="form.snmpCommunity" type="password" show-password autocomplete="new-password" clearable placeholder="选填" />
            <div class="field-tip">每台交换机独立配置。定时采集还需启用平台和设备轮询。</div>
          </el-form-item>
          <el-alert v-if="missingSnmpFields.length" type="warning" show-icon :closable="false"
            :title="`缺少${missingSnmpFields.join('、')}。可先保存设备，补齐前该交换机无法进行 SNMP 主动采集。`" />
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
      <el-form class="model-form" label-width="112px"><el-form-item label="目标配线架型号" required><el-select v-model="panelModelId" class="full" filterable><el-option v-for="model in panelModels" :key="model.id" :label="`${model.model_code} · ${model.port_count}口 · ${model.u_height}U`" :value="model.id" /></el-select></el-form-item><el-form-item label="影响说明"><div>仅可选择电子铜缆配线架。将更新所有活动配线架，并作为此 DTU 后续 MQTT 同步配线架的默认型号。</div><div v-if="selectedPanelModel" class="field-tip">目标：{{ selectedPanelModel.model_code }}，{{ selectedPanelModel.port_count }}口，{{ selectedPanelModel.u_height }}U。若造成机柜 U 位冲突或减少已关联端口，系统会拒绝提交。</div></el-form-item></el-form>
      <el-table :data="targetGroup?.panels || []" size="small" border><el-table-column prop="deviceId" label="配线架" min-width="170" show-overflow-tooltip /><el-table-column label="RS485" width="180"><template #default="{ row }">位置 {{ row.chainPosition ?? '未上报' }} / 地址 {{ row.modbusAddress ?? '-' }}</template></el-table-column><el-table-column label="当前型号" min-width="160" show-overflow-tooltip><template #default="{ row }">{{ row.modelCode || '待完善' }}</template></el-table-column><el-table-column label="状态" align="center" width="90"><template #default="{ row }"><el-tag :type="row.panelActive ? 'success' : 'info'">{{ row.panelActive ? '活动' : '非活动' }}</el-tag></template></el-table-column></el-table>
      <template #footer><el-button @click="modelDialogVisible = false">取消</el-button><el-button type="primary" :loading="saving" @click="savePanelModel">确认批量更新</el-button></template>
    </el-dialog>
  </section>
</template>

<style scoped>
.device-page {
  display: flex;
  flex-direction: column;
  gap: var(--spp-section-gap);
  min-width: 0;
}

.asset-metrics .ui-metric {
  grid-template-columns: minmax(0, 1fr) auto;
  align-items: center;
  gap: var(--spp-gap);
}

.asset-metrics .warning {
  --metric-color: var(--spp-caution);
}

.asset-toolbar {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  align-items: center;
  gap: var(--spp-gap);
  padding: 10px 12px;
  border-bottom: 1px solid var(--spp-border-subtle);
}

.asset-filters {
  padding: 9px 12px;
}

.asset-filters .el-input { width: min(100%, 234px); }
.asset-filters .el-select { width: min(100%, 144px); }

.asset-tabs :deep(.el-tabs__header) {
  margin: 0;
  padding-inline: 12px;
}

.asset-tabs :deep(.el-tabs__nav-wrap::after) {
  height: 1px;
  background: var(--spp-border-subtle);
}

.asset-table :deep(.el-table__body .cell) {
  white-space: nowrap;
}

.asset-link {
  max-width: 100%;
  font-weight: 650;
}

.asset-link :deep(span) {
  display: inline-block;
  overflow: hidden;
  text-overflow: ellipsis;
}

.asset-tenant,
.rack-group-title span,
.field-tip {
  color: var(--spp-text-muted);
  font-size: var(--spp-caption-size);
}

.operation-cell {
  display: flex;
  justify-content: center;
  align-items: center;
  gap: 6px;
  white-space: nowrap;
}

.operation-cell .el-button + .el-button {
  margin-left: 0;
}

.operation-cell .el-button {
  flex: 0 0 auto;
}

.orphan-alert { margin: var(--spp-section-gap); }

.rack-group + .rack-group { margin-top: var(--spp-section-gap); }

.rack-group-title,
.asset-detail-title {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--spp-gap);
  padding: var(--spp-gap) 12px;
}

.rack-group-title {
  background: var(--spp-surface-muted);
}

.rack-group-title div {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: var(--spp-gap);
}

.asset-detail-title {
  padding: 0 0 var(--spp-section-gap);
  font-size: var(--spp-title-size);
}

.asset-detail-link {
  margin-top: var(--spp-section-gap);
}

.full { width: 100%; }
.field-tip { margin-top: 5px; }
.model-form { margin: var(--spp-page-gutter) 0; }
</style>
