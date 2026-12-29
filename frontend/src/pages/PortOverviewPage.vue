<script setup lang="ts">
import { isPassivePanelType } from '../utils/panelModel';
import MenuLink from '../components/MenuLink.vue';
import { Aim, Close, Filter, Refresh, Search } from '@element-plus/icons-vue';
import { ElMessage } from 'element-plus';
import { computed, nextTick, onMounted, onUnmounted, reactive, ref, watch } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import { useBasicData } from '../composables/useBasicData';
import http from '../api/http';
import WorkbenchLayout from '../components/WorkbenchLayout.vue';
import { useAuthStore } from '../stores/auth';
import { readApiErrorMessage } from '../utils/apiError';
import { commandStatusBadge } from '../utils/controlInterface';
import { formatDateTime } from '../utils/opsMonitor';
import SwitchLinkSummary from '../components/SwitchLinkSummary.vue';
import SwitchPortPlan from '../components/SwitchPortPlan.vue';
import { overviewLink, panelPeer, wiringLabel } from '../utils/switchPort';
import RfidStatus from '../components/rack/RfidStatus.vue';
import { type SwitchPurposeRequest, passiveWiringLabel, portPurposes, portPurposeLabel, mappingSyncMeta, mappingVersionSuffix, peerLabel, portStateMeta, verificationReasonText } from '../utils/portOverview';
import {
  buildNavigationSections,
  navigationCategory,
  navigationGroupKey,
  navigationSectionKey,
  plannedDtuSummary,
  type NavigationType
} from '../utils/portNavigation';
import {
  extractSseFrames,
  portOverviewEventUrl,
  type PortOverviewRealtimeEvent
} from '../utils/portOverviewRealtime';

type DataRow = Record<string, any>;
type CommandResult = {
  commandId: number;
  commandNo: string;
  publish: { mqttTopic: string; mqttMsgId: string; status: string };
};
type RealtimeState = 'connecting' | 'connected' | 'disconnected';

const auth = useAuthStore();
const route = useRoute();
const router = useRouter();
const loading = ref(false);
const navigationLoading = ref(false);
const deviceLoading = ref(false);
const detailLoading = ref(false);
const ledSubmitting = ref(false);
const workbench = ref<InstanceType<typeof WorkbenchLayout>>();
const detailHeading = ref<HTMLHeadingElement>();
const portViewport = ref<HTMLElement>();
const portViewportWidth = ref(0);
const options = reactive({ buildings: [] as DataRow[], floors: [] as DataRow[], rooms: [] as DataRow[], racks: [] as DataRow[], models: [] as DataRow[] });
const filters = reactive({
  buildingId: undefined as number | undefined,
  floorId: undefined as number | undefined,
  roomId: undefined as number | undefined,
  rackId: undefined as number | undefined,
  deviceType: route.query.deviceType === 'ELECTRONIC_PATCH_PANEL' || route.query.deviceType === 'PASSIVE_PATCH_PANEL' ? route.query.deviceType : '',
  modelId: undefined as number | undefined,
  state: '',
  keyword: '',
  abnormalOnly: false
});
const devices = ref<DataRow[]>([]);
const selectedDeviceId = ref<number>();
const selectedDevice = ref<DataRow>();
const summary = ref<DataRow>({});
const electronicPanelLabel = computed(() => {
  const label = deviceCatalog.label('ELECTRONIC_PATCH_PANEL');
  return label === '配线架' ? '电子配线架' : label;
});
const refreshedAt = ref('');
const navigationKeyword = ref('');
const deviceCatalog = useBasicData('device-types');
function portTypeLabel(type: string) {
  return type === 'ELECTRONIC_PATCH_PANEL' ? electronicPanelLabel.value : deviceCatalog.label(type);
}
const navigationType = ref<NavigationType>('ALL');
const expandedNavigation = ref(new Set<string>());
const selectedPort = ref<DataRow>();
const pastAlert = (row: DataRow) => ['CLOSED', 'RECOVERED', 'IGNORED'].includes(String(row.lifecycleStatus || row.status).toUpperCase());
const activeAlerts = computed(() => selectedPort.value?.alarms?.filter((a: DataRow) => !pastAlert(a)) || []);
const pastAlerts = computed(() => selectedPort.value?.alarms?.filter(pastAlert) || []);
const ledMode = ref('BLINK_BLUE');
const dispatchResult = ref<CommandResult>();
const commandStatus = ref<DataRow>();
const polling = ref(false);
const pollTimedOut = ref(false);
const realtimeState = ref<RealtimeState>('connecting');
let navigationRequestVersion = 0;
let navigationForegroundVersion = 0;
let deviceRequestVersion = 0;
let deviceForegroundVersion = 0;
let detailForegroundVersion = 0;
let appliedFilters: ReturnType<typeof requestParams>;
let detailSelectionVersion = 0;
let detailRequestVersion = 0;
let portViewportObserver: ResizeObserver | undefined;
let pollTimer: ReturnType<typeof setInterval> | undefined;
let pollStartedAt = 0;
let realtimeAbort: AbortController | undefined;
let reconnectTimer: ReturnType<typeof setTimeout> | undefined;
let refreshTimer: ReturnType<typeof setTimeout> | undefined;
let reconnectAttempt = 0;
let connectedBefore = false;
let pageActive = true;
let realtimeRefreshing = false;
const pendingDeviceIds = new Set<number>();
let pendingFullRefresh = false;
const pendingPortIds = new Set<number>();
const POLL_INTERVAL = 2000;
const POLL_TIMEOUT = 60000;
const RECONNECT_DELAYS = [1000, 2000, 5000, 10000, 30000];
const PORT_MIN_WIDTH = 104;
const PORT_GRID_GAP = 8;

const canSetPurpose = computed(() => ['SUPER_ADMIN', 'ADMIN'].includes(String(auth.user?.role || '').toUpperCase()));
const purposeChoice = ref<SwitchPurposeRequest['purpose'] | ''>('');
const savingPurpose = ref(false);
watch(() => [selectedPort.value?.id, selectedPort.value?.purposeVersion] as const, (next, previous) => {
  if (next[0] !== previous?.[0] || next[1] !== previous?.[1]) purposeChoice.value = '';
});

async function savePurpose() {
  const port = selectedPort.value;
  if (!port || !canSetPurpose.value || !purposeChoice.value || savingPurpose.value) return;
  const portId = port.id;
  savingPurpose.value = true;
  try {
    const request: SwitchPurposeRequest = { purpose: purposeChoice.value, expectedVersion: port.purposeVersion };
    const { data } = await http.put(`/port-overview/ports/${portId}/purpose`, request);
    if (selectedPort.value?.id === portId) {
      detailRequestVersion++;
      selectedPort.value = data;
      purposeChoice.value = '';
      detailLoading.value = false;
    }
    ElMessage.success(`${port.deviceId} / ${port.portName} 用途已保存为${portPurposeLabel(data.portPurpose)}`);
    await loadSelectedDevice({ silent: true });
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, '端口用途保存失败'));
    if (selectedPort.value?.id === portId) await loadDetail(portId, { silent: true });
  } finally {
    savingPurpose.value = false;
  }
}

