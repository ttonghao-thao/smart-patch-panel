<script setup lang="ts">
import { computed } from 'vue';
import type { CadBatchDeletePlan } from '../types/cadRecognition';
import { deletionImpact } from '../utils/cadReview';

const open = defineModel<boolean>({ default: false });
const props = defineProps<{ plan?: CadBatchDeletePlan; busy: boolean }>();
const emit = defineEmits<{ confirm: []; closed: [] }>();
const labels = { ROOM: '房间候选', POINT: '信息点候选' } as const;
const counts = computed(() => {
  const rows = props.plan?.deletable ?? [];
  const rooms = rows.filter(row => row.kind === 'ROOM').length;
  return { rooms, points: rows.length - rooms };
});
const impact = computed(() => props.plan ? deletionImpact(props.plan) : '');
</script>

<template>
  <el-dialog v-model="open" title="批量删除候选" width="620px" @closed="emit('closed')">
    <template v-if="plan">
      <p v-if="plan.deletable.length">将删除 <strong>{{ counts.rooms }}</strong> 个房间候选、<strong>{{ counts.points }}</strong> 个信息点候选。<template v-if="impact">{{ impact }}。</template></p>
      <p v-else>所选候选都不能删除，原因见下表。</p>
      <el-table v-if="plan.blocked.length" :data="plan.blocked" max-height="220" class="batch-blocked">
        <el-table-column label="保留不删" min-width="200"><template #default="{ row }">{{ labels[row.kind as keyof typeof labels] }} · {{ row.label }}</template></el-table-column>
        <el-table-column prop="reason" label="原因" min-width="280" />
      </el-table>
      <p class="muted">删除立即生效，无法撤销，不影响正式资产和原图。需要保留供以后核对的候选，请使用“不采用”。</p>
    </template>
    <template #footer>
      <el-button @click="open = false">取消</el-button>
      <el-button type="danger" :loading="busy" :disabled="!plan?.deletable.length" @click="emit('confirm')">确认删除</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.batch-blocked { margin-bottom: 12px; }
.muted { color: var(--el-text-color-secondary); font-size: 12px; }
</style>
