<script setup lang="ts">
import { computed, ref } from 'vue';
import type { CadAsset, CadDecision } from '../types/cadRecognition';

const props = defineProps<{
  rows: CadAsset[]; editable: boolean; selectedKey: string; decisions: Record<string, CadDecision>;
  floors: { id: number; proposedName: string; rooms: { id: number; proposedName: string; proposedRoomType: string }[] }[];
  defaultFloorId?: number;
}>();
const emit = defineEmits<{ locate: [key: string]; save: [decision: CadDecision] }>();
const kindLabels: Record<string, string> = { CABINET: '机柜', DEVICE: '设备', ROUTE: '管线', TOPOLOGY: '连接' };
const actions: Record<string, string> = { PENDING: '待决定', SKIP: '跳过', PLAN: '发布规划图层', MATCH: '关联台账', CREATE: '新建台账' };
const editor = ref<CadAsset>();
const form = ref<CadDecision>();
const dialog = ref(false);
const selected = computed(() => props.rows.find(row => key(row) === props.selectedKey));
const targetRooms = computed(() => props.floors.find(floor => floor.id === form.value?.floorCandidateId)?.rooms.filter(room => room.proposedRoomType === 'WIRING') || []);
const valid = computed(() => !!form.value && (form.value.action === 'SKIP' || !!form.value.floorCandidateId)
  && (form.value.action !== 'MATCH' || !!form.value.targetId)
  && (form.value.action !== 'CREATE' || (form.value.kind === 'CABINET' ? !!form.value.roomCandidateId && !!form.value.code && !!form.value.capacityU
    : form.value.kind === 'DEVICE' ? !!form.value.rackId && !!form.value.modelId && !!form.value.startU && !!form.value.code : true)));

function key(row: CadAsset) {
  return `${row.kind}-${row.id}`;
}

function open(row: CadAsset) {
  editor.value = row;
  form.value = {
    floorCandidateId: props.defaultFloorId,
    code: row.code, name: row.label, startU: row.uPosition, capacityU: row.capacityU,
    ...row.decision, ...props.decisions[key(row)],
    id: row.id, kind: row.kind, action: props.decisions[key(row)]?.action || row.decision?.action || 'PLAN'
  };
  dialog.value = true;
}
</script>

<template>
  <div v-if="selected" class="asset-selection">
    <strong>{{ selected.label || selected.category || kindLabels[selected.kind] }}</strong>
    <div>图元 {{ selected.handle }} · {{ selected.confidenceLevel || '待复核' }}</div>
    <div v-for="(value, field) in selected.evidence" :key="field">{{ field }} · {{ value }}</div>
  </div>
  <el-table :data="rows" max-height="480" empty-text="本图没有识别到资产或规划候选">
    <el-table-column label="类别" width="75"><template #default="{ row }">{{ kindLabels[row.kind] }}</template></el-table-column>
    <el-table-column label="候选" min-width="115"><template #default="{ row }">{{ row.label || row.category || row.handle }}</template></el-table-column>
    <el-table-column label="处理" min-width="116"><template #default="{ row }">{{ actions[decisions[key(row)]?.action || row.decision?.action || 'PENDING'] }}</template></el-table-column>
    <el-table-column label="操作" align="center" width="95"><template #default="{ row }">
      <el-button link @click="emit('locate', key(row))">定位</el-button><el-button v-if="editable" link type="primary" @click="open(row)">复核</el-button>
    </template></el-table-column>
  </el-table>
  <el-dialog v-model="dialog" title="复核资产或规划成果" width="590px">
    <el-form v-if="form && editor" label-width="115px">
      <el-form-item label="来源">{{ editor.label || editor.category || editor.handle }}</el-form-item>
      <el-form-item v-if="editor.modelLabel || editor.rackLabel" label="图纸标注">{{ editor.modelLabel }} {{ editor.rackLabel }} {{ editor.uPosition }}</el-form-item>
      <el-form-item label="处理方式"><el-select v-model="form.action">
        <el-option label="跳过" value="SKIP" /><el-option label="保存到规划图层" value="PLAN" />
        <el-option v-if="['CABINET', 'DEVICE'].includes(form.kind)" label="关联已有" value="MATCH" />
        <el-option v-if="form.kind === 'CABINET' || form.kind === 'TOPOLOGY' || form.kind === 'DEVICE' && editor.category === 'SWITCH'"
          :label="form.kind === 'TOPOLOGY' ? '创建经校验的规划链路' : '创建资产'" value="CREATE" />
      </el-select></el-form-item>
      <el-form-item v-if="form.action !== 'SKIP'" label="发布楼层"><el-select v-model="form.floorCandidateId" filterable>
        <el-option v-for="floor in floors" :key="floor.id" :value="floor.id" :label="floor.proposedName" />
      </el-select></el-form-item>
      <el-form-item v-if="form.action === 'MATCH'" label="已有台账 ID"><el-input-number v-model="form.targetId" :min="1" :controls="false" /></el-form-item>
      <template v-if="form.action === 'CREATE' && form.kind === 'CABINET'">
        <el-form-item label="配线间"><el-select v-model="form.roomCandidateId" filterable><el-option v-for="room in targetRooms" :key="room.id" :value="room.id" :label="room.proposedName" /></el-select></el-form-item>
        <el-form-item label="机柜编号"><el-input v-model="form.code" maxlength="64" /></el-form-item>
        <el-form-item label="机柜名称"><el-input v-model="form.name" maxlength="128" /></el-form-item>
        <el-form-item label="容量（U）"><el-input v-model="form.capacityU" /></el-form-item>
      </template>
      <template v-if="form.action === 'CREATE' && form.kind === 'DEVICE'">
        <el-form-item label="设备 ID"><el-input v-model="form.code" maxlength="32" /></el-form-item>
        <el-form-item label="机柜台账 ID"><el-input-number v-model="form.rackId" :min="1" :controls="false" /></el-form-item>
        <el-form-item label="设备型号 ID"><el-input-number v-model="form.modelId" :min="1" :controls="false" /></el-form-item>
        <el-form-item label="起始 U 位"><el-input v-model="form.startU" /></el-form-item>
      </template>
    </el-form>
    <template #footer>
      <el-button @click="dialog = false">取消</el-button>
      <el-button type="primary" :disabled="!valid || !editable" @click="form && emit('save', form); dialog = false">纳入复核草稿</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.asset-selection { margin-bottom: 12px; font-size: 13px; color: var(--el-text-color-regular); }
.asset-selection strong { color: var(--el-text-color-primary); }
</style>