const canControlLed = computed(() =>
  ['SUPER_ADMIN', 'ADMIN'].includes(String(auth.user?.role || '').toUpperCase())
);
const availableFloors = computed(() => options.floors.filter((item) => !filters.buildingId || Number(item.buildingId) === filters.buildingId));
const availableRooms = computed(() => options.rooms.filter((item) => !filters.floorId || Number(item.floorId) === filters.floorId));
const availableRacks = computed(() => options.racks.filter((item) => !filters.roomId || Number(item.roomId) === filters.roomId));
const availableModels = computed(() => options.models.filter((item) => !filters.deviceType || item.deviceType === filters.deviceType));
const currentCommandBadge = computed(() => commandStatusBadge(
  pollTimedOut.value ? 'timeout' : commandStatus.value?.status || (polling.value ? 'running' : 'pending')
));
const deviceCounts = computed(() => ({
  all: devices.value.length,
  passive: devices.value.filter(item => item.deviceType === 'PASSIVE_PATCH_PANEL').length,
  panels: devices.value.filter((item) => item.deviceType === 'ELECTRONIC_PATCH_PANEL').length,
  others: devices.value.filter(item => navigationCategory(item) === 'OTHER').length,
  switches: devices.value.filter((item) => item.deviceType === 'SWITCH').length
}));
const navigationSections = computed(() => buildNavigationSections(devices.value, navigationType.value, navigationKeyword.value));
const hasVisibleNavigation = computed(() => navigationSections.value.some((section) => section.deviceCount > 0));
const advancedFilterCount = computed(() => [filters.buildingId, filters.floorId, filters.roomId, filters.rackId, filters.modelId].filter(Boolean).length);
const realtimeLabel = computed(() => ({
  connecting: '实时连接中',
  connected: '实时同步',
  disconnected: '实时连接中断'
})[realtimeState.value]);

watch(selectedDeviceId, closePort, { flush: 'sync' });
watch(portViewport, (viewport) => {
  portViewportObserver?.disconnect();
  if (!viewport) return;
  const updateWidth = () => { portViewportWidth.value = viewport.clientWidth; };
  updateWidth();
  portViewportObserver = new ResizeObserver(updateWidth);
  portViewportObserver.observe(viewport);
}, { flush: 'post' });

function onBuildingChange() {
  filters.floorId = undefined;
  filters.roomId = undefined;
  filters.rackId = undefined;
}

function onFloorChange() {
  filters.roomId = undefined;
  filters.rackId = undefined;
}

function onRoomChange() {
  filters.rackId = undefined;
}

function onDeviceTypeChange() {
  filters.modelId = undefined;
}

function requestParams() {
  return {
    ...filters,
    keyword: filters.keyword.trim() || undefined,
    deviceType: filters.deviceType || undefined,
    state: filters.state || undefined
  };
}

async function loadOptions() {
  const { data } = await http.get('/port-overview/options');
  options.buildings = data.buildings || [];
  options.floors = data.floors || [];
  options.rooms = data.rooms || [];
  options.racks = data.racks || [];
  options.models = data.models || [];
}

async function loadNavigation({ ensureSelection = true, silent = false } = {}) {
  const version = ++navigationRequestVersion;
  if (!silent) {
    navigationForegroundVersion = version;
    navigationLoading.value = true;
    appliedFilters = requestParams();
  }
  try {
    const { data } = await http.get('/port-overview/devices', { params: appliedFilters || requestParams() });
    if (!pageActive || version !== navigationRequestVersion) return;
    const previousId = selectedDeviceId.value;
    devices.value = data.devices || [];
    summary.value = data.summary || {};
    refreshedAt.value = data.refreshedAt || '';
    if (ensureSelection || (previousId && !devices.value.some((item) => Number(item.deviceDbId) === previousId))) {
      const routeDeviceId = Number(route.query.deviceId);
      const preferred = previousId || (Number.isFinite(routeDeviceId) ? routeDeviceId : undefined);
      const next = devices.value.find((item) => Number(item.deviceDbId) === preferred)?.deviceDbId
        ?? devices.value[0]?.deviceDbId;
      selectedDeviceId.value = next == null ? undefined : Number(next);
      if (previousId !== selectedDeviceId.value) selectedDevice.value = undefined;
    }
    if (!silent || previousId !== selectedDeviceId.value) expandSelectedNavigation();
  } catch (error) {
    if (pageActive && !silent && version === navigationRequestVersion) {
      ElMessage.error(readApiErrorMessage(error, '设备导航加载失败'));
    }
  } finally {
    if (!silent && version === navigationForegroundVersion) navigationLoading.value = false;
  }
}

async function loadSelectedDevice({ silent = false } = {}) {
  const deviceId = selectedDeviceId.value;
  if (!deviceId) {
    selectedDevice.value = undefined;
    return;
  }
  const version = ++deviceRequestVersion;
  if (!silent) {
    deviceForegroundVersion = version;
    deviceLoading.value = true;
  }
  try {
    const { data } = await http.get(`/port-overview/devices/${deviceId}`);
    if (!pageActive || version !== deviceRequestVersion || deviceId !== selectedDeviceId.value) return;
    selectedDevice.value = data.device;
    refreshedAt.value = data.refreshedAt || refreshedAt.value;
  } catch (error) {
    if (pageActive && !silent && version === deviceRequestVersion && deviceId === selectedDeviceId.value) {
      ElMessage.error(readApiErrorMessage(error, '设备端口状态加载失败'));
    }
  } finally {
    if (!silent && version === deviceForegroundVersion) deviceLoading.value = false;
  }
}

async function queryOverview() {
  await loadNavigation();
  await loadSelectedDevice();
  await syncDeviceQuery();
}

async function refreshAll() {
  await loadNavigation();
  await loadSelectedDevice();
}

async function initialize() {
  loading.value = true;
  try {
    await loadOptions();
    await loadNavigation();
    await loadSelectedDevice();
    await syncDeviceQuery();
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, '端口管理初始化失败'));
  } finally {
    loading.value = false;
  }
  void connectRealtime();
}

async function selectDevice(device: DataRow) {
  const nextId = Number(device.deviceDbId);
  if (!nextId || nextId === selectedDeviceId.value) return;
  selectedDeviceId.value = nextId;
  expandSelectedNavigation(device);
  await syncDeviceQuery();
  await loadSelectedDevice();
}

async function selectNavigationType(type: NavigationType) {
  navigationType.value = type;
  const current = devices.value.find((device) => Number(device.deviceDbId) === selectedDeviceId.value);
  if (type === 'ALL' || (current && navigationCategory(current) === type)) {
    expandSelectedNavigation(current);
    return;
  }
  const next = devices.value.find((device) => navigationCategory(device) === type);
  if (next) await selectDevice(next);
}

function expandSelectedNavigation(device = devices.value.find((item) => Number(item.deviceDbId) === selectedDeviceId.value)) {
  if (!device) return;
  const next = new Set(expandedNavigation.value);
  next.add(navigationSectionKey(navigationCategory(device)));
  next.add(navigationGroupKey(device));
  expandedNavigation.value = next;
}

function navigationExpanded(key: string) {
  return Boolean(navigationKeyword.value.trim()) || expandedNavigation.value.has(key);
}

function toggleNavigation(key: string) {
  const next = new Set(expandedNavigation.value);
  if (next.has(key)) next.delete(key);
  else next.add(key);
  expandedNavigation.value = next;
}

async function syncDeviceQuery() {
  const query = { ...route.query };
  if (selectedDeviceId.value) query.deviceId = String(selectedDeviceId.value);
  else delete query.deviceId;
  await router.replace({ query });
}

let portTrigger: HTMLElement | null = null;

function dismissPort() {
  closePort();
  portTrigger?.focus();
  portTrigger = null;
}

async function openPort(port: DataRow, event: MouseEvent) {
  portTrigger = event.currentTarget as HTMLElement;
  if (selectedPort.value?.id === port.id) {
    workbench.value?.revealInspector();
    return;
  }
  closePort();
  selectedPort.value = port;
  workbench.value?.revealInspector();
  await nextTick();
  detailHeading.value?.focus({ preventScroll: true });
  await loadDetail(Number(port.id));
}

function closePort() {
  detailSelectionVersion += 1;
  detailRequestVersion += 1;
  selectedPort.value = undefined;
  detailLoading.value = false;
  dispatchResult.value = undefined;
  commandStatus.value = undefined;
  pollTimedOut.value = false;
  stopPolling();
}

