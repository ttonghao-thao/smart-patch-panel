<script setup lang="ts" generic="T extends { id: number; proposedCode: string; confirmed: boolean; action: string; selected: boolean; proposedName?: string; sourceText?: string; measurementWarning?: string; cadLocalId?: string }">
import { computed, nextTick, ref, watch } from 'vue';
import { isWithdrawn } from '../utils/cadReview';

const props = defineProps<{
  rows: T[]; all: T[]; activeKey: string; kind: 'R' | 'P'; editable: boolean; advanced: boolean;
  focusRevision: number; assigning?: boolean; deleted: boolean;
}>();
const ids = defineModel<number[]>({ required: true });
defineEmits<{
  locate: [row: T]; edit: [row: T]; confirm: [rows: T[]]; withdraw: [rows: T[]];
  unconfirm: [rows: T[]]; box: []; restore: []; remove: [row: T]; purge: [];
}>();
const search = ref('');
const scope = computed(() => props.all.filter(row => isWithdrawn(row) === props.deleted));
const matches = computed(() => props.rows.filter(row => isWithdrawn(row) === props.deleted &&
  [row.proposedName, row.proposedCode, row.cadLocalId].some(value => value?.toLowerCase().includes(search.value.trim().toLowerCase()))));
const selected = computed(() => new Set(ids.value));
const chosen = computed(() => scope.value.filter(row => selected.value.has(row.id)));
const repeatedLabels = computed(() => {
  const labels = new Set<string>();
  const duplicates = new Set<string>();
  for (const row of scope.value) {
    if (!row.cadLocalId) continue;
    if (labels.has(row.cadLocalId)) duplicates.add(row.cadLocalId);
    labels.add(row.cadLocalId);
  }
  return duplicates;
});
const pending = computed(() => matches.value.filter(row => !row.confirmed));
const suspected = computed(() => pending.value.filter(row =>
  row.measurementWarning && row.action === 'CREATE' && row.proposedName === row.sourceText));
const confirmed = computed(() => matches.value.filter(row => row.confirmed));
const toConfirm = computed(() => chosen.value.filter(row => !row.confirmed));
const toUndo = computed(() => chosen.value.filter(row => row.confirmed));
const container = ref<HTMLElement>();
const hiddenCount = computed(() => {
  const visible = new Set(matches.value.map(row => row.id));
  return chosen.value.filter(row => !visible.has(row.id)).length;
});
watch(() => props.focusRevision, async () => {
  const key = props.activeKey;
  if (!key.startsWith(props.kind)) return;
  if (!matches.value.some(row => props.kind + row.id === key)) search.value = '';
  await nextTick();
  const row = container.value?.querySelector<HTMLElement>('[data-current="true"]');
  const viewport = row?.closest('.el-scrollbar__wrap');
  if (!row || !viewport) return;
  const bounds = row.getBoundingClientRect();
  const area = viewport.getBoundingClientRect();
  if (bounds.top < area.top || bounds.bottom > area.bottom) {
    viewport.scrollTop += bounds.top - area.top - (area.height - bounds.height) / 2;
  }
}, { flush: 'post' });
</script>

