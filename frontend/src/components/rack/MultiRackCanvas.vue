<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch, useId } from 'vue';
import { useRackViewport, zoomAt } from '../../composables/useRackViewport';
import RackCanvas from './RackCanvas.vue';
import { toRackWorkbenchModel } from '../../utils/rackWorkbench';
import { CROSS_RACK_BRIDGE_HEIGHT, crossRackGap, CROSS_RACK_PAGE_SIZE, routeRackLinks,
  type RackEndpoint, type Rect } from '../../utils/rackLayout';
import { fittedRackUnitHeight, UNIT_HEIGHT_PRESETS } from '../../utils/rackGeometry';
import { readUiPreference, writeUiPreference } from '../../utils/uiPreferences';
import { useAuthStore } from '../../stores/auth';
import { rackLabel, type Cascade, type Domains } from '../../types/rackDomains';
import type { PortLink, RackVisualizationSnapshot } from '../../types/rackVisualization';

const props = defineProps<{
  snapshots: RackVisualizationSnapshot[]; domains: Domains; cascades: Cascade[];
  links: PortLink[]; first?: number; selected?: number; device?: number; port?: number;
}>();
const emit = defineEmits<{ select: [link: PortLink]; device: [id: number]; port: [id: number]; locate: [id: number, port?: number] }>();
const svgId = useId();
const key = 'multiRack.' + useAuthStore().user?.id;
const saved = readUiPreference(key) as { layers?: string[] } | null;
const options = ['RS-485','柜内规划','跨柜规划','逻辑关联','异常高亮'];
const layers = ref(saved?.layers || options.filter(l => l !== '逻辑关联'));
const zoom = ref(10);
const autoFit = ref(true);
const rear = ref(new Set<number>());
const stage = ref<HTMLElement>();
const viewport = ref<HTMLElement>();
const racks = computed(() => props.snapshots.map(s => ({ s, model: toRackWorkbenchModel(s) })));
const targetType = computed(() => {
  if (!props.first) return undefined;
  const source = racks.value.flatMap(r => r.model.devices).find(d => d.ports.some(p => Number(p.id) === props.first));
  return source?.type === 'switch' ? 'patchPanel' : source?.type === 'patchPanel' ? 'switch' : undefined;
});
const visible = computed(() => props.links.filter(l => layers.value.includes(l.crossRack ? '跨柜规划' : '柜内规划')));
const cross = computed(() => visible.value.filter(l => l.crossRack).sort((a,b) => a.id - b.id));
const rackOrder = computed(() => new Map(props.snapshots.map((s,i) => [s.rack.id, i])));
const drawable = computed(() => cross.value.filter(l => l.switchRackId && l.panelRackId
  && [l.switchRackId,l.panelRackId].every(id => rackOrder.value.has(id) && !rear.value.has(id))));
const page = ref(1);
const pageCount = computed(() => Math.max(1, Math.ceil(drawable.value.length / CROSS_RACK_PAGE_SIZE)));
const group = computed(() => drawable.value.slice((page.value - 1) * CROSS_RACK_PAGE_SIZE, page.value * CROSS_RACK_PAGE_SIZE));
const { handlers } = useRackViewport(viewport);
const overview = ref(false);
const wheelPadding = ref(0);
function distance(link: PortLink) {
  return Math.abs(rackOrder.value.get(link.switchRackId!)! - rackOrder.value.get(link.panelRackId!)!);
}
const gap = computed(() => crossRackGap(group.value.length, group.value.some(l => distance(l) === 1)));
const bridgeHeight = computed(() => group.value.some(l => distance(l) > 1)
  ? CROSS_RACK_BRIDGE_HEIGHT : 0);