async function loadDetail(portId = Number(selectedPort.value?.id), { silent = false } = {}) {
  if (!portId || !pageActive || Number(selectedPort.value?.id) !== portId) return;
  const version = ++detailRequestVersion;
  if (!silent) {
    detailForegroundVersion = version;
    detailLoading.value = true;
  }
  try {
    const { data } = await http.get(`/port-overview/ports/${portId}`);
    if (version === detailRequestVersion) selectedPort.value = data;
  } catch (error) {
    if (!silent && version === detailRequestVersion) ElMessage.error(readApiErrorMessage(error, '端口详情加载失败'));
  } finally {
    if (!silent && version === detailForegroundVersion) detailLoading.value = false;
  }
}

async function submitLed() {
  const portId = selectedPort.value?.id;
  if (!portId || ledSubmitting.value) return;
  const selection = detailSelectionVersion;
  ledSubmitting.value = true;
  dispatchResult.value = undefined;
  commandStatus.value = undefined;
  pollTimedOut.value = false;
  stopPolling();
  try {
    const { data } = await http.post<CommandResult>(`/port-overview/ports/${portId}/led`, { ledMode: ledMode.value });
    ElMessage.success(`LED 指令 ${data.commandNo} 已发布，等待 DTU 3.8 response`);
    if (!pageActive || selection !== detailSelectionVersion) return;
    dispatchResult.value = data;
    startPolling(data.commandId);
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, { fallback: 'LED 指令下发失败', forbidden: '当前账号没有 LED 定位权限' }));
  } finally {
    ledSubmitting.value = false;
  }
}

async function loadCommandStatus() {
  const commandId = dispatchResult.value?.commandId;
  if (!commandId) return;
  try {
    const { data } = await http.get(`/port-overview/commands/${commandId}`);
    if (!pageActive || dispatchResult.value?.commandId !== commandId) return;
    commandStatus.value = data;
    if (data.terminal) {
      stopPolling();
      await loadDetail();
    } else if (Date.now() - pollStartedAt > POLL_TIMEOUT) {
      pollTimedOut.value = true;
      stopPolling();
    }
  } catch (error) {
    if (!pageActive || dispatchResult.value?.commandId !== commandId) return;
    stopPolling();
    ElMessage.error(readApiErrorMessage(error, 'LED 指令状态查询失败'));
  }
}

function startPolling(commandId: number) {
  if (!commandId) return;
  stopPolling();
  polling.value = true;
  pollTimedOut.value = false;
  pollStartedAt = Date.now();
  void loadCommandStatus();
  pollTimer = setInterval(() => void loadCommandStatus(), POLL_INTERVAL);
}

function stopPolling() {
  if (pollTimer) clearInterval(pollTimer);
  pollTimer = undefined;
  polling.value = false;
}

function portGridStyle(device: DataRow) {
  return {
    '--port-grid-gap': `${PORT_GRID_GAP}px`,
    gridTemplateColumns: `repeat(${displayPortColumns(device)}, minmax(min(100%, ${PORT_MIN_WIDTH}px), 1fr))`
  };
}

function displayPortColumns(device: DataRow) {
  const sourceColumns = Math.max(1, Number(device.columnCount || 12));
  const fittingColumns = Math.floor((portViewportWidth.value - PORT_GRID_GAP) / (PORT_MIN_WIDTH + PORT_GRID_GAP));
  return Math.max(1, Math.min(12, sourceColumns, fittingColumns));
}

function portPosition(port: DataRow, index: number, device: DataRow) {
  const style: Record<string, string> = {};
  const sourceColumns = Math.max(1, Number(device.columnCount || 12));
  const displayColumns = displayPortColumns(device);
  if (port.colNo) {
    const column = Math.max(1, Number(port.colNo));
    const sourceRow = Math.max(1, Number(port.rowNo || 1));
    const wrappedRows = Math.ceil(sourceColumns / displayColumns);
    style.gridColumn = String(((column - 1) % displayColumns) + 1);
    style.gridRow = String((sourceRow - 1) * wrappedRows + Math.floor((column - 1) / displayColumns) + 1);
  } else {
    style.order = String(index);
  }
  return style;
}

function stateClass(state: unknown) {
  return `state-${String(state || 'UNKNOWN').toLowerCase()}`;
}

function deviceRuntime(device: DataRow) {
  if (device.deviceType === 'ELECTRONIC_PATCH_PANEL') return device.panelOnline ? '在线' : device.panelCommunication === 'OFFLINE' ? '离线' : device.panelCommunication === 'UNREACHABLE' ? '上级不可达' : '未知';
  return device.snmpOnlineStatus === 'ONLINE' ? 'SNMP 在线' : `SNMP ${device.snmpOnlineStatus || '未知'}`;
}

function deviceOnline(device: DataRow) {
  return device.deviceType === 'ELECTRONIC_PATCH_PANEL'
    ? Boolean(device.panelOnline)
    : device.snmpOnlineStatus === 'ONLINE';
}

function locationLabel(item: DataRow) {
  return [item.buildingName, item.floorName, item.roomName, [item.rackName, item.rackCode].filter(Boolean).join(' · '), item.startU ? `U${item.startU}` : ''].filter(Boolean).join(' / ') || '未上架';
}

function abnormalCount(device: DataRow) {
  return Number(device.errorCount || 0) + Number(device.unknownCount || 0);
}

function resetFilters() {
  Object.assign(filters, { buildingId: undefined, floorId: undefined, roomId: undefined, rackId: undefined, deviceType: '', modelId: undefined, state: '', keyword: '', abnormalOnly: false });
  navigationKeyword.value = '';
  navigationType.value = 'ALL';
  void queryOverview();
}

async function connectRealtime() {
  if (!pageActive) return;
  realtimeAbort?.abort();
  const controller = new AbortController();
  realtimeAbort = controller;
  realtimeState.value = 'connecting';
  try {
    const token = localStorage.getItem('smart_patch_token');
    const response = await fetch(portOverviewEventUrl(), {
      headers: {
        Accept: 'text/event-stream',
        ...(token ? { Authorization: `Bearer ${token}` } : {})
      },
      cache: 'no-store',
      signal: controller.signal
    });
    if (response.status === 401) {
      localStorage.removeItem('smart_patch_token');
      localStorage.removeItem('smart_patch_user');
      if (window.location.pathname !== '/login') window.location.href = '/login';
      return;
    }
    if (!response.ok || !response.body) throw new Error(`SSE HTTP ${response.status}`);
    const shouldResync = connectedBefore;
    connectedBefore = true;
    reconnectAttempt = 0;
    realtimeState.value = 'connected';
    if (shouldResync) queueRealtimeRefresh();
    const reader = response.body.getReader();
    const decoder = new TextDecoder();
    let buffer = '';
    while (pageActive && !controller.signal.aborted) {
      const { done, value } = await reader.read();
      if (done) break;
      buffer += decoder.decode(value, { stream: true });
      const parsed = extractSseFrames(buffer);
      buffer = parsed.remainder;
      for (const frame of parsed.frames) handleSseFrame(frame.event, frame.data);
    }
  } catch (error) {
    if (!controller.signal.aborted) realtimeState.value = 'disconnected';
  } finally {
    if (realtimeAbort === controller && pageActive && !controller.signal.aborted) scheduleReconnect();
  }
}

function handleSseFrame(eventName: string, data: string) {
  if (eventName === 'heartbeat' || eventName === 'connected') {
    realtimeState.value = 'connected';
    return;
  }
  if (eventName !== 'port-overview') return;
  try {
    const event = JSON.parse(data) as PortOverviewRealtimeEvent;
    queueRealtimeRefresh(event);
  } catch {
    realtimeState.value = 'disconnected';
  }
}

function queueRealtimeRefresh(event?: PortOverviewRealtimeEvent) {
  const portIds = Array.isArray(event?.portIds) ? event.portIds.map(Number).filter(Number.isFinite) : [];
  const deviceIds = Array.isArray(event?.deviceIds) ? event.deviceIds.map(Number).filter(Number.isFinite) : [];
  pendingFullRefresh ||= deviceIds.length === 0;
  deviceIds.forEach((id) => pendingDeviceIds.add(id));
  portIds.forEach((id) => pendingPortIds.add(id));
  scheduleRealtimeRefresh();
}

