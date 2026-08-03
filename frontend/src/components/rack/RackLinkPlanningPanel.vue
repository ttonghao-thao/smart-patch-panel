<script setup lang="ts">
import { Connection, Delete } from '@element-plus/icons-vue';
import { computed, ref, watch } from 'vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import http from '../../api/http';
import { readApiErrorMessage } from '../../utils/apiError';
import type { DeviceDetail, PortLink, RackPort, RackVisualizationSnapshot } from '../../types/rackVisualization';

interface FloorOption {
  id: number;
  buildingId: number;
  name: string;
}

interface RoomOption {
  id: number;
  floorId: number;
  name: string;
  code?: string;
}

interface InfoPointOption {
  id: number;
  infoPointId: string;
  ipAddress?: string;
  macAddress?: string;
  hostName?: string;
  department?: string;
  contactName?: string;
  phone?: string;
  pointType?: string;
  serviceType?: string;
  buildingName?: string;
  floorName?: string;
  roomName?: string;
  roomType?: string;
}

const props = defineProps<{
  rackId: number;
  snapshot: RackVisualizationSnapshot;
  floors: FloorOption[];
  rooms: RoomOption[];
  canOperate: boolean;
}>();

const emit = defineEmits<{ refresh: [] }>();

const switchDevicePk = ref<number>();
const switchPortPk = ref<number>();
const panelDevicePk = ref<number>();
const panelPortPk = ref<number>();
const planningVisible = ref(false);
const planningFloorId = ref<number>();
const planningRoomId = ref<number>();
const selectedInfoPointPk = ref<number>();
const infoPoints = ref<InfoPointOption[]>([]);
const loadingInfoPoints = ref(false);
const saving = ref(false);
const mockSaving = ref(false);

const switchDevices = computed(() => props.snapshot.deviceDetails.filter((detail) => isSwitch(detail)));
const panelDevices = computed(() => props.snapshot.deviceDetails.filter((detail) => isPanel(detail)));
const selectedSwitch = computed(() => switchDevices.value.find((detail) => detail.device.id === switchDevicePk.value));
const selectedPanel = computed(() => panelDevices.value.find((detail) => detail.device.id === panelDevicePk.value));
const switchPorts = computed(() => selectedSwitch.value?.ports || []);
const panelPorts = computed(() => selectedPanel.value?.ports || []);
const selectedSwitchPort = computed(() => switchPorts.value.find((port) => port.id === switchPortPk.value));
const selectedPanelPort = computed(() => panelPorts.value.find((port) => port.id === panelPortPk.value));
const buildingId = computed(() => Number(props.snapshot.rack.buildingId || 0));
const planningFloors = computed(() => props.floors.filter((floor) => floor.buildingId === buildingId.value));
const planningRooms = computed(() => props.rooms.filter((room) => room.floorId === planningFloorId.value));
const canSelectInfoPoint = computed(() => Boolean(planningFloorId.value && selectedPanelPort.value));
const canConfirm = computed(() => Boolean(selectedInfoPointPk.value && infoPoints.value.length && !saving.value));

watch(switchDevicePk, () => { switchPortPk.value = undefined; });
watch(panelDevicePk, () => { panelPortPk.value = undefined; });
watch(planningFloorId, () => {
  planningRoomId.value = undefined;
  void loadInfoPoints();
});
watch(planningRoomId, () => { void loadInfoPoints(); });

function isSwitch(detail: DeviceDetail) {
  return String(detail.device.deviceType || '').toUpperCase().includes('SWITCH');
}

function isPanel(detail: DeviceDetail) {
  const type = String(detail.device.deviceType || '').toUpperCase();
  return type.includes('PATCH') || type.includes('PANEL');
}

function portLabel(port: RackPort) {
  return `端口ID ${port.port_id} · ${port.port_name}`;
}

function uPosition(detail: DeviceDetail | undefined) {
  if (!detail) return '-';
  const start = Number(detail.device.startU || 1);
  const height = Math.max(1, Number(detail.device.uHeight || 1));
  return Array.from({ length: height }, (_, index) => `U${start + index}`).join(' / ');
}

function linkUPosition(startU?: number, uHeight?: number) {
  const start = Number(startU || 1);
  const height = Math.max(1, Number(uHeight || 1));
  return Array.from({ length: height }, (_, index) => `U${start + index}`).join(' / ');
}

