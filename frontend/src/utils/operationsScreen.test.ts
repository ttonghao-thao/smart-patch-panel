import { describe, expect, it } from 'vitest';
import { readFileSync } from 'node:fs';
import digitalTwinSource from '../components/OperationsDigitalTwin.vue?raw';
import screenPageSource from '../pages/OperationsScreenPage.vue?raw';
import routerSource from '../router/index.ts?raw';

const screenStyles = readFileSync(new URL('../styles/operations-screen.css', import.meta.url), 'utf8');

describe('comprehensive operations screen contract', () => {
  it('keeps the screen route behind the login guard', () => {
    expect(routerSource).toContain("path: '/screen', component: OperationsScreenPage");
    expect(routerSource).toContain('!auth.isLoggedIn');
    expect(routerSource).not.toContain("path: '/screen', component: OperationsScreenPage, meta: { public: true");
  });

  it('loads overview and one selected building digital twin from backend data', () => {
    expect(screenPageSource).toContain("http.get<ScreenOverview>('/screen/overview', { signal: request.signal })");
    expect(screenPageSource).toContain("http.get<DigitalTwinSceneData>('/screen/digital-twin'");
    expect(screenPageSource).toContain('params: { buildingId }, signal: request.controller.signal');
    for (const key of ['buildings', 'floors', 'rooms', 'racks', 'dtus', 'switches', 'patchPanels', 'infoPoints']) {
      expect(screenPageSource).toContain('overview?.assets.' + key);
    }
    expect(screenPageSource).not.toContain('overview?.assets.devices');
    expect(screenPageSource).toContain('overview.activeAlerts');
    expect(screenPageSource).toContain('overview.latestEvents');
  });

  it('uses DTU online rate and real port counts without a fabricated health score', () => {
    expect(screenPageSource).toContain('ratioPercent(dtuUsage.value?.online');
    expect(screenPageSource).toContain('overview.value?.alertSummary?.total');
    expect(screenPageSource).toContain('portUsage.value?.abnormal');
    expect(screenPageSource).toContain('DTU 在线率');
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
    expect(digitalTwinSource).toContain('geometry.dispose()');
    expect(digitalTwinSource).toContain('material.dispose()');
    expect(digitalTwinSource).toContain('renderer?.dispose()');
    expect(digitalTwinSource).toContain('renderer?.forceContextLoss()');
  });

  it('contains the confirmed three-column layout and responsive reflow', () => {
    expect(screenPageSource).toContain('class="screen-column left-column"');
    expect(screenPageSource).toContain('class="screen-panel digital-twin-center"');
    expect(screenPageSource).toContain('class="screen-column right-column"');
    expect(screenStyles).toContain('minmax(0, 24fr) minmax(0, 52fr) minmax(0, 24fr)');
    expect(screenStyles).toContain('@media (max-width: 1120px)');
    expect(screenStyles).toContain('@media (max-width: 700px)');
  });
});
