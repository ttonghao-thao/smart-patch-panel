<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue';
import RackCanvas from './RackCanvas.vue';
import { toRackWorkbenchModel } from '../../utils/rackWorkbench';
import { fittedRackUnitHeight } from '../../utils/rackGeometry';
import { readUiPreference, writeUiPreference } from '../../utils/uiPreferences';
import { useAuthStore } from '../../stores/auth';
import type { Cascade, Domains } from '../../types/rackDomains';
import type { PortLink, RackVisualizationSnapshot } from '../../types/rackVisualization';

const props = defineProps<{
  snapshots: RackVisualizationSnapshot[]; domains: Domains; cascades: Cascade[];
  links: PortLink[]; first?: number; selected?: number; device?: number; port?: number;
}>();
const emit = defineEmits<{ select: [link: PortLink]; device: [id: number]; port: [id: number]; locate: [id: number, port?: number] }>();
const key = 'multiRack.' + useAuthStore().user?.id;
const saved = readUiPreference(key) as { layers?: string[]; zoom?: number; compact?: boolean } | null;
const options = ['RS-485','柜内规划','跨柜规划','逻辑关联','异常高亮'];
const layers = ref(saved?.layers || options.filter(l => l !== '逻辑关联'));
const zoom = ref(saved?.zoom || 32);
const compact = ref(saved?.compact ?? true);
const rear = ref(new Set<number>());
const stage = ref<HTMLElement>();
const viewport = ref<HTMLElement>();
const racks = computed(() => props.snapshots.map(s => ({ s, model: toRackWorkbenchModel(s) })));
const visible = computed(() => props.links.filter(l => layers.value.includes(l.crossRack ? '跨柜规划' : '柜内规划')));
type Line = { d: string; label: string; color: string; dashed: boolean; link?: PortLink };
const lines = ref<Line[]>([]);
let frame = 0;
let observer: ResizeObserver;
function schedule() {
  cancelAnimationFrame(frame);
  frame = requestAnimationFrame(draw);
}
function draw() {
  const root = stage.value;
  if (!root) return;
  const origin = root.getBoundingClientRect();
  const result: Line[] = [];
  function center(selector: string) {
    const r = root?.querySelector(selector)?.getBoundingClientRect();
    return r && r.width ? { x:r.x-origin.x+r.width/2, y:r.y-origin.y+r.height/2 } : null;
  }
  function connect(a: string,b: string,label: string,color: string,link?: PortLink,dashed=false) {
    const start=center(a), end=center(b);
    if (!start || !end) return;
    const mid=(start.x+end.x)/2;
    result.push({ d:`M${start.x},${start.y} C${mid},${start.y} ${mid},${end.y} ${end.x},${end.y}`,label,color,link,dashed });
  }
  for (const l of visible.value) {
    if (!l.crossRack) continue;
    const error = layers.value.includes('异常高亮') && l.verification_state === 'ERROR';
    connect(`[data-rack-port-id="${l.port_a_id}"]`,`[data-rack-port-id="${l.port_b_id}"]`,
      '跨柜规划 #' + l.id,error ? '#ca402f' : '#2476d4',l);
  }
  if (layers.value.includes('RS-485')) for (const bus of props.cascades) {
    if (!bus.orderConfirmed) continue;
    let previous=bus.summary.controller.deviceId;
    for (const p of [...bus.summary.panels].sort((a,b)=>Number(a.position)-Number(b.position))) {
      const fault=layers.value.includes('异常高亮') && bus.cascadeBoundary?.firstAffected===p.position;
      connect(`[data-rack-device-id="${previous}"]`,`[data-rack-device-id="${p.device_id}"]`,
        fault ? '疑似中断' : 'RS-485',fault ? '#c17514' : '#11877e');
      previous=p.device_id;
    }
  }
  if (layers.value.includes('逻辑关联')) for (const m of props.domains.members) {
    if (!m.sources.includes('MANUAL')) continue;
    const host=props.domains.controllers.find(c=>c.id===m.dtu_id);
    if (host?.rack_id !== m.rack_id) connect(`[data-head="${host?.rack_id}"]`,`[data-head="${m.rack_id}"]`,
      '逻辑关联（非通信）','#7b8896',undefined,true);
  }
  lines.value=result;
}
function fit() {
  const box=viewport.value;
  if (!box) return;
  zoom.value=Math.max(8, Math.floor(fittedRackUnitHeight(Math.max(1,...racks.value.map(r=>r.model.capacityU)),
    (box.clientWidth-32)/Math.max(1,racks.value.length)-36,compact.value ? 4000 : box.clientHeight-130)));
}
const stateLabels: Record<string,string> = {
  CORRECT:'UID 匹配', ERROR:'异常', UNKNOWN:'未知', PENDING:'核验中', DIRECT:'直连', IDLE:'空闲'
};
function localSnapshot(s: RackVisualizationSnapshot) {
  return {...s, plannedLinks:s.plannedLinks.filter(l => !l.crossRack)};
}
function flip(id: number) {
  if (rear.value.has(id)) rear.value.delete(id);
  else rear.value.add(id);
}
watch([zoom,layers,compact],()=>writeUiPreference(key,{zoom:zoom.value,layers:layers.value,compact:compact.value}),{deep:true});
watch([racks,visible,layers,zoom,compact,rear,()=>props.cascades,()=>props.domains],()=>nextTick(schedule),{deep:true});
onMounted(()=>{
  observer=new ResizeObserver(schedule);
  if (stage.value) observer.observe(stage.value);
  if (viewport.value) observer.observe(viewport.value);
  if (!saved?.zoom) {
    fit();
    zoom.value = Math.max(24, zoom.value);
  }
});
onUnmounted(()=>{ observer?.disconnect(); cancelAnimationFrame(frame); });
let drag: { x:number; y:number; left:number; top:number } | undefined;
function pan(e:PointerEvent) {
  if (!viewport.value || (e.target as HTMLElement).closest('button,.rack-device-item,.business')) return;
  drag={x:e.clientX,y:e.clientY,left:viewport.value.scrollLeft,top:viewport.value.scrollTop};
  viewport.value.setPointerCapture(e.pointerId);
}
function move(e:PointerEvent) {
  if (drag && viewport.value) viewport.value.scrollTo(drag.left+drag.x-e.clientX,drag.top+drag.y-e.clientY);
}
defineExpose({ fit });
</script>
<template>
  <div class="multi">
    <div class="tools">
      <el-checkbox-group v-model="layers" size="small"><el-checkbox v-for="l in options" :key="l" :value="l">{{ l }}</el-checkbox></el-checkbox-group>
      <el-switch v-model="compact" active-text="紧凑" />
      <el-button-group size="small"><el-button @click="zoom=Math.max(8,zoom-4)">−</el-button>
        <el-button @click="fit">适配 · {{ Math.round(zoom/60*100) }}%</el-button>
        <el-button @click="zoom=Math.min(90,zoom+4)">＋</el-button></el-button-group>
    </div>
    <div ref="viewport" class="viewport" @pointerdown="pan" @pointermove="move" @lostpointercapture="drag=undefined">
      <div ref="stage" class="stage" @load.capture="schedule">
        <article v-for="{s,model} in racks" :key="s.rack.id">
          <header><b :data-head="s.rack.id">{{ s.rack.name }} · {{ s.rack.capacityU }}U</b>
            <el-button link type="primary" @click="flip(s.rack.id)">{{ rear.has(s.rack.id)?'看正面':'看背面' }}</el-button>
            <el-button link @click="emit('locate',s.rack.id)">单柜</el-button>
          </header>
          <small>默认域 {{ domains.racks.find(r=>r.rack_id===s.rack.id)?.domain_label }}
            · {{ s.devices.some(d=>d.deviceType==='ELECTRONIC_PATCH_PANEL') ? '电子配线' : '无电子配线架 / 直连管理' }}</small>
          <RackCanvas :rack="model" :snapshot="localSnapshot(s)" :face="rear.has(s.rack.id)?'rear':'front'"
            :workspace-mode="compact && !rear.has(s.rack.id)?'layout':'rack'" :unit-height="zoom"
            :link-mode="layers.includes('柜内规划')?'all':'none'" :planning-first-port-id="first"
            :selected-port-id="String(first || port || '')" :selected-device-id="String(device || '')" :selected-link-id="selected"
            @port-click="emit('port',Number($event.id))" @device-click="emit('device',Number($event.id))" @link-select="emit('select',$event)" />
          <button v-for="l in visible.filter(l=>l.switchRackId===s.rack.id || l.panelRackId===s.rack.id)" :key="l.id"
            :class="{active:l.id===selected}" @click="emit('select',l)">
            {{ l.crossRack?'跨柜规划':l.port_b_id?'柜内规划':'直连' }} #{{ l.id }} · {{ l.switchRackName }} / {{ l.switch_port_name }}
            → {{ l.panelRackName }} {{ l.panel_port_name || l.info_point_code }} · {{ stateLabels[l.verification_state || ""] || "未知" }}
          </button>
        </article>
        <svg aria-label="跨柜连接">
          <g v-for="(line,i) in lines" :key="i" :class="{business:line.link}" @click="line.link && emit('select',line.link)">
            <path :id="'span-'+i" :d="line.d" :stroke="line.color" fill="none" :stroke-dasharray="line.dashed?'6 5':undefined"
              :stroke-width="line.link && selected===line.link.id ? 4 : 1.7" />
            <text :fill="line.color" font-size="11"><textPath :href="'#span-'+i" startOffset="42%">{{ line.label }}</textPath></text>
          </g>
        </svg>
      </div>
    </div>
  </div>
