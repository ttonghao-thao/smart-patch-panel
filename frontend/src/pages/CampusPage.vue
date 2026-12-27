<script setup lang="ts">
import { computed, onMounted, onBeforeUnmount, ref, shallowRef } from 'vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import http from '../api/http';
import { onBeforeRouteLeave, useRoute } from 'vue-router';
import { canView } from '../utils/menuAccess';
import type { ScreenBuildingOption, ScreenOverview } from '../types/operationsScreen';
import CampusCanvas from '../components/CampusCanvas.vue';
import MenuLink from '../components/MenuLink.vue';
import { useAuthStore } from '../stores/auth';
import type { BuildingOption, Cable, Campus, CampusPath, CampusState, CampusSummary, XY } from '../types/campus';
import { newCable, touches } from '../utils/campus';
import { readApiErrorMessage } from '../utils/apiError';

const api = '/cad/campuses';
const auth = useAuthStore();
const stats = shallowRef<ScreenBuildingOption[]>([]);
const stat = computed(() => stats.value.find(s => s.id === buildings.value[selected.value]?.buildingId));
const alerts = computed(() => buildings.value.map(b => stats.value.find(s => s.id === b.buildingId)?.alert_count));
let poll: number | undefined;
async function refreshStats() {
  if (document.hidden || !canView(auth.user, '/screen')) return;
  try {
    stats.value = (await http.get<ScreenOverview>('/screen/overview')).data.buildings || [];
  } catch { stats.value = []; }
}
const plans = ref<CampusSummary[]>([]);
const plan = shallowRef<Campus>();
const options = ref<BuildingOption[]>([]);
const history = ref<{ version: number; operator: string; createdAt: string; published: boolean }[]>([]);
const busy = ref(false), error = ref(''), uploading = ref(false), reviewing = ref(useRoute().query.published === '1');
const replacing = ref(false);
const name = ref(''), layer = ref(''), file = ref<File>();
const tab = ref<'bind'|'route'|'view'>('view');
const selected = ref(-1), binding = ref<number>(), chosen = ref(-1);
const draft = ref<Cable>(newCable()), editing = ref(-1), candidates = ref<CampusPath[]>([]), index = ref(0);
const paths = computed(() => candidates.value[index.value]);
const buildings = computed(() => plan.value?.state.buildings || []);
const cables = computed(() => plan.value?.state.cables || []);
const segments = computed(() => [...(plan.value?.geometry.segments || []), ...(plan.value?.state.additions || [])]);
const query = computed(() => draft.value.query);
const drawing = ref<''|'outline'|'pipe'>(''), sketch = ref<XY[]>([]), outlineName = ref('');
const selectedCore = ref(0);
const coreDialog = ref(false), endpoint = ref<'a'|'z'>('a'), source = ref<'via'|'start'|'end'>('via');
const coreNames = { UNKNOWN: '未登记', USED: '在用', FREE: '空闲', RESERVED: '备用' };
const bound = computed(() => buildings.value.filter(b => b.buildingId != null).length);
const optionMap = computed(() => new Map(options.value.map(b => [b.id,b])));
const labels = computed(() => buildings.value.map((b,i) => optionMap.value.get(b.buildingId!)?.name || b.shape.label || '轮廓 ' + (i+1)));
const active = computed(() => cables.value.map((_,i) => i).filter(i => chosen.value >= 0 ? chosen.value === i :
  selected.value < 0 || touches(cables.value[i],selected.value)));
const focus = computed(() => tab.value === 'route' ? [query.value.a,query.value.z] :
  chosen.value >= 0 && cables.value[chosen.value] ? [cables.value[chosen.value].query.a,cables.value[chosen.value].query.z] : [selected.value]);
const used = computed(() => cables.value.some(c => touches(c,selected.value)));
const title = (c: Cable) => labels.value[c.query.a] + ' → ' + labels.value[c.query.z];
const preview = computed(() => tab.value === 'route' ? paths.value : undefined);
const suggestion = computed(() => options.value.find(o => o.name.trim() === buildings.value[selected.value]?.shape.label.trim()
  && !buildings.value.some(b => b.buildingId === o.id)));
const canEdit = computed(() => auth.canWrite && !reviewing.value);
const reviewCore = computed(() => tab.value === 'route' ? draft.value : cables.value[chosen.value]);
const clone = <T,>(v: T): T => JSON.parse(JSON.stringify(v));
const confirm = async (message: string) => ElMessageBox.confirm(message, '园区光缆', { type: 'warning', confirmButtonText: '确认' })
  .then(() => true, () => false);

