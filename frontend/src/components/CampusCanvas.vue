<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue';
import type { Campus, CampusPath, XY } from '../types/campus';
import { center, distance, pathD } from '../utils/campus';

const props = defineProps<{
  plan: Campus; alerts: (number | undefined)[]; labels: string[]; focus: number[]; active: number[]; routing: boolean;
  preview?: CampusPath; via: number[]; drawing: boolean; sketch: XY[];
}>();
const emit = defineEmits<{ building: [index: number]; cable: [index: number]; segment: [index: number]; point: [xy: XY] }>();
const svg = ref<SVGSVGElement>();
const background = computed(() => props.plan.geometry.background.map(pathD).join(''));
const segments = computed(() => props.plan.geometry.segments.concat(props.plan.state.additions));
const lines = computed(() => props.routing ? (props.preview ? [props.preview] : []) : props.plan.paths);
const colors = ['#45efff', '#50efab', '#bf9bff', '#ffcb6b', '#f58bc2'];
const bounds = ref([0, 0, 1000, 1000]);
const fine = ref(true), pipes = ref(true), wells = ref(true);
const paused = ref(matchMedia('(prefers-reduced-motion: reduce)').matches);
let drag: { x: number; y: number; bounds: number[] } | undefined;
let moved = false;

function fit() {
  const [x, y, x1, y1] = props.plan.geometry.bounds;
  bounds.value = [x - 60, y - 60, x1 - x + 120, y1 - y + 120];
}
function zoom(f: number, p?: XY) {
  const [x, y, w, h] = bounds.value;
  if (w * f < 8 || w * f > 5000) return;
  const [a, b] = p ?? [x + w / 2, y + h / 2];
  bounds.value = [a + (x - a) * f, b + (y - b) * f, w * f, h * f];
}
function local(event: MouseEvent): XY {
  const p = new DOMPoint(event.clientX, event.clientY).matrixTransform(svg.value!.getScreenCTM()!.inverse());
  return [p.x, p.y];
}
function down(event: PointerEvent) {
  moved = false;
  drag = { x: event.clientX, y: event.clientY, bounds: bounds.value };
  (event.target as Element).setPointerCapture(event.pointerId);
}
function move(e: PointerEvent) {
  if (!drag) return;
  const dx = e.clientX - drag.x, dy = e.clientY - drag.y;
  if (Math.hypot(dx, dy) < 4 && !moved) return;
  moved = true;
  const [x, y, w, h] = drag.bounds, scale = svg.value!.getScreenCTM()!.a;
  bounds.value = [x - dx / scale, y - dy / scale, w, h];
}
function click(event: MouseEvent) {
  if (moved) return;
  if (props.drawing) return emit('point', local(event));
  const target = (event.target as Element).closest<SVGElement>('[data-building],[data-segment],[data-cable]')?.dataset;
  if (target?.building) emit('building', +target.building);
  if (target?.segment) emit('segment', +target.segment);
  if (target?.cable) emit('cable', +target.cable);
}
function toggle() {
  if (paused.value) svg.value?.pauseAnimations();
  else svg.value?.unpauseAnimations();
}
watch(paused, toggle);
watch(() => props.plan.id, fit, { immediate: true });
onMounted(toggle);
</script>

