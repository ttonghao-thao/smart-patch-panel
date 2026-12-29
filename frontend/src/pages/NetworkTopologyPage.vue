<script setup lang="ts">
import { isPassivePanelType } from '../utils/panelModel';
import MenuLink from '../components/MenuLink.vue';
import { useRoute, useRouter } from 'vue-router'
import { computed, onMounted, onUnmounted, ref, shallowRef, watch } from 'vue';
import http from '../api/http';
import WorkbenchLayout from '../components/WorkbenchLayout.vue';
import TopologyCanvas from '../components/topology/TopologyCanvas.vue';
import OpsTime from '../components/operations/OpsTime.vue';
import { errorText, queryId } from '../utils/operations';
import { linkLabel } from '../utils/linkHealth';
import { assetKindLabel, kinds, layout, levels, location, pointProjection, project, roaming, views, type Graph, type View } from '../utils/networkTopology';

const route = useRoute(), router = useRouter();
const workbench = ref<InstanceType<typeof WorkbenchLayout>>();
const focus = computed(() => queryId(route.query.infoPointId) ? 'point:'+route.query.infoPointId : '');
const graph = shallowRef<Graph>({nodes:[],paths:[],wirelessStatus:'PENDING'});
const moves = ref<ReturnType<typeof roaming>>([]);
const view = ref<View>('combined');
const domain = ref<number>();
const vlan=ref(''), age=ref<number>(), kind=ref('')
const query = ref(String(useRoute().query.q||'')), scope = ref(''), issues = ref(false);
const expanded = ref(new Set<string>()), all = ref(false);
const selected = ref(''), pathId = ref(''), edge = ref<string[]>([]);
const failure = ref(''), loading = ref(false), updated = ref(''), interval = ref(30);
const wireless:Record<string,string> = {
  CREDENTIAL_ERROR:'AC 凭据不可用', DISABLED:'未配置 AC', INCOMPLETE:'AC 配置不完整', READY:'AC 已采集', NO_EVIDENCE:'AC 未返回关联记录',
  PENDING:'等待 AC 采集', STALE:'AC 数据过期', FAILED:'AC 采集失败，请核对管理网、SNMP 权限及 CAPWAP 支持'
};
let timer:number, request:AbortController | undefined;
async function refresh() {
  request?.abort();
  const current = request = new AbortController();
  loading.value = true;
  try {
    const result = await http.get<Graph>('/nms/topology/graph',{params:{expanded:true},signal:current.signal});
    if (current.signal.aborted) return;
    const changes = roaming(graph.value,result.data);
    if (changes.length) moves.value = [...changes,...moves.value].slice(0,10);
    graph.value = result.data;
    if (!focus.value && selected.value && !graph.value.nodes.some(n=>n.id===selected.value)) clearSelection();
    updated.value = new Date().toLocaleTimeString();
    failure.value = '';
  } catch (e) {
    if (!current.signal.aborted) failure.value = errorText(e);
  } finally {
    if (!current.signal.aborted) loading.value = false;
  }
}
watch(interval,seconds=>{
  clearInterval(timer);
  if (seconds) timer=window.setInterval(()=>{ if (!document.hidden && !loading.value) void refresh(); },seconds*1000);
},{immediate:true});
onMounted(refresh);
onUnmounted(()=>{ clearInterval(timer); request?.abort(); });
interface Branch { id:string; label:string; children:Branch[] }
const tree = computed(()=>{
  const root:Branch = {id:'',label:'全部范围',children:[]};
  const index = new Map<string,Branch>();
  for (const n of graph.value.nodes) {
    let parent = root;
    for (const level of levels) {
      if (!n[level]) continue;
      const id = level+':'+n[`${level}_id`];
      if (!index.has(id)) {
        const item = {id,label:n[level]!,children:[]};
        parent.children.push(item);
        index.set(id,item);
      }
      parent = index.get(id)!;
    }
  }
  return [root];
});
const filtered=computed(()=>{
  const g=graph.value
  if(!vlan.value && !age.value && !kind.value) return g
  const types=new Map(g.nodes.map(n=>[n.id,n.kind]))
  const paths=g.paths.filter(p=>(!vlan.value || p.detail.vlan===vlan.value)
    && (!kind.value || p.nodes.some(id=>types.get(id)===kind.value))
    && (!age.value || p.detail.observed_at && Date.parse(p.detail.observed_at)>=Date.now()-age.value*60000))
  const used=new Set(paths.flatMap(p=>p.nodes))
  return {...g,paths,nodes:g.nodes.filter(n=>used.has(n.id))}
})
const data = computed(()=>focus.value ? pointProjection(graph.value,focus.value) : project(filtered.value,view.value,scope.value,query.value.trim(),issues.value,domain.value));
const asset = computed(()=>data.value.byId.get(selected.value));
const paths = computed(()=>data.value.paths.filter(p=>edge.value.length ? edge.value.includes(p.id) : p.nodes.includes(selected.value)));
const impact = computed(()=>{
  const related = new Set(paths.value.flatMap(p=>p.nodes));
  const terminals = new Set<string>();
  let points=0;
  for (const id of related) {
    const n = data.value.byId.get(id);
    if (n?.kind==='POINT') points++;
    if (n?.kind==='MAC') terminals.add(n.identity || n.name);
  }
  return { points,terminals:terminals.size,alerts:new Set(paths.value.map(p=>p.detail.alert_id).filter(Boolean)).size };
});
const path = computed(()=>paths.value.find(p=>p.id===pathId.value) || (paths.value.length===1 ? paths.value[0] : undefined));
const detail = computed(()=>path.value?.detail);
const passivePath = computed(() => path.value?.nodes.some(id => isPassivePanelType(data.value.byId.get(id)?.type_code)));
const root = computed(()=>data.value.byId.get(path.value?.nodes[0] || ''));
const scene = computed(()=>layout(data.value,expanded.value,!!focus.value || all.value || !!query.value.trim() || issues.value,path.value));
const stats = computed(()=>{
  const counts = new Map<string,Set<string>>();
  for (const n of data.value.nodes) {
    if (!counts.has(n.kind)) counts.set(n.kind,new Set());
    counts.get(n.kind)!.add(n.kind==='MAC'?(n.identity||n.name):n.id);
  }
  return [...counts].map(([k,v])=>({name:kinds[k as keyof typeof kinds],count:v.size}));
});
function clearSelection() {
  selected.value=''; edge.value=[]; pathId.value='';
}
watch([view,scope,query,issues,domain,vlan,kind,age],clearSelection,{flush:"sync"});
let previous: { selected:string; pathId:string; edge:string[]; view:View } | undefined;
watch([focus,()=>route.query.locate], ([id])=>{
  if (id) {
    previous ??= { selected:selected.value, pathId:pathId.value, edge:edge.value, view:view.value };
    view.value='combined';
    clearSelection();
    selected.value=String(id);
    workbench.value?.revealInspector();
  } else if (previous) {
    view.value=previous.view;
    selected.value=previous.selected;
    pathId.value=previous.pathId;
    edge.value=previous.edge;
    previous=undefined;
  }
},{immediate:true});
onMounted(()=>{ if(focus.value) workbench.value?.revealInspector(); });
function leaveFocus() {
  void router.replace({query:{...route.query,infoPointId:undefined,locate:undefined}});
}
function pick(id:string) {
  clearSelection();
  selected.value=id;
  if (focus.value) return;
  if (expanded.value.has(id)) expanded.value.delete(id);
  else expanded.value.add(id);
}
function pickEdge(ids:string[]) {
  clearSelection();
  edge.value=ids;
  pathId.value=ids[0];
}
function collapse() {
  clearSelection(); all.value=false; expanded.value.clear(); query.value=''; issues.value=false; vlan.value=''; kind.value=''; age.value=undefined;
}
</script>

