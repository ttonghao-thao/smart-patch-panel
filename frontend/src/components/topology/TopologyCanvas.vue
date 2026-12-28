<script setup lang="ts">
import { onMounted, onUnmounted, ref, watch } from 'vue';
import { resolveIcon, ink, background } from '../../icons/registry'
import { useBasicData } from '../../composables/useBasicData'
import { type Asset, colors, assetKindLabel, type layout, type Path } from '../../utils/networkTopology';
import { linkLabel } from '../../utils/linkHealth';
import { useAuthStore } from '../../stores/auth';

const auth = useAuthStore();
const props = defineProps<{ scene: ReturnType<typeof layout>; focus?: string; selected: string; path?: Path; resetKey: string }>();
const emit = defineEmits<{ select:[id:string]; edge:[ids:string[]] }>();
const canvas = ref<SVGSVGElement>();
const content = ref<SVGGElement>();
const x = ref(0), y = ref(0), scale = ref(1), width = ref(1), height = ref(1);
let drag: {x:number;y:number} | undefined;
let observer: ResizeObserver;
let manualViewport = false;
const points = useBasicData('info-point-types')
const devices = useBasicData('device-types')
const fallback: Partial<Record<Asset['kind'],string>> = {
  MAC:'mdi:devices', GROUP:'mdi:hub', BUS:'mdi:connection', BRIDGE:'mdi:bridge',
  NEIGHBOR:'mdi:help-circle', AP:'mdi:access-point'
}
function symbol(n: Asset) {
  const point = n.kind === 'POINT'
  const code = n.type_code ?? (n.kind==='PANEL' ? 'ELECTRONIC_PATCH_PANEL' : n.kind)
  const entry = point ? points.lookup(n.type_code) : devices.lookup(code)
  return resolveIcon(point?'point':'device',{...entry,iconKey:entry.iconKey || fallback[n.kind]})
}
function nodeColor(n: Asset) {
  return ink(n.kind==='POINT' ? points.lookup(n.type_code).color : undefined)
}
function shortName(name:string) {
  let size=0, result='';
  for (const c of name) {
    size+=c.charCodeAt(0)>255?2:1;
    if (size>17) return result+'…';
    result+=c;
  }
  return result;
}
let previousViewport: number[] | undefined;
watch(()=>props.focus,(id,old)=>{
  if (id && !old) previousViewport = [x.value,y.value,scale.value];
});
function fit() {
  if (!props.focus && previousViewport) {
    [x.value,y.value,scale.value] = previousViewport;
    previousViewport = undefined;
    manualViewport = true;
    return;
  }
  manualViewport = false;
  scale.value = Math.min(1.15,width.value/props.scene.width,Math.max(1,height.value-74)/props.scene.height);
  const target = props.focus && props.scene.nodes.find(n=>n.id===props.focus);
  if (target) {
    // Center the point as far as possible while keeping its upstream chain readable.
    let left=target.x, right=target.x, top=target.y, bottom=target.y;
    for (const n of props.scene.nodes) {
      left=Math.min(left,n.x); right=Math.max(right,n.x);
      top=Math.min(top,n.y); bottom=Math.max(bottom,n.y);
    }
    const w=width.value, h=Math.max(1,height.value-74);
    const factor = scale.value = Math.min(1.15,w/(right-left+214),h/(bottom-top+100));
    x.value = Math.max((107-left)*factor,Math.min(w/2-target.x*factor,w-(right+107)*factor));
    y.value = Math.max((50-top)*factor,Math.min(h/2-target.y*factor,h-(bottom+50)*factor));
    return;
  }
  x.value = (width.value-props.scene.width*scale.value)/2;
  y.value = (height.value-74-props.scene.height*scale.value)/2;
}
function zoom(factor:number, cx=width.value/2, cy=height.value/2) {
  manualViewport = true;
  const next = Math.min(3,Math.max(Math.min(.08,width.value/props.scene.width),scale.value*factor));
  x.value = cx-(cx-x.value)*next/scale.value;
  y.value = cy-(cy-y.value)*next/scale.value;
  scale.value = next;
}
function begin(e:PointerEvent) {
  if (e.target!==canvas.value) return;
  manualViewport = true;
  canvas.value?.setPointerCapture(e.pointerId);
  drag = {x:e.clientX-x.value,y:e.clientY-y.value};
}
function move(e:PointerEvent) {
  if (drag) { x.value = e.clientX-drag.x; y.value = e.clientY-drag.y; }
}
function jump(e:MouseEvent) {
  manualViewport = true;
  const rect = (e.currentTarget as SVGElement).getBoundingClientRect();
  x.value = width.value/2-(e.clientX-rect.left)/rect.width*props.scene.width*scale.value;
  y.value = height.value/2-(e.clientY-rect.top)/rect.height*props.scene.height*scale.value;
}
function download(format:'svg'|'png') {
  if (!auth.canWrite) return;
  const w = props.scene.width, h = props.scene.height;
  const svg = '<svg xmlns="http://www.w3.org/2000/svg" font-family="sans-serif" width="'+w+'" height="'+h+'"><rect width="100%" height="100%" fill="#f7fafe"/>'+content.value!.innerHTML+'</svg>';
  const url = URL.createObjectURL(new Blob([svg],{type:'image/svg+xml;charset=utf-8'}));
  const link = document.createElement('a');
  link.download = 'network-topology.'+format;
  if (format==='svg') { link.href=url; link.click(); setTimeout(()=>URL.revokeObjectURL(url),1000); return; }
  const img = new Image();
  img.onload = () => {
    const out = document.createElement('canvas');
    const ratio = Math.min(2,8192/Math.max(w,h));
    out.width = w*ratio; out.height = h*ratio;
    out.getContext('2d')!.drawImage(img,0,0,out.width,out.height);
    link.href=out.toDataURL(); link.click(); URL.revokeObjectURL(url);
  };
  img.src=url;
}
onMounted(()=>{
  observer = new ResizeObserver(([entry])=>{
    width.value=entry.contentRect.width; height.value=entry.contentRect.height;
    if (!manualViewport) fit();
  });
  observer.observe(canvas.value!);
});
onUnmounted(()=>observer?.disconnect());
watch(()=>props.resetKey,fit);
</script>
<template>
  <div class="frame">
    <svg ref="canvas" class="canvas" @pointerdown="begin" @pointermove="move" @pointerup="drag=undefined"
      @pointercancel="drag=undefined" @wheel.prevent="zoom($event.deltaY>0 ? .85 : 1.18,$event.offsetX,$event.offsetY)">
      <g ref="content" :transform="'translate('+x+' '+y+') scale('+scale+')'">
        <g v-for="e in scene.edges" :key="e.from+'>'+e.to" style="cursor:pointer" @click="emit('edge',e.paths.map(p=>p.id))">
          <title>{{ e.paths.length }} 条路径 · {{ e.label }}</title>
          <path v-for="hit in [true,false]" :key="String(hit)" fill="none"
            :d="e.route"
            :stroke="hit?'transparent':(e.active || (focus && !path))?'#265dd0':e.color" :stroke-width="hit?14:(e.active || (focus && !path))?3:2"
            :stroke-dasharray="hit?'':e.type==='WIRELESS'?'7 4':e.type==='FDB'?'2 4':e.type==='LLDP'?'10 4 2 4':''"/>
          <text v-if="e.label && (e.active || scene.edges.length<12)" :x="e.a.x+(e.b.x>e.a.x?10:-10)" :text-anchor="e.b.x>e.a.x?'start':'end'" :y="e.a.y+62"
            font-size="12" fill="#475a74" stroke="#f7fafe" stroke-width="4" paint-order="stroke">{{ e.label }}</text>
        </g>
        <g v-for="n in scene.nodes" :key="n.id" :transform="'translate('+n.x+' '+n.y+')'" style="cursor:pointer"
          tabindex="0" role="button" :aria-label="n.name" @click="emit('select',n.id)" @keydown.enter.stop="emit('select',n.id)">
          <title>{{ n.name }} · {{ assetKindLabel(n) }} · {{ linkLabel(n.status) }}</title>
          <rect x="-95" y="-35" width="190" height="70" rx="11" :fill="focus===n.id?'#dbeaff':'white'"
            :stroke="focus===n.id || selected===n.id || path?.nodes.includes(n.id) ? '#265dd0':'#c5d2e3'" :stroke-width="selected===n.id?2.5:1.3"/>
          <rect x="-84" y="-19" width="38" height="38" rx="9" :fill="background(nodeColor(n))"/>
          <path transform="translate(-77 -12)" :d="symbol(n).path" :data-icon="symbol(n).key" :fill="nodeColor(n)"/>
          <text x="-37" y="-5" font-size="13" font-weight="600" fill="#19263b">{{ shortName(n.name) }}</text>
          <text x="-37" y="17" font-size="12" fill="#52647b">{{ assetKindLabel(n) }}{{ n.count?' · '+n.count+' 下级':'' }}</text>
          <circle v-if="n.status" cx="83" cy="13" r="4" :fill="colors[n.status] || colors.UNKNOWN"/>
        </g>
      </g>
    </svg>
    <div class="controls">
      <button aria-label="缩小" @click="zoom(.8)">−</button><button @click="fit">适应</button>
      <button aria-label="放大" @click="zoom(1.25)">＋</button>
      <template v-if="auth.canWrite">
        <button @click="download('svg')">SVG</button><button @click="download('png')">PNG</button>
      </template>
    </div>
    <svg class="mini" :viewBox="'0 0 '+scene.width+' '+scene.height" preserveAspectRatio="none" @click="jump">
      <line v-for="e in scene.edges" :key="e.from+e.to" :x1="e.a.x" :y1="e.a.y" :x2="e.b.x" :y2="e.b.y" stroke="#a0aec1" stroke-width="4"/>
      <rect v-for="n in scene.nodes" :key="n.id" :x="n.x-30" :y="n.y-12" width="60" height="24" fill="#7091bb"/>
      <rect :x="-x/scale" :y="-y/scale" :width="width/scale" :height="height/scale" fill="#245dca14" stroke="#245dca" vector-effect="non-scaling-stroke"/>
    </svg>
  </div>
</template>
<style scoped>
.frame {height:100%;min-height:360px;position:relative;overflow:hidden;background:radial-gradient(#d8e2ee 1px,transparent 1px) 0 0/18px 18px,#f7fafe}
.canvas {width:100%;height:100%;position:absolute;touch-action:none;cursor:grab}
.controls,.mini {position:absolute;bottom:12px;background:white;border:1px solid var(--spp-border);border-radius:7px}
.controls {left:12px;display:flex}
button {padding:8px;border:0;background:none;color:var(--spp-text-secondary);cursor:pointer}
button:hover {color:var(--spp-accent);background:var(--spp-accent-soft)}
.mini {right:12px;width:104px;height:60px;cursor:crosshair}
</style>