<template>
  <div class="campus-canvas">
    <svg ref="svg" :viewBox="bounds.join(' ')" :class="{ drawing }" @pointerdown="down" @pointermove="move"
      @pointerup="drag = undefined" @pointercancel="drag = undefined" @click="click"
      @wheel.prevent="zoom($event.deltaY > 0 ? 1.14 : 1 / 1.14, local($event))">
      <path v-if="fine" :d="background" stroke="#426783" stroke-width=".65" fill="none" />
      <g v-for="(b, i) in plan.state.buildings" :key="i" :data-building="i" :class="{ focused: focus.includes(i) }">
        <polygon :points="b.shape.points.join(' ')" :fill="b.buildingId ? '#075783aa' : '#40597580'"
          :stroke="b.buildingId ? '#50c5f7' : '#91aac1'" :stroke-dasharray="b.buildingId ? '' : '6 4'" stroke-width="1.5" />
      </g>
      <g v-if="pipes || routing">
        <path v-for="(s, i) in segments" :key="i" :d="pathD([s.a, s.b])" :stroke="s.handle === 'MANUAL' ? '#ffbd70' : '#729cb1'" stroke-width="1.6" />
      </g>
      <g v-if="wells" pointer-events="none">
        <circle v-for="([x,y], i) in plan.geometry.wells" :key="i" :cx="x" :cy="y" r="2.6" stroke="#99e8fc" fill="#102738" />
      </g>
      <g v-for="(line, i) in lines" v-show="line.points.length > 0" :key="i + ':' + line.segments.join(',')" :data-cable="i"
        :opacity="routing || active.includes(i) ? 1 : .14" :stroke="colors[i % colors.length]" fill="none" stroke-linejoin="round">
        <title>{{ routing ? '候选光缆' : plan.state.cables[i].code }} · 12 芯</title>
        <path :d="pathD(line.points)" stroke-width="10" stroke-opacity=".18" />
        <path :d="pathD(line.points)" stroke-width="3" />
        <path v-for="(join,n) in line.joins" :key="n" :d="pathD(join)" stroke="#ffae50" stroke-width="4" stroke-dasharray="2 1" />
        <circle v-if="line.points.length && (routing || active.includes(i))" r="4.2" fill="#fff" stroke-width="1.6">
          <animateMotion :path="pathD(line.points)" :dur="Math.max(2, distance(line.points) / 100) + 's'" repeatCount="indefinite" />
        </circle>
        <g v-if="line.points.length && (routing || active.includes(i))" :transform="'translate(' + line.points[Math.floor(line.points.length / 2)] + ')'" pointer-events="none">
          <rect x="-26" y="-29" width="52" height="21" rx="5" fill="#0b2438" />
          <text y="-14" stroke="none">12 芯</text>
        </g>
      </g>
      <g v-for="(b, i) in plan.state.buildings" :key="'l'+i" :data-building="i"
        :transform="'translate(' + center(b.shape.points) + ')'">
        <title>{{ labels[i] }}</title>
        <rect x="-49" y="-13" width="98" height="26" rx="5" fill="#0a1f34" :stroke="focus.includes(i) ? '#ffdb79' : '#4084a5'" />
        <text y="4">{{ labels[i].length > 7 ? labels[i].slice(0, 6) + '…' : labels[i] }}</text>
        <g v-if="alerts[i]" transform="translate(47 -13)">
          <circle r="11" fill="#df3d57" stroke="#ffd6ce" />
          <text y="4">{{ alerts[i]! > 99 ? '99+' : alerts[i] }}</text>
        </g>
      </g>
      <g v-if="routing">
        <g v-for="(s, i) in segments" :key="i" :data-segment="i">
          <title>{{ i+1 }} · {{ s.handle }}</title>
          <path :d="pathD([s.a, s.b])" stroke="transparent" stroke-width="10" />
          <path :d="pathD([s.a, s.b])" :stroke="via.includes(i) ? '#ed8aff' : 'transparent'" stroke-width="3" stroke-dasharray="5 3" />
        </g>
      </g>
      <path :d="pathD(sketch)" stroke="#ffd579" stroke-width="2" fill="none" />
      <circle v-for="(p, i) in sketch" :key="i" :cx="p[0]" :cy="p[1]" r="3" fill="#ffd579" />
    </svg>
    <div class="tools">
      <button @click="zoom(.8)">＋</button><button @click="zoom(1.25)">−</button><button @click="fit">全图</button>
      <button @click="paused = !paused">{{ paused ? '继续动效' : '暂停动效' }}</button>
    </div>
    <div class="layers">
      <label><input v-model="fine" type="checkbox"> CAD 底图</label>
      <label><input v-model="pipes" type="checkbox" :disabled="routing"> 管线</label>
      <label><input v-model="wells" type="checkbox"> 井位</label>
      <span>{{ drawing ? '点击画布逐点绘制' : routing ? '青色为候选 · 橙色为间隙 · 紫色为必经' : '流光仅示走向' }}</span>
    </div>
  </div>
</template>

<style scoped>
.campus-canvas { position:relative; background:radial-gradient(ellipse,#102d49,#061524); min-height:460px; overflow:hidden; border-radius:8px; }
svg { position:absolute; width:100%; height:100%; touch-action:none; cursor:grab }
[data-building],[data-cable],[data-segment] { cursor:pointer }
.drawing,.drawing * { cursor:crosshair }
.focused polygon,[data-building]:hover polygon { stroke:#ffda77; stroke-width:3; fill:#168cbc88 }
[data-segment]:hover path:last-child { stroke:#ffcd7a }
text { font-size:12px; fill:#e7f6ff; text-anchor:middle; pointer-events:none }
.tools,.layers { position:absolute; display:flex; flex-wrap:wrap; align-items:center; gap:8px; left:10px; top:10px; color:#bbe2f6; font-size:12px }
.layers { top:auto; bottom:8px; background:#061524dc; padding:5px 9px; border-radius:5px }
button { background:#102940; border:1px solid #42708d; color:#d9f2ff; padding:6px 10px; border-radius:5px; cursor:pointer }
</style>
