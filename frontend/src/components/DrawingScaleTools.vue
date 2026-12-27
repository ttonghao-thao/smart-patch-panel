<script setup lang="ts">
import { computed, ref } from 'vue';
import { ElMessage } from 'element-plus';
import CadDrawingViewer from './CadDrawingViewer.vue';
import { distanceMeters, type Calibration, type DrawingScale } from '../utils/drawingScale';
import type { CadPosition } from '../types/cadRecognition';
import { readApiErrorMessage } from '../utils/apiError';

const props = defineProps<{
  scale: DrawingScale; url: string; title: string; editable: boolean; dirty?: boolean;
  save: (input: Calibration) => Promise<void>;
}>();
const units: Record<string, string> = { MILLIMETER: '毫米', CENTIMETER: '厘米', METER: '米', INCH: '英寸', FOOT: '英尺' };
const open = ref(false);
const busy = ref(false);
const measuring = ref(false);
const method = ref<Calibration['method']>('TWO_POINT');
const unit = ref('');
const length = ref<number>();
const multiplier = ref(1);
const points = ref<CadPosition[]>([]);
const imageSize = ref<number[]>([]);
const available = computed(() => !!props.scale.widthMeters && !!props.scale.heightMeters);
const status = computed(() => {
  const scale = props.scale;
  if (!available.value) return '未校准';
  if (scale.method === 'TWO_POINT') return '已人工校准';
  return (scale.method === 'UNIT' ? '已指定单位' : '图纸声明') + ' · ' + units[scale.unit];
});
const measured = computed(() => distanceMeters(props.scale, points.value));
const prompt = computed(() => points.value.length === 0 ? '点击图纸选择起点' :
  points.value.length === 1 ? '点击图纸选择终点' : measuring.value ? '直线距离' : '填写两点间的实际长度');
const knownMeters = computed(() => (length.value || 0) * multiplier.value);
function begin(measure: boolean) {
  measuring.value = measure;
  method.value = 'TWO_POINT';
  unit.value = units[props.scale.unit] ? props.scale.unit : '';
  points.value = [];
  length.value = undefined;
  imageSize.value = [];
  multiplier.value = 1;
  open.value = true;
}
function pick(x: number, y: number) {
  const a = points.value[0];
  if (points.value.length === 2) return;
  if (a && Math.hypot(x - a[0], y - a[1]) < 1e-8) return ElMessage.warning('请选择不同的两点');
  points.value.push([x, y]);
}
async function submit() {
  if (busy.value || !props.editable || props.dirty || measuring.value) return;
  const input: Calibration = { method: method.value };
  if (method.value === 'TWO_POINT') {
    const [a, b] = points.value;
    if (!a || !b || !(knownMeters.value > 0)) return;
    Object.assign(input, { x1: a[0], y1: a[1], x2: b[0], y2: b[1], knownMeters: knownMeters.value });
    if (props.scale.raster) [input.imageWidth, input.imageHeight] = imageSize.value;
  } else if (method.value === 'UNIT') input.unit = unit.value;
  busy.value = true;
  try {
    await props.save(input);
    open.value = false;
    ElMessage.success('图纸比例已保存');
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, '保存比例失败，请刷新图纸后重试'));
  } finally { busy.value = false; }
}
</script>
<template>
  <div class="scale-tools">
    <el-tag :type="!available ? 'warning' : scale.method === 'AUTO' ? 'info' : 'success'">{{ status }}</el-tag>
    <el-button v-if="editable" :disabled="dirty" :title="dirty ? '请先保存草稿' : ''" @click="begin(false)">校准比例</el-button>
    <el-button :disabled="!available" @click="begin(true)">测量距离</el-button>
    <span v-if="dirty && editable">先保存草稿再校准</span>
  </div>
  <el-dialog v-model="open" append-to-body destroy-on-close :close-on-click-modal="false" :show-close="!busy"
    :close-on-press-escape="!busy" :title="measuring ? '测量距离' : '校准图纸比例'" width="min(1000px, 94vw)" top="4vh">
    <div class="scale-summary">
      <strong>{{ title }}</strong><span>{{ scale.raster ? '图片底图' : '原始单位 · ' + (units[scale.originalUnit] || '未知') }}</span>
      <span>{{ status }}</span>
      <span v-if="scale.calibration.knownMeters">参考长度 {{ scale.calibration.knownMeters }} 米</span>
    </div>
    <el-radio-group v-if="!measuring" v-model="method" class="scale-method">
      <el-radio-button value="TWO_POINT">图上两点校准</el-radio-button>
      <el-radio-button v-if="scale.canUseUnits" value="UNIT">指定绘图单位</el-radio-button>
      <el-radio-button v-if="scale.method !== 'AUTO'" value="AUTO">{{ scale.raster ? '清除校准' : '恢复自动识别' }}</el-radio-button>
    </el-radio-group>
    <template v-if="method === 'TWO_POINT'">
      <div class="scale-summary">
        <strong>{{ prompt }}</strong>
        <strong v-if="measured != null && measuring" class="measurement">{{ Number(measured.toPrecision(6)) }} 米</strong>
        <el-button v-if="points.length" link type="primary" @click="points = []">重新选点</el-button>
        <span>{{ measuring ? '按当前比例估算，供规划参考' : '建议选取标有尺寸的长直线，可滚轮放大' }}</span>
      </div>
      <CadDrawingViewer class="scale-canvas" :url="url" picking :reference="points" :width-meters="measuring ? scale.widthMeters : undefined"
        @pick="pick" @dimensions="(w, h) => imageSize = [w, h]" />
      <div v-if="!measuring" class="scale-summary">
        <label>实际长度</label>
        <el-input-number v-model="length" aria-label="实际长度" :controls="false" :min="0" placeholder="输入已知长度" />
        <el-select v-model="multiplier" aria-label="长度单位" style="width: 105px">
          <el-option label="米" :value="1" /><el-option label="厘米" :value=".01" /><el-option label="毫米" :value=".001" />
        </el-select>
      </div>
    </template>
    <div v-else-if="method === 'UNIT'" class="scale-summary">
      <span>一个绘图单位代表一</span>
      <el-select v-model="unit" placeholder="选择单位" style="width:150px">
        <el-option v-for="(label, code) in units" :key="code" :label="label" :value="code" />
      </el-select>
      <span>请核对模型单位，无需输入打印比例。</span>
    </div>
    <p v-else>将移除当前人工设置。无法自动换算时，比例尺和测距将停用。</p>
    <template #footer>
      <el-button :disabled="busy" @click="open = false">{{ measuring ? '关闭' : '取消' }}</el-button>
      <el-button v-if="!measuring" type="primary" :loading="busy"
        :disabled="method === 'TWO_POINT' ? points.length !== 2 || !(knownMeters > 0) || !imageSize.length : method === 'UNIT' && !unit"
        @click="submit">保存校准</el-button>
    </template>
  </el-dialog>
</template>
<style scoped>
.scale-tools,.scale-summary { display:flex; flex-wrap:wrap; align-items:center; gap:8px; font-size:13px; }
.scale-tools :deep(.el-button + .el-button) { margin-left:0; }
.scale-summary { margin:8px 0; gap:14px; }
.scale-summary span { color:var(--el-text-color-secondary); }
.measurement { color:var(--el-color-primary); font-size:18px; }
.scale-canvas { min-height:0; }
.scale-canvas :deep(.cad-viewer__canvas) { height:clamp(220px, 47vh, 620px); cursor:crosshair; }
</style>
