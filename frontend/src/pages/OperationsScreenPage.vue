<script setup lang="ts">
import { canView } from '../utils/menuAccess';
import MenuLink from '../components/MenuLink.vue';
import { Moon, Sunny, ArrowLeft, ArrowRight, DataLine, FullScreen, OfficeBuilding, Refresh, Warning } from '@element-plus/icons-vue';
import { computed, onMounted, onUnmounted, ref, shallowRef } from 'vue';
import { useRouter } from 'vue-router';
import http from '../api/http';
import OperationsDigitalTwin from '../components/OperationsDigitalTwin.vue';
import { useAuthStore } from '../stores/auth';
import type {
  DigitalTwinFloor, DigitalTwinRack, DigitalTwinSceneData,
  ScreenActiveAlert, ScreenBuildingOption, ScreenEvent, ScreenOverview
} from '../types/operationsScreen';
import { ratioPercent } from '../utils/digitalTwin';

const router = useRouter();
const auth = useAuthStore();
const canOpenRack = computed(() => canView(auth.user, '/racks'));
const themeKey = `smart_patch_screen_theme_${auth.user?.id ?? 'local'}`;
const theme = ref<'light' | 'dark'>(localStorage.getItem(themeKey) === 'dark' ? 'dark' : 'light');
function toggleTheme() {
  theme.value = theme.value === 'light' ? 'dark' : 'light';
  localStorage.setItem(themeKey, theme.value);
}

const screen = ref<HTMLElement>();
const twin = ref<InstanceType<typeof OperationsDigitalTwin>>();
const overview = shallowRef<ScreenOverview>();
const scene = shallowRef<DigitalTwinSceneData>();
const selectedBuildingId = ref<number>();
const selectedFloorId = ref<number>();
const selectedRackId = ref<number>();
const selectedAlertId = ref<number>();
const focusRequest = ref(0);
const sort = ref<'exceptions' | 'name'>('exceptions');
const buildingSearch = ref('');
const overviewLoading = ref(false);
const overviewStale = ref(false);
const sceneLoading = ref(false);
const sceneStale = ref(false);
const localizationError = ref('');
const lastSuccess = ref('');
const currentTime = ref(new Date());
const isFullscreen = ref(false);
const fullscreenFailed = ref(false);

let overviewRequest: AbortController | undefined;
let sceneRequest: { buildingId: number; controller: AbortController } | undefined;
let pendingLocation: ScreenActiveAlert | undefined;
let clockTimer: number | undefined;
let refreshTimer: number | undefined;

const dateTime = new Intl.DateTimeFormat('zh-CN', {
  month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', hour12: false
});
const clock = new Intl.DateTimeFormat('zh-CN', {
  year: 'numeric', month: '2-digit', day: '2-digit',
  hour: '2-digit', minute: '2-digit', second: '2-digit', hour12: false
});
const numberFormat = new Intl.NumberFormat('zh-CN');

const buildings = computed(() => [...(overview.value?.buildings || [])].sort((a, b) =>
  (sort.value === 'exceptions' ? buildingPriority(b) - buildingPriority(a) : 0)
  || a.name.localeCompare(b.name, 'zh-CN', { numeric: true }) || a.id - b.id
));
const visibleBuildings = computed(() => {
  const value = buildingSearch.value.trim().toLowerCase();
  return buildings.value.filter((item) => !value || [item.name, item.code].some((part) => part?.toLowerCase().includes(value)));
});
const selectedBuilding = computed(() => buildings.value.find((building) => building.id === selectedBuildingId.value));
const currentScene = computed(() => scene.value?.building.id === selectedBuildingId.value ? scene.value : undefined);
const selectedFloor = computed(() => currentScene.value?.floors.find((floor) => floor.id === selectedFloorId.value));
const selectedRack = computed(() => selectedFloor.value?.racks.find((rack) => rack.id === selectedRackId.value));
const currentAsset = computed(() => selectedRack.value || selectedFloor.value);
const scopedDeviceCount = computed(() => currentAsset.value
  ? currentAsset.value.device_count
  : currentScene.value?.floors.reduce((sum, floor) => sum + floor.device_count, 0));