<template>
  <div class="candidate-list" ref="container">
    <el-input v-model="search" clearable @input="ids = []" :placeholder="kind === 'R' ? '搜索房间名称 / 编号' : '搜索信息点编号'" />
    <div v-if="editable" class="batch">
      <template v-if="!deleted && !assigning">
        <el-button v-if="suspected.length" link @click="ids = suspected.map(r => r.id)">选疑似标注 {{ suspected.length }}</el-button>
        <el-button link :disabled="!pending.length" @click="ids = pending.map(r => r.id)">选待确认 {{ pending.length }}</el-button>
        <el-button link :disabled="!confirmed.length" @click="ids = confirmed.map(r => r.id)">选已确认 {{ confirmed.length }}</el-button>
      </template>
      <el-button link type="primary" @click="ids = matches.map(r => r.id)">{{ assigning || matches.length !== scope.length ? '全选筛选结果' : '全选' }}</el-button>
      <el-button v-if="!deleted" link type="primary" @click="$emit('box')">{{ kind === 'R' ? '框选房间' : '框选信息点' }}</el-button>
      <el-button link @click="ids = []">清空</el-button>
    </div>
    <div v-if="editable" class="batch">
      <span>已选 {{ chosen.length }} 项</span>
      <span class="pending" v-if="hiddenCount">含筛选外 {{ hiddenCount }} 项</span>
      <template v-if="!assigning">
        <el-button v-if="deleted" size="small" :disabled="!chosen.length" @click="$emit('restore')">恢复</el-button>
        <template v-else>
          <el-button size="small" :disabled="!chosen.length" @click="$emit('withdraw', chosen)">批量删除</el-button>
          <el-button size="small" :disabled="!toConfirm.length" @click="$emit('confirm', toConfirm)">批量确认</el-button>
          <el-button v-if="toUndo.length" size="small" @click="$emit('unconfirm', toUndo)">取消确认</el-button>
        </template>
        <el-button v-if="advanced" link type="danger" :disabled="!chosen.length" @click="$emit('purge')">永久删除所选…</el-button>
      </template>
    </div>
    <el-scrollbar :max-height="assigning ? 'max(180px, 76vh - 330px)' : 'max(200px, 76vh - 285px)'">
      <div v-for="row in matches" :key="row.id" role="row" class="candidate" :data-current="activeKey === kind + row.id"
        :class="{ 'cad-row-withdrawn': deleted, active: activeKey === kind + row.id || selected.has(row.id) }">
        <el-checkbox v-if="editable" :model-value="selected.has(row.id)" :aria-label="'选择 ' + row.proposedCode"
          @change="(value: boolean | string | number) => ids = value ? [...ids, row.id] : ids.filter(id => id !== row.id)" />
        <button class="label" @click="$emit('locate', row)">
          <b :title="row.proposedCode">{{ row.proposedName || row.cadLocalId || row.proposedCode || '待编号' }}</b>
          <small v-if="kind === 'R'">{{ row.proposedCode }}</small>
          <small v-else-if="row.cadLocalId && repeatedLabels.has(row.cadLocalId)">#{{ row.id }}</small>
          <slot :row="row" />
        </button>
        <span :class="{ pending: !row.confirmed }">{{ deleted ? '未纳入' : row.confirmed ? '已确认' : '待确认' }}</span>
        <div v-if="$slots.note" class="candidate-note"><slot name="note" :row="row" /></div>
        <div v-if="activeKey === kind + row.id && kind === 'P'" class="point-id">系统 ID　{{ row.proposedCode || '待编号' }}</div>
        <div class="commands" v-if="!assigning && activeKey === kind + row.id">
          <el-button link @click="$emit('locate', row)">定位</el-button>
          <template v-if="editable">
            <el-button link @click="$emit('edit', row)">编辑</el-button>
            <slot v-if="!deleted" name="tools" :row="row" />
            <el-button v-if="!deleted && !row.confirmed" link type="primary" @click="$emit('confirm', [row])">确认</el-button>
            <el-button v-if="!deleted" link type="danger" @click="$emit('withdraw', [row])">删除</el-button>
            <el-button v-if="advanced" link type="danger" @click="$emit('remove', row)">永久删除</el-button>
          </template>
        </div>
      </div>
      <el-empty v-if="!matches.length" :image-size="45" description="暂无匹配候选" />
    </el-scrollbar>
  </div>
</template>

<style scoped>
.batch, .candidate, .commands { display: flex; flex-wrap: wrap; align-items: center; gap: 7px; font-size: 12px; }
.point-id { width: 100%; overflow-wrap: anywhere; color: var(--el-text-color-regular); user-select: all; }
.candidate[data-current="true"] { box-shadow: inset 3px 0 var(--el-color-primary); }
.batch { margin: 6px 0; color: #52657e; }
.candidate-note { width: 100%; font-size: 12px; color: #875312; overflow-wrap: anywhere; }
.candidate-note:empty { display: none; }
.candidate { padding: 5px 7px; border-radius: 6px; color: #128056; }
.candidate:hover, .active { background: var(--el-color-primary-light-9); }
.label { display: flex; align-items: center; gap: 6px; flex: 1; min-width: 0; background: none; border: 0; cursor: pointer; text-align: left; color: #51627a; overflow-wrap: anywhere; padding: 5px 0; }
.label b { color: #1e354f; font-size: 14px; flex: 1; }
.active b { color: var(--el-color-primary); }
.pending { color: #a05e00; }
.commands { width: 100%; padding-left: 20px; }
.el-button + .el-button { margin-left: 0; }
</style>
