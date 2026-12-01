<script setup lang="ts">
import { computed, ref, watch } from 'vue';
import type { CadRun } from '../types/cadRecognition';

const props = defineProps<{ runs: CadRun[]; issues: { code: string; message: string; sheetKey?: string }[]; editable: boolean }>();
const emit = defineEmits<{
  apply: [parseToken: string, roomKeys: string[], pointKeys: string[], other: boolean];
  locate: [sheetKey: string];
}>();
const token = ref('');
const active = computed(() => props.runs.find(run => run.parseToken === token.value));
const report = computed(() => active.value?.report);
const roomKeys = ref<string[]>([]);
const pointKeys = ref<string[]>([]);
const other = ref(false);
const totals: Record<string, string> = {
  rooms: '房间', points: '逻辑信息点', assets: '资产候选', symbols: '物理符号', routes: '规划管线', topologyCandidates: '连接候选'
};
const states: Record<string, string> = {
  MATCHED: '已有图纸', ADDED: '新增', REMOVED: '本次未检出', MODIFIED: '有变化', CONFLICT: '冲突', UNCHANGED: '不变'
};
watch(() => props.runs, runs => {
  if (!runs.some(run => run.parseToken === token.value)) token.value = runs[0]?.parseToken ?? '';
}, { immediate: true });
watch(token, () => { roomKeys.value = []; pointKeys.value = []; other.value = false; });
</script>

<template>
  <el-card shadow="never">
    <el-empty v-if="!runs.length" description="打开一个 V2 识别任务查看报告" />
    <template v-else>
      <el-select v-model="token" placeholder="识别批次" style="width: min(100%, 455px)">
        <el-option v-for="run in runs" :key="run.parseToken" :value="run.parseToken"
          :label="`${run.local ? '局部' : '整图'} · ${run.status} · ${run.parseToken}`" />
      </el-select>
      <el-descriptions v-if="report?.performance" border :column="3" class="metrics">
        <el-descriptions-item label="引擎">{{ report.engineVersion }} · {{ report.sourceFormat }}</el-descriptions-item>
        <el-descriptions-item label="耗时">{{ (report.performance.elapsedMs / 1000).toFixed(2) }} 秒</el-descriptions-item>
        <el-descriptions-item label="峰值内存">{{ report.performance.peakMemoryMb }} MiB</el-descriptions-item>
        <el-descriptions-item label="展开图元">{{ report.performance.expandedEntityCount }}</el-descriptions-item>
        <el-descriptions-item label="图元解析覆盖率">{{ ((report.qualityReport?.entityCoverage || 0) * 100).toFixed(2) }}%</el-descriptions-item>
        <el-descriptions-item label="候选置信等级">
          <span v-for="(value, label) in report.qualityReport?.confidenceLevels" :key="label" class="metric-item">{{ label }} {{ value }}</span>
        </el-descriptions-item>
        <el-descriptions-item v-for="(value, key) in report.qualityReport?.totals" :key="key" :label="totals[key] || key">{{ value }}</el-descriptions-item>
      </el-descriptions>
      <el-collapse v-if="report?.qualityReport?.stageElapsedMs" class="metrics">
        <el-collapse-item title="分阶段耗时">
          <div v-for="(ms, stage) in report.qualityReport.stageElapsedMs" :key="stage">{{ stage }} · {{ ms }} ms</div>
        </el-collapse-item>
      </el-collapse>
      <section v-if="report?.candidateDiff" class="metrics">
        <p>已识别对象的复核保留。选择需要新增到当前草稿的候选。</p>
        <el-select v-model="roomKeys" multiple filterable collapse-tags placeholder="新增房间" style="width: 230px">
          <el-option v-for="row in report.candidateDiff.rooms.additions" :key="row.key" :label="row.label || row.key" :value="row.key" />
        </el-select>
        <el-select v-model="pointKeys" multiple filterable collapse-tags placeholder="新增信息点" style="width: 230px">
          <el-option v-for="row in report.candidateDiff.points.additions" :key="row.key" :label="row.label || row.key" :value="row.key" />
        </el-select>
        <el-checkbox v-model="other">纳入新增资产、管线及连接候选</el-checkbox>
        <el-button v-if="editable" :disabled="!roomKeys.length && !pointKeys.length && !other" type="primary"
          @click="emit('apply', token, roomKeys, pointKeys, other)">纳入复核</el-button>
      </section>
      <el-collapse v-if="report?.reparseDiff" class="metrics">
        <el-collapse-item v-for="sheet in report.reparseDiff.sheets" :key="sheet.sheetKey" :title="`${sheet.sheetKey} · ${states[sheet.state]}`">
          <el-button v-if="sheet.state === 'MATCHED'" link @click="emit('locate', sheet.sheetKey)">定位当前图纸</el-button>
          <div v-for="kind in (['rooms', 'points'] as const)" :key="kind">
            <template v-if="sheet[kind]">
              <strong>{{ totals[kind] }}</strong>
              <span v-for="(count, state) in sheet[kind]?.counts" :key="state" class="metric-item">{{ states[state] }} {{ count }}</span>
              <el-table v-if="sheet[kind]?.changes.length" :data="sheet[kind]?.changes" max-height="260">
                <el-table-column label="差异" width="115"><template #default="{ row }">{{ states[row.state] }}</template></el-table-column>
                <el-table-column label="候选"><template #default="{ row }">{{ row.label || row.key }}</template></el-table-column>
                <el-table-column label="复核编号"><template #default="{ row }">{{ row.candidateIds.join('、') }}</template></el-table-column>
              </el-table>
            </template>
          </div>
        </el-collapse-item>
      </el-collapse>
      <el-table :data="issues" max-height="450" empty-text="当前成果没有识别问题记录" class="metrics">
        <el-table-column prop="code" label="类型" width="225" />
        <el-table-column prop="message" label="诊断" min-width="260" />
        <el-table-column label="位置" width="90"><template #default="{ row }"><el-button v-if="row.sheetKey" link @click="emit('locate', row.sheetKey)">定位</el-button></template></el-table-column>
      </el-table>
    </template>
  </el-card>
</template>

<style scoped>
.metrics { margin-top: 14px; }
.metric-item { margin-right: 8px; white-space: nowrap; }
</style>
