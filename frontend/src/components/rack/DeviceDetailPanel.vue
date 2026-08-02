<script setup lang="ts">
import { computed } from 'vue';
import type { DevicePort, Rack, RackDevice } from '../../types/rackWorkbench';
import type { PortLink, RackVisualizationSnapshot } from '../../types/rackVisualization';
import { linksForPort, portSummary } from '../../utils/rackWorkbench';
import DeviceTemplatePanel from './DeviceTemplatePanel.vue';
import { statusLabel } from './panelUtils';

const props = defineProps<{
  rack: Rack;
  snapshot: RackVisualizationSnapshot;
  selectedDevice?: RackDevice;
  selectedPort?: DevicePort;
}>();

const emit = defineEmits<{
  portClick: [port: DevicePort];
}>();

const summary = computed(() => props.selectedDevice ? portSummary(props.selectedDevice.ports) : undefined);
const plannedLinks = computed(() => linksForPort(props.selectedPort?.id, props.snapshot.plannedLinks));
const actualLinks = computed(() => linksForPort(props.selectedPort?.id, props.snapshot.actualLinks));
const portById = computed(() => {
  const result = new Map<string, { port: DevicePort; device: RackDevice }>();
  props.rack.devices.forEach((device) => {
    device.ports.forEach((port) => result.set(port.id, { port, device }));
  });
  return result;
});

function linkText(link: PortLink) {
  const a = portById.value.get(String(link.port_a_id));
  const b = portById.value.get(String(link.port_b_id));
  return `${a?.device.deviceId || link.device_a_id || '设备'} / ${a?.port.portName || link.port_a_name || link.port_a_id} → ${b?.device.deviceId || link.device_b_id || '设备'} / ${b?.port.portName || link.port_b_name || link.port_b_id}`;
}
</script>

<template>
  <aside class="device-detail-panel">
    <template v-if="!selectedDevice">
      <h3>{{ rack.name }}</h3>
      <el-descriptions :column="1" border size="small">
        <el-descriptions-item label="机柜编码">{{ rack.code }}</el-descriptions-item>
        <el-descriptions-item label="房间">{{ rack.roomName || '-' }}</el-descriptions-item>
        <el-descriptions-item label="容量">{{ rack.capacityU }}U</el-descriptions-item>
        <el-descriptions-item label="设备数量">{{ rack.devices.length }}</el-descriptions-item>
      </el-descriptions>
    </template>

    <template v-else>
      <div class="detail-header">
        <div>
          <h3>{{ selectedDevice.deviceId }}</h3>
          <p>{{ selectedDevice.type }} · U{{ selectedDevice.uStart }} - U{{ selectedDevice.uStart + selectedDevice.uHeight - 1 }}</p>
        </div>
        <slot name="device-actions"></slot>
      </div>

      <div class="detail-panel-canvas">
        <DeviceTemplatePanel
          :device="selectedDevice"
          mode="detail"
          fit="contain"
          :selected-port-id="selectedPort?.id"
          @port-click="emit('portClick', $event)"
        />
      </div>

      <div v-if="summary" class="detail-summary">
        <span><i class="port-dot idle"></i>空闲 {{ summary.idle }}</span>
        <span><i class="port-dot correct"></i>正确 {{ summary.normal }}</span>
        <span><i class="port-dot error"></i>错误 {{ summary.error }}</span>
        <span><i class="port-dot unknown"></i>未知 {{ summary.unknown }}</span>
      </div>

      <section class="detail-section">
        <h4>{{ selectedPort ? '端口详情' : '设备详情' }}</h4>
        <el-descriptions v-if="selectedPort" :column="1" border size="small">
          <el-descriptions-item label="端口名称">{{ selectedPort.portName }}</el-descriptions-item>
          <el-descriptions-item label="端口ID">{{ selectedPort.portId }}</el-descriptions-item>
          <el-descriptions-item label="端口类型">{{ selectedPort.type }}</el-descriptions-item>
          <el-descriptions-item label="端口状态">{{ statusLabel(selectedPort.status) }}</el-descriptions-item>
          <el-descriptions-item label="资源状态">{{ selectedPort.resourceStatus || '-' }}</el-descriptions-item>
          <el-descriptions-item label="规划连接">
            {{ selectedPort.plannedLinkedTo ? `${selectedPort.plannedLinkedTo.deviceId} / ${selectedPort.plannedLinkedTo.portId}` : '-' }}
          </el-descriptions-item>
          <el-descriptions-item label="实际连接">
            {{ selectedPort.linkedTo ? `${selectedPort.linkedTo.deviceId} / ${selectedPort.linkedTo.portId}` : '-' }}
          </el-descriptions-item>
        </el-descriptions>
        <el-descriptions v-else :column="1" border size="small">
          <el-descriptions-item label="型号">{{ selectedDevice.model || '-' }}</el-descriptions-item>
          <el-descriptions-item label="IP">{{ selectedDevice.ipAddress || '-' }}</el-descriptions-item>
          <el-descriptions-item label="设备ID">{{ selectedDevice.deviceId }}</el-descriptions-item>
          <el-descriptions-item label="端口数量">{{ selectedDevice.ports.length }}</el-descriptions-item>
        </el-descriptions>
      </section>

      <section v-if="selectedPort" class="detail-section">
        <h4>端口链路</h4>
        <div class="link-list">
          <div v-for="link in plannedLinks" :key="`planned-${link.id}`" class="link-row">
            <el-tag size="small">规划</el-tag>
            <span>{{ linkText(link) }}</span>
          </div>
          <div v-for="link in actualLinks" :key="`actual-${link.id}`" class="link-row">
            <el-tag size="small" :type="String(link.status || '').toUpperCase().includes('ERROR') ? 'danger' : 'success'">实际</el-tag>
            <span>{{ linkText(link) }}</span>
          </div>
          <el-empty v-if="!plannedLinks.length && !actualLinks.length" description="该端口暂无链路" :image-size="52" />
        </div>
      </section>

      <section v-if="$slots['link-actions']" class="detail-section">
        <slot name="link-actions"></slot>
      </section>

      <section v-if="$slots['planned-links']" class="detail-section">
        <slot name="planned-links"></slot>
      </section>
    </template>
  </aside>
</template>

<style scoped>
.device-detail-panel {
  min-width: 0;
  overflow: visible;
  background: transparent;
  border-left: 0;
  padding: 0;
}

.device-detail-panel h3,
.device-detail-panel h4,
.device-detail-panel p {
  margin: 0;
}

.device-detail-panel h3 {
  color: #172033;
}

.device-detail-panel p {
  margin-top: 4px;
  color: #64748b;
  font-size: 13px;
}

.detail-header {
  display: flex;
  gap: 12px;
  align-items: flex-start;
  justify-content: space-between;
  margin-bottom: 14px;
}

.detail-panel-canvas {
  height: 210px;
  border: 1px solid #dbe4ef;
  border-radius: 8px;
  background: #0f172a;
  overflow: hidden;
}

.detail-summary {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  margin: 14px 0;
  color: #475569;
  font-size: 12px;
}

.detail-summary span {
  display: inline-flex;
  gap: 6px;
  align-items: center;
}

.detail-section {
  display: grid;
  gap: 10px;
  margin-top: 16px;
  padding-top: 14px;
  border-top: 1px solid #e5eaf1;
}

.link-list {
  display: grid;
  gap: 8px;
}

.link-row {
  display: flex;
  gap: 8px;
  align-items: center;
  color: #475569;
  font-size: 12px;
}
</style>
