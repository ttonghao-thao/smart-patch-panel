<script setup lang="ts">
import { Search } from '@element-plus/icons-vue';
import { computed, onMounted, reactive, ref } from 'vue';
import http, { listResource } from '../api/http';
import CrudPage from '../components/CrudPage.vue';
import { resourceConfigs } from './resourceConfigs';

interface OptionEntity {
  id: number;
  code?: string;
  name: string;
}

interface TraceNode {
  key: string;
  type: string;
  id: number;
  label: string;
}

interface TraceEdge {
  id: number;
  cableCode: string;
  sourceKey: string;
  targetKey: string;
  status: string;
}

const traceForm = reactive({
  type: 'INFO_POINT',
  id: undefined as number | undefined
});
const loading = ref(false);
const infoPoints = ref<OptionEntity[]>([]);
const ports = ref<OptionEntity[]>([]);
const nodes = ref<TraceNode[]>([]);
const edges = ref<TraceEdge[]>([]);

const currentOptions = computed(() => (traceForm.type === 'INFO_POINT' ? infoPoints.value : ports.value));

async function loadOptions() {
  const [pointData, portData] = await Promise.all([
    listResource<OptionEntity>('/info-points', 1, 500),
    listResource<OptionEntity>('/ports', 1, 500)
  ]);
  infoPoints.value = pointData.records;
  ports.value = portData.records;
  if (!traceForm.id && currentOptions.value.length) {
    traceForm.id = currentOptions.value[0].id;
  }
}

async function trace() {
  if (!traceForm.id) {
    return;
  }
  loading.value = true;
  try {
    const { data } = await http.get<{ nodes: TraceNode[]; edges: TraceEdge[] }>('/links/trace', {
      params: { type: traceForm.type, id: traceForm.id }
    });
    nodes.value = data.nodes;
    edges.value = data.edges;
  } finally {
    loading.value = false;
  }
}

onMounted(async () => {
  await loadOptions();
  await trace();
});
</script>

<template>
  <section class="page-block">
    <div class="page-toolbar">
      <div>
        <h2>链路追踪</h2>
        <p>从信息点或端口出发，查找相连链路路径</p>
      </div>
      <div class="trace-controls">
        <el-select v-model="traceForm.type" @change="traceForm.id = undefined">
          <el-option label="信息点" value="INFO_POINT" />
          <el-option label="端口" value="PORT" />
        </el-select>
        <el-select v-model="traceForm.id" filterable placeholder="选择起点">
          <el-option
            v-for="item in currentOptions"
            :key="item.id"
            :label="`${item.code ? item.code + ' · ' : ''}${item.name}`"
            :value="item.id"
          />
        </el-select>
        <el-button type="primary" :icon="Search" :loading="loading" @click="trace">追踪</el-button>
      </div>
    </div>

    <div class="trace-result" v-loading="loading">
      <section class="trace-panel">
        <h3>节点</h3>
        <el-table :data="nodes" border>
          <el-table-column prop="type" label="类型" width="130" />
          <el-table-column prop="id" label="ID" width="90" />
          <el-table-column prop="label" label="名称" />
        </el-table>
      </section>
      <section class="trace-panel">
        <h3>链路</h3>
        <el-table :data="edges" border>
          <el-table-column prop="cableCode" label="线缆编号" />
          <el-table-column prop="sourceKey" label="起点" />
          <el-table-column prop="targetKey" label="终点" />
          <el-table-column prop="status" label="状态" />
        </el-table>
      </section>
    </div>
  </section>

  <CrudPage :config="resourceConfigs.links" />
</template>