function scheduleRealtimeRefresh() {
  if (refreshTimer || realtimeRefreshing || !pageActive) return;
  refreshTimer = setTimeout(() => void flushRealtimeRefresh(), 350);
}

async function flushRealtimeRefresh() {
  refreshTimer = undefined;
  if (loading.value || navigationLoading.value || deviceLoading.value || detailLoading.value) {
    scheduleRealtimeRefresh();
    return;
  }
  realtimeRefreshing = true;
  const fullRefresh = pendingFullRefresh;
  const deviceIds = new Set(pendingDeviceIds);
  const portIds = new Set(pendingPortIds);
  pendingFullRefresh = false;
  pendingDeviceIds.clear();
  pendingPortIds.clear();
  const previousId = selectedDeviceId.value;
  try {
    await loadNavigation({ ensureSelection: false, silent: true });
    if (!pageActive) return;
    const selectedId = selectedDeviceId.value;
    if (selectedId !== previousId) await syncDeviceQuery();
    if (fullRefresh || selectedId !== previousId || (selectedId && deviceIds.has(selectedId))) {
      await loadSelectedDevice({ silent: true });
      if (selectedPort.value && selectedId === selectedDeviceId.value) {
        const selectedBusinessPortId = Number(selectedPort.value.businessPortId);
        if (fullRefresh || !portIds.size || portIds.has(selectedBusinessPortId)) {
          await loadDetail(Number(selectedPort.value.id), { silent: true });
        }
      }
    }
  } finally {
    realtimeRefreshing = false;
    if (pendingFullRefresh || pendingDeviceIds.size) scheduleRealtimeRefresh();
  }
}

function scheduleReconnect() {
  if (reconnectTimer) clearTimeout(reconnectTimer);
  realtimeState.value = 'disconnected';
  const delay = RECONNECT_DELAYS[Math.min(reconnectAttempt, RECONNECT_DELAYS.length - 1)];
  reconnectAttempt += 1;
  reconnectTimer = setTimeout(() => void connectRealtime(), delay);
}

function onVisibilityChange() {
  if (document.visibilityState !== 'visible') return;
  queueRealtimeRefresh();
  if (realtimeState.value === 'disconnected') void connectRealtime();
}

function stopRealtime() {
  realtimeAbort?.abort();
  realtimeAbort = undefined;
  if (reconnectTimer) clearTimeout(reconnectTimer);
  if (refreshTimer) clearTimeout(refreshTimer);
  reconnectTimer = undefined;
  refreshTimer = undefined;
}

onMounted(() => {
  document.addEventListener('visibilitychange', onVisibilityChange);
  void initialize();
});
onUnmounted(() => {
  pageActive = false;
  detailRequestVersion += 1;
  portViewportObserver?.disconnect();
  document.removeEventListener('visibilitychange', onVisibilityChange);
  stopPolling();
  stopRealtime();
});
</script>