</template>
<style scoped>
.multi{height:100%;display:flex;flex-direction:column;min-height:0}
.tools,header{display:flex;align-items:center;gap:10px;flex-wrap:wrap;padding:6px}
.tools :deep(.el-checkbox){margin-right:10px}
.viewport{flex:1;overflow:auto;cursor:grab;background:var(--el-fill-color-lighter)}
.stage{display:flex;position:relative;width:max-content;gap:28px;padding:14px;min-width:100%;justify-content:center;align-items:flex-start}
article{min-width:224px;padding:6px;border:1px solid var(--el-border-color-light);border-radius:6px;background:var(--el-bg-color);font-size:12px}
small{color:var(--spp-text-muted);padding:5px}
article :deep(.rack-visual-container){height:auto;--rack-canvas-padding:5px;--rack-pan-block:0px;--rack-pan-inline:0px;--rack-face-label-height:22px}
article :deep(.rack-port-hotspot){border:0}
article>button{display:block;max-width:260px;text-align:left;background:var(--el-fill-color-light);color:var(--el-color-primary);font-size:12px;margin:5px 0;padding:6px;border:0;cursor:pointer}
article>button.active{outline:2px solid var(--el-color-primary)}
svg{position:absolute;inset:0;width:100%;height:100%;pointer-events:none;z-index:8}
.business text{pointer-events:auto;cursor:pointer;paint-order:stroke;stroke:var(--el-bg-color);stroke-width:3}
</style>