function infoPointTypeLabel(value?: string) {
  const normalized = String(value || '').trim().toUpperCase();
  if (['VOICE', 'PHONE', '语音'].includes(normalized)) return '语音';
  if (['DATA', 'NETWORK', '数据'].includes(normalized)) return '数据';
  return value || '-';
}

function openPlanning() {
  if (!selectedSwitchPort.value || !selectedPanelPort.value) {
    ElMessage.warning('请先选择交换机端口和配线架端口');
    return;
  }
  planningFloorId.value = undefined;
  planningRoomId.value = undefined;
  selectedInfoPointPk.value = undefined;
  infoPoints.value = [];
  planningVisible.value = true;
}

async function loadInfoPoints() {
  selectedInfoPointPk.value = undefined;
  infoPoints.value = [];
  if (!canSelectInfoPoint.value || !planningFloorId.value || !selectedPanelPort.value) return;
  loadingInfoPoints.value = true;
  try {
    const { data } = await http.get<InfoPointOption[]>(`/racks/${props.rackId}/available-info-points`, {
      params: {
        panelPortId: selectedPanelPort.value.id,
        floorId: planningFloorId.value,
        roomId: planningRoomId.value
      }
    });
    infoPoints.value = data;
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, '可用信息点加载失败'));
  } finally {
    loadingInfoPoints.value = false;
  }
}

async function createPlannedLink() {
  if (!selectedSwitchPort.value || !selectedPanelPort.value || !selectedInfoPointPk.value) return;
  saving.value = true;
  try {
    await http.post(`/racks/${props.rackId}/planned-links`, {
      portAId: selectedSwitchPort.value.id,
      portBId: selectedPanelPort.value.id,
      infoPointId: selectedInfoPointPk.value,
      label: `${selectedSwitch.value?.device.deviceId}:${selectedSwitchPort.value.port_id}-${selectedPanel.value?.device.deviceId}:${selectedPanelPort.value.port_id}`
    });
    planningVisible.value = false;
    ElMessage.success('规划链路已创建');
    emit('refresh');
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, '创建规划失败'));
  } finally {
    saving.value = false;
  }
}

async function mockLink(action: 'CONNECT' | 'DISCONNECT') {
  if (!selectedSwitchPort.value || !selectedPanelPort.value) {
    ElMessage.warning('请先选择交换机端口和配线架端口');
    return;
  }
  mockSaving.value = true;
  try {
    await http.post(`/racks/${props.rackId}/demo/events`, {
      action,
      portAId: selectedSwitchPort.value.id,
      portBId: selectedPanelPort.value.id,
      detectedBy: 'MOCK',
      confidence: 1,
      adapterOnline: true
    });
    ElMessage.success(action === 'CONNECT' ? '模拟连接事件已上报' : '模拟断开事件已上报');
    emit('refresh');
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, '模拟事件提交失败'));
  } finally {
    mockSaving.value = false;
  }
}

async function removeLink(link: PortLink) {
  try {
    await ElMessageBox.confirm(
      `确认移除 ${link.switch_device_id || '-'} / 端口ID ${link.switch_port_id || '-'} 到 ${link.panel_device_id || '-'} / 端口ID ${link.panel_port_id || '-'} 的规划链路？`,
      '移除规划链路',
      { type: 'warning', confirmButtonText: '确认移除', cancelButtonText: '取消' }
    );
  } catch {
    return;
  }
  try {
    await http.delete(`/racks/${props.rackId}/planned-links/${link.id}`);
    ElMessage.success('规划链路已移除');
    emit('refresh');
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, '移除规划链路失败'));
  }
}
</script>