<template>
  <section class="port-overview-page" data-workbench-page v-loading="loading">
    <div class="ui-metric-grid port-metrics">
      <div class="ui-metric"><span>{{ electronicPanelLabel }}</span><strong>{{ summary.patchPanels || 0 }}</strong></div>
      <div class="ui-metric"><span>{{ deviceCatalog.label('SWITCH') }}</span><strong>{{ summary.switches || 0 }}</strong></div>
      <div class="ui-metric"><span>端口总数</span><strong>{{ summary.ports || 0 }}</strong></div>
      <div class="ui-metric state-correct"><span>正确连接</span><strong>{{ summary.correct || 0 }}</strong></div>
      <div class="ui-metric state-illegal_connect"><span>非法插入</span><strong>{{ summary.illegal_connect || 0 }}</strong></div>
      <div class="ui-metric state-illegal_disconnect"><span>非法拔出</span><strong>{{ summary.illegal_disconnect || 0 }}</strong></div>
      <div class="ui-metric state-error"><span>错误</span><strong>{{ summary.error || 0 }}</strong></div>
      <div class="ui-metric state-unknown"><span>未知</span><strong>{{ summary.unknown || 0 }}</strong></div>
      <div v-if="summary.passivePanels" class="ui-metric"><span>普通配线架</span><strong>{{ summary.passivePanels }}</strong></div>
      <div v-if="summary.passive" class="ui-metric state-passive"><span>普通架规划端口</span><strong>{{ summary.passive }}</strong></div>
      <div class="ui-metric state-direct"><span>直连信息点</span><strong>{{ summary.direct || 0 }}</strong></div>
      <div class="ui-metric state-pending"><span>核验中</span><strong>{{ summary.pending || 0 }}</strong></div>
      <div class="ui-metric state-idle"><span>空闲</span><strong>{{ summary.idle || 0 }}</strong></div>
    </div>

    <section class="filters-panel ui-surface">
      <div class="filter-row ui-action-row">
        <el-input v-model="filters.keyword" clearable :prefix-icon="Search" placeholder="设备ID / 端口 / 信息点" @keyup.enter="queryOverview" />
        <el-select v-model="filters.deviceType" clearable placeholder="设备类型" @change="onDeviceTypeChange"><el-option v-for="item in deviceCatalog.entries.value.filter(type => type.code !== 'DTU')" :key="item.code" :label="portTypeLabel(item.code)" :value="item.code" /></el-select>
        <el-select v-model="filters.state" clearable placeholder="综合状态"><el-option label="普通配线架 · 已规划" value="PASSIVE" /><el-option label="正确连接" value="CORRECT" /><el-option label="非法插入" value="ILLEGAL_CONNECT" /><el-option label="非法拔出" value="ILLEGAL_DISCONNECT" /><el-option label="错误" value="ERROR" /><el-option label="未知" value="UNKNOWN" /><el-option label="核验中" value="PENDING" /><el-option label="直连信息点" value="DIRECT" /><el-option label="空闲" value="IDLE" /></el-select>
        <el-popover trigger="click" placement="bottom-start" :width="244">
          <template #reference>
            <el-button :icon="Filter" :type="advancedFilterCount ? 'primary' : 'default'" :plain="advancedFilterCount > 0">
              更多筛选{{ advancedFilterCount ? ` · ${advancedFilterCount}` : '' }}
            </el-button>
          </template>
          <div class="ui-filter-stack">
            <label>
              楼栋
              <el-select v-model="filters.buildingId" clearable filterable aria-label="楼栋" placeholder="楼栋" @change="onBuildingChange"><el-option v-for="item in options.buildings" :key="item.id" :label="`${item.code} / ${item.name}`" :value="Number(item.id)" /></el-select>
            </label>
            <label>
              楼层
              <el-select v-model="filters.floorId" clearable filterable aria-label="楼层" placeholder="楼层" :disabled="!filters.buildingId" @change="onFloorChange"><el-option v-for="item in availableFloors" :key="item.id" :label="item.name" :value="Number(item.id)" /></el-select>
            </label>
            <label>
              配线间
              <el-select v-model="filters.roomId" clearable filterable aria-label="配线间" placeholder="配线间" :disabled="!filters.floorId" @change="onRoomChange"><el-option v-for="item in availableRooms" :key="item.id" :label="`${item.code} / ${item.name}`" :value="Number(item.id)" /></el-select>
            </label>
            <label>
              机柜
              <el-select v-model="filters.rackId" clearable filterable aria-label="机柜" placeholder="机柜" :disabled="!filters.roomId"><el-option v-for="item in availableRacks" :key="item.id" :label="`${item.code} / ${item.name}`" :value="Number(item.id)" /></el-select>
            </label>
            <label>
              设备型号
              <el-select v-model="filters.modelId" clearable filterable aria-label="设备型号" placeholder="设备型号" :disabled="!filters.deviceType"><el-option v-for="item in availableModels" :key="item.id" :label="item.modelCode" :value="Number(item.id)" /></el-select>
            </label>
          </div>
        </el-popover>
        <el-checkbox v-model="filters.abnormalOnly">只看异常</el-checkbox>
        <div class="filter-actions ui-action-row">
          <el-button @click="resetFilters">重置</el-button>
          <el-button type="primary" @click="queryOverview">查询</el-button>
        </div>
      </div>
    </section>

    <WorkbenchLayout
      ref="workbench"
      view="ports"
      :navigation-width="236"
      :inspector-width="selectedPort?.deviceType === 'SWITCH' ? 460 : 344"
      :inspector-available="Boolean(selectedPort)"
    >
      <template #tools>
        <div class="port-toolbar ui-action-row">
          <strong title="交换机用途与配线架 LED 定位按权限操作">设备端口</strong>
          <span class="realtime-indicator" :class="`is-${realtimeState}`"><i />{{ realtimeLabel }}</span>
          <el-button text size="small" :icon="Refresh" :loading="navigationLoading || deviceLoading" @click="refreshAll()">刷新数据</el-button>
        </div>
      </template>
      <template #navigation>
        <div class="device-navigation" v-loading="navigationLoading">
          <header><strong>设备导航</strong><span>{{ devices.length }} 台设备 · {{ navigationType === 'SWITCH' ? '按机柜' : '滚动浏览' }}</span></header>
          <el-input v-model="navigationKeyword" clearable :prefix-icon="Search" placeholder="搜索设备ID / DTU / 机柜" />
          <div class="navigation-tabs">
            <button type="button" :class="{ active: navigationType === 'ALL' }" @click="selectNavigationType('ALL')">全部 {{ deviceCounts.all }}</button>
            <button type="button" :class="{ active: navigationType === 'ELECTRONIC_PATCH_PANEL' }" @click="selectNavigationType('ELECTRONIC_PATCH_PANEL')">{{ electronicPanelLabel }} {{ deviceCounts.panels }}</button>
            <button v-if="deviceCounts.passive" type="button" :class="{ active: navigationType === 'PASSIVE_PATCH_PANEL' }" @click="selectNavigationType('PASSIVE_PATCH_PANEL')">普通配线架 {{ deviceCounts.passive }}</button>
            <button type="button" :class="{ active: navigationType === 'SWITCH' }" @click="selectNavigationType('SWITCH')">{{ deviceCatalog.label('SWITCH') }} {{ deviceCounts.switches }}</button>
            <button type="button" :class="{ active: navigationType === 'OTHER' }" @click="selectNavigationType('OTHER')">其他设备 {{ deviceCounts.others }}</button>
          </div>
          <div class="device-navigation__list">
            <section v-for="section in navigationSections" :key="section.key" class="navigation-section">
              <button v-if="navigationType === 'ALL'" type="button" class="navigation-node navigation-node--type" :aria-expanded="navigationExpanded(section.key)" @click="toggleNavigation(section.key)">
                <span class="navigation-node__arrow" :class="{ expanded: navigationExpanded(section.key) }">›</span>
                <strong>{{ section.deviceType === 'OTHER' ? section.label : portTypeLabel(section.deviceType) }}</strong>
                <span>{{ section.deviceCount }} 台</span>
                <em :class="{ danger: section.abnormalCount > 0 }">异常 {{ section.abnormalCount }}</em>
              </button>
              <div v-show="navigationType !== 'ALL' || navigationExpanded(section.key)" class="navigation-groups">
                <section v-for="group in section.groups" :key="group.key" class="navigation-group">
                  <button type="button" class="navigation-node navigation-node--group" :title="group.label" :aria-expanded="navigationExpanded(group.key)" @click="toggleNavigation(group.key)">
                    <span class="navigation-node__arrow" :class="{ expanded: navigationExpanded(group.key) }">›</span>
                    <strong>{{ group.label }}</strong>
                    <span>{{ group.devices.length }} 台</span>
                    <em :class="{ danger: group.abnormalCount > 0 }">异常 {{ group.abnormalCount }}</em>
                  </button>
                  <div v-show="navigationExpanded(group.key)" class="navigation-devices">
                    <button v-for="device in group.devices" :key="device.deviceDbId" type="button" class="device-navigation__item" :class="{ selected: Number(device.deviceDbId) === selectedDeviceId }" @click="selectDevice(device)">
                      <div><strong>{{ device.deviceId }}</strong><el-tag v-if="['SWITCH','ELECTRONIC_PATCH_PANEL'].includes(device.deviceType)" size="small" :type="deviceOnline(device) ? 'success' : 'warning'">{{ deviceRuntime(device) }}</el-tag></div>
                      <span>{{ portTypeLabel(device.deviceType) }} · {{ device.modelCode || '未配置型号' }} · {{ device.portCount }} 口</span>
                      <span v-if="device.deviceType === 'ELECTRONIC_PATCH_PANEL'">address={{ device.panelAddress ?? '—' }} · position={{ device.panelPosition ?? '—' }}</span>
                      <span v-else-if="device.deviceType === 'SWITCH'">{{ device.startU == null ? '未上架' : `U${device.startU}` }}<template v-if="device.plannedDtuRelations?.length"> · {{ plannedDtuSummary(device) }}</template></span>
                      <em :class="{ danger: abnormalCount(device) > 0 }">异常 {{ abnormalCount(device) }}</em>
                    </button>
                  </div>
                </section>
              </div>
            </section>
            <el-empty v-if="!hasVisibleNavigation" :image-size="60" description="没有匹配设备" />
          </div>
        </div>
      </template>

      <section class="device-workspace" v-loading="deviceLoading">
        <template v-if="selectedDevice">
          <header class="device-header">
            <div class="device-identity ui-action-row">
              <strong>{{ portTypeLabel(selectedDevice.deviceType) }} · {{ selectedDevice.deviceId }}</strong>
              <el-tag v-if="['SWITCH','ELECTRONIC_PATCH_PANEL'].includes(selectedDevice.deviceType)" size="small" :type="deviceOnline(selectedDevice) ? 'success' : 'warning'">{{ deviceRuntime(selectedDevice) }}</el-tag>
              <span>{{ selectedDevice.modelCode || '未配置型号' }} · {{ selectedDevice.portCount }} 口</span>
            </div>
            <div class="device-runtime ui-action-row">
              <span>{{ locationLabel(selectedDevice) }}</span>
              <template v-if="selectedDevice.deviceType === 'ELECTRONIC_PATCH_PANEL'">
                <span>DTU {{ selectedDevice.dtuCode || '—' }} · address={{ selectedDevice.panelAddress ?? '—' }} · position={{ selectedDevice.panelPosition ?? '—' }}</span>
              </template>
              <template v-else-if="selectedDevice.deviceType === 'SWITCH'"><span>最后 SNMP：{{ formatDateTime(selectedDevice.switchLastPollTime) }}</span></template>
            </div>
          </header>
          <div ref="portViewport" class="port-grid-scroll" data-scroll-region="port-grid">
            <el-empty v-if="!selectedDevice.portCount" description="该设备暂无配置端口" />
            <div v-else class="port-grid" :style="portGridStyle(selectedDevice)">
              <button v-for="(port, index) in selectedDevice.ports" :key="port.id" type="button" class="port-card" :class="[stateClass(port.state), { 'is-selected': selectedPort?.id === port.id }]" :aria-pressed="selectedPort?.id === port.id" :style="portPosition(port, index, selectedDevice)" @click="openPort(port, $event)">
                <div class="port-card__title"><strong>{{ port.businessPortId }}</strong><span>{{ port.portName }}</span></div>
                <template v-if="selectedDevice.deviceType === 'ELECTRONIC_PATCH_PANEL' || isPassivePanelType(selectedDevice.deviceType)">
                  <span :title="port.infoPointCode">信息点：{{ port.infoPointCode || '—' }}</span>
                  <span :title="peerLabel(port)">{{ isPassivePanelType(selectedDevice.deviceType) ? '' : '交换机：' }}{{ peerLabel(port) }}</span>
                </template>
                <template v-else-if="selectedDevice.deviceType === 'SWITCH'">
                  <span :title="peerLabel(port)">{{ port.plannedPeerPortId || port.state === 'DIRECT' ? peerLabel(port) : '未配置规划' }}</span>
                  <span :class="'network-' + overviewLink(port).tone">{{ overviewLink(port).link }}</span>
                  <span class="port-state-label">{{ port.state === 'PASSIVE' ? '普通架 · ' + passiveWiringLabel(port) : wiringLabel(port) }}</span>
                </template>
                <span v-if="isPassivePanelType(selectedDevice.deviceType) && port.state === 'PASSIVE'" class="port-state-label">{{ passiveWiringLabel(port) }}</span>
                <span v-else-if="selectedDevice.deviceType !== 'SWITCH'" class="port-state-label"><RfidStatus :state="port.state" /></span>
              </button>
            </div>
          </div>
          <footer class="state-legend ui-action-row">
            <template v-if="!isPassivePanelType(selectedDevice.deviceType)">
              <span class="state-correct">● 正确连接</span>
              <span class="state-illegal_connect">● 非法插入</span>
              <span class="state-illegal_disconnect">● 非法拔出</span>
              <span class="state-error">● 错误</span>
              <span class="state-unknown">● 未知</span>
              <span class="state-direct">● 直连信息点</span>
              <span class="state-pending">核验中</span>
            </template>
            <span v-if="summary.passive" class="state-passive">● 普通架规划</span>
            <span class="state-idle">● 空闲</span>
            <span class="last-refreshed">上次读取 {{ formatDateTime(refreshedAt) }}</span>
          </footer>
        </template>
        <el-empty v-else description="请从左侧选择设备" />
      </section>
      <template #inspector>
        <section v-if="selectedPort" class="port-detail" @keydown.esc="!$event.defaultPrevented && dismissPort()" :key="selectedPort.id" v-loading="detailLoading">
          <header class="port-detail-heading">
            <h3 ref="detailHeading" tabindex="-1">{{ selectedPort.deviceId }} / {{ selectedPort.portName }}</h3>
            <el-button text size="small" :icon="Close" aria-label="关闭端口详情" @click="dismissPort" />
          </header>
          <el-alert v-for="alarm in activeAlerts" :key="alarm.id" :title="alarm.title" :description="formatDateTime(alarm.lastSeenAt)" type="error" :closable="false" />
          <template v-if="selectedPort.deviceType === 'SWITCH'">
            <div class="detail-title">
              <div>
                <span>{{ locationLabel(selectedPort) }}</span>
                <span>{{ [selectedPort.modelCode, selectedPort.portType, selectedPort.ifName].filter(Boolean).join(' · ') }}</span>
              </div>
              <span v-if="!selectedPort.plannedPeerPortId && selectedPort.state !== 'DIRECT'">综合状态 · {{ wiringLabel(selectedPort) }}</span>
            </div>
            <SwitchPortPlan :key="selectedPort.id" class="detail-section" :port="selectedPort" />
            <SwitchLinkSummary :view="overviewLink(selectedPort)" :time="selectedPort.portLastPollTime" />
          </template>
          <template v-else>
            <div class="detail-title">
              <div><span>端口号 {{ selectedPort.businessPortId }}</span></div>
              <RfidStatus :state="selectedPort.state" />
            </div>
            <p>{{ locationLabel(selectedPort) }}</p>
            <section v-if="isPassivePanelType(selectedPort.deviceType) && selectedPort.plannedPeerPortId" class="detail-section">
              <strong>交换机 {{ peerLabel(selectedPort) }}</strong>
              <p>信息点 {{ selectedPort.infoPointCode || '待绑定' }}</p>
              <p>{{ passiveWiringLabel(selectedPort) }}</p>
            </section>
            <section v-if="selectedPort.deviceType === 'ELECTRONIC_PATCH_PANEL'" class="detail-section">
              <strong>规划对端 {{ peerLabel(selectedPort) }}</strong>
              <p>期望 UID {{ selectedPort.expectedJumperUid ?? '未配置' }}</p>
              <p v-if="selectedPort.physicalStatus === 'UNKNOWN' && selectedPort.physicalSample">读取失败，请检查 RFID 读卡及上报状态</p>
              <p v-else>{{ selectedPort.state === 'UNKNOWN' ? '最后记录（时效不足或离线）' : '实测 UID' }} {{ selectedPort.jumperUid || '—' }}</p>
              <p>采样 {{ selectedPort.physicalSample ? new Date(Number(selectedPort.physicalSample)).toLocaleString() : '暂无采样' }} · 核验 {{ formatDateTime(selectedPort.verifiedAt) }}</p>
              <p v-if="selectedPort.verificationReasonCode">{{ verificationReasonText(selectedPort.verificationReasonCode) }}</p>
              <p v-if="selectedPort.mappingLastErrorMessage">{{ selectedPort.mappingLastErrorMessage }}</p>
            </section>
            <details class="detail-fold">
              <summary>基本信息</summary>
              <dl class="detail-list">
                <div><dt>设备类型</dt><dd>{{ portTypeLabel(selectedPort.deviceType) }}</dd></div>
                <div><dt>设备型号</dt><dd>{{ selectedPort.modelCode || '—' }}</dd></div>
                <div><dt>端口类型 / 速率</dt><dd>{{ selectedPort.portType || '—' }} / {{ selectedPort.speed || selectedPort.speedMbps || '—' }}</dd></div>
                <div><dt>模板位置</dt><dd>第 {{ selectedPort.rowNo || '—' }} 行 / 第 {{ selectedPort.colNo || '—' }} 列</dd></div>
              </dl>
            </details>
          </template>

          <section v-if="selectedPort.deviceType === 'SWITCH'" class="detail-section">
            <h3>端口用途</h3>
            <p>{{ portPurposeLabel(selectedPort.portPurpose) }} · {{ selectedPort.purposeOverridden ? '单独设置' : selectedPort.modelPortPurpose ? '跟随型号' : '未关联型号端口' }}</p>
            <details v-if="canSetPurpose" class="detail-fold">
              <summary>编辑用途</summary>
              <div class="purpose-actions">
                <el-select v-model="purposeChoice" aria-label="端口用途" placeholder="选择新用途" :disabled="savingPurpose">
                  <el-option v-for="option in portPurposes" :key="option.value" v-bind="option" />
                  <el-option v-if="selectedPort.modelPortPurpose" value="MODEL" :label="`恢复型号默认（${portPurposeLabel(selectedPort.modelPortPurpose)}）`" />
                </el-select>
                <el-button type="primary" :disabled="!purposeChoice" :loading="savingPurpose" @click="savePurpose">保存用途</el-button>
              </div>
              <p class="section-note">仅修改当前交换机此端口的台账用途，不下发设备配置。单独设置后，同型号同步会保留该用途。</p>
            </details>
          </section>

          <details v-if="selectedPort.deviceType !== 'SWITCH'" class="detail-fold"><summary>规划与核验证据</summary><div class="relation-grid"><div><strong>规划关系 · {{ selectedPort.plannedStatus }}</strong><span>来源：{{ selectedPort.plannedSource || '—' }}</span><span>本柜 {{ selectedPort.rackName || '未上架' }} · 管理域 {{ selectedPort.linkDomain || '—' }}</span><span>对端 {{ peerLabel(selectedPort) }}</span><MenuLink keep-text v-if="selectedPort.crossRack" :to="{path:'/racks',query:{rackId:selectedPort.peerRackId,portId:selectedPort.plannedPeerPortId}}">跨柜 · {{ selectedPort.peerRackName }}</MenuLink><span>信息点：{{ selectedPort.infoPointCode || '—' }}</span></div></div><p v-if="!isPassivePanelType(selectedPort.deviceType)">原因码 {{ selectedPort.verificationReasonCode || '—' }} · 证据级别 {{ selectedPort.verificationLevel || '—' }}</p></details>

          <details v-if="selectedPort.deviceType === 'ELECTRONIC_PATCH_PANEL'" class="detail-fold"><summary>原始状态</summary><dl class="detail-list"><div><dt>MQTT 原始状态</dt><dd>{{ selectedPort.mqttStatus || '—' }}</dd></div><div><dt>物理状态</dt><dd>{{ selectedPort.physicalStatus || '—' }}</dd></div><div><dt>合规状态</dt><dd>{{ selectedPort.complianceStatus || '—' }}</dd></div><div><dt>活动端口告警</dt><dd>{{ selectedPort.activeAlarmType || '—' }}</dd></div><div><dt>最后 MQTT</dt><dd>{{ formatDateTime(selectedPort.mqttLastSeenAt) }}</dd></div></dl></details>

          <details v-if="selectedPort.deviceType === 'ELECTRONIC_PATCH_PANEL'" class="detail-fold"><summary>期望映射下发状态</summary><dl class="detail-list"><div><dt>规划期望 UID</dt><dd>{{ selectedPort.expectedJumperUid ?? 'null' }}</dd></div><div><dt>同步状态 / 版本</dt><dd><el-tag :type="mappingSyncMeta(selectedPort).type" size="small">{{ mappingSyncMeta(selectedPort).label }}{{ mappingVersionSuffix(selectedPort) }}</el-tag></dd></div><div><dt>待下发 UID</dt><dd>{{ selectedPort.pendingExpectedJumperUid ?? 'null' }}</dd></div><div><dt>DTU 已确认 UID</dt><dd>{{ selectedPort.appliedExpectedJumperUid ?? '未确认' }}</dd></div><div><dt>DTU 已确认版本</dt><dd>{{ selectedPort.appliedMappingVersion ?? '未确认' }}</dd></div><div><dt>最近下发</dt><dd>{{ formatDateTime(selectedPort.mappingLastPublishedAt) }}</dd></div><div><dt>确认时间</dt><dd>{{ formatDateTime(selectedPort.mappingAppliedAt) }}</dd></div><div><dt>最近失败</dt><dd>{{ selectedPort.mappingLastErrorCode != null ? `${selectedPort.mappingLastErrorCode} · ${selectedPort.mappingLastErrorMessage || '—'}` : '—' }}</dd></div></dl><p class="section-note">发布成功只表示 MQTT 已发送；仅匹配 DTU、租户、命令和 original_msg_id 的 3.8 response 才能将映射标记为已确认。</p></details>

          <section v-if="canControlLed && selectedPort.deviceType === 'ELECTRONIC_PATCH_PANEL'" class="detail-section led-section"><h3>LED 定位</h3><p class="section-note">只控制当前真实配线架端口。发布成功不等于设备执行成功，最终以 3.8 response 为准。</p><div v-if="canControlLed" class="led-actions ui-action-row"><el-select v-model="ledMode"><el-option label="蓝灯闪烁" value="BLINK_BLUE" /><el-option label="红灯闪烁" value="BLINK_RED" /><el-option label="绿灯闪烁" value="BLINK_GREEN" /><el-option label="关闭" value="OFF" /></el-select><el-button type="primary" :icon="Aim" :loading="ledSubmitting" :disabled="!selectedPort.ledAvailable" @click="submitLed">下发 LED 定位</el-button></div><el-alert v-if="canControlLed && !selectedPort.ledAvailable" type="warning" :closable="false" title="DTU 或配线架离线，当前不能下发 LED 指令" />
            <div v-if="dispatchResult" class="command-result"><div><strong>{{ dispatchResult.commandNo }}</strong><el-tag :type="currentCommandBadge.type">{{ currentCommandBadge.label }}</el-tag></div><span>MQTT Msg ID：{{ dispatchResult.publish.mqttMsgId }}</span><span>Topic：{{ dispatchResult.publish.mqttTopic }}</span><span v-if="commandStatus">结果：{{ commandStatus.resultMessage || commandStatus.errorMessage || '等待响应' }}</span><span v-if="commandStatus?.errorCode != null">错误码：{{ commandStatus.errorCode }}</span><span v-if="commandStatus?.publishedAt">发布时间：{{ formatDateTime(commandStatus.publishedAt) }}</span><span v-if="commandStatus?.respondedAt">响应时间：{{ formatDateTime(commandStatus.respondedAt) }}</span><span v-if="commandStatus?.finishedAt">完成时间：{{ formatDateTime(commandStatus.finishedAt) }}</span><span v-if="pollTimedOut">前端等待已满 60 秒，可继续手动查询后端命令记录。</span><ol v-if="commandStatus?.logs?.length" class="command-logs"><li v-for="(log, index) in commandStatus.logs" :key="index"><el-tag size="small" :type="commandStatusBadge(log.status).type">{{ commandStatusBadge(log.status).label }}</el-tag><span>{{ log.message || '—' }} · {{ formatDateTime(log.created_at) }}</span></li></ol><el-button size="small" @click="loadCommandStatus">查询结果</el-button></div>
            <el-table v-if="selectedPort.ledCommands?.length" :data="selectedPort.ledCommands" size="small" empty-text="暂无 LED 命令"><el-table-column prop="commandNo" label="最近命令" min-width="170" show-overflow-tooltip /><el-table-column prop="issuedBy" label="操作人" width="100" show-overflow-tooltip /><el-table-column prop="status" label="状态" align="center" width="90" /><el-table-column label="时间" min-width="150"><template #default="scope">{{ formatDateTime(scope.row.createdAt) }}</template></el-table-column></el-table>
          </section>

          <details v-if="selectedPort.deviceType === 'ELECTRONIC_PATCH_PANEL'" class="detail-fold"><summary>真实 MQTT 事件时间线 · {{ selectedPort.timeline?.length || 0 }}</summary><el-table :data="selectedPort.timeline || []" size="small" empty-text="暂无 MQTT EVENT / ALARM / STATUS 事实"><el-table-column prop="source" label="来源" width="90" show-overflow-tooltip /><el-table-column prop="eventType" label="类型" width="150" show-overflow-tooltip /><el-table-column prop="expectedJumperUid" label="期望 UID" min-width="145" show-overflow-tooltip /><el-table-column prop="actualJumperUid" label="实际 UID" min-width="145" show-overflow-tooltip /><el-table-column label="时间" min-width="160"><template #default="scope">{{ formatDateTime(scope.row.eventAt) }}</template></el-table-column></el-table></details>
          <details v-if="pastAlerts.length" class="detail-fold"><summary>已结束告警 · {{ pastAlerts.length }}</summary>
            <el-table :data="pastAlerts" size="small" empty-text="暂无端口级告警"><el-table-column prop="severity" label="级别" align="center" width="90" /><el-table-column prop="title" label="告警" min-width="160" show-overflow-tooltip /><el-table-column prop="status" label="状态" align="center" width="100" /><el-table-column label="最近发生" min-width="160"><template #default="scope">{{ formatDateTime(scope.row.lastSeenAt) }}</template></el-table-column></el-table></details>
          <footer v-if="selectedPort.deviceType === 'SWITCH'" class="switch-actions">
            <MenuLink v-if="selectedPort.peerRackId && panelPeer(selectedPort)"
              :to="{ path: '/racks', query: { rackId: selectedPort.peerRackId, portId: selectedPort.plannedPeerPortId } }">查看关联配线架</MenuLink>
            <MenuLink :to="{ path: '/nms/switch-ops', query: { deviceId: selectedPort.deviceDbId, devicePortId: selectedPort.id } }">查看交换机运维</MenuLink>
          </footer>
        </section>
      </template>
    </WorkbenchLayout>
  </section>