const holes = ref<Rect[]>([]);
const missing = ref(0);
const hovered = ref<number>();
const focused = computed(() => group.value.find(l => l.id === hovered.value) ?? group.value.find(l => l.id === props.selected));
const focus = computed(() => focused.value?.id);
function highlightedPort(rack: number) {
  const link = focused.value;
  if (link?.switchRackId === rack) return link.port_a_id;
  if (link?.panelRackId === rack) return link.port_b_id;
  return props.first || props.port;
}
const colors = ['#1766cb','#7c4bb5','#007e92','#965706','#4456b9','#487921'];
function choose(id: number) {
  const found = cross.value.find(l => l.id === id);
  if (found) emit('select', found);
}
function followSelection(id = props.selected) {
  const i = drawable.value.findIndex(l => l.id === id);
  if (i >= 0) page.value = Math.floor(i / CROSS_RACK_PAGE_SIZE) + 1;
  else page.value = Math.min(pageCount.value, page.value);
}
watch([() => props.selected, () => drawable.value.map(l => l.id).join(',')], () => followSelection(), { immediate: true });
function description(l: PortLink) {
  return '#' + l.id + ' · ' + rackLabel(props.domains,l.switchRackId,l.switchRackName) + ' / ' +
    [l.switch_device_id,l.switch_port_name].filter(Boolean).join(' ') + ' → ' +
    rackLabel(props.domains,l.panelRackId,l.panelRackName) + ' / ' +
    [l.panel_device_id,l.panel_port_name].filter(Boolean).join(' ');
}
type Line = { d: string; label: string; color: string; dashed: boolean; link?: PortLink; trunk?: string; badge?: { x:number; y:number } };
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
    let start=center(a), end=center(b);
    if (!start || !end) return;
    if (start.x > end.x) [start,end]=[end,start];
    const mid=(start.x+end.x)/2;
    result.push({ d:`M${start.x},${start.y} C${mid},${start.y} ${mid},${end.y} ${end.x},${end.y}`,label,color,link,dashed });
  }
  const ports = new Map<number, RackEndpoint>();
  const masks: Rect[] = [];
  const spans = Array.from(root.querySelectorAll<HTMLElement>('article[data-cabinet]'), (article, rack) => {
    const box = article.getBoundingClientRect();
    const face = article.querySelector('.rack-stage, .rack-rear-stage')!.getBoundingClientRect();
    for (const device of article.querySelectorAll<HTMLElement>('[data-rack-device-id]')) {
      const d = device.getBoundingClientRect();
      for (const hot of device.querySelectorAll<HTMLElement>('[data-rack-port-id]')) {
        const r = hot.getBoundingClientRect();
        if (!r.width || !r.height) continue;
        const x = r.left - origin.left, y = r.top - origin.top;
        ports.set(Number(hot.dataset.rackPortId), { rack, x:x+r.width/2, y:y+r.height/2,
          top:d.top-origin.top, bottom:d.bottom-origin.top });
        masks.push({ x:x-0.75, y:y-0.75, width:r.width+1.5, height:r.height+1.5 });
      }
    }
    return { left:box.left-origin.left, right:box.right-origin.left,
      top:face.top-origin.top, bottom:face.bottom-origin.top };
  });
  holes.value = masks;
  const pairs = group.value.flatMap(l => {
    const from = ports.get(l.port_a_id), to = ports.get(l.port_b_id!);
    return from && to && from.rack !== to.rack ? [{ id:l.id, from, to }] : [];
  });
  missing.value = group.value.length - pairs.length;
  for (const [i, route] of routeRackLinks(pairs, spans).entries()) {
    const link = group.value.find(l => l.id === route.id)!;
    result.push({ ...route, link, label:description(link), color:colors[i], dashed:false });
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
function manual(value: number) {
  autoFit.value = false;
  zoom.value = Math.min(UNIT_HEIGHT_PRESETS.large, Math.max(1, value));
}
function fit(all = overview.value) {
  overview.value = all;
  autoFit.value = true;
  wheelPadding.value = 0;
  const box = viewport.value;
  if (!box) return;
  const count = Math.max(1, all ? racks.value.length : Math.min(2, racks.value.length));
  const height = Math.max(1, ...racks.value.map(r => r.model.capacityU));
  // Stage padding, card border and padding, fixed title and face label.
  const width = (box.clientWidth - 16 - (count - 1) * gap.value) / count - 10;
  const room = box.clientHeight - 16 - 10 - 50 - 20 - bridgeHeight.value;
  const unit = fittedRackUnitHeight(height, width, all ? room : Infinity);
  zoom.value = all ? unit : Math.max(28, unit);
}
function reset(all: boolean) {
  fit(all);
  viewport.value?.scrollTo(0, 0);
}
function wheel(event: WheelEvent) {
  const box = viewport.value;
  const target = event.target as Element;
  const anchor = target.closest('article')?.querySelector('.rack-stage, .rack-rear-stage') || stage.value;
  if (!box || !anchor) return;
  return zoomAt(event, box, anchor, zoom.value, 1, UNIT_HEIGHT_PRESETS.large, value => {
    wheelPadding.value = Math.max(box.clientWidth, box.clientHeight) / 2;
    manual(value);
  });
}
function localSnapshot(s: RackVisualizationSnapshot) {
  return {...s, plannedLinks:s.plannedLinks.filter(l => !l.crossRack)};
}
function flip(id: number) {
  if (rear.value.has(id)) rear.value.delete(id);
  else rear.value.add(id);
}
watch(layers, () => writeUiPreference(key, { layers: layers.value }), { deep: true });
const geometryKey = computed(() => JSON.stringify(props.snapshots.map(s => [
  s.rack.id, s.rack.capacityU, s.devices.map(d => [d.id,d.startU,d.uHeight,d.modelId]),
  s.deviceDetails.map(d => d.ports.map(p => [p.id,p.xRatio,p.yRatio,p.widthRatio,p.heightRatio]))
])));
const errorLinks = computed(() => new Set(props.links.filter(l => l.verification_state === 'ERROR').map(l => l.id)));
function lineColor(line: Line) {
  return line.link && layers.value.includes('异常高亮') && errorLinks.value.has(line.link.id)
    ? '#ca402f' : line.color;
}
const routeKey = computed(() => group.value.map(l => [l.id,l.port_a_id,l.port_b_id].join('/')).join(','));
watch([geometryKey, routeKey, layers, zoom, rear, () => props.cascades, () => props.domains],
  schedule, { deep: true, flush: 'post' });
watch([gap, bridgeHeight], () => { if (autoFit.value) fit(); }, { flush: 'post' });
watch(page, () => { hovered.value = undefined; });
watch(() => racks.value.map(r => r.s.rack.id + '/' + r.model.capacityU).join(','), () => {
  reset(overview.value);
});
onMounted(() => {
  observer = new ResizeObserver(entries => {
    if (autoFit.value && entries.some(e => e.target === viewport.value)) fit();
    schedule();
  });
  if (stage.value) observer.observe(stage.value);
  if (viewport.value) observer.observe(viewport.value);
  fit();
  schedule();
});
onUnmounted(()=>{ observer?.disconnect(); cancelAnimationFrame(frame); });
async function locate(link: PortLink) {
  for (const id of [link.switchRackId, link.panelRackId]) if (id) rear.value.delete(id);
  await nextTick();
  followSelection(link.id);
  const root = stage.value;
  const port = root?.querySelector(`[data-rack-port-id="${link.port_a_id}"]`)
    || root?.querySelector(`[data-rack-port-id="${link.port_b_id}"]`);
  port?.scrollIntoView({ block: 'nearest', inline: 'nearest' });
}
defineExpose({ fit, followSelection, locate });
</script>
<template>
  <div class="multi">
    <div class="tools">
      <el-checkbox-group v-model="layers" size="small"><el-checkbox v-for="l in options" :key="l" :value="l">{{ l }}</el-checkbox></el-checkbox-group>
      <template v-if="cross.length">
        <el-select class="trace" size="small" filterable placeholder="查找跨柜链路"
          :model-value="cross.some(l=>l.id===selected) ? selected : undefined"
          @change="choose">
          <el-option v-for="l in cross" :key="l.id" :value="l.id" :label="description(l)" />
        </el-select>
        <el-pagination v-if="pageCount>1" v-model:current-page="page" small layout="prev,slot,next"
          :page-size="CROSS_RACK_PAGE_SIZE" :total="drawable.length">
          <span>第 {{ page }}/{{ pageCount }} 组 · 共 {{ drawable.length }} 条</span>
        </el-pagination>
        <small v-if="cross.length>drawable.length">{{ cross.length-drawable.length }} 条对端未显示</small>
        <small v-if="missing" role="status">{{ missing }} 条端口未定位</small>
      </template>
      <el-button-group size="small">
        <el-button :type="overview && autoFit ? 'primary' : ''" @click="reset(true)">概览</el-button>
        <el-button :type="!overview && autoFit ? 'primary' : ''" @click="reset(false)">布线操作</el-button>
        <el-button @click="manual(zoom-4)">−</el-button>
        <el-button @click="reset(true)">全柜适配 · {{ Math.round(zoom/60*100) }}%</el-button>
        <el-button @click="manual(zoom+4)">＋</el-button>
        <el-button @click="manual(UNIT_HEIGHT_PRESETS.normal)">标准</el-button>
        <el-button @click="manual(UNIT_HEIGHT_PRESETS.large)">放大</el-button></el-button-group>
    </div>
    <div ref="viewport" class="viewport" v-on="handlers" @wheel="wheel">
      <div class="stage-space" :style="{padding:wheelPadding+'px'}">
        <div ref="stage" class="stage" :style="{gap:gap+'px','--bridge-height':bridgeHeight+'px'}" @load.capture="schedule">
          <article v-for="{s,model} in racks" :key="s.rack.id" :data-cabinet="s.rack.id">
            <header><b :data-head="s.rack.id" :title="s.rack.name + ' · ' + s.rack.code">{{ s.rack.name }} · {{ s.rack.code }} · {{ s.rack.capacityU }}U</b>
              <el-button link type="primary" @click="flip(s.rack.id)">{{ rear.has(s.rack.id)?'看正面':'看背面' }}</el-button>
              <el-button link @click="emit('locate',s.rack.id)">单柜</el-button>
            </header>
            <small>管理域 {{ domains.racks.find(r=>r.rack_id===s.rack.id)?.domain_label || '未指定' }}</small>
            <RackCanvas :rack="model" :snapshot="localSnapshot(s)" :face="rear.has(s.rack.id)?'rear':'front'"
              workspace-mode="rack" :unit-height="zoom"
              :link-mode="layers.includes('柜内规划')?'all':'none'" :planning-first-port-id="first" :remote-target-type="targetType"
              :selected-port-id="String(highlightedPort(s.rack.id) || '')" :selected-device-id="String(device || '')" :selected-link-id="selected"
              @port-click="emit('port',Number($event.id))" @device-click="emit('device',Number($event.id))" @link-select="emit('select',$event)" />
          </article>
          <svg aria-label="跨柜连接">
            <defs>
              <mask :id="svgId+'-ports'" maskUnits="userSpaceOnUse" x="0" y="0" width="100%" height="100%">
                <rect width="100%" height="100%" fill="white" />
                <rect v-for="(rect,i) in holes" :key="i" v-bind="rect" fill="black" />
              </mask>
            </defs>
            <g :mask="'url(#'+svgId+'-ports)'">
              <g v-for="(line,i) in lines" :key="i" :class="{business:line.link}" :data-link="line.link?.id"
                :opacity="focus && line.link?.id!==focus ? 0.16 : 1">
                <path :id="svgId+'-span-'+i" :d="line.d" :stroke="lineColor(line)" fill="none" stroke-linejoin="round"
                  :stroke-dasharray="line.dashed?'6 5':undefined" :stroke-width="line.link && focus===line.link.id ? 3 : 1.6" />
                <text v-if="!line.link" :fill="line.color" font-size="11"><textPath :href="'#'+svgId+'-span-'+i" startOffset="42%">{{ line.label }}</textPath></text>
              </g>
            </g>
            <template v-for="(line,index) in lines" :key="index">
              <path v-if="line.link" :d="line.trunk" class="hit" fill="none" stroke="transparent" stroke-width="5"
                @pointerdown.stop @mouseenter="hovered=line.link.id" @mouseleave="hovered=undefined" @click="emit('select',line.link)">
                <title>{{ line.label }}</title>
              </path>
            </template>
          </svg>
          <template v-for="(line,index) in lines" :key="index">
            <button v-if="line.link && line.badge" class="badge" :title="line.label" :aria-label="line.label"
              :style="{left:line.badge.x+'px',top:line.badge.y+'px',color:lineColor(line)}"
              :class="{chosen:focus===line.link.id}" @click="emit('select',line.link)"
              @mouseenter="hovered=line.link.id" @mouseleave="hovered=undefined">#{{ line.link.id }}</button>
          </template>
        </div>
      </div>
    </div>
  </div>
</template>
<style scoped>
.multi{height:100%;display:flex;flex-direction:column;min-height:0}
.tools,header{display:flex;align-items:center;gap:10px;flex-wrap:wrap;padding:6px}
.tools :deep(.el-checkbox){margin-right:10px}
.viewport{overflow-anchor:none;user-select:none;flex:1;overflow:auto;cursor:grab;background:var(--el-fill-color-lighter)}
.stage-space{width:max-content;min-width:100%;min-height:100%;display:flex;align-items:center}
.stage{display:flex;position:relative;width:max-content;gap:18px;padding:8px;min-width:100%;justify-content:center;align-items:flex-start}
header{position:relative;container-type:inline-size;height:32px;gap:4px;justify-content:center;padding:0;flex-wrap:nowrap}
header b,article small{min-width:0;display:block;text-align:center;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
header button{margin:0!important;font-size:12px}
@container (max-width:180px){
  header b{position:absolute;top:0;width:100%;font-size:11px}
  header button{margin-top:13px!important;padding-inline:0}
}
article{width:min-content;min-width:80px;padding:4px;border:1px solid var(--el-border-color-light);border-radius:6px;background:var(--el-bg-color);font-size:12px}
small{color:var(--spp-text-muted);height:18px}
article :deep(.rack-visual-container){height:auto;min-height:0;--rack-canvas-padding:0px;--rack-pan-block:0px;--rack-pan-inline:0px;--rack-face-label-height:20px}
article :deep(.rack-port-hotspot){border:0}
svg{position:absolute;inset:0;width:100%;height:100%;pointer-events:none;z-index:8}
.trace{width:156px}
article :deep(.rack-face-label){margin-bottom:var(--bridge-height)}
.hit{pointer-events:stroke;cursor:pointer}
.badge{position:absolute;z-index:9;transform:translate(-50%,-50%);width:46px;height:19px;padding:0 2px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;border:1px solid currentColor;background:var(--el-bg-color);border-radius:5px;font-size:11px;cursor:pointer}
.badge.chosen{outline:2px solid currentColor;font-weight:700}
</style>
