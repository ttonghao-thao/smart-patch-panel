<script setup lang="ts">
import { cadDiagnosis } from '../utils/cadDiagnosis';
import { computed, ref, watch } from 'vue';
import type { CadDiffChoice, CadPosition, CadRun } from '../types/cadRecognition';

const props = defineProps<{ sheets: { sheetKey: string; sheetTitle: string; floorLabel: string; previewIssue?: string }[]; runs: CadRun[]; issues: { code: string; message: string; sheetKey?: string }[]; editable: boolean }>();
const emit = defineEmits<{
  apply: [parseToken: string, roomKeys: string[], pointKeys: string[], other: boolean];
  adopt: [parseToken: string, choices: CadDiffChoice[]];
  learn: [geometry: CadPosition[][]];
  locate: [sheetKey: string];
}>();
const issueGroups = computed(() => {
  const groups = new Map<string, typeof props.issues>();
  for (const issue of props.issues) {
    const sheet = props.sheets.find(s => s.sheetKey === issue.sheetKey);
    const name = sheet ? [sheet.floorLabel, sheet.sheetTitle].join(' / ') : issue.sheetKey || '任务';
    const rows = groups.get(name) || [];
    rows.push(issue);
    groups.set(name, rows);
  }
  return Array.from(groups, ([name, rows]) => ({ name, rows }));
});
const token = ref('');
const active = computed(() => props.runs.find(run => run.parseToken === token.value));
const report = computed(() => active.value?.report);
const roomKeys = ref<string[]>([]);
const pointKeys = ref<string[]>([]);
const other = ref(false);
const choices = ref<CadDiffChoice[]>([]);
const pages = ref<Record<string, number>>({});
const pageSize = 25;
const maxChoices = 500;
const family = { rooms: 'ROOM', points: 'POINT' } as const;
const actions = { ADDED: 'ADD', MODIFIED: 'UPDATE', REMOVED: 'REMOVE', CONFLICT: 'KEEP' } as const;
const actionLabels = { ADD: '纳入', UPDATE: '更新', REMOVE: '标记跳过', KEEP: '保留复核' };
const adoptable = computed(() => props.editable && props.runs.find(run => run.status === 'SUCCEEDED')?.parseToken === token.value);
function sameChoice(a: CadDiffChoice, b: CadDiffChoice) { return a.sheetKey === b.sheetKey && a.kind === b.kind && a.key === b.key; }
function made(choice: CadDiffChoice) { return report.value?.adoptions?.some(item => sameChoice(item, choice)) ?? false; }
function chosen(choice: CadDiffChoice) { return choices.value.some(item => sameChoice(item, choice)); }
function toggle(choice: CadDiffChoice) {
  choices.value = chosen(choice) ? choices.value.filter(item => !sameChoice(item, choice)) : [...choices.value, choice];
}
function candidateChoice(sheetKey: string, kind: keyof typeof family, row: { key: string; state: keyof typeof actions }): CadDiffChoice {
  return { sheetKey, key: row.key, kind: family[kind], decision: actions[row.state] };
}
function visibleChanges<T>(changes: T[], page: number | undefined) {
  const start = ((page ?? 1) - 1) * pageSize;
  return changes.slice(start, start + pageSize);
}
function sheetChoice(key: string): CadDiffChoice { return { sheetKey: key, key, kind: 'SHEET', decision: 'ADD' }; }
const totals: Record<string, string> = {
  rooms: '房间', points: '逻辑信息点', assets: '资产候选', symbols: '物理符号', routes: '规划管线', topologyCandidates: '连接候选'
};
const states: Record<string, string> = {
  MATCHED: '已有图纸', ADDED: '新增', REMOVED: '本次未检出', MODIFIED: '有变化', CONFLICT: '冲突', UNCHANGED: '不变'
};
watch(() => props.runs, runs => {
  if (!runs.some(run => run.parseToken === token.value)) token.value = runs[0]?.parseToken ?? '';
}, { immediate: true });
watch(token, () => { roomKeys.value = []; pointKeys.value = []; other.value = false; choices.value = []; pages.value = {}; });
watch(() => report.value?.adoptions, () => { choices.value = choices.value.filter(choice => !made(choice)); });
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
        <el-descriptions-item v-if="report.performance.reusedSheets !== undefined" label="分层复用">
          {{ report.performance.indexReused ? '已复用索引' : '新建索引' }} · {{ report.performance.reusedSheets }} 个图框
        </el-descriptions-item>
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
      <div v-if="report?.selectionGeometry" class="metrics">
        <el-button v-if="editable && report.selectionGeometry.geometry?.length" @click="emit('learn', report.selectionGeometry.geometry)">用框内原始图元创建符号模板</el-button>
        <p v-if="report.selectionGeometry.message">{{ report.selectionGeometry.message }}</p>
      </div>
      <section v-if="report?.candidateDiff" class="metrics">
        <p>已识别对象的复核保留。选择需要新增到当前草稿的候选。</p>
        <el-select v-if="!report.reparseDiff" v-model="roomKeys" multiple filterable collapse-tags placeholder="新增房间" style="width: 230px">
          <el-option v-for="row in report.candidateDiff.rooms.additions" :key="row.key" :label="row.label || row.key" :value="row.key" />
        </el-select>
        <el-select v-if="!report.reparseDiff" v-model="pointKeys" multiple filterable collapse-tags placeholder="新增信息点" style="width: 230px">
          <el-option v-for="row in report.candidateDiff.points.additions" :key="row.key" :label="row.label || row.key" :value="row.key" />
        </el-select>
        <el-checkbox v-model="other">纳入新增资产、管线及连接候选</el-checkbox>
        <el-button v-if="editable" :disabled="!roomKeys.length && !pointKeys.length && !other" type="primary"
          @click="emit('apply', token, roomKeys, pointKeys, other)">纳入复核</el-button>
      </section>
      <el-collapse v-if="report?.reparseDiff" class="metrics">
        <el-collapse-item v-for="sheet in report.reparseDiff.sheets" :key="sheet.sheetKey" :title="`${sheet.sheetKey} · ${states[sheet.state]}`">
          <el-button v-if="sheet.state === 'MATCHED'" link @click="emit('locate', sheet.sheetKey)">定位当前图纸</el-button>
          <el-checkbox v-if="sheet.state === 'ADDED' && (adoptable || made(sheetChoice(sheet.sheetKey)))"
            :model-value="made(sheetChoice(sheet.sheetKey)) || chosen(sheetChoice(sheet.sheetKey))"
            :disabled="!adoptable || made(sheetChoice(sheet.sheetKey))" @change="toggle(sheetChoice(sheet.sheetKey))">纳入图纸及其候选</el-checkbox>
          <div v-for="kind in (['rooms', 'points'] as const)" :key="kind">
            <template v-if="sheet[kind]">
              <strong>{{ totals[kind] }}</strong>
              <span v-for="(count, state) in sheet[kind]?.counts" :key="state" class="metric-item">{{ states[state] }} {{ count }}</span>
              <el-table v-if="sheet[kind]?.changes.length" :data="visibleChanges(sheet[kind].changes, pages[`${kind}:${sheet.sheetKey}`])" max-height="260">
                <el-table-column label="差异" width="115"><template #default="{ row }">{{ states[row.state] }}</template></el-table-column>
                <el-table-column label="候选" min-width="160" show-overflow-tooltip><template #default="{ row }">{{ row.label || row.key }}</template></el-table-column>
                <el-table-column label="复核编号" min-width="160" show-overflow-tooltip><template #default="{ row }">{{ row.candidateIds.join('、') }}</template></el-table-column>
                <el-table-column label="选择" width="150" v-if="adoptable || report.adoptions?.length"><template #default="{ row }">
                  <el-checkbox :model-value="made(candidateChoice(sheet.sheetKey, kind, row)) || chosen(candidateChoice(sheet.sheetKey, kind, row))"
                    :disabled="!adoptable || made(candidateChoice(sheet.sheetKey, kind, row))"
                    @change="toggle(candidateChoice(sheet.sheetKey, kind, row))">{{ made(candidateChoice(sheet.sheetKey, kind, row)) ? '已处理' : actionLabels[actions[row.state as keyof typeof actions]] }}</el-checkbox>
                </template></el-table-column>
              </el-table>
              <el-pagination v-if="(sheet[kind]?.changes.length ?? 0) > pageSize"
                :current-page="pages[`${kind}:${sheet.sheetKey}`] ?? 1" :page-size="pageSize" :total="sheet[kind]?.changes.length"
                layout="prev, pager, next" small @update:current-page="pages[`${kind}:${sheet.sheetKey}`] = $event" />
            </template>
          </div>
        </el-collapse-item>
      </el-collapse>
      <el-button v-if="report?.reparseDiff && adoptable" class="metrics" type="primary" :disabled="!choices.length || choices.length > maxChoices"
        @click="emit('adopt', token, choices)">采纳选中的 {{ choices.length }} 项差异</el-button>
      <span v-if="choices.length > maxChoices" class="metric-item">每次最多提交 {{ maxChoices }} 项，请分批采纳。</span>
      <p v-for="sheet in sheets.filter(s => s.previewIssue)" :key="sheet.sheetKey">
        {{ sheet.sheetTitle || sheet.floorLabel }} · 当前底图异常 · {{ sheet.previewIssue }}
      </p>
      <p>当前候选成果 · {{ issues.length }} 条诊断 · 以下为识别时的提示，底图修复后保留原记录，更新台账前会单独校验本层</p>
      <details v-for="group in issueGroups" :key="group.name" class="metrics">
        <summary>{{ group.name }} · {{ group.rows.length }} 条</summary>
        <el-table :data="group.rows" max-height="450">
        <el-table-column type="expand"><template #default="{ row }"><pre>{{ JSON.stringify(row, null, 2) }}</pre></template></el-table-column>
        <el-table-column prop="code" label="原因码" width="180" />
        <el-table-column prop="message" label="诊断" min-width="260" />
        <el-table-column label="建议" min-width="230"><template #default="{ row }">{{ cadDiagnosis(row.code, row.message) }}</template></el-table-column>
        <el-table-column label="位置" width="90"><template #default="{ row }"><el-button v-if="row.sheetKey" link @click="emit('locate', row.sheetKey)">定位</el-button></template></el-table-column>
        </el-table>
      </details>
    </template>
  </el-card>
</template>

<style scoped>
.metrics { margin-top: 14px; }
.metric-item { margin-right: 8px; white-space: nowrap; }
</style>
