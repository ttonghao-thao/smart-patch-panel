<script setup lang="ts">
import { Aim, Search } from '@element-plus/icons-vue';
import { ref } from 'vue';
import { useRouter } from 'vue-router';
import http from '../api/http';
import CrudPage from '../components/CrudPage.vue';
import { resourceConfigs } from './resourceConfigs';

const traceType = ref<'link' | 'infoPoint'>('link');
const traceId = ref<number>(1);
const loading = ref(false);
const nodes = ref<Record<string, unknown>[]>([]);
const segments = ref<Record<string, unknown>[]>([]);
const dynamicLinks = ref<Record<string, unknown>[]>([]);
const highlightedPorts = ref<Record<string, unknown>[]>([]);
const mapTargets = ref<Record<string, unknown>[]>([]);
const router = useRouter();

async function trace() {
  loading.value = true;
  try {
    let response = traceType.value === 'link'
      ? await http.get(`/static-links/${traceId.value}/trace/detail`)
      : await http.get('/static-links/trace', { params: { infoPointId: traceId.value } });
    let { data } = response;
    if (!data.trace && data.link?.id) {
      response = await http.get(`/static-links/${data.link.id}/trace/detail`);
      data = response.data;
    }
    const traceData = data.trace || data;
    nodes.value = traceData.nodes;
    segments.value = traceData.segments;
    dynamicLinks.value = data.dynamicLinks || [];
    highlightedPorts.value = data.highlightedPorts || [];
    mapTargets.value = data.mapTargets || [];
  } finally {
    loading.value = false;
  }
}

function locateMap() {
  const target = mapTargets.value[0];
  if (target?.floor_id && target?.id) {
    router.push({ path: '/maps', query: { floorId: String(target.floor_id), pointId: String(target.id) } });
  }
}

function locateRack(row: Record<string, unknown>) {
  if (row.rack_id) {
    router.push({ path: '/racks', query: { rackId: String(row.rack_id), portId: String(row.id) } });
  }
}
</script>

<template>
  <section class="page-block">
    <div class="page-toolbar">
      <div>
        <h2>静态链接追踪</h2>
        <p>完整展示信息点到交换机端口的规划链路</p>
      </div>
      <div class="toolbar-actions">
        <el-select v-model="traceType" class="map-select">
          <el-option label="链路 ID" value="link" />
          <el-option label="信息点 ID" value="infoPoint" />
        </el-select>
        <el-input-number v-model="traceId" :min="1" />
        <el-button type="primary" :icon="Search" :loading="loading" @click="trace">追踪</el-button>
      </div>
    </div>
    <div class="link-flow">
      <div v-for="node in nodes" :key="String(node.id)" class="link-node-card">
        <strong>{{ node.label }}</strong>
        <span>{{ node.node_type }}</span>
      </div>
    </div>
    <div class="toolbar-actions">
      <el-button :icon="Aim" :disabled="!mapTargets.length" @click="locateMap">定位到楼层地图</el-button>
    </div>
    <el-table :data="segments" border class="data-table phase2-table">
      <el-table-column prop="cable_code" label="线缆编号" />
      <el-table-column prop="medium" label="介质" />
      <el-table-column prop="status" label="状态" />
    </el-table>
    <el-table :data="highlightedPorts" border class="data-table phase2-table">
      <el-table-column prop="device_name" label="设备" />
      <el-table-column prop="name" label="端口" />
      <el-table-column prop="status" label="端口状态" />
      <el-table-column label="操作" width="120">
        <template #default="{ row }"><el-button text :icon="Aim" @click="locateRack(row)">定位机柜</el-button></template>
      </el-table-column>
    </el-table>
    <el-table :data="dynamicLinks" border class="data-table phase2-table">
      <el-table-column prop="source_label" label="动态起点" />
      <el-table-column prop="target_label" label="动态终点" />
      <el-table-column prop="status" label="动态状态" />
      <el-table-column prop="result_type" label="对比结果" />
      <el-table-column prop="message" label="说明" />
    </el-table>
  </section>

  <CrudPage :config="resourceConfigs.staticLinks" />
</template>
