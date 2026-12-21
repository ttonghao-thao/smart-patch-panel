<script setup lang="ts">
import { reconcileRack, mergeRackStatuses, type DtuHeartbeat, type RackEvent } from '../../utils/rackUpdates';
import { openAuthenticatedWebSocket } from '../../utils/realtime';
import { computed, onUnmounted, ref, watch, nextTick } from 'vue';
import { ElMessage } from 'element-plus';
import { useRackViewport, zoomAt } from '../../composables/useRackViewport';
import WorkbenchLayout from '../WorkbenchLayout.vue';
import MultiRackCanvas from './MultiRackCanvas.vue';
import RackLinkPlanningPanel from './RackLinkPlanningPanel.vue';
import http from '../../api/http';
import { readApiErrorMessage } from '../../utils/apiError';
import { formatDateTime } from '../../utils/opsMonitor';
import { rackLabel, sourceLabel, type Cascade, type Domains } from '../../types/rackDomains';
import type { PortLink, PortStatus, RackVisualizationSnapshot } from '../../types/rackVisualization';

const props = defineProps<{
  view:string; domains:Domains; ids:number[]; dtu?:number; canOperate:boolean;
  floors:{id:number;buildingId:number;name:string}[];
  rooms:{id:number;floorId:number;name:string;code?:string}[];
}>();
const emit = defineEmits<{ change:[ids:number[]]; locate:[rack:number,port?:number,device?:number]; scope:[id?:number] }>();
const snapshots = ref<RackVisualizationSnapshot[]>([]);
const cascades = ref<Cascade[]>([]);
const stale = ref('');
const disconnected = ref(false);
const loading = ref(false);
const first = ref<number>();
const selected = ref<number>();
const selectedPort = ref<number>();
const selectedDevice = ref<number>();
const search = ref('');
const layout = ref<InstanceType<typeof WorkbenchLayout>>();
const canvas = ref<InstanceType<typeof MultiRackCanvas>>();
const inspector = ref<HTMLElement>();
function reveal() {
  layout.value?.revealInspector(true);
  nextTick(() => inspector.value?.parentElement?.scrollTo(0, 0));
}
const planner = ref<InstanceType<typeof RackLinkPlanningPanel>>();
const candidates = computed(()=>{
  const building=props.domains.racks.find(r=>r.rack_id===props.ids[0])?.building_id;
  return props.domains.racks.filter(r=>(!building || r.building_id===building) && r.path.includes(search.value))
    .sort((a,b)=>Number(props.ids.includes(b.rack_id))-Number(props.ids.includes(a.rack_id)));
});
const buses=computed(()=>cascades.value.filter(c=>!props.dtu || c.summary.dtuId===props.dtu));
const chosenBus = ref<number>();
const bus = computed(() => buses.value.find(b => b.summary.dtuId === chosenBus.value) || buses.value[0]);
const b = computed(() => bus.value?.summary);
const boundary = computed(() => bus.value?.cascadeBoundary);
const controller = computed(() => props.domains.controllers.find(c => c.id === bus.value?.summary.dtuId));
const topology = ref<HTMLElement>();
const graph = ref<HTMLElement>();
const scale = ref(1);
const { handlers } = useRackViewport(topology);
const stats = computed(() => {
  const panels = bus.value?.summary.panels || [];
  const online = panels.filter(p => p.communication === 'ONLINE').length;
  const offline = panels.filter(p => p.communication === 'OFFLINE').length;
  const cabinets = new Set([controller.value?.rack_id, ...panels.map(p => p.rack_id)].filter(Boolean));
  return { online, offline, unknown: panels.length - online - offline, racks: cabinets.size };
});
function zoomBus(event: WheelEvent) {
  if (topology.value && graph.value) {
    void zoomAt(event, topology.value, graph.value, scale.value, 0.4, 3, value => scale.value = value);
  }
}
watch(() => bus.value?.summary.dtuId, () => {
  scale.value = 1;
  topology.value?.scrollTo(0, 0);
});
const devices=computed(()=>snapshots.value.flatMap(s=>s.deviceDetails));
const detail=computed(()=>devices.value.find(d=>d.device.id===selectedDevice.value));
const activePort = computed(() => detail.value?.ports.find(p => p.id === selectedPort.value));
const links=computed(()=>[...new Map(snapshots.value.flatMap(s=>s.plannedLinks).map(l=>[l.id,l])).values()]);
const link=computed(()=>links.value.find(l=>l.id===selected.value));
const active=computed(()=>snapshots.value.find(s=>s.plannedLinks.some(l=>l.id===selected.value))
  || snapshots.value.find(s=>s.devices.some(d=>d.id===selectedDevice.value)) || snapshots.value[0]);