<template>
  <section data-workbench-page class="network">
    <el-alert v-if="failure" type="error" :closable="false" :title="failure+(updated?' · 正在显示上次快照':'')" />
    <WorkbenchLayout ref="workbench" view="network-topology" :navigation-width="198" :inspector-width="286">
      <template #tools>
        <div v-if="focus" class="tools">
          <b>综合 · 定位信息点 {{ data.byId.get(focus)?.name }}</b>
          <MenuLink :to="{path:'/info-points',query:{infoPointId:route.query.infoPointId}}">信息点管理</MenuLink>
          <el-button @click="leaveFocus">返回原视图</el-button>
          <el-button :loading="loading" @click="refresh">刷新</el-button>
        </div>
        <div v-else class="tools">
          <el-radio-group v-model="view" size="small">
            <el-radio-button v-for="(label,key) in views" :key="key" :value="key">{{ label }}</el-radio-button>
          </el-radio-group>
          <el-input v-model="query" style="width:195px" placeholder="设备、端口、IP、MAC" clearable />
          <el-checkbox v-model="issues">只看异常</el-checkbox>
          <el-button link type="primary" @click="all=true">展开全部</el-button>
          <el-button link @click="collapse">收起</el-button>
          <el-select v-model="interval" style="width:95px" aria-label="自动刷新">
            <el-option v-for="s in [0,10,30,60,120]" :key="s" :value="s" :label="s?s+' 秒':'手动'" />
          </el-select>
          <el-button :loading="loading" @click="refresh">刷新</el-button>
        </div>
      </template>
      <template #navigation>
        <aside v-if="focus">
          <h3>定位范围</h3>
          <strong>{{ data.byId.get(focus)?.name }}</strong>
          <p>{{ data.byId.has(focus) ? location(data.byId.get(focus)!) : "" }}</p>
          <p>{{ data.paths.length }} 条关联路径</p>
          <p v-for="s in stats" :key="s.name" class="stat"><span>{{ s.name }}</span><b>{{ s.count }}</b></p>
        </aside>
        <aside v-else>
          <h3>逻辑管理域</h3>
          <el-select v-model="domain" clearable filterable placeholder="全部 DTU">
            <el-option v-for="d in graph.nodes.filter(n=>n.kind==='DTU')" :key="d.id" :label="d.name" :value="Number(d.id.split(':')[1])" />
          </el-select>
          <h3>证据筛选</h3>
          <el-input v-model.trim="vlan" clearable placeholder="确定 VLAN" />
          <el-select v-model="kind" clearable placeholder="设备类型">
            <el-option v-for="(name,key) in kinds" :key="key" :value="key" :label="name" />
          </el-select>
          <el-select v-model="age" clearable placeholder="观测时效">
            <el-option v-for="n in [1,5,10,30]" :key="n" :value="n" :label="'最近 '+n+' 分钟'" />
          </el-select>
          <h3>位置范围</h3>
          <el-tree :data="tree" node-key="id" :default-expanded-keys="['']" highlight-current :expand-on-click-node="false"
            @node-click="(n:Branch)=>scope=n.id" />
          <h3>范围统计</h3>
          <div v-for="s in stats" :key="s.name" class="stat"><span>{{ s.name }}</span><b>{{ s.count }}</b></div>
          <p>含跨范围路径的对端。终端按观测标识去重。</p>
          <p>{{ wireless[graph.wirelessStatus] }}</p>
          <p>快照时间 {{ updated || '—' }}</p>
          <details v-if="moves.length && ['combined','access'].includes(view)">
            <summary>本页最近漫游</summary>
            <p v-for="(m,i) in moves" :key="i">{{ m.mac }}<br>{{ m.from }} → {{ m.to }}</p>
          </details>
        </aside>
      </template>
      <div class="center">
        <div class="legend"><span>● 正常</span><span>● 预警</span><span>● 异常</span><span>● 未知</span>
          <span v-if="view==='management'">RS-485 与 AC 管理关系</span>
          <template v-else><span>— 规划</span><span>··· FDB</span><span>– – 无线</span><span>— · 邻居</span></template>
        </div>
        <TopologyCanvas v-if="scene.nodes.length" :scene="scene" :focus="focus" :selected="selected" :path="path" :reset-key="[focus,route.query.locate,view,scope,query,issues,all,pathId,...expanded].join('|')" @select="pick" @edge="pickEdge" />
        <el-empty v-else :description="loading?'正在读取拓扑':failure?'拓扑读取失败':focus?'信息点已失效或当前拓扑中不存在':'当前范围无匹配拓扑'" />
      </div>
      <template #inspector>
        <aside>
          <h3 v-if="asset">{{ asset.name }} · {{ assetKindLabel(asset) }}</h3>
          <template v-if="asset">
            <p v-if="focus && !paths.length">暂无关联路径</p>
            <p>{{ location(asset) }} {{ asset.start_u ? asset.start_u+'U':'' }}</p>
            <p v-if="asset.status">设备状态 · {{ linkLabel(asset.status) }} <OpsTime :value="asset.observed_at" /></p>
            <p v-if="asset.ip_address">登记 IP · {{ asset.ip_address }}</p>
            <p v-if="asset.kind==='ACCESS'">{{ asset.code }} · {{ asset.mode }}<br>登记标识 {{ asset.registered_mac || '—' }}</p>
            <p v-if="asset.kind==='POINT'">信息点用途 · {{ asset.type_code || '未分类' }}<br>台账 MAC · {{ asset.registered_mac || '—' }}</p>
            <MenuLink v-if="asset.rack_id && asset.id.startsWith('device:')" :to="{path:'/racks',query:{rackId:asset.rack_id,deviceId:asset.id.split(':')[1]}}">机柜定位</MenuLink>
            <MenuLink v-if="asset.kind==='POINT'" :to="{path:'/building-workbench',query:{floorId:asset.floor_id,pointId:asset.id.split(':')[1]}}">楼层定位</MenuLink>
            <MenuLink v-if="asset.kind==='MAC'" :to="{path:'/nms/mac-monitor',query:{mac:asset.name}}">MAC 监控</MenuLink>
            <MenuLink v-if="asset.kind==='DTU'" to="/workbench/dtu-monitor">DTU 监控</MenuLink>
            <MenuLink v-if="asset.switch_id" :to="{path:'/nms/switch-ops',query:{switchId:asset.switch_id}}">交换机运维</MenuLink>
          </template>
          <p v-if="!asset && !paths.length">请选择节点或连线</p>
          <template v-if="paths.length">
            <h3>关联路径 · {{ paths.length }}</h3>
            <p v-if="view!=='management'">涉及 {{ impact.points }} 个信息点、{{ impact.terminals }} 个终端标识，{{ impact.alerts }} 条规划有关联告警。</p>
            <el-select v-if="paths.length>1" v-model="pathId" filterable placeholder="选择端口或终端">
              <el-option v-for="p in paths" :key="p.id" :value="p.id"
                :label="[p.detail.cross_rack?'跨柜':null,p.detail.source_port,p.detail.panel_port,p.evidence,data.byId.get(p.nodes[p.nodes.length-1])?.name].filter(Boolean).join(' / ')" />
            </el-select>
          </template>
          <template v-if="path && detail">
            <p>来源 · {{ path.evidence }} <OpsTime :value="detail.association_time || detail.observed_at" /></p>
            <div v-for="id in path.nodes" :key="id" class="step">
              <button @click="pick(id)">{{ data.byId.get(id)?.name }}</button>
              <small>{{ data.byId.has(id) ? location(data.byId.get(id)!) : '范围外对端' }}</small>
            </div>
            <p v-if="path.evidence==='MANUAL'">人工登记路径，尚需核对实测证据</p>
            <el-alert v-if="detail.conflict" type="warning" :closable="false" :title="detail.conflict" />
            <p v-if="detail.registered_device">同路径唯一登记匹配 · {{ data.byId.get(detail.registered_device)?.name }}</p>
            <p v-if="detail.interface_name">接口 · {{ detail.interface_name }}</p>
            <p v-if="detail.candidates">冲突来源 · {{ detail.candidates.join(' / ') }}</p>
            <p v-if="path.evidence==='WIRELESS'">CAPWAP 关联 · {{ detail.ap_identity }}{{ detail.manual_uplink ? ' · 人工登记上联' : detail.source_port ? '' : ' · 有线上联待确认' }}</p>
            <p v-if="path.evidence==='FDB'">仅确认端口学习到 MAC，无法据此确认终端类型、实际跳线或无线归属。</p>
            <p v-if="path.evidence==='FDB'">{{ detail.attachment }} · FDB #{{ detail.evidence_id }}<br>终端 IP {{ detail.endpoint_ips || '未获取' }}<br>网络域 {{ detail.scope || '未知' }} · VLAN {{ detail.vlan || detail.vlan_candidates && '候选 '+detail.vlan_candidates || '未知' }}</p>
            <p v-if="path.evidence==='LLDP'">网络邻接 · {{ detail.reciprocal?'双向':'单向' }} · 管理地址 {{ detail.management || '未获取' }}</p>
            <p v-if="detail.reciprocal">双方 LLDP 端口已交叉核对</p>
            <p v-if="detail.chassis">邻居 · {{ detail.chassis }} / {{ detail.remote_port || '—' }}</p>
            <p v-if="detail.station_ip || detail.station_type">{{ detail.station_type }} {{ detail.station_ip }}</p>
            <p v-if="path.evidence==='RS485'">地址 {{ detail.address ?? '—' }} · 级联位置 {{ detail.position ?? '—' }} · {{ linkLabel(detail.status) }}</p>
            <p v-if="detail.cross_rack">跨柜规划 · {{ detail.switch_path }} → {{ detail.panel_path }}<template v-if="!passivePath"> · 实控 {{ detail.link_domain }}</template></p>
            <template v-if="detail.source_port">
              <p>交换机口 {{ detail.source_port }} · {{ detail.oper_status || '未知' }}<br>{{ detail.role }}</p>
              <p v-if="detail.planned_link_id">规划 #{{ detail.planned_link_id }} · {{ linkLabel(detail.status) }}<br>
                <template v-if="passivePath">普通配线架口 {{ detail.panel_port }} · 普通跳线</template>
                <template v-else>{{ detail.panel_port ? '配线架口 '+detail.panel_port+' · '+linkLabel(detail.rfid) : '直连 · RFID 不适用' }}</template><br>{{ linkLabel(detail.diagnosis) }}</p>
              <p>交换机口总流量（Mbps）<br>入 {{ detail.in_mbps ?? '--' }} · 出 {{ detail.out_mbps ?? '--' }}<br>
                速率 {{ detail.speed_mbps ?? '--' }} · <OpsTime :value="detail.observed_at" /></p>
              <MenuLink v-if="root?.switch_id" :to="{path:'/nms/switch-ops',query:{switchId:root.switch_id,devicePortId:detail.device_port_id}}">端口详情</MenuLink>
              <MenuLink v-if="root?.switch_id" :to="{path:'/nms/vct',query:{switchId:root.switch_id,devicePortId:detail.device_port_id}}">VCT 检测</MenuLink>
              <MenuLink v-if="detail.planned_link_id" :to="{path:'/nms/link-health',query:{linkId:detail.planned_link_id}}">链路诊断</MenuLink>
              <MenuLink v-if="detail.alert_id" :to="{path:'/phase2/alerts',query:{alertId:detail.alert_id}}">关联告警</MenuLink>
            </template>
          </template>
        </aside>
      </template>
    </WorkbenchLayout>
  </section>
