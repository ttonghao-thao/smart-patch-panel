import { describe, expect, it } from 'vitest';
import type { PortLink, RackVisualizationSnapshot } from '../types/rackVisualization';
import rackCanvasSource from '../components/rack/RackCanvas.vue?raw';
import rackDeviceItemSource from '../components/rack/RackDeviceItem.vue?raw';
import rackWorkbenchSource from '../components/rack/RackWorkbench.vue?raw';
import deviceTemplatePanelSource from '../components/rack/DeviceTemplatePanel.vue?raw';
import linkOverlaySource from '../components/rack/LinkOverlay.vue?raw';
import devicePortImageSource from '../components/DevicePortImage.vue?raw';
import deviceTemplatePageSource from '../pages/DeviceTemplatePage.vue?raw';
import rackPageSource from '../pages/RackPage.vue?raw';
import rackLinkPlanningPanelSource from '../components/rack/RackLinkPlanningPanel.vue?raw';
import appCssSource from '../styles/app.css?raw';
import {
  DEFAULT_UNIT_HEIGHT,
  UNIT_HEIGHT_PRESETS,
  compactRackDeviceStyle,
  isRackRangeAvailable,
  linkVisibleForMode,
  mapPortStatus,
  occupiedUnitNumbers,
  occupiedRackUnits,
  rackDeviceStyle,
  rackUnitRange,
  toRackWorkbenchModel
} from './rackWorkbench';

const snapshot: RackVisualizationSnapshot = {
  rack: { id: 1, code: 'RACK-001', name: '核心机柜', capacityU: 42 },
  devices: [
    { id: 10, deviceId: 'SW-001', deviceType: 'SWITCH', startU: 38, uHeight: 2 },
    { id: 20, deviceId: 'PANEL-001', deviceType: 'ELECTRONIC_PATCH_PANEL', startU: 35, uHeight: 1 }
  ],
  deviceDetails: [
    {
      device: { id: 10, deviceId: 'SW-001', deviceType: 'SWITCH', startU: 38, uHeight: 2 },
      ports: [
        { id: 101, device_id: 10, port_id: 1, port_name: 'GE1', port_type: 'RJ45', link_state: 'CORRECT' },
        { id: 102, device_id: 10, port_id: 2, port_name: 'GE2', port_type: 'RJ45', link_state: 'ERROR' }
      ],
      modelPorts: []
    },
    {
      device: { id: 20, deviceId: 'PANEL-001', deviceType: 'ELECTRONIC_PATCH_PANEL', startU: 35, uHeight: 1 },
      ports: [
        { id: 201, device_id: 20, port_id: 1, port_name: 'P1', port_type: 'RJ45', link_state: 'IDLE' }
      ],
      modelPorts: []
    }
  ],
  plannedLinks: [{ id: 1, rack_id: 1, port_a_id: 101, port_b_id: 201, verification_state: 'CORRECT' }],
  portStatuses: [],
  alerts: []
};