const selectedAlert = computed(() => overview.value?.activeAlerts.find((alert) => alert.id === selectedAlertId.value));

const portUsage = computed(() => overview.value?.patchPanelPortUsage);
const dtuUsage = computed(() => overview.value?.dtuUsage);
const portPercent = computed(() => ratioPercent(portUsage.value?.used ?? NaN, portUsage.value?.total ?? NaN));
const dtuPercent = computed(() => ratioPercent(dtuUsage.value?.online ?? NaN, dtuUsage.value?.total ?? NaN));
const offlineDtus = computed(() => dtuUsage.value && Math.max(0, dtuUsage.value.total - (dtuUsage.value.online ?? 0)));
const metrics = computed(() => [
  { label: '楼栋 / 机柜', value: countPair(overview.value?.assets.buildings, overview.value?.assets.racks), caption: '全局资源', to: '/building-workbench' },
  { label: 'DTU 在线率', value: percent(dtuPercent.value), caption: countPair(dtuUsage.value?.online, dtuUsage.value?.total) + ' 在线', tone: dtuPercent.value === null ? '' : offlineDtus.value ? 'warning' : 'good', to: '/workbench/dtu-monitor' },
  { label: 'DTU 离线', value: count(offlineDtus.value), caption: '未归档 DTU', tone: offlineDtus.value ? 'warning' : '', to: { path: '/workbench/dtu-monitor', query: { onlineStatus: 'OFFLINE' } } },
  { label: '电子配线架端口使用率', value: percent(portPercent.value), caption: countPair(portUsage.value?.used, portUsage.value?.total) + ' 已用', to: { path: '/ports', query: { deviceType: 'ELECTRONIC_PATCH_PANEL' } } },
  { label: '异常配线架端口', value: count(portUsage.value?.abnormal), caption: '异常独立统计', tone: portUsage.value?.abnormal ? 'danger' : '', to: { path: '/ports', query: { deviceType: 'ELECTRONIC_PATCH_PANEL' } } },
  { label: '活跃告警', value: count(overview.value?.alertSummary?.total), caption: '严重 ' + count(overview.value?.alertSummary ? (overview.value.alertSummary.bySeverity.CRITICAL ?? 0) : undefined), tone: overview.value?.alertSummary?.total ? 'danger' : '', to: { path: '/phase2/alerts', query: { active: '1' } } }
]);

function count(value?: number | null) {
  return typeof value === 'number' && Number.isFinite(value) ? numberFormat.format(value) : '—';
}

function countPair(value?: number | null, total?: number | null) {
  return value == null || total == null ? '—' : count(value) + ' / ' + count(total);
}

function percent(value: number | null) {
  return value === null ? '—' : count(value) + '%';
}

function buildingPriority(building: ScreenBuildingOption) {
  if ((building.alert_count ?? 0) > 0) return 2;
  return (building.dtu_total ?? 0) > (building.dtu_online ?? 0) ? 1 : 0;
}

function formatTime(value?: string) {
  if (!value) return '—';
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? value : dateTime.format(date);
}

function severityLabel(value?: string) {
  return ({ CRITICAL: '严重', MAJOR: '重要', WARNING: '警告', MINOR: '次要' } as Record<string, string>)[value?.toUpperCase() || ''] || '提示';
}

function severityTone(value?: string) {
  const level = value?.toUpperCase();
  return level === 'CRITICAL' ? 'danger' : level === 'WARNING' || level === 'MAJOR' ? 'warning' : 'neutral';
}

function lifecycleLabel(value?: string) {
  return ({ ACTIVE: '待处理', ACKED: '已确认', PROCESSING: '处理中' } as Record<string, string>)[value || ''] || value || '—';
}

function alertLocation(alert: ScreenActiveAlert) {
  return [alert.building_name, alert.floor_name, alert.rack_name].filter(Boolean).join(' / ') || '位置未关联';
}

function eventLabel(category: string) {
  return ({ PORT: '端口', LINK: '链路', MAC: 'MAC', DEVICE: '设备指令' } as Record<string, string>)[category] || '事件';
}