const focus=computed(()=>active.value && ({...active.value,deviceDetails:devices.value,plannedLinks:links.value}));
function controllerRack(id: number, name?: string) {
  return rackLabel(props.domains, props.domains.controllers.find(c => c.id === id)?.rack_id, name) || '未上架';
}
function panelRack(bus: Cascade['summary'], position: number) {
  const panel = bus.panels.find(p => p.position === position);
  return rackLabel(props.domains, panel?.rack_id, panel?.panel_rack) || '位置未知';
}
const labels: Record<string,string>={ONLINE:'在线',OFFLINE:'离线',UNKNOWN:'未知',UNREACHABLE:'上级不可达'};
const heartbeats = ref<Record<number, DtuHeartbeat>>({});
let loadVersion = 0;
let request: AbortController | undefined;
async function load(background=false) {
  if (background && request) return;
  loadVersion++;
  request?.abort();
  const current = new AbortController();
  request=current;
  loading.value=!background && !snapshots.value.length;
  try {
    const [data,bus]=await Promise.all([
      props.view==='multi' && props.ids.length ? http.get<RackVisualizationSnapshot[]>('/racks/snapshots',
        {params:{rackIds:props.ids.join(',')}, signal:current.signal}) : Promise.resolve({data:[]}),
      http.get<Cascade[]>('/dtu-ports/cascades',{signal:current.signal})
    ]);
    if(current.signal.aborted) return;
    if (!Array.isArray(bus.data)) throw new Error('Invalid cascade response');
    snapshots.value=reconcileRack(snapshots.value, [...data.data].sort((a,b)=>props.ids.indexOf(a.rack.id)-props.ids.indexOf(b.rack.id)));
    cascades.value=reconcileRack(cascades.value, bus.data);
    stale.value='';
    if(first.value && !devices.value.some(d=>d.ports.some(p=>p.id===first.value && !p.planned_link_id))) {
      first.value=undefined;
      planner.value?.startEndpoint();
    }
    if ((selected.value && !link.value) || (selectedPort.value && !context(selectedPort.value))) {
      selected.value=selectedPort.value=selectedDevice.value=undefined;
      layout.value?.collapseInspector();
    }
  } catch(error) {
    if(current.signal.aborted) return;
    first.value=undefined;
    stale.value=readApiErrorMessage(error,'读取失败')+'，数据可能已过期';
  } finally {
    if(request===current) {request=undefined;loading.value=false;}
  }
}
watch([()=>props.ids.join(','),()=>props.view,()=>props.dtu],()=>{
  layout.value?.collapseInspector();
  search.value='';
  if(!devices.value.some(d=>props.ids.includes(d.device.rackId!) && d.ports.some(p=>p.id===first.value))) {
    first.value=undefined;
    planner.value?.startEndpoint();
  }
  snapshots.value=snapshots.value.filter(s=>props.ids.includes(s.rack.id));
  selected.value=selectedDevice.value=selectedPort.value=undefined;
  void load();
},{immediate:true});
watch(()=>props.canOperate,()=>first.value=undefined);
// Subscribe only to visible physical racks. Cross-rack links belong to one snapshot.
watch([() => props.ids.join(','), () => props.view], (_, __, cleanup) => {
  if (props.view !== 'multi') return;
  const sockets = new Set<WebSocket>();
  const retries = new Set<number>();
  const offline = new Set<number>();
  const changed = new Set<number>();
  let disposed = false;
  let structural = false;
  let busy = false;
  let timer: number | undefined;
  function schedule(id: number, full: boolean) {
    changed.add(id);
    structural ||= full;
    if (!timer && !busy) timer = window.setTimeout(flush, 200);
  }
  async function flush() {
    timer = undefined;
    if (disposed) return;
    if (request) {
      timer = window.setTimeout(flush, 200);
      return;
    }
    const ids = [...changed];
    const full = structural || !!stale.value;
    changed.clear();
    structural = false;
    busy = true;
    const version = loadVersion;
    try {
      if (full) await load(true);
      else await Promise.all(ids.map(async id => {
        const [statuses, plans] = await Promise.all([
          http.get<PortStatus[]>(`/racks/${id}/port-statuses`),
          http.get<PortLink[]>(`/racks/${id}/planned-links`)
        ]);
        if (disposed || version !== loadVersion) return;
        const snapshot = snapshots.value.find(s => s.rack.id === id);
        if (!snapshot) return;
        mergeRackStatuses(snapshot, statuses.data);
        const existing = new Map(links.value.map(l => [l.id, l]));
        for (const plan of plans.data) {
          const link = existing.get(plan.id);
          if (link) reconcileRack(link, plan);
        }
      }));
    } catch (error) {
      if (!disposed && version === loadVersion) stale.value = readApiErrorMessage(error, '状态更新失败') + '，数据可能已过期';
    } finally {
      busy = false;
      if (!disposed && changed.size) timer = window.setTimeout(flush, 200);
    }
  }
  async function subscribe(id: number, reconnect = false) {
    function retry() {
      if (disposed) return;
      offline.add(id);
      disconnected.value = true;
      const t = window.setTimeout(() => { retries.delete(t); void subscribe(id, true); }, 3000);
      retries.add(t);
    }
    try {
      const socket = await openAuthenticatedWebSocket(`/ws/racks?rackId=${id}`);
      if (disposed) { socket.close(); return; }
      sockets.add(socket);
      socket.onopen = () => {
        if (disposed) return;
        offline.delete(id);
        disconnected.value = offline.size > 0;
        if (reconnect) schedule(id, true);
      };
      socket.onmessage = message => {
        if (disposed) return;
        const event: RackEvent = JSON.parse(message.data);
        if (event.rackId !== id) return;
        if (event.type === 'DTU_HEARTBEAT') {
          const heartbeat = event.data as DtuHeartbeat;
          heartbeats.value[heartbeat.dtuId] = heartbeat;
        } else if (event.type === 'PORT_STATUS_CHANGED') {
          const snapshot = snapshots.value.find(s => s.rack.id === id);
          if (snapshot) mergeRackStatuses(snapshot, [event.data as PortStatus]);
        } else schedule(id, ['RACK_STATUS_SNAPSHOT','LINK_CHANGED'].includes(event.type));
      };
      socket.onclose = () => { sockets.delete(socket); retry(); };
    } catch { retry(); }
  }
  props.ids.forEach(id => void subscribe(id));
  cleanup(() => {
    disposed = true;
    disconnected.value = false;
    window.clearTimeout(timer);
    retries.forEach(t => window.clearTimeout(t));
    sockets.forEach(s => s.close());
  });
}, { immediate: true });
let ticks = 0;
const timer = window.setInterval(() => {
  if (props.view !== 'multi' || disconnected.value || stale.value || ++ticks % 8 === 0) void load(true);
}, 15000);
onUnmounted(()=>{request?.abort();window.clearInterval(timer);});
defineExpose({ load });
function reorder(i:number, destination = i-1) {
  const ids=[...props.ids];
  if (i<0 || destination<0 || i===destination) return;
  ids.splice(destination,0,...ids.splice(i,1));
  emit('change',ids);
}
async function locateLink(link: PortLink) {
  select(link);
  await nextTick();
  canvas.value?.locate(link);
}
function select(l:PortLink) {
  reveal();
  selectedDevice.value=selectedPort.value=undefined;
  canvas.value?.followSelection(l.id);
  selected.value=l.id;
  first.value=undefined;
}
function device(id:number) {
  selectedDevice.value=id;
  selectedPort.value=selected.value=undefined;
  reveal();
}
function context(id:number) { return devices.value.find(d=>d.ports.some(p=>p.id===id)); }
async function port(id:number) {
  const target=context(id);
  if(!target) return;
  const occupied=links.value.find(l=>l.port_a_id===id || l.port_b_id===id);
  if (occupied) return select(occupied);
  device(target.device.id);
  selectedPort.value=id;
  if(!props.canOperate || stale.value || loading.value) return;
  if(!first.value || first.value===id) {
    first.value=first.value===id ? undefined : id;
    planner.value?.startEndpoint(first.value);
    return;
  }
  const anchor=first.value;
  await nextTick();
  try {
    const {data}=await http.post('/racks/'+active.value?.rack.id+'/planned-links/precheck',{portAId:anchor,portBId:id});
    if(first.value===anchor && selectedPort.value===id && !stale.value && !loading.value && props.canOperate) await planner.value?.openForPorts(data.switchPortId,data.panelPortId);
  } catch(error) { ElMessage.error(readApiErrorMessage(error,'端口预检失败')); }
  finally { if(first.value===anchor) first.value=undefined; }
}
</script>
<template>
  <WorkbenchLayout ref="layout" inspector-initially-hidden view="rack-collaboration" :inspector-available="view==='multi' && !!focus" :navigation-width="210" :inspector-width="294">
    <template #navigation>
      <div class="nav">
        <strong>{{ view==='multi'?'协同机柜 · 最多 8 柜':'控制器' }}</strong>
        <el-input v-model="search" clearable placeholder="搜索位置或控制器" />
        <template v-if="view==='multi'">
          <div v-for="(id,i) in ids" :key="id" class="order" draggable="true"
            @dragstart="$event.dataTransfer?.setData('application/x-rack',String(id))"
            @dragover.prevent @drop.prevent="reorder(ids.indexOf(Number($event.dataTransfer?.getData('application/x-rack'))),i)">
            {{ i+1 }} · {{ rackLabel(domains,id) }}
            <el-button v-if="i" link @click="reorder(i)">上移</el-button>
          </div>
          <el-checkbox-group :model-value="ids" :max="8" @change="emit('change',$event.map(Number))">
            <div v-for="r in candidates" :key="r.rack_id" class="choice">
              <el-checkbox :value="r.rack_id">{{ rackLabel(domains,r.rack_id) }}</el-checkbox>
              <small>{{ r.path }}</small>
              <small v-for="m in domains.members.filter(m=>m.rack_id===r.rack_id)" :key="m.dtu_id">{{ m.code }} · {{ sourceLabel(m) }}
                <span v-if="heartbeats[m.dtu_id]"> · {{ labels[heartbeats[m.dtu_id].onlineStatus] }} {{ formatDateTime(heartbeats[m.dtu_id].heartbeatTime) }}</span></small>
            </div>
          </el-checkbox-group>
        </template>
        <template v-else>
          <button v-for="{summary:b} in buses.filter(b=>b.summary.code.includes(search))" :key="b.dtuId"
            class="bus-choice" :aria-pressed="b.dtuId===bus?.summary.dtuId" @click="chosenBus=b.dtuId">
            <b>{{ b.code }}</b>
            <span class="status" :class="b.dtuStatus">{{ labels[b.dtuStatus] || '未知' }}</span>
            <small>{{ controllerRack(b.dtuId,b.controller.rack) }} · {{ b.panels.length }} 台面板</small>
          </button>
        </template>
      </div>
    </template>
    <template #tools>
      <span v-if="stale" class="warning" role="alert">{{ stale }}</span>
      <span v-else-if="disconnected">实时连接中断，正在重连</span>
      <span v-if="view==='multi'">当前 {{ snapshots.length }} 柜 · DTU {{ devices.filter(d=>d.device.deviceType==='DTU').length }} · 面板 {{ devices.filter(d=>d.device.deviceType==='ELECTRONIC_PATCH_PANEL').length }} · 交换机 {{ devices.filter(d=>d.device.deviceType==='SWITCH').length }} · 跨柜规划 {{ links.filter(l=>l.crossRack).length }}</span>
      <span v-else>RS-485 单总线 · {{ buses.length }} 台控制器 · 按上报位置排序
        <el-button-group size="small">
          <el-button @click="scale=Math.max(0.4, scale-0.2)">−</el-button>
          <el-button @click="scale=1">{{ Math.round(scale*100) }}%</el-button>
          <el-button @click="scale=Math.min(3, scale+0.2)">＋</el-button>
        </el-button-group>
      </span>
      <el-button v-if="link" link type="primary" @click="selected=undefined; layout?.collapseInspector()">取消高亮</el-button>
      <el-button v-if="first" link type="primary" @click="first=undefined; planner?.startEndpoint()">已选 {{ context(first)?.device.deviceId }} · 取消选端</el-button>
    </template>
    <div class="body" v-loading="loading">
      <MultiRackCanvas ref="canvas" v-if="view==='multi' && snapshots.length" :snapshots="snapshots" :domains="domains" :cascades="cascades" :links="links"
        :first="first" :selected="selected" :device="selectedDevice" :port="selectedPort"
        @port="port" @device="device" @select="select" @locate="id=>emit('locate',id)" />
      <el-empty v-else-if="view==='multi'" description="请选择协同机柜" />
      <template v-else>
        <el-empty v-if="!buses.length" description="暂无可见级联数据" />
        <section v-if="bus && b" class="bus">
          <header class="controller">
            <strong>{{ b.code }}</strong>
            <span class="status" :class="b.dtuStatus">{{ labels[b.dtuStatus] || '未知' }}</span>
            <span>{{ controllerRack(b.dtuId,b.controller.rack) }} {{ b.controller.startU ? 'U'+b.controller.startU : '' }}</span>
            <span>配线架 {{ b.panels.length }} · 在线 {{ stats.online }} · 离线 {{ stats.offline }} · 未知或不可达 {{ stats.unknown }} · 关联柜 {{ stats.racks }}</span>
            <router-link to="/workbench/dtu-monitor">查看 DTU 监控</router-link>
            <el-button link type="primary" @click="emit('scope',b.dtuId)">管理范围</el-button>
          </header>
          <p v-if="!bus.orderConfirmed || bus.warning" class="warning">{{ bus.warning || '物理相邻关系未确认' }}{{ !bus.orderConfirmed ? ' · 仅展示控制归属' : '' }}</p>
          <p v-if="boundary" class="warning">疑似故障边界 · {{ boundary.lastOnline || 'DTU' }} → {{ boundary.firstAffected }}
            （{{ boundary.lastOnline ? panelRack(b,boundary.lastOnline) : controllerRack(b.dtuId,b.controller.rack) }} → {{ panelRack(b,boundary.firstAffected) }}），影响至位置 {{ boundary.end }}</p>
          <div ref="topology" class="topology" v-on="handlers" @wheel="zoomBus">
            <div class="graph-space">
              <div ref="graph" class="graph" :style="{ zoom: scale }">
                <button class="station host" :disabled="!controller?.rack_id"
                  @click="controller?.rack_id && emit('locate',controller.rack_id,undefined,b.controller.deviceId || controller.device_id)">
                  <small>DTU · 控制器</small>
                  <img src="/device-panels/default-dtu-1u-front.png" alt="DTU" draggable="false" />
                  <b>{{ b.code }}</b>
                  <span class="status" :class="b.dtuStatus">{{ labels[b.dtuStatus] || '未知' }}</span>
                  <span>{{ controllerRack(b.dtuId,b.controller.rack) }} {{ b.controller.startU ? '/ U'+b.controller.startU : '' }}</span>
                </button>
                <span v-if="!b.panels.length">暂无面板上报</span>
                <button v-for="(p,i) in b.panels" :key="p.id || 'gap-'+i" class="station node"
                  :class="{confirmed:bus.orderConfirmed, fault:boundary && boundary.firstAffected===p.position}"
                  :disabled="!p.rack_id" @click="p.rack_id && emit('locate',p.rack_id,undefined,p.device_id)">
                  <small>位置 {{ p.position ?? '未确认' }} · 地址 {{ p.address ?? '未知' }}</small>
                  <img v-if="p.panel_id || p.device_id" src="/device-panels/default-panel-1u-24-front.png" alt="电子配线架" draggable="false" />
                  <b>{{ p.panel_id || '面板未知' }}</b>
                  <span class="status" :class="p.communication">{{ labels[p.communication] || '未知' }}</span>
                  <small v-if="p.register_missing || p.runtime_missing">{{ p.register_missing?'注册缺报':'运行缺报' }}</small>
                  <span>{{ p.rack_id ? rackLabel(domains,p.rack_id,p.panel_rack) : p.device_id?'未上架':'位置未知' }} {{ p.start_u ? '/ U'+p.start_u : '' }}</span>
                </button>
              </div>
            </div>
          </div>
        </section>
      </template>
    </div>
    <template #inspector>
      <div v-if="view==='multi' && focus" ref="inspector" class="inspect">
        <el-button link class="close-inspector" @click="layout?.collapseInspector()">收起</el-button>
        <b>{{ detail?.device.deviceId || rackLabel(domains,focus.rack.id,focus.rack.name) }}</b>
        <p v-if="detail">{{ rackLabel(domains,active?.rack.id,active?.rack.name) }} / U{{ detail.device.startU }} · {{ detail.device.dtuCode ? '实控 '+detail.device.dtuCode : '默认域 '+domains.racks.find(r=>r.rack_id===detail?.device.rackId)?.domain_label }}</p>
        <p v-if="activePort">端口 {{ activePort.port_name }}</p>
        <p v-if="activePort?.rfid"><strong class="warning">{{ activePort.rfid.warning }}</strong>
          实测 {{ activePort.rfid.uid || '—' }} · 期望 {{ activePort.rfid.expectedUid || '—' }}</p>
        <p v-if="link">规划 #{{ link.id }} · {{ rackLabel(domains,link.switchRackId,link.switchRackName) }} → {{ rackLabel(domains,link.panelRackId,link.panelRackName) || link.info_point_code }}
          <el-button v-if="link.switchRackId" link type="primary" @click="emit('locate',link.switchRackId,link.port_a_id)">定位交换机</el-button>
          <el-button v-if="link.crossRack" link type="primary" @click="emit('locate',link.panelRackId!,link.port_b_id!)">定位配线架</el-button></p>
      </div>
    </template>
  </WorkbenchLayout>
  <section v-if="view==='multi' && focus" class="rack-ledger" aria-label="链路台账">
        <RackLinkPlanningPanel ref="planner" explicit-selection :rack-id="focus.rack.id" :snapshot="focus" :domains="domains" :floors="floors" :rooms="rooms"
          :can-operate="canOperate && !stale && !loading" :selected-link-id="selected" @link-select="locateLink" @refresh="load()" />
  </section>