</template>

<style scoped>
.switch-actions {
  position: sticky;
  bottom: 0;
  z-index: 1;
  display: flex;
  justify-content: space-between;
  flex-wrap: wrap;
  padding: 12px;
  background: var(--spp-surface);
  border-top: 1px solid var(--spp-border);
}
.switch-actions a { color: var(--el-color-primary); }
.port-card > .network-success { color: #147553; }
.port-card > .network-warning { color: #915709; }
.port-card > .network-info { color: #59677a; }

.purpose-actions { display: grid; grid-template-columns: minmax(0, 1fr) auto; gap: 8px; }
.port-metrics {
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 105px), 1fr));
}

.ui-metric {
  --metric-color: var(--port-color, var(--spp-text));
}

.filters-panel {
  padding: var(--spp-gap) 10px;
}

.filter-row .el-select {
  width: 116px;
}

.filter-row .el-input {
  width: min(100%, 236px);
}

.filter-row .el-checkbox {
  margin-right: 2px;
}

.filter-actions {
  margin-inline-start: auto;
}

.port-toolbar strong,
.device-navigation header strong {
  font-size: 14px;
}

.realtime-indicator {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  color: var(--spp-text-muted);
  font-size: var(--spp-caption-size);
}

.realtime-indicator i {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: var(--spp-neutral);
}