function eventStatus(value?: string) {
  return ({
    SUCCESS: '成功', COMPLETED: '已完成', RESPONDED: '已响应', PENDING: '待执行',
    FAILED: '失败', TIMED_OUT: '超时', ERROR: '错误', PARTIAL_TIMEOUT: '部分超时',
    RUNNING: '执行中', PUBLISHED: '已发布', PROCESSED: '已处理', IGNORED: '已忽略',
    RECEIVED: '已接收', ACTIVE: '活跃', OPEN: '未关闭', RESOLVED: '已恢复',
    RECOVERED: '已恢复', CLOSED: '已关闭', APPLIED: '已应用'
  } as Record<string, string>)[value?.toUpperCase() || ''] || value || '—';
}

function eventTitle(event: ScreenEvent) {
  const name = ({
    CONNECT: '跳线连接', DISCONNECT: '跳线断开', MOVE: '跳线移动',
    REGISTER: '设备注册', QUERY_STATUS: '查询状态', MAC_MOVED: 'MAC 迁移', MAC_DRIFT: 'MAC 漂移',
    MAC_FLAPPING: 'MAC 抖动', MAC_OVER_LIMIT: 'MAC 数量超限'
  } as Record<string, string>)[event.event_type || ''];
  return name || event.event_type || event.title || '状态变更';
}

function eventTarget(event: ScreenEvent) {
  if (event.category === 'PORT') return { path: '/ports', query: { deviceType: 'ELECTRONIC_PATCH_PANEL' } };
  if (event.category === 'MAC') return '/nms/mac-monitor';
  if (event.category === 'DEVICE' && ['SUPER_ADMIN', 'ADMIN'].includes(String(auth.user?.role || '').toUpperCase())) {
    return { path: '/service/commands', query: { keyword: event.title } };
  }
  return undefined;
}

function selectFloor(floor: DigitalTwinFloor) {
  selectedFloorId.value = floor.id;
  if (!floor.racks.some((rack) => rack.id === selectedRackId.value)) selectedRackId.value = undefined;
}

function selectRack(rack: DigitalTwinRack) {
  selectedRackId.value = rack.id;
}

function openRack(rack: DigitalTwinRack) {
  if (!canOpenRack.value) return;
  void router.push({ path: '/racks', query: { rackId: rack.id } });
}

function selectBuilding(buildingId?: number, alert?: ScreenActiveAlert) {
  pendingLocation = alert;
  localizationError.value = '';
  if (selectedBuildingId.value !== buildingId) {
    selectedBuildingId.value = buildingId;
    selectedFloorId.value = undefined;
    selectedRackId.value = undefined;
    sceneStale.value = false;
    scene.value = undefined;
    if (buildingId == null) {
      sceneRequest?.controller.abort();
      sceneRequest = undefined;
      sceneLoading.value = false;
    }
  }
  if (buildingId == null) return;
  if (!alert || !currentScene.value || !applyLocation(currentScene.value)) void loadScene(buildingId);
}

function applyLocation(data: DigitalTwinSceneData) {
  const alert = pendingLocation;
  if (!alert) return false;
  const floor = data.floors.find((item) => item.id === alert.floor_id);
  const rack = floor?.racks.find((item) => item.id === alert.rack_id);
  if (!floor || !rack) return false;
  selectFloor(floor);
  selectRack(rack);
  focusRequest.value += 1;
  pendingLocation = undefined;
  return true;
}

function locateAlert(alert: ScreenActiveAlert) {
  if (alert.building_id != null && alert.floor_id != null && alert.rack_id != null) {
    selectBuilding(alert.building_id, alert);
  }
}

function inspectAlert(id: number) {
  selectedAlertId.value = id;
  pendingLocation = undefined;
  localizationError.value = '';
}