<template>
  <div class="rack-link-planning-panel">
    <section class="planning-section">
      <div class="planning-heading">
        <h4>链路操作</h4>
      </div>

      <div class="endpoint-block">
        <strong>1. 选择交换机和端口</strong>
        <div class="endpoint-fields">
          <el-select v-model="switchDevicePk" filterable placeholder="交换机设备ID" class="full-input">
            <el-option v-for="detail in switchDevices" :key="detail.device.id" :label="detail.device.deviceId" :value="detail.device.id" />
          </el-select>
          <el-select v-model="switchPortPk" filterable placeholder="交换机端口" class="full-input" :disabled="!switchDevicePk">
            <el-option v-for="port in switchPorts" :key="port.id" :label="portLabel(port)" :value="port.id" />
          </el-select>
        </div>
        <div v-if="selectedSwitchPort" class="endpoint-confirm">
          <span>设备ID：<b>{{ selectedSwitch?.device.deviceId }}</b></span>
          <span>U位：<b>{{ uPosition(selectedSwitch) }}</b></span>
          <span>端口名称：<b>{{ selectedSwitchPort.port_name }}</b></span>
        </div>
      </div>

      <div class="endpoint-block">
        <strong>2. 选择配线架和端口</strong>
        <div class="endpoint-fields">
          <el-select v-model="panelDevicePk" filterable placeholder="配线架设备ID" class="full-input">
            <el-option v-for="detail in panelDevices" :key="detail.device.id" :label="detail.device.deviceId" :value="detail.device.id" />
          </el-select>
          <el-select v-model="panelPortPk" filterable placeholder="配线架端口" class="full-input" :disabled="!panelDevicePk">
            <el-option v-for="port in panelPorts" :key="port.id" :label="portLabel(port)" :value="port.id" />
          </el-select>
        </div>
        <div v-if="selectedPanelPort" class="endpoint-confirm">
          <span>设备ID：<b>{{ selectedPanel?.device.deviceId }}</b></span>
          <span>U位：<b>{{ uPosition(selectedPanel) }}</b></span>
          <span>端口名称：<b>{{ selectedPanelPort.port_name }}</b></span>
        </div>
      </div>

      <div v-if="canOperate" class="rack-link-actions">
        <el-button type="primary" :icon="Connection" @click="openPlanning">创建规划</el-button>
        <el-button type="success" :loading="mockSaving" @click="mockLink('CONNECT')">模拟连接</el-button>
        <el-button :loading="mockSaving" @click="mockLink('DISCONNECT')">模拟断开</el-button>
      </div>
    </section>

    <section class="planning-section">
      <div class="planning-heading">
        <h4>规划链路</h4>
        <el-tag type="info">{{ snapshot.plannedLinks.length }} 条</el-tag>
      </div>
      <div v-if="snapshot.plannedLinks.length" class="planned-link-list">
        <article v-for="link in snapshot.plannedLinks" :key="link.id" class="planned-link-card">
          <div class="planned-link-title">
            <el-tag size="small" :type="link.source === 'STATIC' ? 'warning' : 'success'">
              {{ link.source === 'STATIC' ? '静态导入' : '手动创建' }}
            </el-tag>
            <el-button v-if="canOperate" text type="danger" :icon="Delete" @click="removeLink(link)">移除</el-button>
          </div>
          <dl>
            <dt>交换机</dt>
            <dd>{{ link.switch_device_id }} · 端口ID {{ link.switch_port_id }} · {{ link.switch_port_name }} · {{ linkUPosition(link.switch_start_u, link.switch_u_height) }}</dd>
            <dt>配线架</dt>
            <dd>{{ link.panel_device_id }} · 端口ID {{ link.panel_port_id }} · {{ link.panel_port_name }} · {{ linkUPosition(link.panel_start_u, link.panel_u_height) }}</dd>
            <dt>信息点</dt>
            <dd>{{ link.info_point_code || '-' }} · {{ [link.info_point_building_name, link.info_point_floor_name, link.info_point_room_name].filter(Boolean).join(' / ') || '-' }}</dd>
          </dl>
        </article>
      </div>
      <el-empty v-else description="暂无规划链路" :image-size="64" />
    </section>

    <el-dialog v-model="planningVisible" title="创建规划" width="min(1180px, calc(100vw - 32px))" append-to-body>
      <div class="planning-top-row">
        <div class="planning-location-selectors">
          <el-select v-model="planningFloorId" filterable placeholder="楼层（必选）">
            <el-option v-for="floor in planningFloors" :key="floor.id" :label="floor.name" :value="floor.id" />
          </el-select>
          <el-select v-model="planningRoomId" clearable filterable placeholder="房间（可不选）" :disabled="!planningFloorId">
            <el-option v-for="room in planningRooms" :key="room.id" :label="`${room.code ? `${room.code} ` : ''}${room.name}`" :value="room.id" />
          </el-select>
        </div>
        <div class="planning-path-endpoint">
          <b>{{ selectedSwitch?.device.deviceId }} · 端口ID {{ selectedSwitchPort?.port_id }} · {{ uPosition(selectedSwitch) }}</b>
          <span>{{ selectedSwitchPort?.port_name }}</span>
        </div>
        <strong class="planning-path-arrow">→</strong>
        <div class="planning-path-endpoint">
          <b>{{ selectedPanel?.device.deviceId }} · 端口ID {{ selectedPanelPort?.port_id }} · {{ uPosition(selectedPanel) }}</b>
          <span>{{ selectedPanelPort?.port_name }}</span>
        </div>
      </div>

      <el-table
        v-loading="loadingInfoPoints"
        :data="infoPoints"
        border
        stripe
        highlight-current-row
        height="420"
        empty-text="当前筛选条件下没有可用信息点，请前往信息点管理新增或维护"
        @current-change="selectedInfoPointPk = $event?.id"
      >
        <el-table-column width="56" align="center" fixed="left">
          <template #default="{ row }"><el-radio v-model="selectedInfoPointPk" :value="row.id"><span /></el-radio></template>
        </el-table-column>
        <el-table-column prop="infoPointId" label="信息点ID" min-width="130" />
        <el-table-column prop="ipAddress" label="信息点IP" min-width="130" />
        <el-table-column prop="macAddress" label="信息点MAC" min-width="150" />
        <el-table-column prop="hostName" label="主机名称" min-width="130" />
        <el-table-column prop="department" label="部门" min-width="110" />
        <el-table-column prop="contactName" label="联系人" min-width="100" />
        <el-table-column prop="phone" label="电话" min-width="140" />
        <el-table-column label="类型" min-width="90">
          <template #default="{ row }">{{ infoPointTypeLabel(row.serviceType || row.pointType) }}</template>
        </el-table-column>
      </el-table>

      <template #footer>
        <el-button @click="planningVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" :disabled="!canConfirm" @click="createPlannedLink">确认创建规划</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.rack-link-planning-panel,