.realtime-indicator.is-connected i { background: var(--spp-positive); }
.realtime-indicator.is-disconnected i { background: var(--spp-caution); }

.device-navigation {
  min-width: 0;
  padding: 0 8px 8px;
}

.device-navigation header {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  align-items: center;
  gap: 4px;
  padding: 10px 2px 8px;
}

.device-navigation header span,
.device-header span {
  color: var(--spp-text-muted);
  font-size: var(--spp-caption-size);
}

.navigation-tabs {
  display: grid;
  grid-template-columns: repeat(2, 1fr);
  margin: 6px 0;
  border-bottom: 1px solid var(--spp-border-subtle);
}

.navigation-tabs button {
  padding: 6px 2px;
  border: 0;
  border-bottom: 2px solid transparent;
  background: transparent;
  color: var(--spp-text-muted);
  font-size: 11px;
  cursor: pointer;
}

.navigation-tabs button.active {
  border-bottom-color: var(--spp-accent);
  color: var(--spp-accent);
  font-weight: 650;
}

.navigation-node {
  display: grid;
  grid-template-columns: 9px minmax(0, 1fr) auto auto;
  align-items: center;
  gap: 5px;
  width: 100%;
  padding: 7px 5px;
  border: 0;
  border-bottom: 1px solid var(--spp-border-subtle);
  background: var(--spp-surface-muted);
  color: var(--spp-text-secondary);
  text-align: left;
  cursor: pointer;
}