async function loadScene(buildingId: number) {
  if (sceneRequest?.buildingId === buildingId) return;
  sceneRequest?.controller.abort();
  const request = { buildingId, controller: new AbortController() };
  sceneRequest = request;
  sceneLoading.value = true;
  try {
    const { data } = await http.get<DigitalTwinSceneData>('/screen/digital-twin', {
      params: { buildingId }, signal: request.controller.signal
    });
    if (sceneRequest !== request || selectedBuildingId.value !== buildingId) return;
    scene.value = data;
    sceneStale.value = false;
    const floor = data.floors.find((item) => item.id === selectedFloorId.value);
    selectedFloorId.value = floor?.id;
    selectedRackId.value = floor?.racks.find((rack) => rack.id === selectedRackId.value)?.id;
    if (pendingLocation && !applyLocation(data)) {
      localizationError.value = '当前楼栋中未找到关联机柜。';
      pendingLocation = undefined;
    }
  } catch {
    if (sceneRequest === request) {
      sceneStale.value = true;
      if (pendingLocation) {
        localizationError.value = '楼栋加载失败，暂时无法定位。';
        pendingLocation = undefined;
      }
    }
  } finally {
    if (sceneRequest === request) {
      sceneRequest = undefined;
      sceneLoading.value = false;
    }
  }
}

async function refresh() {
  if (overviewRequest) return;
  const request = new AbortController();
  overviewRequest = request;
  overviewLoading.value = true;
  try {
    const { data } = await http.get<ScreenOverview>('/screen/overview', { signal: request.signal });
    if (request.signal.aborted) return;
    overview.value = data;
    overviewStale.value = false;
    lastSuccess.value = data.generatedAt || new Date().toISOString();
    if (!selectedBuilding.value) {
      selectBuilding(buildings.value[0]?.id);
    } else {
      void loadScene(selectedBuilding.value.id);
    }
  } catch {
    if (!request.signal.aborted) overviewStale.value = true;
  } finally {
    if (overviewRequest === request) {
      overviewRequest = undefined;
      overviewLoading.value = false;
    }
  }
}

async function toggleFullscreen() {
  fullscreenFailed.value = false;
  try {
    if (document.fullscreenElement === screen.value) await document.exitFullscreen();
    else await screen.value?.requestFullscreen();
  } catch {
    fullscreenFailed.value = true;
  }
}

function syncFullscreen() {
  isFullscreen.value = document.fullscreenElement === screen.value;
}

onMounted(() => {
  void refresh();
  clockTimer = window.setInterval(() => { currentTime.value = new Date(); }, 1000);
  refreshTimer = window.setInterval(refresh, 30_000);
  document.addEventListener('fullscreenchange', syncFullscreen);
});
onUnmounted(() => {
  window.clearInterval(clockTimer);
  window.clearInterval(refreshTimer);
  overviewRequest?.abort();
  sceneRequest?.controller.abort();
  sceneRequest = undefined;
  document.removeEventListener('fullscreenchange', syncFullscreen);
});
</script>

