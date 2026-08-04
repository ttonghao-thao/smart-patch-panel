import { describe, expect, it } from 'vitest';
import digitalTwinSource from '../components/OperationsDigitalTwin.vue?raw';
import screenPageSource from '../pages/OperationsScreenPage.vue?raw';
import routerSource from '../router/index.ts?raw';

describe('comprehensive operations screen contract', () => {
  it('keeps the screen route behind the login guard', () => {
    expect(routerSource).toContain("path: '/screen', component: OperationsScreenPage");
    expect(routerSource).toContain('!auth.isLoggedIn');
    expect(routerSource).not.toContain("path: '/screen', component: OperationsScreenPage, meta: { public: true");
  });

  it('loads overview and one selected building digital twin from backend data', () => {
    expect(screenPageSource).toContain("http.get<ScreenOverview>('/screen/overview')");
    expect(screenPageSource).toContain("http.get<DigitalTwinSceneData>('/screen/digital-twin'");
    expect(screenPageSource).toContain('params: { buildingId: selectedBuildingId.value }');
    expect(screenPageSource).toContain('overview.value.assets.buildings');
    expect(screenPageSource).toContain('overview.value.assets.floors');
    expect(screenPageSource).toContain('overview.value.assets.rooms');
    expect(screenPageSource).toContain('overview.value.assets.racks');
    expect(screenPageSource).toContain('overview.assets.dtus');
    expect(screenPageSource).toContain('overview.assets.switches');
    expect(screenPageSource).toContain('overview.assets.patchPanels');
    expect(screenPageSource).toContain('overview.assets.infoPoints');
    expect(screenPageSource).not.toContain('overview.value.assets.devices');
    expect(screenPageSource).toContain('overview.activeAlerts');
    expect(screenPageSource).toContain('overview.latestEvents');
  });

  it('uses DTU online rate and real port counts without a fabricated health score', () => {
    expect(screenPageSource).toContain('ratioPercent(dtuOnline.value, dtuTotal.value)');
    expect(screenPageSource).toContain('overview.value.patchPanelPortUsage.abnormal');
    expect(screenPageSource).toContain('DTU 在线状态');
    expect(screenPageSource).not.toContain('class="center-status-strip"');
    expect(screenPageSource).not.toContain('今日变更');
    expect(screenPageSource).not.toContain('健康评分');
    expect(screenPageSource).not.toContain('mockData');
  });

  it('renders the selected building in an interactive Three.js scene', () => {
    expect(screenPageSource).toContain('<OperationsDigitalTwin');
    expect(screenPageSource).toContain('@floor-select="selectFloor"');
    expect(screenPageSource).toContain('@rack-open="openRack"');
    expect(digitalTwinSource).toContain('new THREE.WebGLRenderer');
    expect(digitalTwinSource).toContain('new OrbitControls');
    expect(digitalTwinSource).toContain('new CSS2DRenderer');
    expect(digitalTwinSource).toContain('new ResizeObserver');
    expect(digitalTwinSource).toContain("renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 1.5))");
    expect(digitalTwinSource).toContain('rackSceneDimensions(rack, FLOOR_HEIGHT)');
    expect(digitalTwinSource).toContain('class="floor-navigator"');
    expect(digitalTwinSource).toContain('整栋');
    expect(digitalTwinSource).toContain('剖视');
    expect(digitalTwinSource).toContain('重置');
    expect(digitalTwinSource).not.toContain('TorusGeometry');
  });

  it('provides WebGL fallback and disposes GPU resources', () => {
    expect(digitalTwinSource).toContain('supportsWebgl()');
    expect(digitalTwinSource).toContain('浏览器未启用 WebGL');
    expect(digitalTwinSource).toContain('resizeObserver?.disconnect()');
    expect(digitalTwinSource).toContain('controls?.dispose()');
    expect(digitalTwinSource).toContain('object.geometry.dispose()');
    expect(digitalTwinSource).toContain('material.dispose()');
    expect(digitalTwinSource).toContain('renderer?.dispose()');
  });

  it('contains the confirmed three-column layout and responsive reflow', () => {
    expect(screenPageSource).toContain('class="screen-column left-column"');
    expect(screenPageSource).toContain('class="digital-twin-center"');
    expect(screenPageSource).toContain('class="screen-column right-column"');
    expect(screenPageSource).toContain('@media (max-width:1180px)');
    expect(screenPageSource).toContain('@media (max-width:900px)');
  });
});
