<script setup lang="ts" generic="T extends { id: number; proposedCode: string; confirmed: boolean; action: string; selected: boolean; proposedName?: string; cadLocalId?: string }">
import { computed, nextTick, ref, watch } from 'vue';
import { isWithdrawn } from '../utils/cadReview';

const props = defineProps<{
  rows: T[]; all: T[]; activeKey: string; kind: 'R' | 'P'; editable: boolean; advanced: boolean;
  assigning?: boolean; deleted: boolean;
}>();
const ids = defineModel<number[]>({ required: true });
defineEmits<{
  locate: [row: T]; edit: [row: T]; confirm: [rows: T[]]; withdraw: [rows: T[]];
  restore: []; remove: [row: T]; purge: [];
}>();
const search = ref('');
const scope = computed(() => props.all.filter(row => isWithdrawn(row) === props.deleted));
const matches = computed(() => props.rows.filter(row => isWithdrawn(row) === props.deleted &&
  [row.proposedName, row.proposedCode, row.cadLocalId].some(value => value?.toLowerCase().includes(search.value.trim().toLowerCase()))));
const chosen = computed(() => scope.value.filter(row => ids.value.includes(row.id)));
const container = ref<HTMLElement>();
const hiddenCount = computed(() => {
  const visible = new Set(matches.value.map(row => row.id));
  return chosen.value.filter(row => !visible.has(row.id)).length;
});
watch(search, () => { ids.value = []; });
watch(() => props.activeKey, async key => {
  if (!key.startsWith(props.kind)) return;
  if (!matches.value.some(row => props.kind + row.id === key)) search.value = '';
  await nextTick();
  const row = container.value?.querySelector<HTMLElement>('[data-current="true"]');
  row?.scrollIntoView({ block: 'nearest', inline: 'nearest' });
}, { flush: 'post' });
</script>

<template>
  <div class="candidate-list" ref="container">
    <el-input v-model="search" clearable :placeholder="kind === 'R' ? '搜索房间名称 / 编号' : '搜索信息点编号'" />
    <div class="stats">当前 {{ matches.length }} 项 · 本层待确认 {{ scope.filter(r => !r.confirmed).length }} / 已确认 {{ scope.filter(r => r.confirmed).length }}</div>
    <div v-if="editable" class="batch">
      <el-button v-if="!assigning" link type="primary" @click="ids = scope.map(r => r.id)">全选本层</el-button>
      <el-button v-if="assigning || matches.length !== scope.length" link @click="ids = matches.map(r => r.id)">全选筛选结果</el-button>
      <el-button link @click="ids = []">清空</el-button>
      <span>已选 {{ chosen.length }} 项</span>
      <span class="pending" v-if="hiddenCount">含筛选外 {{ hiddenCount }} 项</span>
      <template v-if="!assigning">
        <el-button v-if="deleted" size="small" :disabled="!chosen.length" @click="$emit('restore')">恢复</el-button>
        <template v-else>
          <el-button size="small" :disabled="!chosen.length" @click="$emit('withdraw', chosen)">批量删除</el-button>
          <el-button size="small" :disabled="!chosen.length" @click="$emit('confirm', chosen)">批量确认</el-button>
        </template>
        <el-button v-if="advanced" link type="danger" :disabled="!chosen.length" @click="$emit('purge')">永久删除所选…</el-button>
      </template>
    </div>
    <el-scrollbar max-height="clamp(180px, 31vh, 400px)">
      <div v-for="row in matches" :key="row.id" role="row" class="candidate" :data-current="activeKey === kind + row.id"
        :class="{ 'cad-row-withdrawn': deleted, active: activeKey === kind + row.id || ids.includes(row.id) }">
        <el-checkbox v-if="editable" :model-value="ids.includes(row.id)" :aria-label="'选择 ' + row.proposedCode"
          @change="(value: boolean | string | number) => ids = value ? [...ids, row.id] : ids.filter(id => id !== row.id)" />
        <button class="label" @click="$emit('locate', row)">
          <b>{{ row.proposedName || row.proposedCode || row.cadLocalId || '待编号' }}</b>
          <small v-if="kind === 'R'">{{ row.proposedCode }}</small>
          <slot :row="row" />
        </button>
        <span :class="{ pending: !row.confirmed }">{{ deleted ? '未纳入' : row.confirmed ? '已确认' : '待确认' }}</span>
        <div class="commands" v-if="!assigning && activeKey === kind + row.id">
          <el-button link @click="$emit('locate', row)">定位</el-button>
          <template v-if="editable">
            <el-button link @click="$emit('edit', row)">编辑</el-button>
            <el-button v-if="!deleted" link type="primary" @click="$emit('confirm', [row])">确认</el-button>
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
.stats { color: #617184; font-size: 12px; margin-top: 6px; }
.batch { margin: 6px 0; color: #52657e; }
.candidate { padding: 5px 7px; border-radius: 6px; color: #128056; }
.candidate:hover, .active { background: var(--el-color-primary-light-9); }
.label { display: flex; align-items: center; gap: 6px; flex: 1; min-width: 0; background: none; border: 0; cursor: pointer; text-align: left; color: #51627a; overflow-wrap: anywhere; padding: 5px 0; }
.label b { color: #1e354f; font-size: 14px; flex: 1; }
.active b { color: var(--el-color-primary); }
.pending { color: #a05e00; }
.commands { width: 100%; padding-left: 20px; }
.el-button + .el-button { margin-left: 0; }
</style>