const pending = computed(() => sketch.value.length > 0 || (tab.value === 'route' &&
  (draft.value.code !== '' || query.value.a >= 0 || query.value.z >= 0)));
async function discard() {
  return !pending.value || await confirm('尚有未保存的绘制或光缆编辑，放弃这些修改？');
}
async function navigate(t: typeof tab.value) {
  if (t !== tab.value && await discard()) switchTab(t);
}
function swapEnds() {
  const q = query.value;
  [q.a, q.z] = [q.z, q.a];
  [q.start, q.end] = [q.end, q.start];
  for (const core of draft.value.cores) [core.aPort, core.zPort] = [core.zPort, core.aPort];
  void propose();
}
onBeforeRouteLeave(discard);

async function run(fn: () => Promise<void>) {
  if (busy.value) return;
  error.value = '';
  busy.value = true;
  try { await fn(); }
  catch (e) {
    error.value = readApiErrorMessage(e, { fallback: '操作失败，请刷新后重试', serverError: '服务忙或转换失败，请检查转换器及共享目录后重试' });
    ElMessage.error(error.value);
  } finally { busy.value = false; }
}
async function refreshBuildings() {
  options.value = (await http.get<{ records: BuildingOption[] }>('/buildings/options')).data.records;
}
function selectBuilding(i: number) {
  if (tab.value === 'route') {
    if (buildings.value[i]?.buildingId == null) return ElMessage.warning('请先在楼栋关联中绑定该建筑');
    if (query.value[endpoint.value === 'a' ? 'z' : 'a'] === i) return ElMessage.warning('请选择不同的楼栋');
    query.value[endpoint.value] = i;
    endpoint.value = endpoint.value === 'a' ? 'z' : 'a';
    changeEnds();
    return;
  }
  chosen.value = -1;
  selected.value = i;
  binding.value = buildings.value[i]?.buildingId ?? suggestion.value?.id;
}
function switchTab(t: typeof tab.value) {
  tab.value = t;
  drawing.value = '';
  sketch.value = [];
  selected.value = chosen.value = -1;
  if (t === 'bind') selectBuilding(Math.max(0,buildings.value.findIndex(b => !b.buildingId)));
  if (t === 'route') startCable();
}
async function open(id: number, published = false, t: typeof tab.value = 'view') {
  const draftMode = auth.canWrite && !published;
  const next = (await http.get<Campus>(api+'/'+id+(draftMode ? '/draft' : ''))).data;
  if (!draftMode && auth.canWrite) {
    plans.value = (await http.get<CampusSummary[]>(api)).data;
  }
  reviewing.value = !draftMode;
  plan.value = next;
  history.value = [];
  switchTab(draftMode ? t : 'view');
}
async function load(id?: number) {
  await refreshBuildings();
  plans.value = (await http.get<CampusSummary[]>(api+(auth.canWrite && !reviewing.value ? '/drafts' : ''))).data;
  const target = id ?? plan.value?.id ?? plans.value[0]?.id;
  if (target) await open(target, reviewing.value, id ? 'bind' : 'view');
}
function importPlan(replace: boolean) {
  error.value = '';
  replacing.value = replace;
  file.value = undefined;
  name.value = replace ? plan.value!.name : '';
  layer.value = replace ? plan.value!.geometry.layer : '';
  uploading.value = true;
}
async function upload() {
  if (!file.value || !name.value.trim()) return ElMessage.warning('请选择 DWG / DXF 并填写园区名称');
  const body = new FormData();
  body.append('file', file.value); body.append('name', name.value.trim()); body.append('layer', layer.value);
  if (replacing.value) {
    if (!await confirm('换图将重建未绑定候选和管线，保留可核对的楼栋绑定与纤芯登记。所有光缆都需要重新选路。继续？')) return;
    body.append('planId',String(plan.value!.id));
    body.append('version',String(plan.value!.version));
  }
  await run(async () => {
    const { data } = await http.post<number>(api,body,{ timeout: 120000 });
    uploading.value = false;
    reviewing.value = false;
    file.value = undefined; name.value = layer.value = '';
    await load(data);
  });
}
async function save(state: CampusState, t: typeof tab.value, after?: () => void) {
  const current = plan.value!;
  await run(async () => {
    await http.put(api+'/'+current.id+'/draft',{ version: current.version,state });
    await open(current.id,false,t);
    after?.();
    ElMessage.success('草稿已保存，发布后只读用户可见');
  });
}
async function bind(unlink = false) {
  const i = selected.value;
  const state = clone(plan.value!.state);
  if (state.buildings[i].buildingId && !await confirm(unlink ? '解除关联？保留楼栋管理中的资产。' : '确认改绑到所选台账楼栋？')) return;
  state.buildings[i].buildingId = unlink ? null : binding.value!;
  await save(state,'bind');
}
function beginDraw(type: typeof drawing.value) {
  drawing.value = type; sketch.value = []; outlineName.value = '';
}
async function removeManual(kind: 'building'|'pipe') {
  const state = clone(plan.value!.state);
  if (!await confirm('移除最后补绘的' + (kind === 'pipe' ? '管段' : '轮廓') + '？')) return;
  if (kind === 'building') state.buildings.pop();
  else state.additions.pop();
  await save(state, 'bind');
}
async function finishDraw() {
  const state = clone(plan.value!.state);
  if (drawing.value === 'outline') {
    if (!outlineName.value.trim() || sketch.value.length < 3) return ElMessage.warning('请填写名称并点选至少三个顶点');
    state.buildings.push({buildingId:null,shape:{label:outlineName.value.trim(),points:sketch.value}});
  } else {
    if (sketch.value.length < 2) return ElMessage.warning('请至少点选两个位置');
    sketch.value.slice(1).forEach((p,i) => state.additions.push({a:sketch.value[i],b:p,handle:'MANUAL'}));
  }
  await save(state,'bind',() => { if (state.buildings.length) selectBuilding(state.buildings.length-1); });
}
function startCable(i = -1) {
  tab.value = 'route'; selected.value = chosen.value = -1; editing.value = i;
  endpoint.value = 'a'; source.value = 'via';
  draft.value = i < 0 ? newCable() : clone(cables.value[i]);
  draft.value.reviewed = false;
  candidates.value = []; index.value = 0;
  if (i >= 0) void propose();
}
async function propose() {
  const q = query.value;
  if (q.tolerance == null || !Number.isFinite(q.tolerance)) q.tolerance = 4;
  draft.value.reviewed = false;
  candidates.value = [];
  if (q.a < 0 || q.z < 0) return;
  const current = plan.value!;
  await run(async () => {
    const { data } = await http.post<CampusPath[]>(api+'/'+current.id+'/routes',{...q},{params:{version:current.version}});
    candidates.value = data;
    index.value = Math.max(0,data.findIndex(p => p.segments.join() === draft.value.segments.join()));
    if (!data.length) error.value = '未找到满足条件的连续路径，请撤销必经段、调整接续容差或补绘管线。';
  });
}
function changeEnds() {
  query.value.start = query.value.end = null; query.value.via = [];
  void propose();
}
function segment(i: number) {
  if (tab.value !== 'route') return;
  const q = query.value;
  if (source.value === 'via') {
    if (q.via.length >= 12 && !q.via.includes(i)) return ElMessage.warning('最多指定 12 个必经管段');
    if (q.via.includes(i)) q.via = q.via.filter(n => n !== i);
    else q.via.push(i);
  } else q[source.value] = q[source.value] === i ? null : i;
  void propose();
}
async function saveCable() {
  if (!paths.value || !draft.value.reviewed || !draft.value.code.trim()) return ElMessage.warning('请填写编号并复核候选路由');
  const state = clone(plan.value!.state);
  const i = editing.value < 0 ? state.cables.length : editing.value;
  const old = state.cables[i];
  if (old && (old.query.a !== query.value.a || old.query.z !== query.value.z)) {
    if (!await confirm('起止楼栋已变化，请确认已逐芯核对 A/Z 端接信息。')) return;
  }
  state.cables[i] = {...draft.value,code:draft.value.code.trim(),segments:paths.value.segments};
  await save(state,'view',() => { chosen.value = i; });
}
async function removeCable() {
  const state = clone(plan.value!.state);
  if (!await confirm('从草稿删除光缆及其 12 芯登记？当前发布版保持不变。')) return;
  state.cables.splice(chosen.value,1);
  await save(state,'view');
}
async function commit(revision?: number) {
  const p = plan.value!;
  if (!await confirm(revision ? '将版本 '+revision+' 恢复为新草稿，当前发布版保持不变。' :
    '发布「'+p.name+'」草稿 v'+p.version+'？已关联 '+bound.value+' 栋，光缆 '+cables.value.length+' 根，发布后替换当前展示版本。')) return;
  await run(async () => {
    await http.post(api+'/'+p.id+(revision ? '/restore/'+revision : '/publish'),null,{params:{version:p.version}});
    await open(p.id);
    ElMessage.success(revision ? '已恢复到新草稿' : '发布成功，已回读');
  });
}
async function showHistory() {
  await run(async () => { history.value = (await http.get(api+'/'+plan.value!.id+'/history')).data; });
}
onMounted(() => {
  void run(() => load());
  void refreshStats();
  poll = window.setInterval(refreshStats, 30000);
});
onBeforeUnmount(() => window.clearInterval(poll));
</script>