<template>
  <main ref="screen" class="operations-screen" :data-theme="theme">
    <header class="screen-header">
      <div class="screen-brand"><span class="brand-mark" aria-hidden="true">SP</span><h1>综合运营大屏</h1></div>
      <div class="screen-header-meta">
        <span class="screen-freshness" :class="{ 'tone-warning': overviewStale }" role="status">
          <i aria-hidden="true"></i>
          <span v-if="overviewStale">{{ lastSuccess ? '数据过期 · 最近成功 ' + formatTime(lastSuccess) : '总览加载失败' }}</span>
          <span v-else-if="lastSuccess">更新于 {{ formatTime(lastSuccess) }}</span>
          <span v-else>正在读取数据</span>
        </span>
        <time class="screen-clock">{{ clock.format(currentTime) }}</time>
      </div>
      <div class="screen-actions">
        <button class="screen-button" type="button" @click="toggleTheme">
          <Moon v-if="theme === 'light'" /><Sunny v-else />{{ theme === 'light' ? '深色' : '浅色' }}
        </button>
        <button class="screen-button" type="button" :disabled="overviewLoading" @click="refresh(); twin?.refreshPlans()"><Refresh aria-hidden="true" />刷新</button>
        <button class="screen-button" type="button" @click="toggleFullscreen"><FullScreen aria-hidden="true" />{{ isFullscreen ? '退出全屏' : '全屏' }}</button>
        <button v-if="auth.user?.menuPaths === '/screen'" class="screen-button" type="button" @click="auth.logout(); router.replace('/login')">退出登录</button>
        <MenuLink v-else class="screen-button" :to="auth.user?.menuPaths?.split(',').find(path => path !== '/screen') || '/workbench/dtu-monitor'"><ArrowLeft aria-hidden="true" />返回系统</MenuLink>
      </div>
      <p v-if="fullscreenFailed" class="fullscreen-message" role="status">当前浏览器无法切换全屏。</p>
    </header>

    <section class="screen-metrics" aria-label="全局核心指标">
      <MenuLink keep-text v-for="metric in metrics" :key="metric.label" :to="metric.to" class="metric">
        <span>{{ metric.label }}</span>
        <strong :class="metric.tone && 'tone-' + metric.tone">{{ metric.value }}</strong>
        <small>{{ metric.caption }}</small>
        <ArrowRight class="metric-arrow" aria-hidden="true" />
      </MenuLink>
    </section>

    <section class="screen-layout">
      <div class="screen-column left-column">
        <section class="screen-panel buildings-panel" aria-labelledby="screen-buildings">
          <header class="panel-header">
            <h2 id="screen-buildings">楼栋运营状态</h2><span>{{ count(overview?.buildings.length) }} 栋</span>
          </header>
          <div v-if="buildings.length" class="building-filters">
            <input v-model="buildingSearch" aria-label="搜索楼栋" placeholder="搜索楼栋" />
            <select v-model="sort" aria-label="楼栋排序"><option value="exceptions">异常优先</option><option value="name">按名称</option></select>
          </div>
          <div v-if="visibleBuildings.length" class="building-list panel-scroll">
            <button v-for="building in visibleBuildings" :key="building.id" type="button" class="building-row"
              :aria-pressed="building.id === selectedBuildingId" @click="selectBuilding(building.id)">
              <span class="building-row-title">
                <strong>{{ building.name }}</strong>
                <span v-if="building.alert_count" class="tone-danger">{{ count(building.alert_count) }} 告警</span>
                <span v-else-if="buildingPriority(building) === 1" class="tone-warning">DTU 离线</span>
              </span>
              <small>{{ count(building.floor_count) }} 层 · {{ count(building.rack_count) }} 机柜 · DTU {{ countPair(building.dtu_online, building.dtu_total) }}</small>
            </button>
          </div>
          <p v-else class="panel-empty">{{ !overview ? '等待楼栋数据' : buildings.length ? '没有匹配的楼栋' : '尚未建立楼栋' }}</p>
        </section>

        <section class="screen-panel capacity-panel" aria-labelledby="screen-capacity">
          <header class="panel-header"><h2 id="screen-capacity">资源容量</h2></header>
          <div class="capacity-content panel-scroll">
            <div class="capacity-line"><span>电子配线架端口</span><strong>{{ percent(portPercent) }}</strong></div>
            <div v-if="portPercent !== null" class="capacity-track" role="progressbar" aria-label="配线架端口使用率"
              :aria-valuenow="portPercent"><i :style="{ width: portPercent + '%' }"></i></div>
            <dl class="capacity-metrics">
              <div><dt>已使用</dt><dd>{{ count(portUsage?.used) }}</dd></div>
              <div><dt>空闲</dt><dd>{{ count(portUsage?.free) }}</dd></div>
              <div><dt>异常端口</dt><dd :class="{ 'tone-danger': portUsage?.abnormal }">{{ count(portUsage?.abnormal) }}</dd></div>
            </dl>
            <div class="capacity-line secondary-line"><span>普通信息点</span><strong>{{ count(overview?.infoPointSummary.normal) }}</strong></div>
            <div class="capacity-line secondary-line"><span>重要信息点</span><strong>{{ count(overview?.infoPointSummary.important) }}</strong></div>
            <details class="asset-details">
              <summary>全局资产</summary>
              <dl>
                <div><dt>楼栋</dt><dd>{{ count(overview?.assets.buildings) }}</dd></div>
                <div><dt>楼层</dt><dd>{{ count(overview?.assets.floors) }}</dd></div>
                <div><dt>房间</dt><dd>{{ count(overview?.assets.rooms) }}</dd></div>
                <div><dt>机柜</dt><dd>{{ count(overview?.assets.racks) }}</dd></div>
                <div><dt>DTU</dt><dd>{{ count(overview?.assets.dtus) }}</dd></div>
                <div><dt>交换机</dt><dd>{{ count(overview?.assets.switches) }}</dd></div>
                <div><dt>配线架</dt><dd>{{ count(overview?.assets.patchPanels) }}</dd></div>
                <div><dt>信息点</dt><dd>{{ count(overview?.assets.infoPoints) }}</dd></div>
              </dl>
            </details>
          </div>
        </section>
      </div>

      <section class="screen-panel digital-twin-center" aria-labelledby="screen-twin">
        <header class="panel-header twin-header">
          <div><h2 id="screen-twin">楼宇数字孪生</h2><p v-if="selectedBuilding">{{ selectedBuilding.name }} · {{ count(selectedBuilding.floor_count) }} 层 · {{ count(selectedBuilding.rack_count) }} 机柜</p></div>
          <div class="twin-header-status">
            <MenuLink to="/cad-imports/campus?published=1" class="screen-button">园区光缆</MenuLink>
            <span v-if="sceneStale" class="tone-warning" role="status">{{ currentScene ? '楼栋数据过期' : '楼栋加载失败' }}</span>
          </div>
        </header>

        <div v-if="currentScene?.floors.length" class="screen-scene">
          <OperationsDigitalTwin ref="twin" :key="selectedBuildingId" :data="currentScene" :selected-floor-id="selectedFloorId"
            :selected-rack-id="selectedRackId" :focus-request="focusRequest"
            @floor-select="selectFloor" @rack-select="selectRack" @rack-open="openRack" />
        </div>
        <div v-else class="scene-empty">
          <OfficeBuilding aria-hidden="true" />
          <strong>{{ sceneLoading || (!overview && !overviewStale) ? '正在读取空间数据' : sceneStale || !overview ? '空间数据暂不可用' : selectedBuilding ? '当前楼栋暂无楼层' : '尚未建立楼栋' }}</strong>
          <p v-if="overview && !selectedBuilding">已登记 DTU {{ count(overview.assets.dtus) }} 台 · 配线架 {{ count(overview.assets.patchPanels) }} 台 · 交换机 {{ count(overview.assets.switches) }} 台</p>
          <MenuLink v-if="overview && !sceneStale" class="screen-button" to="/building-workbench">打开楼栋管理<ArrowRight aria-hidden="true" /></MenuLink>
          <button v-else-if="sceneStale && selectedBuilding" class="screen-button" type="button" @click="loadScene(selectedBuilding.id)">重新加载楼栋</button>
        </div>

        <div v-if="currentScene?.floors.length" class="scene-selection">
          <div class="selection-header">
            <strong>{{ [selectedBuilding?.name, selectedFloor?.name, selectedRack?.room_name, [selectedRack?.name, selectedRack?.code].filter(Boolean).join(' · ')].filter(Boolean).join(' / ') }}</strong>
            <span v-if="!selectedFloor && lastSuccess">更新于 {{ formatTime(lastSuccess) }}</span>
            <button v-if="canOpenRack && selectedRack" class="screen-button selection-link" type="button" @click="openRack(selectedRack)">查看机柜<ArrowRight aria-hidden="true" /></button>
          </div>
          <dl class="selection-metrics">
            <div v-if="selectedFloor && !selectedRack"><dt>房间</dt><dd>{{ count(selectedFloor.room_count) }}</dd></div>
            <div v-if="!selectedRack"><dt>机柜</dt><dd>{{ count(selectedFloor?.rack_count ?? selectedBuilding?.rack_count) }}</dd></div>
            <div><dt>设备</dt><dd>{{ count(scopedDeviceCount) }}</dd></div>
            <div><dt>DTU 在线</dt><dd>{{ countPair(currentAsset?.dtu_online ?? selectedBuilding?.dtu_online, currentAsset?.dtu_total ?? selectedBuilding?.dtu_total) }}</dd></div>
            <div><dt>活跃告警</dt><dd>{{ count(currentAsset?.alert_count ?? selectedBuilding?.alert_count) }}</dd></div>
          </dl>
          <div v-if="selectedFloor?.racks.length" class="rack-options" aria-label="当前楼层机柜">
            <button v-for="rack in selectedFloor.racks" :key="rack.id" class="screen-button" type="button"
              :aria-pressed="rack.id === selectedRackId" @click="selectRack(rack)">{{ [rack.name, rack.code].filter(Boolean).join(' · ') }}</button>
          </div>
        </div>
      </section>

      <div class="screen-column right-column">
        <section class="screen-panel alerts-panel" aria-labelledby="screen-alerts">
          <header class="panel-header"><h2 id="screen-alerts"><Warning aria-hidden="true" />活跃告警</h2><MenuLink to="/phase2/alerts?active=1">查看全部</MenuLink></header>
          <p v-if="overview?.alertSummary" class="alert-counts">
            <span class="tone-danger">严重 {{ count(overview.alertSummary.bySeverity.CRITICAL ?? 0) }}</span>
            <span class="tone-warning">警告 {{ count(overview.alertSummary.bySeverity.WARNING ?? 0) }}</span>
            <span>共 {{ count(overview.alertSummary.total) }} 条</span>
          </p>
          <div v-if="overview?.activeAlerts.length" class="alerts-list panel-scroll">
            <button v-for="alert in overview.activeAlerts" :key="alert.id" type="button" class="alert-row"
              :aria-pressed="alert.id === selectedAlertId" @click="inspectAlert(alert.id)">
              <span class="screen-tag" :class="'tone-' + severityTone(alert.severity)">{{ severityLabel(alert.severity) }}</span>
              <span class="stream-copy"><strong>{{ alert.title || alert.alert_type || '告警' }}</strong><small>{{ alertLocation(alert) }}</small></span>
              <time>{{ formatTime(alert.last_seen_at) }}</time>
            </button>
          </div>
          <p v-else class="panel-empty">{{ overview ? '当前无活跃告警' : '等待告警数据' }}</p>
          <div v-if="selectedAlert" class="alert-inspector" aria-label="所选告警">
            <strong>{{ selectedAlert.title || selectedAlert.alert_type }}</strong>
            <p>{{ severityLabel(selectedAlert.severity) }} · {{ lifecycleLabel(selectedAlert.lifecycle_status) }} · {{ alertLocation(selectedAlert) }} · 最近发生 {{ formatTime(selectedAlert.last_seen_at) }}</p>
            <div class="inspector-actions">
              <button v-if="selectedAlert.building_id && selectedAlert.floor_id && selectedAlert.rack_id" class="screen-button" type="button" @click="locateAlert(selectedAlert)">定位机柜</button>
              <MenuLink class="screen-button" :to="{ path: '/phase2/alerts', query: { alertId: selectedAlert.id } }">告警详情<ArrowRight aria-hidden="true" /></MenuLink>
            </div>
            <p v-if="localizationError" class="tone-warning" role="status">{{ localizationError }}</p>
          </div>
        </section>

        <section class="screen-panel events-panel" aria-labelledby="screen-events">
          <header class="panel-header"><h2 id="screen-events"><DataLine aria-hidden="true" />最新运营事件</h2></header>
          <ul v-if="overview?.latestEvents.length" class="event-list panel-scroll">
            <li v-for="event in overview.latestEvents" :key="event.event_key" class="event-row">
              <span class="screen-tag">{{ eventLabel(event.category) }}</span>
              <div class="stream-copy">
                <MenuLink keep-text v-if="eventTarget(event)" :to="eventTarget(event)!">{{ eventTitle(event) }}</MenuLink>
                <strong v-else>{{ eventTitle(event) }}</strong>
                <small>{{ eventStatus(event.status) }}<template v-if="event.title && event.title !== eventTitle(event)"> · {{ event.title }}</template></small>
              </div>
              <time>{{ formatTime(event.event_time) }}</time>
            </li>
          </ul>
          <p v-else class="panel-empty">{{ overview ? '暂无运营事件' : '等待事件数据' }}</p>
        </section>
      </div>
    </section>
  </main>
</template>

<style scoped src="../styles/operations-screen.css"></style>
