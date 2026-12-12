<script setup lang="ts">
import { ref } from 'vue';
import RackWorkbench from '../components/rack/RackWorkbench.vue';
import type { DevicePort, RackDevice as WorkbenchDevice, RackWorkspaceMode } from '../types/rackWorkbench';
import type { RackDevice, RackPort, RackVisualizationSnapshot } from '../types/rackVisualization';
import { portStateMeta } from '../utils/portOverview';

const selectedDevice = ref<string>();
const selectedPort = ref<string>();
const mode = ref<RackWorkspaceMode>('layout');
const detailsVisible = ref(false);
const selection = ref('SWITCH');
const devices: RackDevice[] = [
  { id: 1, deviceId: 'DTU 样例', deviceType: 'DTU', startU: 5, uHeight: 1 },
  { id: 2, deviceId: '交换机样例', deviceType: 'SWITCH', startU: 4, uHeight: 1 },
  { id: 3, deviceId: '配线架样例', deviceType: 'ELECTRONIC_PATCH_PANEL', startU: 3, uHeight: 1 }
];
const images = ['default-dtu-1u-front', 'default-sw-1u-24-front', 'default-panel-1u-24-front'];
// Sample positions from the corresponding built-in model ports in the schema.
const examplePorts: RackPort[] = [
  { id: 1, device_id: 1, port_id: 1, port_name: 'ETH0', x_percent: 26.7, y_percent: 61, width_percent: 4.4, height_percent: 16 },
  { id: 2, device_id: 2, port_id: 1, port_name: 'GE1', x_percent: 21.7, y_percent: 47.6, width_percent: 3.8, height_percent: 10.4 },
  { id: 3, device_id: 3, port_id: 1, port_name: 'P1', x_percent: 15.2, y_percent: 55.3, width_percent: 2.95, height_percent: 11.2 }
];
const example: RackVisualizationSnapshot = {
  rack: { id: 1, code: 'RACK', name: '机柜组件样例', capacityU: 6 },
  devices,
  deviceDetails: devices.map((device, index) => ({
    device,
    model: { panel_image_url: `/device-panels/${images[index]}.png`, standard_width: 1000, standard_height: 120 },
    ports: [examplePorts[index]],
    modelPorts: []
  })),
  plannedLinks: [{ id: 1, rack_id: 1, port_a_id: 2, port_b_id: 3, verification_state: 'CORRECT' }],
  portStatuses: [
    { portId: 1, state: 'IDLE' },
    { portId: 2, state: 'CORRECT' },
    { portId: 3, state: 'CORRECT' }
  ],
  alerts: []
};

const tokens = [
  ['背景', '--spp-background'], ['面板', '--spp-surface'], ['边框', '--spp-border'],
  ['正文', '--spp-text'], ['辅助文字', '--spp-text-muted'], ['主操作', '--spp-accent']
];
const states = ['CORRECT', 'ERROR', 'UNKNOWN', 'PENDING', 'IDLE'];

function selectDevice(device: WorkbenchDevice) {
  selectedDevice.value = device.id;
  selectedPort.value = undefined;
}

function selectPort(port: DevicePort) {
  selectedDevice.value = String(examplePorts.find((item) => String(item.id) === port.id)?.device_id ?? '');
  selectedPort.value = port.id;
}
</script>

<template>
  <main class="ui-gallery">
    <header>
      <h1>UI Gallery</h1>
      <p>开发环境组件样例</p>
    </header>

    <section class="gallery-section ui-surface">
      <h2>视觉变量和状态</h2>
      <div class="gallery-tokens">
        <div v-for="[label, token] in tokens" :key="token">
          <i :style="{ background: `var(${token})` }" />
          <strong>{{ label }}</strong>
          <code>{{ token }}</code>
        </div>
      </div>
      <div class="ui-action-row" aria-label="规划核验状态">
        <span v-for="state in states" :key="state" class="gallery-state" :style="{ color: `var(--spp-verification-${state.toLowerCase()})` }">
          <i />{{ portStateMeta(state).label }}
        </span>
      </div>
    </section>

    <section class="gallery-section ui-surface">
      <h2>控件和反馈</h2>
      <div class="ui-action-row">
        <el-button type="primary" @click="detailsVisible = true">查看详情</el-button>
        <el-button>普通操作</el-button>
        <el-button disabled>禁用</el-button>
        <el-button loading>加载中</el-button>
        <el-select v-model="selection" class="gallery-select" aria-label="设备类型">
          <el-option label="交换机" value="SWITCH" />
          <el-option label="配线架" value="ELECTRONIC_PATCH_PANEL" />
        </el-select>
      </div>
      <el-alert title="读取失败，示例用于检视错误提示" type="error" :closable="false" />
      <el-table class="ui-table" :data="[{ type: selection === 'SWITCH' ? '交换机' : '配线架', label: '设备样例' }]">
        <el-table-column prop="label" label="资源" />
        <el-table-column prop="type" label="类型" />
      </el-table>
      <el-empty description="暂无匹配资源" :image-size="44" />
    </section>

    <section class="gallery-workbench">
      <h2>机柜工作台和端口</h2>
      <RackWorkbench
        layout-view="gallery"
        :snapshot="example"
        :workspace-mode="mode"
        :selected-device-id="selectedDevice"
        :selected-port-id="selectedPort"
        @workspace-mode-change="mode = $event"
        @device-click="selectDevice"
        @port-click="selectPort"
      >
        <template #navigation>
          <div class="gallery-resource-tree">
            <el-tree
              :data="[{ label: '样例配线间', children: devices.map(({ deviceId }) => ({ label: deviceId })) }]"
              default-expand-all
              highlight-current
            />
          </div>
        </template>
        <template #planned-links>
          <el-descriptions :column="1" border size="small">
            <el-descriptions-item label="规划">GE1 → P1</el-descriptions-item>
            <el-descriptions-item label="核验">配线架 UID 匹配</el-descriptions-item>
          </el-descriptions>
        </template>
      </RackWorkbench>
    </section>

    <el-drawer v-model="detailsVisible" title="详情样例" size="min(360px, 100vw)">
      <el-descriptions :column="1" border>
        <el-descriptions-item label="资源">样例配线间</el-descriptions-item>
      </el-descriptions>
    </el-drawer>
  </main>
</template>

<style scoped>
.ui-gallery {
  display: grid;
  gap: var(--spp-section-gap);
  width: min(1320px, 100%);
  margin-inline: auto;
  padding: var(--spp-page-gutter);
}

.ui-gallery h1,
.ui-gallery h2,
.ui-gallery p {
  margin: 0;
}

.ui-gallery h1 { font-size: var(--spp-title-size); }
.ui-gallery h2 { font-size: var(--spp-heading-size); }
.ui-gallery p { color: var(--spp-text-muted); }

.gallery-section,
.gallery-workbench {
  display: flex;
  flex-direction: column;
  gap: var(--spp-section-gap);
}

.gallery-section { padding: var(--spp-page-gutter); }
.gallery-workbench { min-height: 480px; }
.gallery-resource-tree { padding: 10px; }
.gallery-select { width: 128px; }

.gallery-tokens {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 132px), 1fr));
  gap: var(--spp-gap);
}

.gallery-tokens > div {
  display: grid;
  gap: 4px;
  min-width: 0;
  overflow-wrap: anywhere;
}

.gallery-tokens i {
  height: 28px;
  border: 1px solid var(--spp-border);
  border-radius: var(--spp-radius-small);
}

.gallery-state {
  display: inline-flex;
  align-items: center;
  gap: 5px;
}

.gallery-state i {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: currentColor;
}
</style>