<template>
  <section v-loading="busy" class="campus">
    <div class="bar">
      <strong>园区光缆</strong>
      <el-select v-if="plans.length" :disabled="pending" aria-label="园区选择" :model-value="plan?.id" style="width:190px" @change="(id: number) => run(() => open(id))">
        <el-option v-for="p in plans" :key="p.id" :value="p.id" :label="p.name" />
      </el-select>
      <el-button v-if="reviewing && auth.canWrite" @click="reviewing=false;run(() => load())">管理园区</el-button>
      <el-button v-if="auth.canWrite && !reviewing" :disabled="pending" @click="importPlan(false)">导入园区总图</el-button>
      <el-button :disabled="pending" @click="run(() => load())">刷新</el-button>
      <span v-if="plan">{{ reviewing ? '发布版' : '草稿' }} v{{ plan.version }} · {{ bound }} 栋 · {{ cables.length }} 根光缆</span>
      <template v-if="plan && canEdit">
        <el-button v-if="plan.publishedVersion" :disabled="pending" @click="run(() => open(plan!.id,true))">查看发布版</el-button>
        <el-button v-if="canEdit" :disabled="pending" @click="importPlan(true)">换图</el-button>
        <el-button v-if="canEdit" :disabled="pending" @click="showHistory">版本历史</el-button>
        <el-button v-if="canEdit" type="primary" :disabled="!bound || tab === 'route' || !!drawing || plan.version === plan.publishedVersion" @click="commit()">发布总图</el-button>
      </template>
    </div>
    <el-alert v-if="error" type="error" :title="error" @close="error = ''" />
    <el-empty v-if="!plan" :description="auth.canWrite ? '导入 DWG 或 DXF 开始关联园区楼栋' : '暂无已发布的园区总图'" />
    <div v-else class="workspace">
      <CampusCanvas :plan="plan" :alerts="alerts" :labels="labels" :focus="focus" :active="active" :routing="tab === 'route'" :preview="preview"
        :via="query.via" :drawing="!!drawing" :sketch="sketch" @point="p => sketch.push(p)" @building="selectBuilding"
        @cable="i => { if (tab === 'view') { chosen = i; selected = -1; } }" @segment="segment" />
      <aside>
        <div v-if="canEdit" class="tabs">
          <button :class="{on:tab==='bind'}" @click="navigate('bind')">楼栋关联</button>
          <button :class="{on:tab==='route'}" :disabled="bound < 2" @click="navigate('route')">光缆布设</button>
          <button :class="{on:tab==='view'}" @click="navigate('view')">动态总览</button>
        </div>
        <template v-if="tab === 'bind'">
          <p v-if="plan.geometry.skipped">图纸跳过或警告 {{ plan.geometry.skipped }} 项。请与原始出图核对轮廓和管线。</p>
          <h3>CAD 轮廓 · 已关联 {{ bound }} / {{ buildings.length }}</h3>
          <div class="list">
            <button v-for="(b,i) in buildings" :key="i" :class="{on:i===selected}" @click="selectBuilding(i)">
              {{ b.shape.label || '未命名轮廓 '+(i+1) }} <small>{{ b.buildingId ? '→ '+labels[i] : '待关联' }}</small>
            </button>
          </div>
          <template v-if="buildings[selected] && !drawing">
            <h3>{{ buildings[selected].shape.label || '轮廓 '+(selected+1) }}</h3>
            <el-select v-model="binding" aria-label="楼栋管理台账" filterable placeholder="搜索楼栋名称或编码" :disabled="used">
              <el-option v-for="b in options" :key="b.id" :label="b.name+' · '+b.code" :value="b.id"
                :disabled="buildings.some((v,i) => i!==selected && v.buildingId===b.id)" />
            </el-select>
            <p v-if="used">该楼栋已有光缆，请先调整相关光缆。</p>
            <p v-else-if="suggestion">名称一致，已推荐。请核对编码后确认。</p>
            <div class="actions">
              <el-button type="primary" :disabled="used || !binding || binding===buildings[selected].buildingId" @click="bind()">确认关联</el-button>
              <el-button v-if="buildings[selected].buildingId" :disabled="used" @click="bind(true)">解除关联</el-button>
              <el-button @click="run(refreshBuildings)">刷新台账</el-button>
            </div>
            <MenuLink to="/building-workbench" target="_blank">前往楼栋管理</MenuLink>
          </template>
          <h3>手工补绘</h3>
          <div v-if="!drawing" class="actions">
            <el-button @click="beginDraw('outline')">绘制建筑</el-button><el-button @click="beginDraw('pipe')">补绘管线</el-button>
            <el-button v-if="plan.state.additions.length" @click="removeManual('pipe')">撤回末段</el-button>
            <el-button v-if="buildings.length>plan.geometry.outlines.length && !buildings[buildings.length-1]?.buildingId" @click="removeManual('building')">撤回末个轮廓</el-button>
          </div>
          <template v-else>
            <el-input v-if="drawing==='outline'" v-model="outlineName" placeholder="轮廓名称" maxlength="128" />
            <p>点击画布逐点绘制，已选 {{ sketch.length }} 点。手绘管线将参与选路。</p>
            <div class="actions"><el-button @click="sketch.pop()">撤销一点</el-button><el-button @click="beginDraw('')">取消</el-button>
              <el-button type="primary" @click="finishDraw">保存绘制</el-button></div>
          </template>
          <p>关联两栋后可布设光缆。没有明确归属的轮廓可保留为背景。</p>
        </template>
        <template v-else-if="tab === 'route'">
          <h3>{{ editing < 0 ? '新增' : '编辑' }} 12 芯光缆</h3>
          <el-input v-model="draft.code" placeholder="光缆编号" maxlength="64" />
          <p>直接点击地图选择{{ endpoint==='a'?'起点':'终点' }}，或从已关联楼栋中选择。</p>
          <div class="pair">
            <label v-for="k in (['a','z'] as const)" :key="k">{{ k==='a'?'A 起点':'Z 终点' }}
              <el-select v-model="query[k]" :aria-label="k==='a'?'起点':'终点'" filterable @change="changeEnds">
                <el-option label="请选择" :value="-1" />
                <el-option v-for="(b,i) in buildings" :key="i" :value="i" :label="labels[i]" :disabled="!b.buildingId || query[k==='a'?'z':'a']===i" />
              </el-select>
            </label>
          </div>
          <div class="actions"><el-button @click="swapEnds">交换起止</el-button>
            <el-button @click="coreDialog=true">登记 12 芯</el-button></div>
          <h3>点击管段指定</h3>
          <el-radio-group v-model="source" size="small">
            <el-radio-button value="via">必经段</el-radio-button><el-radio-button value="start">A 入楼段</el-radio-button><el-radio-button value="end">Z 入楼段</el-radio-button>
          </el-radio-group>
          <p>A {{ query.start==null?'就近':query.start+1 }} · Z {{ query.end==null?'就近':query.end+1 }} · 必经 {{ query.via.map(i=>i+1).join('、')||'未指定' }}</p>
          <div class="actions"><el-button :disabled="!query.via.length" @click="query.via.pop();propose()">撤销必经段</el-button>
            <el-button @click="changeEnds">清空选段</el-button></div>
          <label>接续容差（图幅千分比） <el-input-number v-model="query.tolerance" :min="0" :max="20" size="small" @change="propose" /></label>
          <h3>候选路由 · {{ candidates.length }}</h3>
          <div class="list">
            <button v-for="(p,i) in candidates" :key="i" :class="{on:i===index}" @click="index=i;draft.reviewed=false">
              方案 {{ i+1 }} · {{ p.segments.length }} 段 · 交叉转向 {{ p.crossings }} 处
              <small>接续及入楼间隙累计 {{ p.gap.toFixed(2) }} ‰</small>
            </button>
          </div>
          <template v-if="paths">
            <details><summary>管段序号及原图 Handle</summary>
              <p>{{ paths.segments.map(n => (n+1)+' · '+segments[n].handle).join(' → ') }}</p></details>
            <p>短间隙和入楼位置按几何投影衔接。交叉点不代表实际接续，图幅单位不表示实测米数。</p>
            <el-checkbox v-model="draft.reviewed">我已核对入楼点、交叉转向及间隙</el-checkbox>
          </template>
          <div class="actions"><el-button :disabled="!paths || !draft.reviewed || !draft.code.trim()" type="primary" @click="saveCable">保存光缆草稿</el-button>
            <el-button @click="navigate('view')">取消</el-button></div>
        </template>
        <template v-else>
          <h3>楼间光缆 <el-button link type="primary" @click="chosen=selected=-1">显示全部</el-button></h3>
          <div class="list">
            <button v-for="(c,i) in cables" :key="i" :class="{on:chosen===i, muted:!active.includes(i)}" @click="chosen=i;selected=-1">
              {{ c.code }} · 12 芯 {{ c.reviewed ? '' : ' · 待重新选路' }} <small>{{ title(c) }}</small>
            </button>
          </div>
          <p v-if="!cables.length">暂无光缆。</p>
          <el-button v-if="canEdit && bound>=2" type="primary" @click="startCable()">新增 12 芯光缆</el-button>
          <template v-if="buildings[selected]">
            <h3>{{ labels[selected] }}</h3>
            <p>CAD 原名　{{ buildings[selected].shape.label || '—' }} · 关联光缆 {{ active.length }} 根</p>
            <template v-if="buildings[selected].buildingId">
              <p>楼栋编码　{{ optionMap.get(buildings[selected].buildingId!)?.code }}</p>
              <p v-if="stat">{{ stat.floor_count }} 层 · {{ stat.rack_count }} 机柜 · {{ stat.alert_count }} 条活动告警</p>
              <p v-else>运营统计暂不可用或未授权</p>
              <MenuLink :to="{path:'/building-workbench',query:{buildingId:buildings[selected].buildingId}}">进入楼栋管理</MenuLink>
            </template>
          </template>
          <template v-if="cables[chosen]">
            <h3>{{ cables[chosen].code }} · {{ title(cables[chosen]) }}</h3>
            <p><span v-for="(label, state) in coreNames" :key="state">{{ label }} {{ cables[chosen].cores.filter(core => core.status === state).length }}　</span></p>
            <div class="cores"><button v-for="(core,i) in cables[chosen].cores" :key="i" @click="selectedCore = i; coreDialog = true">
              {{ String(i+1).padStart(2,'0') }}<small>{{ coreNames[core.status] }}</small></button></div>
            <div class="actions" v-if="canEdit"><el-button @click="startCable(chosen)">编辑路由与纤芯</el-button>
              <el-button type="danger" plain @click="removeCable">删除光缆</el-button></div>
          </template>
        </template>
        <details class="source">
          <summary>{{ plan.filename }} · {{ segments.length }} 段管线</summary>
          <p>管线图层　{{ plan.geometry.layer || '未匹配，请补绘或重新指定图层导入' }}<br>
            井位 {{ plan.geometry.wells.length }} · 跳过或警告 {{ plan.geometry.skipped }} 项。仅显示普通几何，轮廓和文字需人工核对。</p>
          <p v-for="[l,n] in plan.geometry.layers" :key="l">{{ l }} · {{ n }}</p>
        </details>
      </aside>
    </div>
    <el-dialog v-model="uploading" :close-on-click-modal="false" :title="replacing ? '更换园区总图' : '导入园区总图'" width="min(490px,95vw)" destroy-on-close>
      <el-form label-position="top">
        <el-form-item label="园区名称"><el-input v-model="name" :disabled="replacing" maxlength="128" /></el-form-item>
        <el-form-item label="管线图层"><el-input v-model="layer" placeholder="留空按通信、光缆等名称匹配，或输入完整图层名" /></el-form-item>
        <el-form-item label="模型空间 DWG / DXF"><input type="file" accept=".dwg,.dxf" @change="file=($event.target as HTMLInputElement).files?.[0]" /></el-form-item>
      </el-form>
      <el-alert v-if="error" type="error" :title="error" :closable="false" />
      <p>{{ replacing ? '仅接受关联建筑名称唯一且位置吻合的总图。未发布前不影响现有展示。' : '创建独立园区草稿。' }}仅提取常规图元，专用代理对象、外部参照等可能缺失。</p>
      <template #footer><el-button type="primary" :loading="busy" @click="upload">上传并识别总图</el-button></template>
    </el-dialog>
    <el-dialog v-model="coreDialog" :title="tab === 'route' ? '纤芯登记' : reviewCore?.code + ' · 第 ' + (selectedCore + 1) + ' 芯'" width="min(820px,96vw)">
      <template v-if="reviewCore && tab !== 'route'">
        <p>{{ title(reviewCore) }} · {{ coreNames[reviewCore.cores[selectedCore].status] }}</p>
        <p>A 端 {{ reviewCore.cores[selectedCore].aPort || '未登记' }}</p>
        <p>Z 端 {{ reviewCore.cores[selectedCore].zPort || '未登记' }}</p>
        <p v-if="reviewCore.cores[selectedCore].remark">{{ reviewCore.cores[selectedCore].remark }}</p>
      </template>
      <template v-else-if="reviewCore">
        <p>{{ title(reviewCore) }} · 修改后需保存光缆草稿</p>
        <div v-for="(c,i) in reviewCore.cores" :key="i" class="core">
          <span>{{ i+1 }}</span>
          <el-select v-model="c.status" :disabled="tab!=='route'"><el-option v-for="(n,k) in coreNames" :key="k" :value="k" :label="n" /></el-select>
          <el-input v-model="c.aPort" maxlength="256" :readonly="tab!=='route'" placeholder="A 端接位置" />
          <el-input v-model="c.zPort" maxlength="256" :readonly="tab!=='route'" placeholder="Z 端接位置" />
          <el-input v-model="c.remark" maxlength="256" :readonly="tab!=='route'" placeholder="用途或备注" />
        </div>
      </template>
    </el-dialog>
    <el-dialog :model-value="!!history.length" title="历史版本 · 恢复到草稿" @close="history=[]">
      <div v-for="r in history" :key="r.version" class="actions">v{{ r.version }} {{ r.published?'发布':'草稿' }} · {{ r.operator }} · {{ new Date(r.createdAt).toLocaleString() }}
        <el-button :disabled="r.version===plan?.version || busy" @click="commit(r.version)">恢复</el-button></div>
    </el-dialog>
  </section>