.navigation-node:hover {
  background: var(--spp-accent-soft);
}

.navigation-node--group {
  padding-inline-start: 10px;
  font-size: 12px;
}

.navigation-node strong {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.navigation-node em,
.navigation-node > span:not(.navigation-node__arrow) {
  color: var(--spp-text-muted);
  font-size: 10px;
  font-style: normal;
  white-space: nowrap;
}

.navigation-node em.danger {
  color: var(--spp-negative);
}

.navigation-node__arrow {
  font-size: 17px;
  line-height: 1;
}

.navigation-node__arrow.expanded {
  transform: rotate(90deg);
}

.navigation-devices {
  padding-inline-start: 7px;
}

.device-navigation__item {
  position: relative;
  display: grid;
  gap: 3px;
  width: 100%;
  min-width: 0;
  padding: 7px 8px;
  border: 0;
  border-bottom: 1px solid var(--spp-border-subtle);
  border-radius: var(--spp-radius-small);
  background: var(--spp-surface);
  color: var(--spp-text);
  text-align: left;
  cursor: pointer;
}

.device-navigation__item:hover {
  background: var(--spp-surface-muted);
}

.device-navigation__item.selected {
  background: var(--spp-accent-soft);
  box-shadow: inset 2px 0 var(--spp-accent);
}

.device-navigation__item > div {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
}

.device-navigation__item strong,
.device-navigation__item > span,
.port-card > span,
.port-card__title > span {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.device-navigation__item > span,
.device-navigation__item em {
  font-size: 11px;
  font-style: normal;
  color: var(--spp-text-muted);
}

.device-navigation__item em.danger {
  color: var(--spp-negative);
}

.device-workspace {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 264px;
}

.device-header {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  align-items: center;
  gap: var(--spp-gap);
  padding: 8px 10px;
  border-bottom: 1px solid var(--spp-border-subtle);
}

.device-identity strong {
  font-size: var(--spp-heading-size);
}

.port-grid-scroll {
  flex: 1;
  min-height: 0;
  overflow: auto;
  padding: var(--spp-gap);
  background: var(--spp-canvas);
}

.port-grid {
  display: grid;
  gap: var(--port-grid-gap);
}

.port-card {
  display: grid;
  align-content: start;
  gap: 4px;
  min-width: 0;
  min-height: 86px;
  padding: 6px;
  border: 1px solid var(--spp-border);
  border-top: 2px solid var(--port-color);
  border-radius: var(--spp-radius-small);
  background: var(--spp-surface);
  color: var(--spp-text);
  text-align: left;
  cursor: pointer;
}

.port-card:hover,
.port-card.is-selected {
  outline: 2px solid var(--spp-text);
  outline-offset: 1px;
}

.port-card__title {
  display: flex;
  align-items: center;
  gap: 4px;
  color: var(--spp-text-muted);
}

.port-card__title strong {
  color: var(--port-color);
  font-size: 15px;
  font-variant-numeric: tabular-nums;
}

.port-card > span,
.port-card__title > span {
  font-size: 11px;
}

.port-card > .port-state-label,
.state-legend > span {
  color: var(--port-color, var(--spp-text-muted));
}

.state-correct { --port-color: var(--spp-verification-correct); }
.state-illegal_connect { --port-color: var(--spp-verification-illegal_connect); }
.state-illegal_disconnect { --port-color: var(--spp-verification-illegal_disconnect); }
.state-error { --port-color: var(--spp-verification-error); }
.state-unknown { --port-color: var(--spp-verification-unknown); }
.state-passive { --port-color: #0284c7; }
.state-direct { --port-color: #0d9488; }
.state-pending { --port-color: var(--spp-verification-pending); }
.state-idle { --port-color: var(--spp-verification-idle); }

.state-legend {
  padding: 7px 10px;
  border-top: 1px solid var(--spp-border-subtle);
  font-size: 11px;
}

.last-refreshed {
  margin-inline-start: auto;
}

.port-detail {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  overflow-wrap: anywhere;
  gap: var(--spp-gap);
  padding: 0 10px 12px;
}

.port-detail-heading {
  position: sticky;
  z-index: 1;
  top: 0;
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: var(--spp-gap);
  padding: 6px 0;
  border-bottom: 1px solid var(--spp-border-subtle);
  background: var(--spp-surface);
}

.port-detail-heading h3,
.detail-section h3 {
  margin: 0;
  font-size: 14px;
}

.detail-title,
.command-result > div {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: var(--spp-gap);
}

.detail-title > div {
  display: grid;
}

.detail-title strong {
  font-size: var(--spp-heading-size);
}

.detail-title > div > span,
.section-note,
.detail-list dt,
.relation-grid span,
.command-result span {
  color: var(--spp-text-muted);
  font-size: var(--spp-caption-size);
}

.detail-section {
  min-width: 0;
  padding: 9px;
  border: 1px solid var(--spp-border);
  border-radius: var(--spp-radius);
}

.detail-section h3 {
  margin-bottom: 8px;
}

.detail-list,
.relation-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 122px), 1fr));
  gap: var(--spp-gap);
  margin: 0;
}

.detail-list dd {
  margin: 0;
  overflow-wrap: anywhere;
}

.relation-grid > div,
.command-result {
  display: grid;
  gap: 3px;
  min-width: 0;
  padding: var(--spp-gap);
  border-radius: var(--spp-radius-small);
  background: var(--spp-surface-muted);
  overflow-wrap: anywhere;
}

.section-note {
  margin: 8px 0 0;
}

.led-section,
.command-logs {
  display: grid;
  gap: var(--spp-gap);
}

.led-actions .el-select {
  flex: 1 1 96px;
}

.command-result .el-button {
  justify-self: start;
}

.command-logs {
  margin: 0;
  padding: 0;
  list-style: none;
}

.command-logs li {
  display: flex;
  align-items: center;
  gap: var(--spp-gap);
}
</style>
