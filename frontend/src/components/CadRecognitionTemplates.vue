<script setup lang="ts">
import { computed, ref, watch } from 'vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import http from '../api/http';
import { readApiErrorMessage } from '../utils/apiError';
import type { CadLegend, CadTemplate, CadUnknownGroup } from '../types/cadRecognition';

const props = defineProps<{
  buildingId?: number; canOperate: boolean; legends: CadLegend[]; unknown: CadUnknownGroup[];
  selection?: Partial<CadTemplate>; selectionRevision: number; buildings: { id: number; name: string }[];
}>();
const emit = defineEmits<{ locate: [sheetKey: string, key: string]; reprocess: [member: CadUnknownGroup['members'][number]] }>();
const categories: Record<string, string> = {
  INFORMATION_POINT: '信息点', CAMERA: '摄像头', ACCESS_DEVICE: '门禁设备', ACCESS_POINT: '无线接入设备',
  CABINET: '机柜', WALL_CABINET: '壁挂机柜', WEAK_CURRENT_BOX: '弱电箱', SWITCH: '交换机', PATCH_PANEL: '配线架',
  DTU: 'DTU', UPS: 'UPS', JUNCTION: '管线连接点', RISER: '竖井',
};
const serviceTypes = ['DATA', 'VOICE', 'ACCESS_CONTROL', 'SURVEILLANCE', 'AP', 'PRINTER', 'OTHER'];
const templates = ref<CadTemplate[]>([]);
const historyBuilding = ref<number>();
const dialog = ref(false);
const saving = ref(false);
const error = ref('');
const form = ref<CadTemplate>();
const blockAliases = ref('');
const layerAliases = ref('');
const listingBuilding = computed(() => historyBuilding.value ?? props.buildingId);
let generation = 0;

async function load() {
  const sequence = ++generation;
  try {
    const response = await http.get<CadTemplate[]>('/cad/symbol-templates', { params: { buildingId: listingBuilding.value } });
    if (generation === sequence) {
      templates.value = response.data;
      error.value = '';
    }
  } catch (cause) {
    if (generation === sequence) error.value = readApiErrorMessage(cause, '模板加载失败');
  }
}

function edit(source: Partial<CadTemplate> = {}, label = '', sourceKind = 'MANUAL') {
  form.value = {
    buildingId: props.buildingId ?? null, templateName: label, category: 'INFORMATION_POINT', serviceType: 'DATA',
    portCount: 1, geometry: [], blockAliases: [], layerAliases: [],
    allowRotation: true, allowScale: true, allowMirror: false, sourceKind, ...source,
  };
  blockAliases.value = form.value.blockAliases.join('，');
  layerAliases.value = form.value.layerAliases.join('，');
  dialog.value = true;
}

function learnLegend(legend: CadLegend) {
  edit({
    category: legend.category, serviceType: legend.serviceType, portCount: legend.portCount,
    blockAliases: legend.blockAliases ?? [], layerAliases: legend.layerAliases ?? [], geometry: legend.geometry ?? []
  }, legend.label, 'LEGEND');
}

function learnUnknown(group: CadUnknownGroup) {
  edit({ geometry: group.geometry, blockAliases: group.blockAliases, layerAliases: group.layerAliases }, '', 'SELECTION');
}

function copy(template: CadTemplate) {
  edit({ ...template, templateId: undefined, version: undefined, buildingId: props.buildingId ?? null,
    sourceKind: 'HISTORICAL' });
}

async function save() {
  if (!form.value) return;
  saving.value = true;
  try {
    const aliases = (value: string) => value.split(/[,，\n]/).map(item => item.trim()).filter(Boolean);
    const body = { ...form.value, blockAliases: aliases(blockAliases.value), layerAliases: aliases(layerAliases.value) };
    if (form.value.templateId) await http.put(`/cad/symbol-templates/${form.value.templateId}`, body);
    else await http.post('/cad/symbol-templates', body);
    dialog.value = false;
    await load();
    ElMessage.success('模板已保存，可重新识别图纸或对未知符号分组发起局部识别');
  } catch (cause) { ElMessage.error(readApiErrorMessage(cause, '符号模板保存失败')); }
  finally { saving.value = false; }
}

async function remove(template: CadTemplate) {
  try {
    await ElMessageBox.confirm(`停用模板「${template.templateName}」？`, '停用符号模板', { type: 'warning' });
    await http.delete(`/cad/symbol-templates/${template.templateId}`, { params: { version: template.version } });
    await load();
  } catch (cause) { if (cause !== 'cancel' && cause !== 'close') ElMessage.error(readApiErrorMessage(cause, '模板停用失败')); }
}

watch(listingBuilding, () => void load(), { immediate: true });
watch(() => props.selectionRevision, () => { if (props.selection && props.canOperate) edit(props.selection, '', 'SELECTION'); }, { immediate: true });
</script>

