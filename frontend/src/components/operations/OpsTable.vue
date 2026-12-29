<script setup lang="ts">
import { ArrowDown, ArrowUp, Setting } from '@element-plus/icons-vue';
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue';
import { useAuthStore } from '../../stores/auth';
import { displayValue, type OpsColumn, type OpsRow } from '../../utils/operations';
import { readUiPreference, writeUiPreference } from '../../utils/uiPreferences';
import OpsStatus from './OpsStatus.vue';
import OpsTime from './OpsTime.vue';

const props = withDefaults(defineProps<{
  name: string;
  rows: OpsRow[];
  columns: OpsColumn[];
  loading?: boolean;
  empty?: string;
  settings?: boolean;
  fitViewport?: boolean;
  selectable?: (row: OpsRow) => boolean;
}>(), { empty: '暂无符合条件的记录', settings: true });
const emit = defineEmits<{ selection: [rows: OpsRow[]] }>();
type Preference = { key: string; visible?: boolean; width?: number };
const host = ref<HTMLElement>();
const toolbar = ref<HTMLElement>();
const height = ref<number>();
const width = ref(0);
const auth = useAuthStore();
const storageKey = computed(() => 'operations.' + (auth.user?.id ?? 'guest') + '.' + props.name);
const preferences = ref<Preference[]>([]);
watch(storageKey, key => {
  const value = readUiPreference(key);
  preferences.value = Array.isArray(value) ? value.filter(item => item && typeof item.key === 'string') : [];
}, { immediate: true });
const ordered = computed(() => {
  const known = new Map(props.columns.map(column => [column.key, column]));
  const columns = preferences.value.flatMap(pref => known.has(pref.key) ? [known.get(pref.key)!] : []);
  return [...columns, ...props.columns.filter(column => !columns.includes(column))];
});
function preference(key: string) {
  return preferences.value.find(item => item.key === key);
}
function visible(column: OpsColumn) {
  return column.key === 'actions' || (preference(column.key)?.visible ?? (!column.wide || width.value >= 1310));
}
function save(items: Preference[]) {
  preferences.value = items;
  writeUiPreference(storageKey.value, items);
}
function set(key: string, value: Partial<Preference>) {
  save(ordered.value.map(column => ({ key: column.key, ...preference(column.key), ...(key === column.key ? value : {}) })));
}
function move(index: number, step: number) {
  const items = ordered.value.map(column => ({ key: column.key, ...preference(column.key) }));
  const destination = index + step;
  if (destination < 0 || destination >= items.length) return;
  [items[index], items[destination]] = [items[destination], items[index]];
  save(items);
}
function resize(next: number, _previous: number, column: { property?: string }) {
  if (column.property) set(column.property, { width: Math.max(next, 72) });
}
function measure() {
  if (!host.value) return;
  width.value = host.value.clientWidth;
  if (props.fitViewport) {
    const toolbarHeight = toolbar.value && getComputedStyle(toolbar.value).position !== 'absolute'
      ? toolbar.value.offsetHeight + 8
      : 0;
    const tableTop = host.value.getBoundingClientRect().top + toolbarHeight;
    height.value = Math.max(170, window.innerHeight - tableTop - 70);
  }
}
let observer: ResizeObserver | undefined;
onMounted(() => {
  if (!host.value) return;
  measure();
  observer = new ResizeObserver(measure);
  observer.observe(host.value);
  if (host.value.parentElement) observer.observe(host.value.parentElement);
  if (toolbar.value) observer.observe(toolbar.value);
  window.addEventListener('resize', measure);
});
onBeforeUnmount(() => {
  observer?.disconnect();
  window.removeEventListener('resize', measure);
});
</script>

<template>
  <div ref="host" class="ops-table" v-loading="loading">
    <div v-if="settings || $slots.tools" ref="toolbar" class="ops-table-tools">
      <slot name="tools" />
      <el-popover v-if="settings" trigger="click" placement="bottom-end" width="310">
        <template #reference><el-button :icon="Setting">列设置</el-button></template>
        <div v-for="(column, index) in ordered" :key="column.key" class="ops-column-setting">
          <el-checkbox :model-value="visible(column)" :disabled="column.key === 'actions'"
            @change="(value: unknown) => set(column.key, { visible: Boolean(value) })">{{ column.label }}</el-checkbox>
          <el-button :icon="ArrowUp" link aria-label="上移" :disabled="!index" @click="move(index, -1)" />
          <el-button :icon="ArrowDown" link aria-label="下移" :disabled="index === ordered.length - 1" @click="move(index, 1)" />
        </div>
        <el-button link type="primary" @click="save([])">恢复默认列</el-button>
      </el-popover>
    </div>
    <el-table :data="rows" class="ui-table" row-key="id" :max-height="height" :empty-text="loading ? '正在查询…' : empty"
      @header-dragend="resize" @selection-change="(rows: OpsRow[]) => emit('selection', rows)">
      <el-table-column v-if="selectable" type="selection" width="42" :selectable="selectable" />
      <el-table-column v-for="column in ordered.filter(visible)" :key="column.key" :prop="column.key"
        :label="column.label" :align="column.display === 'status' || column.key === 'actions' ? 'center' : 'left'"
        :width="preference(column.key)?.width ?? (column.display || column.key === 'actions' ? column.width : undefined)" :min-width="column.width || 100"
        :show-overflow-tooltip="!column.display && column.key !== 'actions'">
        <template #default="{ row }">
          <slot :name="column.key" :row="row">
            <OpsStatus v-if="column.display === 'status'" :value="row[column.key]" />
            <OpsTime v-else-if="column.display === 'time'" :value="row[column.key]" />
            <span v-else>{{ displayValue(row[column.key]) }}</span>
          </slot>
        </template>
      </el-table-column>
    </el-table>
    <slot />
  </div>
</template>
