<script setup lang="ts">
import {
  DataBoard,
  FullScreen,
  Location,
  Monitor,
  OfficeBuilding,
  Refresh,
  SetUp,
  Tickets,
  Warning
} from '@element-plus/icons-vue';
import { ElMessage } from 'element-plus';
import { computed, onMounted, onUnmounted, ref } from 'vue';
import { useRouter } from 'vue-router';
import http from '../api/http';
import OperationsDigitalTwin from '../components/OperationsDigitalTwin.vue';
import type {
  DigitalTwinFloor,
  DigitalTwinRack,
  DigitalTwinSceneData,
  ScreenOverview
} from '../types/operationsScreen';
import { ratioPercent } from '../utils/digitalTwin';

const router = useRouter();
const loadingOverview = ref(false);
const loadingTwin = ref(false);
const selectedBuildingId = ref<number>();
const selectedFloorId = ref<number>();
const selectedRack = ref<DigitalTwinRack>();
const currentTime = ref(new Date());

const emptyOverview = (): ScreenOverview => ({
  assets: {
    buildings: 0,
    floors: 0,
    racks: 0,
    devices: 0,
    dtus: 0,
    patchPanels: 0,
    switches: 0,
    infoPoints: 0
  },
  dtuUsage: { online: 0, total: 0 },
  patchPanelPortUsage: { used: 0, free: 0, abnormal: 0, total: 0 },
  infoPointSummary: { normal: 0, important: 0 },
  activeAlerts: [],
  buildings: [],
  latestEvents: [],
  todayChanges: 0
});

const overview = ref<ScreenOverview>(emptyOverview());
const twinData = ref<DigitalTwinSceneData>({ building: {}, floors: [] });
let refreshTimer: number | undefined;
let clockTimer: number | undefined;

const selectedBuildingName = computed(() =>
  overview.value.buildings.find((item) => Number(item.id) === selectedBuildingId.value)?.name
  || twinData.value.building.name
  || '暂无楼栋'
);
const dtuOnline = computed(() => Number(overview.value.dtuUsage.online || 0));
const dtuTotal = computed(() => Number(overview.value.dtuUsage.total || 0));
const dtuOffline = computed(() => Math.max(0, dtuTotal.value - dtuOnline.value));
const dtuPercent = computed(() => ratioPercent(dtuOnline.value, dtuTotal.value));
const portUsed = computed(() => Number(overview.value.patchPanelPortUsage.used || 0));
const portFree = computed(() => Number(overview.value.patchPanelPortUsage.free || 0));
const portAbnormal = computed(() => Number(overview.value.patchPanelPortUsage.abnormal || 0));
const portTotal = computed(() => Number(overview.value.patchPanelPortUsage.total || 0));
const portPercent = computed(() => ratioPercent(portUsed.value, portTotal.value));
const selectedFloor = computed(() =>
  twinData.value.floors.find((floor) => Number(floor.id) === selectedFloorId.value)
);
const assetCards = computed(() => [
  { key: 'buildings', label: '楼栋', value: overview.value.assets.buildings, icon: OfficeBuilding },
  { key: 'floors', label: '楼层', value: overview.value.assets.floors, icon: Location },
  { key: 'racks', label: '机柜', value: overview.value.assets.racks, icon: DataBoard },
  { key: 'devices', label: '设备', value: overview.value.assets.devices, icon: Monitor }
]);
const currentBuildingSummary = computed(() => twinData.value.floors.reduce((summary, floor) => ({
  floors: summary.floors + 1,
  racks: summary.racks + Number(floor.rack_count || 0),
  devices: summary.devices + Number(floor.device_count || 0),
  dtus: summary.dtus + Number(floor.dtu_total || 0)
}), { floors: 0, racks: 0, devices: 0, dtus: 0 }));
const centerMetrics = computed(() => [
  { label: '当前楼层', value: currentBuildingSummary.value.floors, unit: '层' },
  { label: '当前机柜', value: currentBuildingSummary.value.racks, unit: '台' },
  { label: '当前设备', value: currentBuildingSummary.value.devices, unit: '台' },
  { label: '当前 DTU', value: currentBuildingSummary.value.dtus, unit: '台' }
]);