<template>
  <el-card shadow="never">
    <div class="cad-options-row">
      <el-select v-model="historyBuilding" clearable filterable placeholder="查看其他楼栋的模板" style="width: 240px">
        <el-option v-for="building in buildings" :key="building.id" :label="building.name" :value="building.id" />
      </el-select>
      <el-button v-if="canOperate" type="primary" @click="edit()">新建符号模板</el-button>
    </div>
    <el-alert v-if="error" :title="error" type="error" :closable="false" />
    <el-table :data="templates" empty-text="所选范围还没有自定义模板">
      <el-table-column prop="templateName" label="模板" min-width="120" show-overflow-tooltip />
      <el-table-column label="类别" min-width="110"><template #default="{ row }">{{ categories[row.category] }}</template></el-table-column>
      <el-table-column label="范围" align="center" width="115"><template #default="{ row }">{{ row.buildingId ? '楼栋' : '全局' }} · V{{ row.version }}</template></el-table-column>
      <el-table-column prop="portCount" label="端口数" align="center" width="84" />
      <el-table-column v-if="canOperate" label="操作" align="center" width="190">
        <template #default="{ row }">
          <el-button link @click="edit(row)">编辑</el-button><el-button link @click="copy(row)">复制到当前范围</el-button>
          <el-button link type="danger" @click="remove(row)">停用</el-button>
        </template>
      </el-table-column>
    </el-table>
  </el-card>

  <el-card v-if="legends.length || unknown.length" shadow="never">
    <el-tabs>
      <el-tab-pane :label="`图例候选（${legends.length}）`">
        <el-table :data="legends" max-height="370">
          <el-table-column label="图例说明" prop="label" min-width="160" show-overflow-tooltip />
          <el-table-column label="类别" min-width="115"><template #default="{ row }">{{ categories[row.category] }}</template></el-table-column>
          <el-table-column label="操作" align="center" width="180"><template #default="{ row }">
            <el-button link @click="emit('locate', row.sheetKey, row.key)">定位</el-button>
            <el-button v-if="canOperate" link type="primary" @click="learnLegend(row)">确认并创建模板</el-button>
          </template></el-table-column>
        </el-table>
      </el-tab-pane>
      <el-tab-pane :label="`未知符号（${unknown.length} 组）`">
        <el-table :data="unknown" max-height="370">
          <el-table-column prop="key" label="分组" min-width="175" show-overflow-tooltip />
          <el-table-column prop="count" label="实例数" align="center" width="90" />
          <el-table-column label="图块" min-width="160" show-overflow-tooltip><template #default="{ row }">{{ row.blockAliases.join('、') || '散线图形' }}</template></el-table-column>
          <el-table-column label="操作" align="center" width="270"><template #default="{ row }">
            <el-button v-if="row.members[0]" link @click="emit('locate', row.members[0].sheetKey, row.members[0].key)">查看实例</el-button>
            <el-button v-if="canOperate" link type="primary" @click="learnUnknown(row)">学习为模板</el-button>
            <el-button v-if="canOperate && row.members[0]" link @click="emit('reprocess', row.members[0])">重新匹配本图</el-button>
          </template></el-table-column>
        </el-table>
      </el-tab-pane>
    </el-tabs>
  </el-card>

  <el-dialog v-model="dialog" title="符号模板" width="630px">
    <el-form v-if="form" label-width="110px">
      <el-form-item label="模板名称"><el-input v-model="form.templateName" maxlength="128" /></el-form-item>
      <el-form-item label="作用范围">
        <el-select v-model="form.buildingId" :disabled="!!form.templateId" :value-on-clear="null">
          <el-option label="全局" :value="null as unknown as string" />
          <el-option v-for="building in buildings" :key="building.id" :label="building.name" :value="building.id" />
        </el-select>
      </el-form-item>
      <el-form-item label="类别" min-width="115"><el-select v-model="form.category"><el-option v-for="(label, value) in categories" :key="value" :label="label" :value="value" /></el-select></el-form-item>
      <el-form-item v-if="form.category === 'INFORMATION_POINT'" label="信息点用途"><el-select v-model="form.serviceType"><el-option v-for="value in serviceTypes" :key="value" :label="value" :value="value" /></el-select></el-form-item>
      <el-form-item v-if="form.category === 'INFORMATION_POINT'" label="明确端口数"><el-input-number v-model="form.portCount" :min="1" :max="16" :precision="0" /></el-form-item>
      <el-form-item label="块名别名"><el-input v-model="blockAliases" placeholder="多个别名用逗号分隔" /></el-form-item>
      <el-form-item label="图层别名"><el-input v-model="layerAliases" placeholder="留空时允许匹配各图层" /></el-form-item>
      <el-form-item label="样本几何">{{ form.geometry.length ? `${form.geometry.length} 条实际图形路径` : '按块名匹配' }}</el-form-item>
      <el-form-item label="匹配变换"><el-checkbox v-model="form.allowRotation">旋转</el-checkbox><el-checkbox v-model="form.allowScale">缩放</el-checkbox><el-checkbox v-model="form.allowMirror">镜像</el-checkbox></el-form-item>
    </el-form>
    <template #footer><el-button @click="dialog = false">取消</el-button><el-button type="primary" :loading="saving" :disabled="!form?.templateName.trim()" @click="save">保存模板</el-button></template>
  </el-dialog>
</template>

<style scoped>
.cad-options-row { display: flex; gap: 12px; align-items: center; margin-bottom: 12px; }
.el-card + .el-card { margin-top: 12px; }
</style>
