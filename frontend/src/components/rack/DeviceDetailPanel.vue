<script setup lang="ts">
import { isPassivePanelType } from '../../utils/panelModel';
import MibEvidence from '../MibEvidence.vue'
import { computed } from 'vue';
import type { DevicePort, Rack, RackDevice } from '../../types/rackWorkbench';
import type { PortLink, RackVisualizationSnapshot } from '../../types/rackVisualization';
import { linksForPort, portSummary } from '../../utils/rackWorkbench';
import RfidStatus from './RfidStatus.vue';
import DeviceTemplatePanel from './DeviceTemplatePanel.vue';
import { statusLabel, portColor } from './panelUtils';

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
const portById = computed(() => {
  const result = new Map<string, { port: DevicePort; device: RackDevice }>();
  props.rack.devices.forEach((device) => {
    device.ports.forEach((port) => result.set(port.id, { port, device }));
  });
  return result;
});

function linkText(link: PortLink) {
  const a = portById.value.get(String(link.port_a_id));
  if (link.port_b_id == null) return `${link.switch_device_id} / ${link.switch_port_name} → ${link.info_point_code}（直连）`;
  const b = portById.value.get(String(link.port_b_id));
  return `${a?.device.deviceId || link.switch_device_id || link.device_a_id || '设备'} / ${a?.port.portName || link.switch_port_name || link.port_a_name || link.switch_port_id || '端口未知'} → ${b?.device.deviceId || link.panel_device_id || link.device_b_id || '设备'} / ${b?.port.portName || link.panel_port_name || link.port_b_name || link.panel_port_id || '端口未知'}${link.info_point_code ? ' → ' + link.info_point_code : ''}`;
}
</script>