</template>
<style scoped>
.close-inspector{float:right}
.body{height:100%;min-height:0;overflow:auto}
.nav,.inspect,.body section{padding:12px;font-size:13px}
.nav,.choice{display:flex;flex-direction:column;gap:8px}
.choice,.order{padding:6px;border-bottom:1px solid var(--el-border-color-lighter)}
small{color:var(--spp-text-muted)}
.warning{color:var(--el-color-warning-dark-2)}
.controller{display:flex;flex-wrap:wrap;align-items:center;gap:12px;padding:12px 16px;border-radius:6px;background:var(--el-fill-color-light)}
.controller strong{font-size:16px}
.controller a{color:var(--el-color-primary);text-decoration:none}
.controller a:hover{text-decoration:underline}
.controller button{margin-left:auto}
.bus-choice,.station{border:1px solid var(--el-border-color);border-radius:8px;background:white;color:inherit;font:inherit;cursor:pointer}
.bus-choice{display:flex;gap:8px;flex-wrap:wrap;justify-content:space-between;text-align:left;padding:10px}
.bus-choice[aria-pressed=true],.station:enabled:hover{border-color:var(--el-color-primary);background:var(--el-color-primary-light-9)}
.bus{display:flex;flex-direction:column;gap:10px;height:100%}
.bus .warning{background:#fff7dc;color:#855308;padding:6px 12px;margin:0;border-radius:5px}
.topology{flex:1;min-height:0;overflow:auto;overflow-anchor:none;cursor:grab;user-select:none;background:radial-gradient(#d6e1ee 1px,transparent 1px) 0 0/18px 18px,#f6f9fd}
.graph-space{display:flex;width:max-content;min-width:100%;min-height:100%;align-items:center;justify-content:center;padding:24px}
.graph{display:flex;gap:64px;align-items:center}
.station{position:relative;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:12px;width:226px;min-height:194px;padding:14px;overflow-wrap:anywhere;box-shadow:0 3px 10px #24436a0d}
.station:disabled{cursor:default}
.station img{width:100%;object-fit:contain}
.station b{font-size:16px}
.host{border-top:4px solid #2364c5}
.status{display:inline-flex;align-items:center;gap:6px}
.status:before{content:"";width:8px;height:8px;border-radius:50%;background:currentColor}
.confirmed:before{content:"";position:absolute;right:100%;width:66px;top:50%;border-top:3px solid #16877f}
.fault,.fault:before{border-color:var(--el-color-warning)}
.fault:before{border-top-style:dashed}
.UNREACHABLE{color:var(--el-color-warning-dark-2)}
.ONLINE{color:var(--el-color-success-dark-2)}
.OFFLINE{color:var(--el-color-danger)}
.choice :deep(.el-checkbox){height:auto;white-space:normal;overflow-wrap:anywhere}
</style>
