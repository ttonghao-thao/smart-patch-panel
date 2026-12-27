<script setup lang="ts">
import { computed, ref, watch } from 'vue';
import type { CadAssistanceItem, CadAssistanceResult } from '../types/cadRecognition';
import { groupSize, type ReasonGroup } from '../utils/cadReview';

const open = defineModel<boolean>({ default: false });
const props = defineProps<{ result?: CadAssistanceResult; groups: ReasonGroup[]; editable: boolean; busy: boolean }>();
const emit = defineEmits<{ apply: [save: boolean]; locate: [item: CadAssistanceItem]; select: [group: ReasonGroup] }>();
const acknowledged = ref(false);
const tab = ref('changes');
const reasonFilter = ref('');
const confirming = computed(() => props.result?.operation.startsWith('CONFIRM') ?? false);
const suggested = computed(() => props.result?.suggested ?? 0);
const heldBack = computed(() => (props.result?.skipped ?? []).filter(item =>
  !reasonFilter.value || (item.code || item.reason) === reasonFilter.value));
watch(() => props.result, () => { acknowledged.value = false; tab.value = 'changes'; reasonFilter.value = ''; });
</script>

<template>
  <el-dialog v-model="open" title="复核辅助处理清单" width="880px" :modal="false" modal-penetrable draggable>
    <slot v-if="$slots.mapping" name="mapping" />
    <template v-else-if="result">
      <p>可处理 {{ result.changes.length }} 项<template v-if="suggested">，其中 {{ suggested }} 项为「建议确认」，请抽查</template>；需人工处理 {{ result.skipped.length }} 项；未变更 {{ result.unchanged }} 项。</p>
      <el-tabs v-model="tab">
        <el-tab-pane :label="`可处理（${result.changes.length}）`" name="changes">
          <el-table :data="result.changes" max-height="330">
            <el-table-column label="候选" min-width="220"><template #default="{ row }">
              <el-tag v-if="row.tier === 'SUGGESTED'" type="warning" size="small">建议确认</el-tag> {{ row.label }}
            </template></el-table-column>
            <el-table-column prop="reason" label="拟执行操作" min-width="320" />
            <el-table-column label="图纸" width="76"><template #default="{ row }">
              <el-button v-if="row.kind !== 'FLOOR'" link type="primary" @click="emit('locate', row)">定位</el-button>
            </template></el-table-column>
          </el-table>
          <p class="muted">清单可拖到一旁。点击“定位”在图上选中该候选，全部可处理项已同时高亮。</p>
        </el-tab-pane>
        <el-tab-pane :label="`需人工处理（${result.skipped.length}）`" name="skipped">
          <el-table :data="groups" max-height="150" class="reason-groups">
            <el-table-column prop="reason" label="原因" min-width="300" />
            <el-table-column label="数量" width="80"><template #default="{ row }">{{ groupSize(row) }}</template></el-table-column>
            <el-table-column v-if="editable" label="批量处理" width="130"><template #default="{ row }">
              <el-button v-if="row.rooms.length + row.points.length" link type="primary" @click.stop="emit('select', row)">选中这些候选</el-button>
            </template></el-table-column>
          </el-table>
          <el-select v-model="reasonFilter" clearable placeholder="显示全部原因的候选" class="reason-filter">
            <el-option v-for="group in groups" :key="group.code" :value="group.code" :label="`${group.reason}（${groupSize(group)}）`" />
          </el-select>
          <el-table :data="heldBack" max-height="190">
            <el-table-column label="候选" min-width="220"><template #default="{ row }">{{ row.label }}</template></el-table-column>
            <el-table-column prop="reason" label="原因" min-width="300" />
            <el-table-column label="图纸" width="76"><template #default="{ row }">
              <el-button v-if="row.kind !== 'FLOOR'" link type="primary" @click="emit('locate', row)">定位</el-button>
            </template></el-table-column>
          </el-table>
          <p class="muted">“选中这些候选”只选中当前楼层表格中可处理的候选；楼层条目和其他楼层的候选请切换后处理。</p>
        </el-tab-pane>
      </el-tabs>
      <el-checkbox v-if="confirming" v-model="acknowledged">{{ suggested
        ? '我已对照图纸抽查「建议确认」候选，并核对其余可处理项的位置、房间及编号'
        : '我已对照图纸核对本次可处理项的位置、房间及编号' }}</el-checkbox>
      <p class="muted">符合程序条件不代表系统已经验证现场位置，发布前仍以发布校验为准。</p>
    </template>
    <template #footer>
      <el-button @click="open = false">取消</el-button>
      <slot v-if="$slots.mapping" name="mappingActions" />
      <template v-else>
        <el-button :disabled="!editable || !result?.changes.length || (['CONFIRM_FLOOR', 'CONFIRM_SPACE'].includes(result.operation) && !acknowledged)" @click="emit('apply', false)">仅应用到草稿</el-button>
        <el-button type="primary" :loading="busy" :disabled="!editable || !result?.changes.length || (confirming && !acknowledged)" @click="emit('apply', true)">{{ result?.operation === 'ASSIGN_ROOM' ? '确认分配并保存复核' : '应用并保存复核' }}</el-button>
      </template>
    </template>
  </el-dialog>
</template>

<style scoped>
.reason-groups { margin-bottom: 10px; cursor: pointer; }
.reason-filter { width: 100%; margin-bottom: 10px; }
.muted { color: var(--el-text-color-secondary); font-size: 12px; }
</style>