</template>

<style scoped>
.campus { display:grid; gap:12px; color:var(--el-text-color-primary); font-size:14px }
.bar,.actions,.tabs { display:flex; flex-wrap:wrap; gap:8px; align-items:center }
.bar { background:var(--el-bg-color); padding:12px; border-radius:8px }
.bar strong { font-size:18px; margin-right:6px }
.bar span,.campus p,small,summary { color:var(--el-text-color-secondary); font-size:13px; line-height:1.6 }
.actions { margin:12px 0 }
.campus .el-button+.el-button { margin-left:0 }
.workspace { display:grid; grid-template-columns:minmax(0,1fr) 360px; gap:12px; height:max(600px,calc(100dvh - 175px)) }
aside { padding:16px; overflow:auto; background:var(--el-bg-color); border-radius:8px; overflow-wrap:anywhere }
.tabs button,.cores button,.list button { cursor:pointer; color:inherit; padding:9px; background:var(--el-fill-color-light); border:1px solid var(--el-border-color); border-radius:6px }
.tabs button { flex:1 }
.tabs button:disabled { opacity:.45; cursor:not-allowed }
.list { display:grid; gap:6px; max-height:210px; overflow:auto; margin-bottom:12px }
.list button { text-align:left }
small { display:block }
button.on,.list button:hover { border-color:var(--el-color-primary); background:var(--el-color-primary-light-9); color:var(--el-color-primary) }
.muted { opacity:.55 }
.cores,.pair,.core { display:grid; gap:6px; grid-template-columns:repeat(4,1fr) }
.core { grid-template-columns:24px 110px repeat(3,minmax(0,1fr)); margin:6px 0; align-items:center }
.pair { grid-template-columns:1fr 1fr }
summary { cursor:pointer }
.source { margin-top:16px; border-top:1px solid var(--el-border-color); padding-top:12px }
@media(max-width:1000px){.workspace{height:auto;grid-template-columns:1fr}.core{grid-template-columns:24px 1fr 1fr}}
</style>