<template>
  <aside class="device-detail-panel">
    <template v-if="!selectedDevice">
      <h3>{{ rack.name }} · {{ rack.code }}</h3>
      <el-descriptions :column="1" border size="small">
        <el-descriptions-item label="房间">{{ rack.roomName || '-' }}</el-descriptions-item>
        <el-descriptions-item label="容量">{{ rack.capacityU }}U</el-descriptions-item>
        <el-descriptions-item label="占用">{{ rack.devices.reduce((total, device) => total + device.uHeight, 0) }}U</el-descriptions-item>
        <el-descriptions-item label="设备数量">{{ rack.devices.length }}</el-descriptions-item>
      </el-descriptions>
    </template>

    <template v-else>
      <div class="detail-header">
        <div>
          <h3>{{ selectedDevice.deviceId }}{{ selectedPort ? ' / ' + selectedPort.portName : '' }}</h3>
          <p>{{ ({ cableManager: '理线架', switch: '交换机', patchPanel: isPassivePanelType(selectedDevice.typeCode) ? '普通配线架' : '电子配线架', dtu: 'DTU' } as Record<string,string>)[selectedDevice.type] || selectedDevice.type }} · U{{ selectedDevice.uStart }}{{ selectedDevice.uHeight > 1 ? '–U' + (selectedDevice.uStart + selectedDevice.uHeight - 1) : '' }}</p>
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

      <div v-if="summary && selectedDevice.type !== 'cableManager'" class="detail-summary">
        <span><i class="port-dot idle"></i>空闲 {{ summary.idle }}</span>
        <span v-if="!isPassivePanelType(selectedDevice.typeCode)"><i class="port-dot correct"></i>正确连接 {{ summary.normal }}</span>
        <span v-if="summary.passive">普通架规划 {{ summary.passive }}</span>
        <template v-if="selectedDevice.typeCode === 'ELECTRONIC_PATCH_PANEL'">
          <span><i class="port-dot error"></i>非法插入 {{ summary['illegal-connect'] }}</span>
          <span><i class="port-dot illegal-disconnect"></i>非法拔出 {{ summary['illegal-disconnect'] }}</span>
        </template>
        <span v-else-if="!isPassivePanelType(selectedDevice.typeCode)"><i class="port-dot error"></i>错误 {{ summary.error }}</span>
        <span v-if="!isPassivePanelType(selectedDevice.typeCode) || summary.unknown"><i class="port-dot unknown"></i>未知 {{ summary.unknown }}</span>
        <span v-if="summary.pending">核验中 {{ summary.pending }}</span>
      </div>

      <section class="detail-section">
        <el-descriptions v-if="selectedPort" :column="1" border size="small">
          <el-descriptions-item v-if="selectedPort.status === 'passive' && plannedLinks[0]" label="规划对端">
            <template v-if="selectedDevice.type === 'switch'">{{ plannedLinks[0].panel_device_id }} / {{ plannedLinks[0].panel_port_name }}</template>
            <template v-else>{{ plannedLinks[0].switch_device_id }} / {{ plannedLinks[0].switch_port_name }}</template>
          </el-descriptions-item>
          <el-descriptions-item v-else label="规划连接">
            {{ selectedPort.status === 'direct' ? plannedLinks[0]?.info_point_code : selectedPort.plannedLinkedTo ? `${selectedPort.plannedLinkedTo.deviceId} / ${selectedPort.plannedLinkedTo.portId}` : '-' }}
          </el-descriptions-item>
          <el-descriptions-item v-if="plannedLinks[0]?.verified_at" label="核验时间">{{ new Date(plannedLinks[0].verified_at).toLocaleString() }}</el-descriptions-item>
          <el-descriptions-item label="端口类型">{{ selectedPort.type }}</el-descriptions-item>
          <el-descriptions-item label="端口状态"><i class="port-dot" :style="{ background: portColor(selectedPort) }"></i>{{ statusLabel(selectedPort.status) }}</el-descriptions-item>
          <el-descriptions-item v-if="selectedPort.rfid" label="RFID">
            <strong v-if="selectedPort.rfid.warning">{{ selectedPort.rfid.warning }}</strong>
            <div v-if="selectedPort.rfid.physicalStatus === 'UNKNOWN' && selectedPort.rfid.sampledAt">读取失败</div>
            <div v-else>{{ selectedPort.rfid.evidenceFresh ? '实测' : '上次记录' }} {{ selectedPort.rfid.uid || '—' }}</div>
            <div>期望 {{ selectedPort.rfid.expectedUid || '—' }}</div>
            <div>生效 {{ selectedPort.rfid.appliedUid || '—' }}</div>
            <div>待下发 {{ selectedPort.rfid.pendingUid || '—' }} · {{ selectedPort.rfid.syncStatus || '未配置' }}</div>
            <div>物理 {{ selectedPort.rfid.physicalStatus || '未知' }} · {{ selectedPort.rfid.alarmType || selectedPort.rfid.complianceStatus }}</div>
            <div>实控 DTU {{ snapshot.devices.find(d => d.id === selectedDevice?.sourceId)?.dtuCode || '未确认' }}</div>
            {{ selectedPort.rfid.sampledAt ? new Date(selectedPort.rfid.sampledAt).toLocaleString() : '尚无采样' }}
          </el-descriptions-item>
          <el-descriptions-item v-if="selectedPort.status !== 'passive' || selectedPort.resourceStatus !== 'FREE'" label="资源状态">{{ selectedPort.resourceStatus || '-' }}</el-descriptions-item>
        </el-descriptions>
        <el-descriptions v-else :column="1" border size="small">
          <el-descriptions-item label="型号">{{ selectedDevice.model || '-' }}</el-descriptions-item>
          <el-descriptions-item v-if="selectedDevice.type !== 'cableManager' && !isPassivePanelType(selectedDevice.typeCode)" label="IP">{{ selectedDevice.ipAddress || '-' }}</el-descriptions-item>
          <el-descriptions-item v-if="selectedDevice.type !== 'cableManager'" label="端口数量">{{ selectedDevice.ports.length }}</el-descriptions-item>
        </el-descriptions>
      </section>

      <section v-if="selectedPort" class="detail-section">
        <details v-if="selectedDevice?.type==='switch'||plannedLinks.length">
          <summary>网络观测与终端位置</summary>
          <MibEvidence :device-port-id="Number(selectedPort.id)" />
        </details>
        <h4>端口链路</h4>
        <div class="link-list">
          <div v-for="link in plannedLinks" :key="`planned-${link.id}`" class="link-row">
            <RfidStatus :state="selectedPort.rfid?.displayStatus ?? link.rfid?.displayStatus ?? link.verification_state" />
            <span>{{ linkText(link) }}</span>
            <span v-if="link.verification_state === 'PASSIVE'">{{ link.wiring_confirmed_at ? '已人工确认' : link.info_point_id ? '待人工确认' : '待绑定信息点' }}</span>
          </div>
          <el-empty v-if="!plannedLinks.length" description="该端口暂无规划链路" :image-size="52" />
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
  color: var(--spp-text);
  font-size: var(--spp-heading-size);
}

.device-detail-panel p {
  margin-top: 4px;
  color: var(--spp-text-muted);
  font-size: var(--spp-caption-size);
}

.detail-header {
  display: flex;
  gap: 12px;
  align-items: flex-start;
  justify-content: space-between;
  margin-bottom: var(--spp-gap);
}

.detail-panel-canvas {
  aspect-ratio: 3;
  min-height: 92px;
  border: 1px solid var(--spp-border);
  border-radius: var(--spp-radius);
  background: #0f172a;
  overflow: hidden;
}

.detail-summary {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  margin: var(--spp-gap) 0;
  color: var(--spp-text-secondary);
  font-size: var(--spp-caption-size);
}

.detail-summary span {
  display: inline-flex;
  gap: 6px;
  align-items: center;
}

.detail-section {
  display: grid;
  gap: 10px;
  margin-top: var(--spp-section-gap);
  padding-top: var(--spp-section-gap);
  border-top: 1px solid var(--spp-border-subtle);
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