async function loadOverview() {
  const { data } = await http.get<ScreenOverview>('/screen/overview');
  overview.value = { ...emptyOverview(), ...data };
  const buildingIds = overview.value.buildings.map((item) => Number(item.id));
  if (!selectedBuildingId.value || !buildingIds.includes(selectedBuildingId.value)) {
    selectedBuildingId.value = buildingIds[0];
  }
}

async function loadDigitalTwin() {
  selectedFloorId.value = undefined;
  selectedRack.value = undefined;
  if (!selectedBuildingId.value) {
    twinData.value = { building: {}, floors: [] };
    return;
  }
  loadingTwin.value = true;
  try {
    const { data } = await http.get<DigitalTwinSceneData>('/screen/digital-twin', {
      params: { buildingId: selectedBuildingId.value }
    });
    twinData.value = data;
  } finally {
    loadingTwin.value = false;
  }
}

async function loadAll(silent = false) {
  if (!silent) loadingOverview.value = true;
  try {
    await loadOverview();
    await loadDigitalTwin();
  } catch (error: any) {
    if (!silent) ElMessage.error(error?.response?.data?.message || '综合运营数据加载失败');
  } finally {
    loadingOverview.value = false;
  }
}

async function changeBuilding() {
  try {
    await loadDigitalTwin();
  } catch (error: any) {
    ElMessage.error(error?.response?.data?.message || '楼栋数据加载失败');
  }
}

function selectFloor(floor: DigitalTwinFloor) {
  selectedFloorId.value = Number(floor.id);
  selectedRack.value = undefined;
}

function selectRack(rack: DigitalTwinRack) {
  selectedRack.value = rack;
}

function openRack(rack: DigitalTwinRack) {
  router.push({ path: '/racks', query: { rackId: rack.id } });
}

function openAlerts() {
  router.push('/phase2/alerts');
}

async function toggleFullscreen() {
  if (!document.fullscreenElement) {
    await document.documentElement.requestFullscreen();
  } else {
    await document.exitFullscreen();
  }
}