</template>

<style scoped>
.network {color:var(--spp-text);font-size:13px}
.tools,.legend {display:flex;align-items:center;flex-wrap:wrap;gap:8px}
.tools :deep(.el-button+.el-button) {margin:0}
aside,.center {background:var(--spp-surface);border:1px solid var(--spp-border);border-radius:10px;min-height:100%;box-sizing:border-box}
aside {padding:14px;overflow-wrap:anywhere}
.center {display:flex;flex-direction:column;height:100%;overflow:hidden}
.center :deep(.frame) {flex:1}
.legend {padding:12px;font-size:12px;color:var(--spp-text-muted);gap:14px}
.legend span:first-child {color:var(--spp-positive)}
.legend span:nth-child(2) {color:var(--spp-caution)}
.legend span:nth-child(3) {color:var(--spp-negative)}
.stat {display:flex;justify-content:space-between;padding:8px 0;border-bottom:1px solid var(--spp-border-subtle)}
h3 {font-size:14px;margin:20px 0 12px}
h3:first-child {margin-top:0}
p,small {display:block;line-height:1.7;color:var(--spp-text-muted)}
.step {padding:6px 10px;margin-top:8px;background:var(--spp-surface-muted);border-left:2px solid var(--spp-accent)}
.step button,a {color:var(--spp-accent);background:none;border:0;padding:0;cursor:pointer;margin-right:12px;overflow-wrap:anywhere}
</style>