.planning-section,
.planned-link-list {
  display: grid;
  gap: 12px;
}

.planning-section + .planning-section {
  padding-top: 16px;
  border-top: 1px solid #e5eaf1;
}

.planning-heading,
.planned-link-title,
.endpoint-fields,
.endpoint-confirm,
.rack-link-actions,
.planning-top-row {
  display: flex;
  align-items: center;
  gap: 10px;
}

.planning-heading,
.planned-link-title {
  justify-content: space-between;
}

.endpoint-block {
  display: grid;
  gap: 8px;
  padding: 12px;
  border: 1px solid #e2e8f0;
  border-radius: 8px;
  background: #f8fafc;
}

.endpoint-fields > * { flex: 1; min-width: 0; }
.endpoint-confirm { flex-wrap: wrap; color: #64748b; font-size: 12px; }
.endpoint-confirm b { color: #334155; }
.rack-link-actions { flex-wrap: wrap; }

.planned-link-card {
  padding: 12px;
  border: 1px solid #e2e8f0;
  border-radius: 8px;
}

.planned-link-card dl {
  display: grid;
  grid-template-columns: 58px minmax(0, 1fr);
  gap: 7px 10px;
  margin: 8px 0 0;
  font-size: 12px;
}

.planned-link-card dt { color: #64748b; }
.planned-link-card dd { margin: 0; color: #334155; overflow-wrap: anywhere; }

.planning-top-row {
  display: grid;
  grid-template-columns: minmax(230px, 1.1fr) minmax(230px, 1fr) 36px minmax(230px, 1fr);
  margin-bottom: 16px;
  padding: 12px 14px;
  border: 1px solid #dbeafe;
  border-radius: 8px;
  background: #eff6ff;
}

.planning-location-selectors,
.planning-path-endpoint { display: grid; gap: 8px; min-width: 0; }
.planning-path-endpoint span { color: #64748b; font-size: 12px; }
.planning-path-endpoint b { overflow-wrap: anywhere; }
.planning-path-arrow { color: #409eff; font-size: 24px; text-align: center; }

@media (max-width: 760px) {
  .endpoint-fields { align-items: stretch; flex-direction: column; }
  .planning-top-row { grid-template-columns: 1fr; align-items: stretch; }
  .planning-path-arrow { transform: rotate(90deg); }
}
</style>