function formatClock(date: Date) {
  return new Intl.DateTimeFormat('zh-CN', {
    year: 'numeric', month: '2-digit', day: '2-digit',
    hour: '2-digit', minute: '2-digit', second: '2-digit', hour12: false
  }).format(date).replace(/\//g, '-');
}

function formatEventTime(value?: string) {
  if (!value) return '--';
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return value;
  return new Intl.DateTimeFormat('zh-CN', {
    month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', hour12: false
  }).format(date);
}

function severityLabel(severity?: string) {
  return ({ CRITICAL: '严重', MAJOR: '重要', MINOR: '次要', WARNING: '警告' } as Record<string, string>)[String(severity || '').toUpperCase()] || '提示';
}

function eventLabel(category?: string) {
  return ({ LINK: '链路', MAC: 'MAC', DEVICE: '设备' } as Record<string, string>)[String(category || '').toUpperCase()] || '事件';
}

onMounted(() => {
  loadAll();
  clockTimer = window.setInterval(() => { currentTime.value = new Date(); }, 1000);
  refreshTimer = window.setInterval(() => loadAll(true), 30_000);
});

onUnmounted(() => {
  if (clockTimer) window.clearInterval(clockTimer);
  if (refreshTimer) window.clearInterval(refreshTimer);
});
</script>

<template>
  <main class="operations-screen-v2" v-loading="loadingOverview">
    <div class="screen-grid-backdrop"></div>

    <header class="screen-header">
      <div class="header-clock">
        <span class="clock-dot"></span>{{ formatClock(currentTime) }}
      </div>
      <div class="title-wrap">
        <span class="title-wing left"></span>
        <h1>工作台 / 综合运营大屏</h1>
        <span class="title-wing right"></span>
      </div>
      <div class="header-actions">
        <el-button text :icon="Refresh" @click="loadAll()">刷新</el-button>
        <el-button text :icon="FullScreen" @click="toggleFullscreen">全屏</el-button>
        <el-button text @click="router.push('/')">返回系统</el-button>
      </div>
    </header>

    <section class="screen-layout">
      <aside class="screen-column left-column">
        <article class="data-panel asset-panel">
          <header class="panel-title"><OfficeBuilding />资产概览</header>
          <div class="asset-grid">
            <div v-for="item in assetCards" :key="item.key" class="asset-card">
              <el-icon><component :is="item.icon" /></el-icon>
              <div><strong>{{ item.value }}</strong><span>{{ item.label }}</span></div>
            </div>
          </div>
          <div class="asset-support">
            <div><span>配线架</span><strong>{{ overview.assets.patchPanels }}</strong></div>
            <div><span>交换机</span><strong>{{ overview.assets.switches }}</strong></div>
            <div><span>信息点</span><strong>{{ overview.assets.infoPoints }}</strong></div>
          </div>
        </article>

        <article class="data-panel port-panel">
          <header class="panel-title"><SetUp />端口使用率</header>
          <div class="donut-layout">
            <div class="usage-donut" :style="{ '--usage-angle': `${portPercent * 3.6}deg` }">
              <div><strong>{{ portPercent }}%</strong><span>已使用</span></div>
            </div>
            <div class="legend-stack">
              <div><i class="used"></i><span>已使用</span><strong>{{ portUsed }}</strong></div>
              <div><i class="free"></i><span>空闲</span><strong>{{ portFree }}</strong></div>
              <div><i class="abnormal"></i><span>异常</span><strong>{{ portAbnormal }}</strong></div>
              <p>端口总数 {{ portTotal }}</p>
            </div>
          </div>
        </article>

        <article class="data-panel alert-panel">
          <header class="panel-title panel-title-action">
            <span><Warning />实时告警</span>
            <button type="button" @click="openAlerts">查看全部</button>
          </header>
          <div v-if="overview.activeAlerts.length" class="alert-list">
            <button v-for="alert in overview.activeAlerts.slice(0, 5)" :key="alert.id" type="button" class="alert-item" @click="openAlerts">
              <span class="severity" :class="String(alert.severity || '').toLowerCase()">{{ severityLabel(alert.severity) }}</span>
              <span class="alert-copy"><strong>{{ alert.title || '设备告警' }}</strong><small>{{ formatEventTime(alert.last_seen_at) }}</small></span>
              <i></i>
            </button>
          </div>
          <div v-else class="panel-empty">当前无活跃告警</div>
        </article>
      </aside>

      <section class="digital-twin-center">
        <div class="center-toolbar">
          <div class="building-picker">
            <span>当前楼栋</span>
            <el-select v-model="selectedBuildingId" placeholder="选择楼栋" @change="changeBuilding">
              <el-option v-for="building in overview.buildings" :key="building.id" :label="building.name" :value="Number(building.id)" />
            </el-select>
          </div>
          <span class="data-time">数据更新 {{ formatEventTime(overview.generatedAt) }}</span>
        </div>

        <div class="floating-kpis">
          <div v-for="metric in centerMetrics" :key="metric.label" class="kpi-chip">
            <strong>{{ metric.value }}</strong><small>{{ metric.unit }}</small><span>{{ metric.label }}</span>
          </div>
        </div>

        <div class="twin-stage" v-loading="loadingTwin">
          <div class="stage-corner top-left"></div><div class="stage-corner top-right"></div>
          <div class="stage-corner bottom-left"></div><div class="stage-corner bottom-right"></div>
          <OperationsDigitalTwin
            :data="twinData"
            :selected-floor-id="selectedFloorId"
            @floor-select="selectFloor"
            @rack-select="selectRack"
            @rack-open="openRack"
          />
          <div class="building-caption">
            <span>{{ twinData.building.code || 'BUILDING' }}</span>
            <strong>{{ selectedBuildingName }}</strong>
            <small>选择楼层进入剖视 · 拖拽旋转 · 双击机柜查看详情</small>
          </div>
          <div v-if="selectedFloor || selectedRack" class="selection-card">
            <template v-if="selectedRack">
              <span>已选机柜</span><strong>{{ selectedRack.name }}</strong>
              <small>{{ selectedRack.room_name || '未分配房间' }} · 设备 {{ selectedRack.device_count || 0 }} 台</small>
            </template>
            <template v-else-if="selectedFloor">
              <span>已选楼层</span><strong>{{ selectedFloor.name }}</strong>
              <small>房间 {{ selectedFloor.room_count }} · 机柜 {{ selectedFloor.rack_count }}</small>
            </template>
          </div>
        </div>

        <div class="center-status-strip">
          <div><span>DTU 在线率</span><strong>{{ dtuPercent }}%</strong><i class="cyan"></i></div>
          <div><span>活跃告警</span><strong>{{ overview.activeAlerts.length }}</strong><i class="red"></i></div>
          <div><span>今日变更</span><strong>{{ overview.todayChanges }}</strong><i class="amber"></i></div>
        </div>
      </section>

      <aside class="screen-column right-column">
        <article class="data-panel dtu-panel">
          <header class="panel-title"><Monitor />DTU 在线状态</header>
          <div class="dtu-numbers">
            <div class="online"><span>在线</span><strong>{{ dtuOnline }}</strong></div>
            <div class="offline"><span>离线</span><strong>{{ dtuOffline }}</strong></div>
          </div>
          <div class="rate-track"><i :style="{ width: `${dtuPercent}%` }"></i></div>
          <div class="rate-copy"><span>在线率</span><strong>{{ dtuPercent }}%</strong><small>总数 {{ dtuTotal }}</small></div>
        </article>

        <article class="data-panel info-panel">
          <header class="panel-title"><Tickets />信息点状态</header>
          <div class="info-point-row normal">
            <span>普通信息点</span><strong>{{ overview.infoPointSummary.normal }}</strong>
          </div>
          <div class="info-point-row important">
            <span>重要信息点</span><strong>{{ overview.infoPointSummary.important }}</strong>
          </div>
          <div class="info-point-total">共 {{ overview.assets.infoPoints }} 个信息点</div>
        </article>

        <article class="data-panel event-panel">
          <header class="panel-title"><DataBoard />最新事件</header>
          <div v-if="overview.latestEvents.length" class="event-list">
            <div v-for="event in overview.latestEvents.slice(0, 6)" :key="event.event_key" class="event-item">
              <span class="event-type" :class="String(event.category).toLowerCase()">{{ eventLabel(event.category) }}</span>
              <div><strong>{{ event.title || event.event_type || '状态变更' }}</strong><small>{{ formatEventTime(event.event_time) }}</small></div>
            </div>
          </div>
          <div v-else class="panel-empty">暂无最新事件</div>
        </article>
      </aside>
    </section>
  </main>
</template>

<style scoped>
.operations-screen-v2 {
  --cyan: #2bdcff;
  --blue: #247dff;
  --panel: rgba(4, 25, 51, 0.82);
  position: relative;
  min-height: 100vh;
  overflow: hidden;
  color: #e7f8ff;
  background:
    radial-gradient(circle at 50% 42%, rgba(13, 93, 168, 0.24), transparent 34%),
    radial-gradient(circle at 50% 100%, rgba(0, 175, 255, 0.16), transparent 32%),
    linear-gradient(180deg, #020b1a 0%, #031329 50%, #020914 100%);
  font-family: Inter, "Microsoft YaHei", sans-serif;
}
.screen-grid-backdrop { position: absolute; inset: 48% 0 0; opacity: .22; pointer-events: none; transform: perspective(420px) rotateX(58deg); transform-origin: center top; background-image: linear-gradient(rgba(40,178,255,.28) 1px,transparent 1px),linear-gradient(90deg,rgba(40,178,255,.28) 1px,transparent 1px); background-size: 54px 54px; mask-image: linear-gradient(to bottom,transparent,#000 24%,transparent 94%); }
.screen-header { position: relative; z-index: 3; display: grid; grid-template-columns: 1fr minmax(380px, 48%) 1fr; align-items: center; height: 74px; padding: 0 22px; border-bottom: 1px solid rgba(67,191,255,.25); background: linear-gradient(180deg,rgba(3,24,53,.96),rgba(3,16,36,.52)); box-sizing: border-box; }
.screen-header::after { content:""; position:absolute; left:30%; right:30%; bottom:-2px; height:3px; background:linear-gradient(90deg,transparent,var(--cyan),transparent); box-shadow:0 0 16px var(--cyan); }
.title-wrap { display:flex; justify-content:center; align-items:center; gap:18px; }
.title-wrap h1 { margin:0; font-size:28px; letter-spacing:8px; text-shadow:0 0 18px rgba(73,203,255,.9); white-space:nowrap; }
.title-wing { width:110px; height:1px; background:linear-gradient(90deg,transparent,#43bfff); box-shadow:0 0 8px #2d9fff; }
.title-wing.right { transform:scaleX(-1); }
.header-clock { color:#8fcce8; font-size:13px; letter-spacing:1px; }
.clock-dot { display:inline-block; width:7px; height:7px; margin-right:9px; border-radius:50%; background:#38e6ff; box-shadow:0 0 9px #38e6ff; }
.header-actions { display:flex; justify-content:flex-end; min-width:0; }
.header-actions :deep(.el-button) { color:#a9d9ec; margin-left:4px; }
.header-actions :deep(.el-button:hover) { color:#fff; background:rgba(34,151,255,.16); }
.screen-layout { position:relative; z-index:2; display:grid; grid-template-columns:minmax(250px, 310px) minmax(520px, 1fr) minmax(270px, 320px); gap:14px; min-height:calc(100vh - 74px); padding:14px 18px 18px; box-sizing:border-box; }
.screen-column { display:grid; gap:13px; min-width:0; }
.left-column { grid-template-rows:minmax(215px,.9fr) minmax(190px,.75fr) minmax(220px,1fr); }
.right-column { grid-template-rows:minmax(180px,.68fr) minmax(160px,.6fr) minmax(250px,1.15fr); }
.data-panel { position:relative; min-width:0; overflow:hidden; padding:15px 16px; border:1px solid rgba(67,182,255,.26); background:linear-gradient(135deg,rgba(7,37,72,.9),rgba(3,20,42,.76)); box-shadow:inset 0 0 28px rgba(23,107,174,.08),0 0 22px rgba(0,0,0,.2); box-sizing:border-box; }
.data-panel::before,.data-panel::after { content:""; position:absolute; width:18px; height:18px; border-color:#32c9ff; opacity:.85; }
.data-panel::before { top:-1px; left:-1px; border-top:2px solid; border-left:2px solid; }
.data-panel::after { right:-1px; bottom:-1px; border-right:2px solid; border-bottom:2px solid; }
.panel-title { display:flex; align-items:center; gap:8px; height:29px; margin-bottom:13px; padding-left:9px; color:#dff8ff; font-weight:700; letter-spacing:1px; border-left:3px solid var(--cyan); background:linear-gradient(90deg,rgba(32,130,229,.22),transparent); }
.panel-title :deep(svg),.panel-title > svg { width:17px; color:#43d7ff; }
.panel-title-action { justify-content:space-between; }
.panel-title-action > span { display:flex; align-items:center; gap:8px; }
.panel-title-action button { border:0; color:#63ccf3; background:transparent; cursor:pointer; font-size:12px; }
.asset-grid { display:grid; grid-template-columns:1fr 1fr; gap:9px; }
.asset-card { display:flex; align-items:center; gap:10px; min-width:0; padding:11px 8px; border:1px solid rgba(72,177,241,.14); background:linear-gradient(90deg,rgba(21,88,157,.3),rgba(3,31,61,.18)); }
.asset-card .el-icon { flex:0 0 31px; height:31px; color:#49dfff; font-size:25px; filter:drop-shadow(0 0 6px rgba(55,204,255,.7)); }
.asset-card div { display:flex; flex-direction:column; }
.asset-card strong { color:#fff; font-size:22px; line-height:1; }
.asset-card span { margin-top:5px; color:#78a9c4; font-size:12px; }
.asset-support { display:grid; grid-template-columns:repeat(3,1fr); margin-top:13px; padding-top:11px; border-top:1px dashed rgba(70,167,222,.25); }
.asset-support div { display:flex; flex-direction:column; align-items:center; border-right:1px solid rgba(70,167,222,.18); }
.asset-support div:last-child { border:0; }
.asset-support span { color:#719fb8; font-size:11px; }
.asset-support strong { margin-top:4px; color:#5ee6ff; font-size:17px; }
.donut-layout { display:flex; align-items:center; justify-content:space-around; gap:15px; min-height:125px; }
.usage-donut { display:grid; place-items:center; flex:0 0 116px; width:116px; height:116px; border-radius:50%; background:conic-gradient(#27d9ff 0 var(--usage-angle),rgba(38,96,135,.3) var(--usage-angle) 360deg); box-shadow:0 0 22px rgba(39,217,255,.18); }
.usage-donut::before { content:""; grid-area:1/1; width:84px; height:84px; border-radius:50%; background:#061a33; box-shadow:inset 0 0 16px rgba(22,113,181,.4); }
.usage-donut div { z-index:1; grid-area:1/1; text-align:center; }
.usage-donut strong { display:block; font-size:22px; color:#fff; }
.usage-donut span { color:#78aec7; font-size:11px; }
.legend-stack { flex:1; min-width:100px; }
.legend-stack > div { display:grid; grid-template-columns:9px 1fr auto; align-items:center; gap:7px; margin:9px 0; color:#8cb5c9; font-size:12px; }
.legend-stack i { width:7px; height:7px; border-radius:50%; }
.legend-stack i.used { background:#2bdcff; box-shadow:0 0 6px #2bdcff; }.legend-stack i.free{background:#466e90}.legend-stack i.abnormal{background:#ff5c6d;box-shadow:0 0 6px #ff5c6d}
.legend-stack strong { color:#e9faff; }.legend-stack p { margin:12px 0 0; color:#5f8fa9; font-size:11px; }
.alert-list,.event-list { display:flex; flex-direction:column; gap:6px; }
.alert-item { display:grid; grid-template-columns:42px 1fr 6px; align-items:center; gap:8px; width:100%; min-width:0; padding:8px; border:0; border-bottom:1px dashed rgba(70,151,203,.19); color:inherit; text-align:left; background:rgba(12,51,87,.2); cursor:pointer; }
.severity { padding:3px 4px; color:#ffd26d; font-size:10px; text-align:center; border:1px solid rgba(255,185,73,.35); background:rgba(255,159,38,.09); }
.severity.critical,.severity.major { color:#ff7e89; border-color:rgba(255,65,82,.45); background:rgba(255,65,82,.1); }
.alert-copy { min-width:0; }.alert-copy strong,.event-item strong { display:block; overflow:hidden; color:#cdebf5; font-size:12px; font-weight:500; text-overflow:ellipsis; white-space:nowrap; }.alert-copy small,.event-item small { display:block; margin-top:4px; color:#547f98; font-size:10px; }.alert-item > i { width:5px; height:5px; border-radius:50%; background:#ff5c6d; box-shadow:0 0 7px #ff5c6d; }
.panel-empty { display:grid; place-items:center; min-height:105px; color:#547e96; font-size:12px; }
.digital-twin-center { display:grid; grid-template-rows:38px 66px minmax(410px,1fr) 58px; gap:8px; min-width:0; min-height:0; }
.center-toolbar { display:flex; align-items:center; justify-content:space-between; min-width:0; padding:0 8px; color:#77a9c2; font-size:12px; }
.building-picker { display:flex; align-items:center; gap:10px; }.building-picker :deep(.el-select){width:178px}.building-picker :deep(.el-select__wrapper){min-height:30px;background:rgba(4,35,67,.88);box-shadow:0 0 0 1px rgba(52,169,236,.35) inset}.building-picker :deep(.el-select__selected-item){color:#dff8ff}.data-time{white-space:nowrap}
.floating-kpis { display:grid; grid-template-columns:repeat(4,minmax(90px,1fr)); gap:10px; padding:0 5%; }
.kpi-chip { position:relative; display:flex; align-items:baseline; justify-content:center; gap:3px; padding:9px 8px; border:1px solid rgba(57,184,255,.3); clip-path:polygon(8% 0,92% 0,100% 50%,92% 100%,8% 100%,0 50%); background:linear-gradient(180deg,rgba(11,73,132,.75),rgba(5,37,71,.65)); text-align:center; }
.kpi-chip strong { color:#ffca5a; font-size:22px; text-shadow:0 0 10px rgba(255,191,52,.3); }.kpi-chip small{color:#6da8c3;font-size:10px}.kpi-chip span{margin-left:7px;color:#aad7e8;font-size:11px}
.twin-stage { position:relative; min-width:0; min-height:0; overflow:hidden; border:1px solid rgba(55,166,231,.15); background:radial-gradient(circle at center,rgba(8,70,124,.13),rgba(1,11,25,.1) 63%); }
.stage-corner { position:absolute; z-index:3; width:38px; height:38px; pointer-events:none; }.stage-corner.top-left{top:4px;left:4px;border-top:2px solid #35c9ff;border-left:2px solid #35c9ff}.stage-corner.top-right{top:4px;right:4px;border-top:2px solid #35c9ff;border-right:2px solid #35c9ff}.stage-corner.bottom-left{bottom:4px;left:4px;border-bottom:2px solid #35c9ff;border-left:2px solid #35c9ff}.stage-corner.bottom-right{right:4px;bottom:4px;border-right:2px solid #35c9ff;border-bottom:2px solid #35c9ff}
.building-caption { position:absolute; z-index:4; bottom:16px; left:50%; display:flex; flex-direction:column; align-items:center; transform:translateX(-50%); pointer-events:none; }.building-caption span{color:#36cfff;font-size:10px;letter-spacing:3px}.building-caption strong{margin-top:3px;color:#e6fbff;font-size:16px;letter-spacing:2px;text-shadow:0 0 10px #159ee5}.building-caption small{margin-top:4px;color:#527f98;font-size:10px;white-space:nowrap}
.selection-card { position:absolute; z-index:4; right:16px; bottom:16px; display:flex; flex-direction:column; min-width:150px; padding:9px 11px; border-left:2px solid #2fd8ff; background:rgba(3,25,49,.78); pointer-events:none; }.selection-card span{color:#5995b0;font-size:10px}.selection-card strong{margin:3px 0;color:#dff9ff;font-size:13px}.selection-card small{color:#6c9fb7;font-size:10px}
.center-status-strip { display:grid; grid-template-columns:repeat(3,1fr); align-items:center; border-top:1px solid rgba(51,180,246,.28); border-bottom:1px solid rgba(51,180,246,.15); background:linear-gradient(90deg,transparent,rgba(8,62,108,.55),transparent); }
.center-status-strip div { position:relative; display:flex; align-items:baseline; justify-content:center; gap:10px; border-right:1px solid rgba(48,151,211,.18); }.center-status-strip div:last-child{border:0}.center-status-strip span{color:#76a9c0;font-size:11px}.center-status-strip strong{font-size:21px}.center-status-strip i{width:6px;height:6px;border-radius:50%}.center-status-strip i.cyan{background:#31e5ff;box-shadow:0 0 8px #31e5ff}.center-status-strip i.red{background:#ff5b6c;box-shadow:0 0 8px #ff5b6c}.center-status-strip i.amber{background:#ffc14f;box-shadow:0 0 8px #ffc14f}
.dtu-numbers { display:grid; grid-template-columns:1fr 1fr; gap:10px; }.dtu-numbers div{display:flex;align-items:center;justify-content:space-between;padding:13px;border:1px solid rgba(66,170,228,.16);background:rgba(13,62,104,.24)}.dtu-numbers span{color:#719fb8;font-size:12px}.dtu-numbers strong{font-size:27px}.dtu-numbers .online strong{color:#43e7ff}.dtu-numbers .offline strong{color:#ff6d79}
.rate-track { height:7px; margin-top:17px; overflow:hidden; background:rgba(52,93,123,.35); }.rate-track i{display:block;height:100%;background:linear-gradient(90deg,#188eff,#34ecff);box-shadow:0 0 8px #24cfff;transition:width .5s}.rate-copy{display:flex;align-items:center;margin-top:8px;color:#6d9db6;font-size:11px}.rate-copy strong{margin-left:auto;color:#e7faff;font-size:16px}.rate-copy small{margin-left:10px;color:#547e95}
.info-point-row { display:flex;align-items:center;justify-content:space-between;margin:10px 0;padding:12px 14px;border-left:3px solid #37cfff;background:linear-gradient(90deg,rgba(36,133,203,.22),transparent);color:#8ebace;font-size:12px}.info-point-row strong{color:#e7fbff;font-size:22px}.info-point-row.important{border-color:#ffbd4b;background:linear-gradient(90deg,rgba(210,135,30,.15),transparent)}.info-point-row.important strong{color:#ffcb62}.info-point-total{padding-top:5px;color:#557e96;font-size:11px;text-align:right}
.event-item { display:grid; grid-template-columns:40px minmax(0,1fr); align-items:center; gap:9px; padding:8px 5px; border-bottom:1px dashed rgba(72,157,210,.2); }.event-type{padding:4px 2px;color:#57ddff;font-size:10px;text-align:center;border:1px solid rgba(63,199,243,.3);background:rgba(30,145,211,.1)}.event-type.mac{color:#c092ff;border-color:rgba(171,112,255,.33)}.event-type.device{color:#ffbe57;border-color:rgba(255,177,59,.33)}.event-item > div{min-width:0}
@media (max-width:1450px){.screen-layout{grid-template-columns:minmax(235px,270px) minmax(500px,1fr) minmax(245px,285px);gap:10px;padding:10px}.data-panel{padding:12px}.panel-title{margin-bottom:9px}.asset-card{padding:8px 6px}.asset-card strong{font-size:19px}.title-wing{width:70px}.kpi-chip span{display:none}}
@media (max-width:1180px){.operations-screen-v2{overflow:auto}.screen-header{grid-template-columns:1fr auto 1fr}.title-wrap h1{font-size:23px}.title-wing{display:none}.screen-layout{grid-template-columns:minmax(230px,290px) minmax(520px,1fr);grid-template-areas:"left center" "right center";min-width:900px}.left-column{grid-area:left}.right-column{grid-area:right}.digital-twin-center{grid-area:center;min-height:760px}}
@media (max-width:900px){.screen-header{grid-template-columns:1fr;gap:6px;height:auto;min-width:0;padding:12px}.header-clock,.header-actions{justify-self:center}.header-actions{justify-content:center}.screen-layout{display:flex;flex-direction:column;min-width:0}.digital-twin-center{order:-1;min-height:680px}.screen-column{grid-template-rows:none}.data-panel{min-height:180px}}
@media (max-width:620px){.floating-kpis{grid-template-columns:1fr 1fr}.digital-twin-center{grid-template-rows:38px 120px minmax(400px,1fr) 58px}.center-toolbar{align-items:flex-start;gap:6px}.data-time{display:none}.selection-card{display:none}.center-status-strip span{display:none}.title-wrap h1{font-size:20px;letter-spacing:4px}}
</style>
