<script setup lang="ts">
import { Refresh } from '@element-plus/icons-vue';
import { computed, onMounted, ref, watch } from 'vue';
import http, { listResource } from '../api/http';
import CrudPage from '../components/CrudPage.vue';
import RackView from '../components/RackView.vue';
import { resourceConfigs } from './resourceConfigs';

interface Rack {
  id: number;
  code: string;
  name: string;
  capacityU: number;
}

interface Device {
  id: number;
  name: string;
  deviceType?: string;
  startU: number;
  uHeight: number;
  status?: string;
}

const racks = ref<Rack[]>([]);
const selectedRackId = ref<number>();
const devices = ref<Device[]>([]);
const loading = ref(false);
const selectedRack = computed(() => racks.value.find((rack) => rack.id === selectedRackId.value));

async function loadRacks() {
  const data = await listResource<Rack>('/racks', 1, 200);
  racks.value = data.records;
  if (!selectedRackId.value && racks.value.length) {
    selectedRackId.value = racks.value[0].id;
  }
}

async function loadVisualization() {
  if (!selectedRackId.value) {
    devices.value = [];
    return;
  }
  loading.value = true;
  try {
    const { data } = await http.get<{ rack: Rack; devices: Device[] }>(`/racks/${selectedRackId.value}/visualization`);
    devices.value = data.devices;
  } finally {
    loading.value = false;
  }
}

async function refreshAll() {
  await loadRacks();
  await loadVisualization();
}

watch(selectedRackId, loadVisualization);
onMounted(refreshAll);
</script>

<template>
  <section class="page-block rack-section">
    <div class="page-toolbar">
      <div>
        <h2>机柜 2D 可视化</h2>
        <p>按设备起始 U 位和高度展示 42U 机柜占用情况</p>
      </div>
      <div class="toolbar-actions">
        <el-select v-model="selectedRackId" placeholder="选择机柜" class="rack-select">
          <el-option v-for="rack in racks" :key="rack.id" :label="`${rack.code} · ${rack.name}`" :value="rack.id" />
        </el-select>
        <el-button :icon="Refresh" @click="refreshAll">刷新</el-button>
      </div>
    </div>

    <div class="rack-layout" v-loading="loading">
      <RackView :capacity="selectedRack?.capacityU || 42" :devices="devices" />
      <div class="rack-meta">
        <h3>{{ selectedRack?.name || '未选择机柜' }}</h3>
        <el-descriptions v-if="selectedRack" :column="1" border>
          <el-descriptions-item label="机柜编码">{{ selectedRack.code }}</el-descriptions-item>
          <el-descriptions-item label="容量">{{ selectedRack.capacityU }}U</el-descriptions-item>
          <el-descriptions-item label="已上架设备">{{ devices.length }}</el-descriptions-item>
        </el-descriptions>
      </div>
    </div>
  </section>

  <CrudPage :config="resourceConfigs.racks" />
</template>