describe('rack workbench model', () => {
  it.each([1, 2])('renders a %iU cable manager with no ports and reserves every occupied unit', (height) => {
    const device = { id: 30, deviceId: 'CABLE-01', deviceType: 'CABLE_MANAGER', startU: 10, uHeight: height };
    const cableSnapshot: RackVisualizationSnapshot = {
      ...snapshot,
      devices: [device],
      deviceDetails: [{ device, ports: [], modelPorts: [], model: {
        panel_image_url: height === 1 ? '/device-panels/CABLE-1U.png' : '/uploads/device-panels/cable-2u-rack-front.png',
        standard_width: 1000, standard_height: 120 * height
      } }],
      plannedLinks: [], portStatuses: [], alerts: []
    };
    const rack = toRackWorkbenchModel(cableSnapshot);
    expect(rack.devices).toHaveLength(1);
    expect(rack.devices[0].type).toBe('cableManager');
    expect(rack.devices[0].ports).toEqual([]);
    expect(rack.devices[0].frontImageUrl).toBe(cableSnapshot.deviceDetails[0].model?.panel_image_url);
    expect(occupiedUnitNumbers(rack.devices, 42)).toHaveLength(height);
    expect(isRackRangeAvailable(42, rack.devices, 10 + height - 1, 1)).toBe(false);
    expect(isRackRangeAvailable(42, rack.devices, 10 + height, 1)).toBe(true);
  });

  it('places devices from bottom-based U coordinates', () => {
    expect(rackDeviceStyle({ uStart: 38, uHeight: 2 }, 42, 30)).toEqual({
      top: 90,
      height: 60
    });
  });

  it('defaults to the standard 60px 1U height and retains the large preset', () => {
    expect(UNIT_HEIGHT_PRESETS).toEqual({ normal: 60, large: 72 });
    expect(DEFAULT_UNIT_HEIGHT).toBe(60);
    expect(rackDeviceStyle({ uStart: 38, uHeight: 1 }, 42, DEFAULT_UNIT_HEIGHT).height).toBe(60);
    expect(rackWorkbenchSource).toContain("const unitHeightPreset = ref<UnitHeightPreset>('normal')");
    expect(rackWorkbenchSource).not.toContain('value="overview"');
    expect(rackWorkbenchSource).not.toContain('适应高度');
  });

  it('renders rack devices as installed front panels without right-side device labels', () => {
    expect(rackDeviceItemSource).toContain('rack-device-front-image');
    expect(rackDeviceItemSource).toContain('rack-device-port-overlay');
    expect(rackDeviceItemSource).toContain('rack-port-hotspot');
    expect(rackDeviceItemSource).toContain('rack-device-image-box');
    expect(rackDeviceItemSource).toContain('object-fit: contain');
    expect(rackDeviceItemSource).toContain('object-position: left center');
    expect(rackDeviceItemSource).toContain('left: `${port.xRatio * 100}%`');
    expect(rackDeviceItemSource).toContain('top: `${port.yRatio * 100}%`');
    expect(rackDeviceItemSource).toContain('width: `${port.widthRatio * 100}%`');
    expect(rackDeviceItemSource).toContain('height: `${port.heightRatio * 100}%`');
    expect(rackDeviceItemSource).toContain('--device-image-height');
    expect(rackDeviceItemSource).toContain('--device-image-width');
    expect(rackDeviceItemSource).not.toContain('rack-device-name-badge');
    expect(rackDeviceItemSource).not.toContain('rack-device-header');
    expect(rackDeviceItemSource).not.toContain('rack-device-panel');
    expect(rackDeviceItemSource).not.toContain('rack-device-summary');
    expect(rackCanvasSource).toContain('rack-frame');
    expect(rackCanvasSource).toContain('const rackFrameWidth = computed(() => Math.round(unitHeight.value * 1000 / 120))');
    expect(rackCanvasSource).toContain('width: var(--rack-frame-width)');
    expect(rackCanvasSource).toContain('--rack-frame-width');
    expect(rackCanvasSource).toContain('--rack-stage-min-width');
    expect(rackCanvasSource).toContain('min-width: var(--rack-stage-min-width)');
    expect(rackCanvasSource).not.toContain('--rack-frame-min-width');
    expect(rackCanvasSource).toContain('rack-u-label-badge');
    expect(rackCanvasSource).not.toContain('rack-device-label');
    expect(rackCanvasSource).not.toContain('availableHeight');
    expect(deviceTemplatePageSource).not.toContain('object-fit: fill');
  });

  it('keeps both rack canvas and inspector wide enough without stretching device images', () => {
    expect(rackWorkbenchSource).toContain('grid-template-columns: minmax(560px, 1fr) minmax(468px, 0.84fr)');
    expect(rackWorkbenchSource).toContain('height: calc(100vh - 214px)');
    expect(rackWorkbenchSource).toContain('class="rack-left-panel"');
    expect(rackWorkbenchSource).toContain('class="rack-right-panel"');
    expect(rackWorkbenchSource).toContain('min-width: 560px');
    expect(rackWorkbenchSource).toContain('min-width: 468px');
    expect(rackWorkbenchSource).toContain('max-width: 800px');
    expect(rackDeviceItemSource).toContain('const imageHeight = computed(() => props.device.uHeight * props.unitHeight)');
    expect(rackDeviceItemSource).toContain('const imageWidth = computed(() => imageHeight.value * (frontWidth.value / frontHeight.value))');
    expect(rackDeviceItemSource).toContain('max-width: 100%');
    expect(rackDeviceItemSource).toContain('overflow: hidden');
    expect(rackDeviceItemSource).not.toContain('object-fit: fill');
  });

  it('uses only U height presets for proportional rack scaling', () => {
    expect(rackWorkbenchSource).not.toContain('ZoomIn');
    expect(rackWorkbenchSource).not.toContain('Minus');
    expect(rackWorkbenchSource).not.toContain('RefreshLeft');
    expect(rackWorkbenchSource).not.toContain('rackScale');
    expect(rackWorkbenchSource).not.toContain('zoomIn');
    expect(rackWorkbenchSource).not.toContain('zoomOut');
    expect(rackWorkbenchSource).not.toContain('resetZoom');
    expect(rackWorkbenchSource).not.toContain("unitHeightPreset.value === 'overview'");
    expect(rackWorkbenchSource).not.toContain('Math.floor((availableHeight - 12) / capacityU)');
    expect(rackWorkbenchSource).not.toContain('1U {{ Math.round(actualUnitHeight) }}px');
    expect(rackCanvasSource).toContain('Math.max(1, height)');
  });

  it('renders planned links with combined-verification state colors', () => {
    expect(rackWorkbenchSource).toContain("const linkMode = ref<LinkMode>('all')");
    expect(rackWorkbenchSource).toContain('当前机柜暂无规划链路');
    expect(linkOverlaySource).toContain('PORT_STATUS_COLOR[path.status]');
    expect(linkOverlaySource).toContain('class="link-halo"');
    expect(linkOverlaySource).toContain('z-index: 6');
    expect(linkOverlaySource).toContain('path.raw.source === \'MANUAL\'');
    expect(linkOverlaySource).toContain('class="drag-handle"');
    expect(linkOverlaySource).toContain("selectable: path.kind === 'planned'");
    expect(linkOverlaySource).toContain("emit('linkSelect', path.raw)");
    expect(linkOverlaySource).not.toContain("path.kind === 'planned' ? '7 5'");
    expect(linkOverlaySource).toContain('条链路端点无法定位');
  });

  it('keeps the device detail panel port labels small', () => {
    expect(deviceTemplatePanelSource).toContain('font-size: 10px');
    expect(deviceTemplatePanelSource).not.toContain('font-size: 28px');
    expect(deviceTemplatePanelSource).not.toContain('stroke-width: 4px');
  });

  it('uses template standard front dimensions for rack images instead of legacy port source dimensions', () => {
    const withLegacyPortGeometry = {
      ...snapshot,
      deviceDetails: [{
        ...snapshot.deviceDetails[0],
        model: { panel_image_url: '/device-panels/PANEL-1U-24.png', standard_width: 1000, standard_height: 120 },
        ports: [{
          ...snapshot.deviceDetails[0].ports[0],
          originalWidth: 2172,
          originalHeight: 724,
          image_width: 2172,
          image_height: 724,
          xRatio: 0.43,
          yRatio: 0.2,
          widthRatio: 0.08,
          heightRatio: 0.18
        }]
      }]
    } as RackVisualizationSnapshot;

    const rack = toRackWorkbenchModel(withLegacyPortGeometry);

    expect(rack.devices[0].frontImageUrl).toBe('/device-panels/PANEL-1U-24.png');
    expect(rack.devices[0].originalWidth).toBe(1000);
    expect(rack.devices[0].originalHeight).toBe(120);
    expect(rack.devices[0].ports[0].xRatio).toBeCloseTo(0.43);
  });

  it('opens add dialogs from empty rack units but not from U labels', () => {
    expect(rackCanvasSource).toContain('rack-unit-hit');
    expect(rackCanvasSource).toContain('@click.stop="emit(\'unitClick\', unit)"');
    expect(rackCanvasSource).toContain('<div');
    expect(rackCanvasSource).toContain('class="rack-u-label"');
    expect(rackCanvasSource).not.toContain('class="rack-u-label" @click');
    expect(rackCanvasSource).not.toContain('@click.stop="emit(\'unitClick\', unit)"\n      >\n        <span class="rack-u-label-badge"');
  });

  it('selects installed rack devices and allows editing outside planning mode', () => {
    expect(rackDeviceItemSource).toContain('@click.stop="emit(\'deviceClick\', device)"');
    expect(rackDeviceItemSource).toContain("@dblclick.stop=\"allowEdit && emit('deviceEdit', device)\"");
    expect(rackCanvasSource).toContain(':allow-edit="canOperate && workspaceMode !== \'planning\'"');
    expect(rackCanvasSource).toContain('@device-edit="editDevice"');
    expect(rackWorkbenchSource).toContain('@device-edit="emit(\'deviceEdit\', $event)"');
    expect(rackPageSource).toContain('function onDeviceClick');
    expect(rackPageSource).toContain('function onDeviceEdit');
    expect(rackPageSource).toContain('@device-edit="onDeviceEdit"');
    expect(rackPageSource).not.toContain('function onDeviceClick(device: SnapshotRackDevice | WorkbenchDevice) {\n  const deviceId = Number(\'sourceId\' in device && device.sourceId ? device.sourceId : device.id);\n  rackStore.selectPort();\n  rackStore.selectDevice(deviceId);\n  openEditDeviceDialog(deviceId);\n}');
  });

  it('opens the selected device from the detail-panel edit button without treating the click event as an id', () => {
    expect(rackPageSource).toContain('@click="openEditDeviceDialog()"');
    expect(rackPageSource).not.toContain('@click="openEditDeviceDialog">编辑</el-button>');
    expect(rackPageSource).toContain('deviceId?: number | string');
    expect(rackPageSource).toContain('Number.isFinite(normalizedDeviceId)');
    expect(rackPageSource).toContain(': rackStore.selectedDevice;');
  });

  it('keeps template port editing non-distorted and separate from rack fill rendering', () => {
    expect(devicePortImageSource).toContain('imageWidth?: number');
    expect(devicePortImageSource).toContain('imageHeight?: number');
    expect(devicePortImageSource).toContain('naturalSize');
    expect(devicePortImageSource).toContain('imageReady');
    expect(devicePortImageSource).toContain('v-if="imageReady"');
    expect(devicePortImageSource).toContain(':viewBox="viewBox"');
    expect(devicePortImageSource).toContain('class="port-editor-preview-card"');
    expect(devicePortImageSource).toContain('class="port-editor-scroll"');
    expect(devicePortImageSource).toContain('class="port-image-wrapper"');
    expect(devicePortImageSource).toContain('class="port-editor-image"');
    expect(devicePortImageSource).toContain('class="port-overlay"');
    expect(devicePortImageSource).toContain(':style="{ width: `${imageWidth}px`, height: `${imageHeight}px` }"');
    expect(devicePortImageSource).toContain('width: 100%');
    expect(devicePortImageSource).toContain('height: 100%');
    expect(devicePortImageSource).toContain('padding: 8px');
    expect(devicePortImageSource).toContain('overflow-x: auto');
    expect(devicePortImageSource).toContain('overflow-y: hidden');
    expect(devicePortImageSource).toContain('font-size: 10px');
    expect(devicePortImageSource).toContain('object-fit: contain');
    expect(devicePortImageSource).not.toContain('object-fit: fill');
    expect(devicePortImageSource).not.toContain('viewBox="0 0 2172 724"');
    expect(devicePortImageSource).not.toContain('min-height: 240px');
    expect(devicePortImageSource).not.toContain('font-size: 30px');
    expect(devicePortImageSource).not.toContain('stroke-width: 5');
    expect(devicePortImageSource).not.toContain('x_percent');
    expect(devicePortImageSource).not.toContain('width_percent');
    expect(deviceTemplatePageSource).toContain(':image-width="frontImageWidth"');
    expect(deviceTemplatePageSource).toContain(':image-height="frontImageHeight"');
    expect(deviceTemplatePageSource).toContain('@image-load="setPanelImageSize"');
    expect(deviceTemplatePageSource).toContain('rackFrontImageUrl');
    expect(deviceTemplatePageSource).toContain('RACK_FRONT_WIDTH = 1000');
    expect(deviceTemplatePageSource).toContain('RACK_FRONT_HEIGHT = 120');
    expect(deviceTemplatePageSource).not.toContain('standard_width: 2172');
    expect(deviceTemplatePageSource).not.toContain('standard_height: 724');
    expect(deviceTemplatePageSource).not.toContain('x_percent');
    expect(deviceTemplatePageSource).not.toContain('width_percent');
    expect(deviceTemplatePageSource).toContain('template-editor-layout--stacked');
    expect(deviceTemplatePageSource).toContain('class="port-coordinate-table-card"');
    expect(deviceTemplatePageSource).toContain('class="port-coordinate-table-scroll"');
    expect(deviceTemplatePageSource).toContain('class="port-coordinate-table"');
    expect(deviceTemplatePageSource).toContain('max-height="calc(100vh - 360px)"');
    expect(deviceTemplatePageSource).toContain('min-width="140"');
    expect(deviceTemplatePageSource).not.toContain('样张统一优化为 2172×724');
    expect(appCssSource).not.toContain('aspect-ratio: 2172 / 724');
    expect(appCssSource).not.toContain('.template-panel-editor img');
  });

  it('keeps rack page U height controlled by the selected device template', () => {
    expect(rackPageSource).toContain('selectedTemplateUHeight');
    expect(rackPageSource).toContain('uHeight: selectedTemplateUHeight.value');
    expect(rackPageSource).not.toContain('高度来自设备模板，只能在设备模板页面修改');
    expect(rackPageSource).not.toContain('v-model="switchForm.uHeight"');
    expect(rackPageSource).toContain('请选择开始 U 位');
    expect(rackPageSource).toContain('selectedOccupiedUnitsLabel');
  });

  it('selects existing profiled devices by device type, model, and then device for rack placement', () => {
    expect(rackPageSource).toContain('/devices/available-for-rack');
    expect(rackPageSource).toContain('label="设备类型" required');
    expect(rackPageSource).toContain('placeholder="请选择设备类型"');
    expect(rackPageSource).toContain('label="设备型号" required');
    expect(rackPageSource).toContain('placeholder="请先选择设备类型"');
    expect(rackPageSource).toContain('label="选择设备" required');
    expect(rackPageSource).toContain('placeholder="请先选择设备类型和设备型号"');
    expect(rackPageSource).toContain('const availableDeviceTypeOptions = computed');
    expect(rackPageSource).toContain('const filteredAvailableDevices = computed');
    expect(rackPageSource).toContain('Number(device.model_id) === Number(switchForm.value.modelId)');
    expect(rackPageSource).toContain('function onDeviceTypeChange()');
    expect(rackPageSource).toContain('function onModelChange()');
    expect(rackPageSource).toContain('请选择与设备类型和设备型号一致的设备');
    expect(rackPageSource).toContain('label="设备ID" required');
    expect(rackPageSource).toContain('await http.put<SnapshotRackDevice>(`/devices/${targetId}`, payload)');
    expect(rackPageSource).toContain('/devices/dtu-options-for-rack');
    expect(rackPageSource).toContain('label="控制 DTU" required');
    expect(rackPageSource).toContain('dtuControllerId: isPatchPanelDevice.value ? switchForm.value.dtuControllerId : null');
    expect(rackPageSource).toContain('dtuOptions.value.find((option) => option.same_rack)?.id');
    expect(rackPageSource).not.toContain("await http.post<SnapshotRackDevice>('/devices'");
    expect(rackPageSource).not.toContain('label="设备名称"');
    expect(rackPageSource).not.toContain('label="设备编号"');
  });

  it('removes an installed device from the rack without deleting the device asset', () => {
    expect(rackPageSource).toContain('从机柜移除');
    expect(rackPageSource).toContain('await http.put(`/devices/${device.id}/rack-placement`, { rackId: null, startU: null })');
    expect(rackPageSource).toContain('设备资产、端口和 DTU 关系会保留');
    expect(rackPageSource).not.toContain('await http.delete(`/devices/${device.id}`)');
  });

  it('creates switch-to-panel manual plans with an optional information point', () => {
    expect(rackLinkPlanningPanelSource).toContain('detail.device.deviceId');
    expect(rackLinkPlanningPanelSource).toContain('port.port_id');
    expect(rackLinkPlanningPanelSource).toContain('port.port_name');
    expect(rackLinkPlanningPanelSource).not.toContain('DTU_SWITCH');
    expect(rackLinkPlanningPanelSource).toContain('/available-info-points');
    expect(rackPageSource).toContain('rooms.value = roomResponse.data.records || [];');
    expect(rackLinkPlanningPanelSource).toContain('infoPointId: selectedInfoPointPk.value');
    expect(rackLinkPlanningPanelSource).toContain("selectedLink.source === 'STATIC' ? '静态导入' : '手动创建'");
    expect(rackLinkPlanningPanelSource).toContain('v-if="canOperate"');
    expect(rackLinkPlanningPanelSource).toContain('固定楼栋：{{ fixedBuildingName }}');
    expect(rackLinkPlanningPanelSource).toContain('class="planning-filter-row"');
    expect(rackLinkPlanningPanelSource).toContain('仅显示配线架所在楼栋内未占用的信息点');
    expect(rackLinkPlanningPanelSource).toContain('keyword: infoPointKeyword.value.trim() || undefined');
    expect(rackLinkPlanningPanelSource).toContain('class="planning-path-overview"');
    expect(rackLinkPlanningPanelSource).toContain('planning-path-node--info-point');
    expect(rackLinkPlanningPanelSource).toContain("selectedInfoPoint?.infoPointId || '暂未选择'");
    expect(rackLinkPlanningPanelSource).toContain('共 {{ infoPoints.length }} 条可用');
    expect(rackLinkPlanningPanelSource).toContain('选择信息点（可选）');
    expect(rackLinkPlanningPanelSource).toContain("selectedInfoPoint ? '创建完整规划' : '创建端口链路'");
    expect(rackLinkPlanningPanelSource).toContain('defineExpose({ openForPorts })');
    expect(rackLinkPlanningPanelSource).toContain('selectedSwitch.value?.ports.some((port) => port.id === switchPortPk.value)');
    expect(rackLinkPlanningPanelSource).toContain('selectedPanel.value?.ports.some((port) => port.id === panelPortPk.value)');
    expect(rackLinkPlanningPanelSource).toContain('/info-point`');
    expect(rackLinkPlanningPanelSource).not.toContain('>确认创建规划</el-button>');
    expect(rackLinkPlanningPanelSource).toContain(':row-class-name="infoPointRowClass"');
    expect(rackLinkPlanningPanelSource).toContain('fixed="left"');
    expect(rackLinkPlanningPanelSource).toContain("return '数据'");
    expect(rackLinkPlanningPanelSource).toContain("return '语音'");
    expect(rackLinkPlanningPanelSource).not.toContain('仅支持交换机端口');
    expect(rackLinkPlanningPanelSource).not.toContain('包含静态导入和手动创建的规划');
  });

  it('supports visual planning mode from either free rack endpoint and moves manual endpoints only', () => {
    expect(rackPageSource).toContain("workspaceMode = ref<RackWorkspaceMode>('layout')");
    expect(rackWorkbenchSource).not.toContain('value="view"');
    expect(rackWorkbenchSource).toContain('value="layout">设备布局');
    expect(rackWorkbenchSource).toContain('value="rack">显示机柜');
    expect(rackWorkbenchSource).not.toContain('只显示有设备 U 位');
    expect(rackWorkbenchSource).not.toContain('空 U 位已折叠，U 位编号保持真实位置');
    expect(rackPageSource).toContain("workspaceMode.value !== 'planning'");
    expect(rackPageSource).toContain(':planning-mode="workspaceMode === \'planning\'"');
    expect(rackPageSource).toContain('/planned-links/precheck');
    expect(rackPageSource).toContain('planningPanelRef.value?.openForPorts');
    expect(rackPageSource).toContain('/endpoint`');
    expect(linkOverlaySource).toContain("movingEnd: 'SWITCH' | 'PANEL'");
    expect(linkOverlaySource).toContain("selectedPath.raw.source === 'MANUAL'");
    expect(linkOverlaySource).toContain('occupied.has(Number(port.id))');
    expect(linkOverlaySource).toContain("emit('endpointMove'");
    expect(rackDeviceItemSource).toContain('.rack-port-hotspot.planning-disabled.selected');
    expect(rackDeviceItemSource).toContain('opacity: 1');
  });

  it('keeps one strict static-link import entry in rack management', () => {
    expect(rackPageSource).toContain('>静态链路模板</el-button>');
    expect(rackPageSource).toContain('>静态链路导入</el-button>');
    expect(rackPageSource).not.toContain('重复时覆盖');
    expect(rackPageSource).not.toContain('duplicateStrategy');
  });

  it('keeps rack links anchored to current port DOM centers', () => {
    expect(rackDeviceItemSource).toContain('data-rack-port-id');
    expect(rackCanvasSource).toContain('ResizeObserver');
    expect(rackCanvasSource).toContain('getBoundingClientRect');
    expect(rackCanvasSource).toContain(':port-centers="portCenters"');
    expect(linkOverlaySource).toContain('portCenters');
    expect(linkOverlaySource).not.toContain('portMeta.xRatio');
    expect(linkOverlaySource).not.toContain('rackDeviceStyle');
  });

  it('maps backend port states to workbench colors states', () => {
    expect(mapPortStatus('IDLE')).toBe('idle');
    expect(mapPortStatus('CORRECT')).toBe('normal');
    expect(mapPortStatus('ERROR')).toBe('error');
    expect(mapPortStatus('UNKNOWN')).toBe('unknown');
    expect(mapPortStatus('PENDING')).toBe('pending');
  });

  it('builds data-driven rack devices and port links', () => {
    const rack = toRackWorkbenchModel(snapshot, '弱电间');
    expect(rack.devices[0].type).toBe('switch');
    expect(rack.devices[1].type).toBe('patchPanel');
    expect(rack.devices[0].ports[0].plannedLinkedTo).toEqual({ deviceId: '20', portId: '201' });
    expect(rack.devices[0].ports[1].linkedTo).toBeUndefined();
  });

  it('keeps template port coordinates as ratios for rack overlays', () => {
    const withCoordinates = {
      ...snapshot,
      deviceDetails: [{
        ...snapshot.deviceDetails[0],
        model: { panel_image_url: '/panel.png', standard_width: 2172, standard_height: 724 },
        ports: [{
          ...snapshot.deviceDetails[0].ports[0],
          x: 217.2,
          y: 72.4,
          width: 108.6,
          height: 36.2,
          image_width: 2172,
          image_height: 724
        }]
      }]
    } as RackVisualizationSnapshot;

    const rack = toRackWorkbenchModel(withCoordinates);
    expect(rack.devices[0].frontImageUrl).toBe('/panel.png');
    expect(rack.devices[0].ports[0].xRatio).toBeCloseTo(0.1);
    expect(rack.devices[0].ports[0].yRatio).toBeCloseTo(0.1);
    expect(rack.devices[0].ports[0].widthRatio).toBeCloseTo(0.05);
    expect(rack.devices[0].ports[0].heightRatio).toBeCloseTo(0.05);
  });

  it('validates contiguous rack U ranges before saving device placement', () => {
    const devices = [
      { id: '10', uStart: 38, uHeight: 2 },
      { id: '20', uStart: 7, uHeight: 1 }
    ];

    expect(isRackRangeAvailable(42, devices, 35, 2)).toBe(true);
    expect(isRackRangeAvailable(42, devices, 39, 1)).toBe(false);
    expect(isRackRangeAvailable(42, devices, 42, 2)).toBe(false);
    expect(isRackRangeAvailable(42, devices, 38, 2, '10')).toBe(true);
    expect(rackUnitRange(2, 3)).toEqual([2, 3, 4]);
    expect(occupiedRackUnits(devices, 37, 3)).toEqual([38, 39]);
  });

  it('collapses empty units while preserving every occupied unit of multi-U devices', () => {
    const devices = [
      { uStart: 41, uHeight: 1 },
      { uStart: 38, uHeight: 2 },
      { uStart: 7, uHeight: 1 }
    ];

    expect(occupiedUnitNumbers(devices, 42)).toEqual([41, 39, 38, 7]);
    expect(compactRackDeviceStyle(devices[1], [41, 39, 38, 7], 60)).toEqual({ top: 60, height: 120 });
    expect(rackCanvasSource).toContain("props.workspaceMode === 'layout'");
    expect(rackCanvasSource).toContain('当前机柜暂无已上架设备');
    expect(rackCanvasSource).toContain("canOperate && workspaceMode === 'rack'");
    expect(rackPageSource).toContain("canOperate && workspaceMode !== 'planning'");
  });

  it('keeps only all and none link visibility modes', () => {
    const link = snapshot.plannedLinks[0] as PortLink;
    expect(linkVisibleForMode(link, 'all')).toBe(true);
    expect(linkVisibleForMode(link, 'none')).toBe(false);
    expect(rackWorkbenchSource).not.toContain('选中端口');
    expect(rackWorkbenchSource).not.toContain('选中设备');
  });

  it('keeps rack-ledger filters, actions, and mapping copy fully visible', () => {
    expect(rackWorkbenchSource).toContain('grid-template-columns: minmax(560px, 1fr) minmax(468px, 0.84fr)');
    expect(rackWorkbenchSource).toContain('min-width: 468px');
    expect(rackWorkbenchSource).toContain('overflow-x: hidden');
    expect(rackLinkPlanningPanelSource).toContain('grid-template-columns: minmax(172px, 1fr) 128px 112px');
    expect(rackLinkPlanningPanelSource).toContain('.link-ledger-filters > *');
    expect(rackLinkPlanningPanelSource).not.toContain('.planned-link-actions {\n  flex-wrap: nowrap;\n  margin-top: 10px;\n  overflow-x: auto;');
    expect(rackLinkPlanningPanelSource).toContain('overflow-wrap: anywhere');
  });

  it('lists wiring-room racks with capacity, installed-device counts, and create permissions', () => {
    expect(rackPageSource).toContain("'/racks/overview'");
    expect(rackPageSource).toContain('归属配线间');
    expect(rackPageSource).toContain('rack.deviceCount || 0');
    expect(rackPageSource).toContain('v-for="capacity in [22, 37, 42]"');
    expect(rackPageSource).toContain("['SWITCH', 'ELECTRONIC_PATCH_PANEL', 'DTU', 'CABLE_MANAGER']");
    expect(rackPageSource).toContain('v-if="canOperate" type="primary" :icon="Plus" @click="openCreateRackDialog"');
    expect(rackPageSource).toContain('rack.errorLinkCount');
    expect(rackPageSource).toContain('rack.pendingLinkCount');
    expect(rackPageSource).toContain('/delete-impact`');
    expect(rackPageSource).toContain('设备资产及 ${impact.portCount} 个端口会保留');
    expect(rackPageSource).toContain('void router.replace({ query })');
  });

  it('keeps production mapping sync in the rack workflow with 7.11 result polling', () => {
    expect(rackLinkPlanningPanelSource).toContain('采用当前 UID');
    expect(rackLinkPlanningPanelSource).toContain('清除期望映射');
    expect(rackLinkPlanningPanelSource).toContain('DTU 期望映射下发');
    expect(rackLinkPlanningPanelSource).toContain('同步该 DTU 全部端口映射');
    expect(rackLinkPlanningPanelSource).toContain('/all/preview');
    expect(rackLinkPlanningPanelSource).toContain('outsideCurrentRackPortCount');
    expect(rackLinkPlanningPanelSource).toContain('/mapping-sync');
    expect(rackLinkPlanningPanelSource).toContain('mapping-sync/commands/${commandId}');
    expect(rackLinkPlanningPanelSource).toContain("data.status === 'success'");
    expect(rackLinkPlanningPanelSource).toContain('PUBLISHED:');
    expect(rackLinkPlanningPanelSource).toContain('先清除映射再移除');
    expect(rackLinkPlanningPanelSource).toContain('确认成功前不会移除规划链路');
  });
});
