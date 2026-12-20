<script setup lang="ts">
import { computed, ref, watch } from 'vue';
import http from '../../api/http';
import { useOpsRequest, type OpsRow } from '../../utils/operations';
import OpsStatus from './OpsStatus.vue';

const model = defineModel<number | number[]>();
const props = defineProps<{ rackId?: number; domainId?:number; asset?: boolean; snmpOnly?: boolean; multiple?: boolean; placeholder?: string; disabled?: boolean }>();
const request = useOpsRequest();
const selected = useOpsRequest<OpsRow[]>();
const keyword = ref('');
const current = ref(1);
const size = 20;
const source = computed(() => props.asset ? '/switches/assets' : '/switches');
const selectedCache = new Map<number, OpsRow>();
const idOf = (row: OpsRow) => Number(props.asset ? row.device_id : row.id);
const rows = computed(() => {
  const found = new Map<number, OpsRow>();
  for (const row of request.data.value?.records || []) found.set(idOf(row), row);
  for (const row of selected.data.value || []) {
    if (!found.has(idOf(row))) found.set(idOf(row), row);
  }
  return [...found.values()];
});

async function load() {
  const result = await request.run(signal => http.get(source.value, {
    signal, params: { rackId:props.rackId,domainId:props.domainId,keyword: keyword.value, current: current.value, size, snmpOnly: props.snmpOnly }
  }).then(response => response.data));
  if (result) {
    for (const row of result.records) if (ids().includes(idOf(row))) selectedCache.set(idOf(row), row);
  }
}
function ids() {
  return Array.isArray(model.value) ? model.value : model.value ? [model.value] : [];
}
watch(model, () => {
  const selectedIds = ids();
  for (const id of selectedCache.keys()) if (!selectedIds.includes(id)) selectedCache.delete(id);
  for (const row of rows.value) if (selectedIds.includes(idOf(row))) selectedCache.set(idOf(row), row);
  void selected.run(signal => Promise.all(selectedIds.map(async id => {
    const cached = selectedCache.get(id);
    if (cached) return cached;
    try {
      const { data } = await http.get(source.value + '/' + id, { signal });
      selectedCache.set(id, data);
      return data;
    } catch {
      return props.asset ? { device_id: id, switch_name: '设备 #' + id } : { id, switch_name: '交换机 #' + id };
    }
  })), true);
}, { immediate: true });

watch(()=>[props.rackId,props.domainId],()=>{
  selectedCache.clear();
  model.value=undefined;
  search('');
});
function search(value: string) {
  keyword.value = value;
  current.value = 1;
  void load();
}
function turn(offset: number) {
  current.value += offset;
  void load();
}
</script>
<template>
  <el-select v-model="model" class="ops-switch-selector" :placeholder="placeholder || '搜索交换机名称、编码或 IP'"
    :multiple="multiple" collapse-tags collapse-tags-tooltip clearable filterable remote reserve-keyword
    :remote-method="search" :loading="request.loading.value" :disabled="disabled"
    :aria-label="placeholder || '选择交换机'" @visible-change="(open: boolean) => open && load()">
    <el-option v-for="row in rows" :key="idOf(row)" :value="idOf(row)" :label="row.switch_name || row.switch_code">
      <div class="ops-device-option">
        <span><strong>{{ row.switch_name || row.switch_code }}</strong><small>{{ row.switch_code }} · {{ row.mgmt_ip || '无管理 IP' }}</small></span>
        <OpsStatus :value="row.online_status" />
      </div>
    </el-option>
    <template #footer>
      <div class="ops-picker-footer">
        <template v-if="request.error.value">
          <span>{{ request.error.value }}</span><el-button link type="primary" @click="load">重试</el-button>
        </template>
        <template v-else>
          <span>共 {{ request.data.value?.total ?? 0 }} 台</span>
          <el-button link :disabled="current <= 1" @click="turn(-1)">上一页</el-button>
          <el-button link :disabled="current * size >= (request.data.value?.total ?? 0)" @click="turn(1)">下一页</el-button>
        </template>
      </div>
    </template>
  </el-select>
</template>
