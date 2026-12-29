<script setup lang="ts">
import * as THREE from 'three';
import { OrbitControls } from 'three/examples/jsm/controls/OrbitControls.js';
import { CSS2DObject, CSS2DRenderer } from 'three/examples/jsm/renderers/CSS2DRenderer.js';
import { computed, onMounted, onUnmounted, reactive, ref, watch } from 'vue';
import type { DigitalTwinFloor, DigitalTwinRack, DigitalTwinSceneData } from '../types/operationsScreen';
import { rackSceneDimensions, rackScenePosition, planSize, sceneSignature } from '../utils/digitalTwin';

import { useScreenPlans } from '../utils/screenPlans';
import OperationsFloorView from './OperationsFloorView.vue';

type SceneMode = 'building' | 'cutaway' | 'plan';

interface FloorSceneEntry {
  floor: DigitalTwinFloor;
  group: THREE.Group;
  slab: THREE.Mesh<THREE.BoxGeometry, THREE.MeshStandardMaterial>;
  edge: THREE.LineSegments<THREE.EdgesGeometry, THREE.LineBasicMaterial>;
  label: CSS2DObject;
  drawing: THREE.Mesh<THREE.PlaneGeometry, THREE.MeshBasicMaterial>;
  rackGroup: THREE.Group;
  racks: RackSceneEntry[];
}

interface RackSceneEntry {
  body: THREE.Mesh<THREE.BoxGeometry, THREE.MeshStandardMaterial>;
  outline: THREE.LineSegments<THREE.EdgesGeometry, THREE.LineBasicMaterial>;
  light: THREE.Mesh<THREE.SphereGeometry, THREE.MeshBasicMaterial>;
}

const BUILDING_WIDTH = 8.8;
const BUILDING_DEPTH = 5.35;
const FLOOR_HEIGHT = 2.15;
const FLOOR_SLAB_HEIGHT = 0.13;
const CUTAWAY_OFFSET = 1.8;
const STATE_COLORS = { alert: 0xfb7185, offline: 0xfbbf24, normal: 0x34d399, unknown: 0x7c94ad };

const props = defineProps<{
  data: DigitalTwinSceneData;
  selectedFloorId?: number;
  selectedRackId?: number;
  focusRequest: number;
}>();

const emit = defineEmits<{
  floorSelect: [floor: DigitalTwinFloor];
  rackSelect: [rack: DigitalTwinRack];
  rackOpen: [rack: DigitalTwinRack];
  webglUnavailable: [];
}>();

const canvasHost = ref<HTMLElement>();
const webglAvailable = ref(true);
const hoveredFloor = ref<DigitalTwinFloor>();
const hoveredRack = ref<DigitalTwinRack>();
const sceneMode = ref<SceneMode>('building');
const autoRotate = ref(false);
const expanded = ref(true);
const layers = reactive({ 房间: true, 信息点: true, 机柜: true, 告警: true });
let pointerStart: { x: number; y: number } | undefined;

let renderer: THREE.WebGLRenderer | undefined;
let labelRenderer: CSS2DRenderer | undefined;
let scene: THREE.Scene | undefined;
let buildingModel: THREE.Group | undefined;
let geometrySignature = '';
let camera: THREE.PerspectiveCamera | undefined;
let controls: OrbitControls | undefined;
let animationId = 0;
let resizeObserver: ResizeObserver | undefined;
let interactiveObjects: THREE.Object3D[] = [];
let floorEntries: FloorSceneEntry[] = [];
let hoveredObject: THREE.Object3D | undefined;
let needsRender = true;
const selectedFloor = computed(() => props.data.floors.find(f => f.id === props.selectedFloorId));
const { plans, refresh } = useScreenPlans(
  () => props.data.floors.map(f => f.id),
  () => props.selectedFloorId,
  () => sceneMode.value === 'plan' ? props.selectedFloorId : undefined,
  id => {
    const entry = floorEntries.find(item => item.floor.id === id);
    if (entry) {
      applyDrawing(entry);
      syncBuildingState();
    }
  }
);
watch(expanded, () => updateFloorTargets());
const selectedPlan = computed(() => plans.get(props.selectedFloorId ?? -1));
defineExpose({ refreshPlans: refresh });
watch(sceneMode, mode => {
  clearHover();
  if (mode !== 'plan') handleResize();
}, { flush: 'post' });

watch(() => props.data, () => {
  if (!scene) return;
  const nextSignature = sceneSignature(props.data);
  if (nextSignature !== geometrySignature) replaceBuilding(nextSignature);
  syncBuildingState();
});

watch(() => props.selectedFloorId, () => {
  if (props.selectedFloorId == null) sceneMode.value = 'building';
  updateFloorTargets();
  updateHighlights();
});

watch(() => props.selectedRackId, () => updateHighlights());
watch(() => props.focusRequest, () => {
  if (props.selectedFloorId == null) return;
  if (sceneMode.value !== 'plan') setSceneMode('cutaway');
  layers.机柜 = true;
  layers.告警 = true;
});

function floorLabel(floor: DigitalTwinFloor) {
  if (floor.name) return floor.name;
  if (Number(floor.floor_no) < 0) return `B${Math.abs(Number(floor.floor_no))}`;
  return `${floor.floor_no}F`;
}

function floorState(asset: Pick<DigitalTwinRack, 'alert_count' | 'dtu_total' | 'dtu_online'>) {
  if (Number(asset.alert_count) > 0) return 'alert';
  if (Number(asset.dtu_total) > Number(asset.dtu_online)) return 'offline';
  return Number(asset.dtu_total) > 0 ? 'normal' : 'unknown';
}

function floorSummary(floor: DigitalTwinFloor) {
  const state = { alert: '有活跃告警', offline: 'DTU 离线', normal: 'DTU 在线', unknown: '暂无 DTU' }[floorState(floor)];
  return `${floorLabel(floor)} · ${state} · 机柜 ${floor.rack_count}`;
}

function renderDigitalTwin() {
  const host = canvasHost.value;
  if (!host) return;

  if (!supportsWebgl()) {
    webglAvailable.value = false;
    emit('webglUnavailable');
    return;
  }

  try {
    webglAvailable.value = true;
    scene = new THREE.Scene();
    camera = new THREE.PerspectiveCamera(36, Math.max(host.clientWidth, 1) / Math.max(host.clientHeight, 1), 0.1, 120);

    renderer = new THREE.WebGLRenderer({ antialias: true, alpha: true, powerPreference: 'high-performance' });
    renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 1.5));
    renderer.setSize(Math.max(host.clientWidth, 1), Math.max(host.clientHeight, 1));
    renderer.outputColorSpace = THREE.SRGBColorSpace;
    renderer.toneMapping = THREE.ACESFilmicToneMapping;
    renderer.toneMappingExposure = 1.08;
    renderer.domElement.className = 'digital-twin-canvas';
    host.appendChild(renderer.domElement);

    labelRenderer = new CSS2DRenderer();
    labelRenderer.setSize(Math.max(host.clientWidth, 1), Math.max(host.clientHeight, 1));
    labelRenderer.domElement.className = 'digital-twin-label-layer';
    labelRenderer.domElement.style.position = 'absolute';
    labelRenderer.domElement.style.inset = '0';
    labelRenderer.domElement.style.pointerEvents = 'none';
    host.appendChild(labelRenderer.domElement);

    controls = new OrbitControls(camera, renderer.domElement);
    controls.enableDamping = true;
    controls.dampingFactor = 0.055;
    controls.enablePan = false;
    controls.minDistance = 8;
    controls.maxDistance = 28;
    controls.minPolarAngle = Math.PI * 0.18;
    controls.maxPolarAngle = Math.PI * 0.48;
    controls.autoRotate = false;
    controls.autoRotateSpeed = 0.22;
    controls.addEventListener('change', invalidate);

    addLighting();
    replaceBuilding(sceneSignature(props.data));
    syncBuildingState();
    resetCamera();
    bindPointerEvents();

    resizeObserver = new ResizeObserver(handleResize);
    resizeObserver.observe(host);
    animate();
  } catch {
    disposeScene();
    webglAvailable.value = false;
    emit('webglUnavailable');
  }
}

function addLighting() {
  if (!scene) return;
  scene.add(new THREE.HemisphereLight(0xe4ecf6, 0x263349, 2.1));
  const key = new THREE.DirectionalLight(0xe8f1ff, 2.4);
  key.position.set(7, 13, 10);
  scene.add(key);
}

function addBackdrop() {
  const grid = new THREE.GridHelper(34, 34, 0x527092, 0x293a50);
  const materials = Array.isArray(grid.material) ? grid.material : [grid.material];
  materials.forEach((material) => {
    material.transparent = true;
    material.opacity = 0.22;
  });
  grid.position.y = buildingBottom(props.data.floors.length) - 0.26;
  buildingModel?.add(grid);
}

function replaceBuilding(signature: string) {
  if (!scene) return;
  if (buildingModel) {
    disposeObjects(buildingModel);
    buildingModel.removeFromParent();
  }
  buildingModel = new THREE.Group();
  scene.add(buildingModel);
  interactiveObjects = [];
  floorEntries = [];
  clearHover();
  geometrySignature = signature;
  addBackdrop();
  addBuilding(props.data.floors);
  updateFloorTargets();
}

function addBuilding(floors: DigitalTwinFloor[]) {
  const model = buildingModel;
  if (!model || !floors.length) return;
  const bottom = buildingBottom(floors.length);

  addBuildingBase(bottom);

  floors.forEach((floor, index) => {
    const baseY = floorBaseY(index, floors.length);
    const group = new THREE.Group();
    model.add(group);

    const slabMaterial = new THREE.MeshStandardMaterial({
      color: 0x3d5878,
      emissive: 0x263f61,
      emissiveIntensity: 0.13,
      metalness: 0.16,
      roughness: 0.63,
      transparent: true,
      opacity: 0.82
    });
    const slab = new THREE.Mesh(new THREE.BoxGeometry(BUILDING_WIDTH, FLOOR_SLAB_HEIGHT, BUILDING_DEPTH), slabMaterial);
    slab.position.y = baseY;
    slab.userData = { kind: 'floor', floor, baseOpacity: 0.82 };
    group.add(slab);
    interactiveObjects.push(slab);

    const edge = addFloorEdges(group, baseY);
    const label = addFloorLabel(group, baseY);
    const drawing = new THREE.Mesh(new THREE.PlaneGeometry(1, 1),
      new THREE.MeshBasicMaterial({ toneMapped: false }));
    drawing.rotation.x = -Math.PI / 2;
    drawing.position.y = baseY + FLOOR_SLAB_HEIGHT / 2 + 0.005;
    const rackGroup = new THREE.Group();
    group.add(drawing, rackGroup);
    const entry = { floor, group, slab, edge, label, drawing, rackGroup, racks: [] };
    floorEntries.push(entry);
    applyDrawing(entry);
  });
}

function applyDrawing(entry: FloorSceneEntry) {
  const { floor, drawing, slab, edge, rackGroup } = entry;
  const plan = plans.get(floor.id);
  const size = planSize(plan?.ratio || BUILDING_WIDTH / BUILDING_DEPTH, BUILDING_WIDTH, BUILDING_DEPTH);
  drawing.scale.set(size.width, size.depth, 1);
  slab.scale.set(size.width / BUILDING_WIDTH, 1, size.depth / BUILDING_DEPTH);
  edge.scale.copy(slab.scale);
  drawing.material.map = plan?.texture ?? null;
  drawing.material.needsUpdate = true;
  drawing.visible = !!plan?.texture;
  const old = new Set<THREE.Object3D>(entry.racks.map(r => r.body));
  if (hoveredObject && old.has(hoveredObject)) clearHover();
  interactiveObjects = interactiveObjects.filter(obj => !old.has(obj));
  disposeObjects(rackGroup);
  rackGroup.clear();
  entry.racks = addRacks(rackGroup, floor, slab.position.y, size);
}

function addBuildingBase(bottom: number) {
  const plinth = new THREE.Mesh(
    new THREE.BoxGeometry(BUILDING_WIDTH + 1.05, 0.23, BUILDING_DEPTH + 0.9),
    new THREE.MeshStandardMaterial({
      color: 0x25394e,
      emissive: 0x1b293b,
      emissiveIntensity: 0.12,
      metalness: 0.7,
      roughness: 0.33
    })
  );
  plinth.position.y = bottom - 0.14;
  buildingModel?.add(plinth);

  const inset = new THREE.LineSegments(
    boxEdges(BUILDING_WIDTH + 0.66, 0.27, BUILDING_DEPTH + 0.55),
    new THREE.LineBasicMaterial({ color: 0x779ac4, transparent: true, opacity: 0.58 })
  );
  inset.position.y = bottom - 0.1;
  buildingModel?.add(inset);
}

function boxEdges(width: number, height: number, depth: number) {
  const box = new THREE.BoxGeometry(width, height, depth);
  const edges = new THREE.EdgesGeometry(box);
  box.dispose();
  return edges;
}

function addFloorEdges(group: THREE.Group, baseY: number) {
  const edge = new THREE.LineSegments(
    boxEdges(BUILDING_WIDTH, FLOOR_SLAB_HEIGHT, BUILDING_DEPTH),
    new THREE.LineBasicMaterial({ transparent: true, opacity: 0.53 })
  );
  edge.position.y = baseY;
  group.add(edge);
  return edge;
}

function addFloorLabel(group: THREE.Group, baseY: number) {
  const element = document.createElement('div');
  element.className = 'twin-floor-label';
  element.setAttribute('aria-hidden', 'true');
  element.append(document.createElement('strong'), document.createElement('span'));
  const label = new CSS2DObject(element);
  label.position.set(-BUILDING_WIDTH / 2, baseY + 0.28, 1.5);
  group.add(label);
  return label;
}

function addRacks(group: THREE.Group, floor: DigitalTwinFloor, baseY: number, size: { width: number; depth: number }) {
  const locations = plans.get(floor.id)?.locations;
  return floor.racks.flatMap(rack => {
    const point = locations?.get(rack.id);
    if (!point) return [];
    const position = rackScenePosition(point, size);
    const dimensions = rackSceneDimensions(rack, FLOOR_HEIGHT);
    const rackGroup = new THREE.Group();
    rackGroup.position.set(position.x, baseY + FLOOR_SLAB_HEIGHT / 2, position.z);
    rackGroup.rotation.y = Number(rack.rotation_y || 0);
    group.add(rackGroup);

    const bodyMaterial = new THREE.MeshStandardMaterial({
      color: 0x203246,
      metalness: 0.24,
      roughness: 0.57
    });
    const body = new THREE.Mesh(new THREE.BoxGeometry(dimensions.width, dimensions.height, dimensions.depth), bodyMaterial);
    body.position.y = dimensions.height / 2;
    body.userData = { kind: 'rack', rack, floor };
    rackGroup.add(body);
    interactiveObjects.push(body);

    const outline = new THREE.LineSegments(
      boxEdges(dimensions.width + 0.01, dimensions.height + 0.01, dimensions.depth + 0.01),
      new THREE.LineBasicMaterial({ transparent: true, opacity: 0.72 })
    );
    body.add(outline);

    const door = new THREE.Mesh(
      new THREE.PlaneGeometry(dimensions.width * 0.78, dimensions.height * 0.86),
      new THREE.MeshBasicMaterial({ color: 0x07131d, transparent: true, opacity: 0.82 })
    );
    door.position.set(0, 0, dimensions.depth / 2 + 0.006);
    body.add(door);

    const railMaterial = new THREE.LineBasicMaterial({ color: 0x52758b, transparent: true, opacity: 0.76 });
    for (let rail = 1; rail <= 4; rail += 1) {
      const railLine = new THREE.Line(
        new THREE.BufferGeometry().setFromPoints([
          new THREE.Vector3(-dimensions.width * 0.34, -dimensions.height * 0.5 + dimensions.height * rail / 5, dimensions.depth / 2 + 0.012),
          new THREE.Vector3(dimensions.width * 0.34, -dimensions.height * 0.5 + dimensions.height * rail / 5, dimensions.depth / 2 + 0.012)
        ]),
        railMaterial
      );
      body.add(railLine);
    }

    const statusLight = new THREE.Mesh(
      new THREE.SphereGeometry(Math.max(0.018, dimensions.width * 0.055), 10, 8),
      new THREE.MeshBasicMaterial()
    );
    statusLight.position.set(dimensions.width * 0.33, dimensions.height * 0.38, dimensions.depth / 2 + 0.025);
    body.add(statusLight);
    return { body, outline, light: statusLight };
  });
}

function syncBuildingState() {
  floorEntries.forEach((entry, floorIndex) => {
    const floor = props.data.floors[floorIndex];
    const state = floorState(floor);
    entry.floor = floor;
    entry.slab.userData.floor = floor;
    entry.label.element.dataset.state = state;
    entry.label.element.querySelector('strong')!.textContent = floorLabel(floor);
    entry.label.element.querySelector('span')!.textContent = `机柜 ${floor.rack_count} · 告警 ${floor.alert_count}`;
    const racks = new Map(floor.racks.map(rack => [rack.id, rack]));
    entry.racks.forEach(entry => {
      const rack = racks.get(entry.body.userData.rack.id)!;
      const color = STATE_COLORS[floorState(rack)];
      entry.body.userData = { kind: 'rack', rack, floor };
      entry.body.material.emissive.setHex(color);
      entry.body.material.emissiveIntensity = floorState(rack) === 'alert' ? 0.28 : 0.09;
      entry.light.material.color.setHex(color);
    });
  });
  if (hoveredObject) {
    hoveredFloor.value = hoveredObject.userData.floor;
    hoveredRack.value = hoveredObject.userData.rack;
  }
  updateHighlights();
}

function setSceneMode(mode: SceneMode) {
  sceneMode.value = mode;
  if (mode !== 'building' && !props.selectedFloorId && props.data.floors[0]) {
    emit('floorSelect', props.data.floors[0]);
  }
  updateFloorTargets();
  updateHighlights();
}

function selectFloorFromNavigator(floor: DigitalTwinFloor) {
  if (sceneMode.value !== 'plan') sceneMode.value = 'cutaway';
  emit('floorSelect', floor);
  updateFloorTargets(Number(floor.id));
  updateHighlights(Number(floor.id));
}

function resetScene() {
  sceneMode.value = 'building';
  expanded.value = true;
  updateFloorTargets();
  updateHighlights();
  resetCamera();
}

function updateFloorTargets(selectedId = props.selectedFloorId) {
  floorEntries.forEach((entry) => {
    const active = Number(entry.floor.id) === Number(selectedId);
    const compact = sceneMode.value === 'building' && !expanded.value;
    entry.group.userData.targetY = compact ? -0.36 * (entry.slab.position.y - buildingBottom(floorEntries.length)) : 0;
    entry.group.userData.targetX = sceneMode.value === 'cutaway' && active ? CUTAWAY_OFFSET : 0;
  });
}

function updateHighlights(selectedId = props.selectedFloorId) {
  floorEntries.forEach((entry) => {
    const material = entry.slab.material;
    const active = Number(entry.floor.id) === Number(selectedId);
    const hovered = Number(entry.floor.id) === Number(hoveredFloor.value?.id);
    const dimmed = sceneMode.value === 'cutaway' && !active;
    const state = floorState(entry.floor);
    entry.drawing.visible = !dimmed && !!entry.drawing.material.map;
    material.opacity = dimmed ? 0.34 : active || hovered ? 0.96 : Number(entry.slab.userData.baseOpacity || 0.82);
    material.emissiveIntensity = active || hovered ? 0.3 : 0.12;
    entry.edge.material.color.setHex(active ? 0x60a5fa : STATE_COLORS[state]);
    entry.edge.material.opacity = dimmed ? 0.24 : active ? 0.84 : 0.53;
    entry.label.visible = !dimmed && (active || state === 'alert' || floorEntries.length <= 7);
    entry.racks.forEach(({ body, outline }) => {
      const selected = body.userData.rack.id === props.selectedRackId;
      const hover = body === hoveredObject;
      body.visible = !dimmed;
      outline.material.color.setHex(selected || hover ? 0x60a5fa : 0x9ab0ca);
      outline.material.opacity = selected ? 1 : 0.72;
    });
  });
  invalidate();
}

function invalidate() {
  needsRender = true;
}

function resetCamera() {
  if (!camera || !controls) return;
  const floorCount = Math.max(props.data.floors.length, 1);
  const sceneHeight = Math.max(FLOOR_HEIGHT * floorCount, 2.2);
  const targetY = buildingBottom(floorCount) + sceneHeight * 0.43;
  const target = new THREE.Vector3(0.1, targetY, 0);
  const buildingRadius = Math.sqrt(
    (BUILDING_WIDTH / 2) ** 2
    + (BUILDING_DEPTH / 2) ** 2
    + ((FLOOR_HEIGHT * floorCount + 0.45) / 2) ** 2
  );
  const halfFov = THREE.MathUtils.degToRad(camera.fov / 2);
  const fitAngle = Math.min(halfFov, Math.atan(Math.tan(halfFov) * camera.aspect));
  const distance = Math.max(13, buildingRadius / Math.sin(fitAngle) * 1.01);
  controls.maxDistance = Math.max(28, distance * 1.6);
  camera.far = Math.max(120, distance * 3);
  camera.updateProjectionMatrix();
  const viewDirection = new THREE.Vector3(0.39, 0.56, 0.83).normalize();
  const position = target.clone().add(viewDirection.multiplyScalar(distance));
  camera.position.copy(position);
  controls.target.copy(target);
  camera.lookAt(target);
  controls.update();
  invalidate();
}

function bindPointerEvents() {
  if (!renderer) return;
  renderer.domElement.addEventListener('pointerdown', onPointerDown);
  renderer.domElement.addEventListener('pointermove', onPointerMove);
  renderer.domElement.addEventListener('pointerleave', clearHover);
  renderer.domElement.addEventListener('click', onPointerClick);
  renderer.domElement.addEventListener('dblclick', onPointerDoubleClick);
  renderer.domElement.addEventListener('webglcontextlost', onContextLost);
}

function onPointerMove(event: PointerEvent) {
  const object = hitObject(event);
  if (object === hoveredObject) return;
  hoveredObject = object;
  hoveredRack.value = object?.userData.kind === 'rack' ? object.userData.rack : undefined;
  hoveredFloor.value = object?.userData.floor;
  if (renderer) renderer.domElement.style.cursor = object ? 'pointer' : 'grab';
  updateHighlights();
}

function clearHover() {
  hoveredObject = undefined;
  hoveredFloor.value = undefined;
  hoveredRack.value = undefined;
  if (renderer) renderer.domElement.style.cursor = 'grab';
  updateHighlights();
}

function onPointerDown(event: PointerEvent) {
  pointerStart = { x: event.clientX, y: event.clientY };
}

function onPointerClick(event: MouseEvent) {
  if (pointerStart && Math.hypot(event.clientX - pointerStart.x, event.clientY - pointerStart.y) > 5) return;
  const object = hitObject(event);
  const floor = object?.userData.floor as DigitalTwinFloor | undefined;
  if (object?.userData.kind === 'rack') {
    if (floor) emit('floorSelect', floor);
    emit('rackSelect', object.userData.rack);
    return;
  }
  if (object?.userData.kind === 'floor' && floor) {
    sceneMode.value = 'cutaway';
    emit('floorSelect', floor);
    updateFloorTargets(Number(floor.id));
    updateHighlights(Number(floor.id));
  }
}

function onPointerDoubleClick(event: MouseEvent) {
  const object = hitObject(event);
  if (object?.userData.kind === 'rack') emit('rackOpen', object.userData.rack);
}

function hitObject(event: MouseEvent | PointerEvent) {
  if (!renderer || !camera) return undefined;
  const rect = renderer.domElement.getBoundingClientRect();
  const pointer = new THREE.Vector2(
    ((event.clientX - rect.left) / Math.max(rect.width, 1)) * 2 - 1,
    -((event.clientY - rect.top) / Math.max(rect.height, 1)) * 2 + 1
  );
  const raycaster = new THREE.Raycaster();
  raycaster.setFromCamera(pointer, camera);
  return raycaster.intersectObjects(interactiveObjects, false).find(({ object }) => object.visible)?.object;
}

function animate() {
  animationId = requestAnimationFrame(animate);
  if (sceneMode.value === 'plan' || document.hidden || !renderer || !scene || !camera) return;
  floorEntries.forEach((entry) => {
    for (const axis of ['x', 'y'] as const) {
      const target = axis === 'x' ? entry.group.userData.targetX : entry.group.userData.targetY;
      const current = entry.group.position[axis];
      if (current === target) continue;
      entry.group.position[axis] = Math.abs(current - target) < 0.002
        ? target : THREE.MathUtils.lerp(current, target, 0.14);
      invalidate();
    }
  });
  if (controls) {
    controls.autoRotate = autoRotate.value && sceneMode.value === 'building' && !hoveredObject;
    controls.update();
  }
  if (needsRender) {
    renderer.render(scene, camera);
    labelRenderer?.render(scene, camera);
    needsRender = false;
  }
}

function handleResize() {
  const host = canvasHost.value;
  if (sceneMode.value === 'plan' || !host || !renderer || !labelRenderer || !camera) return;
  const width = Math.max(host.clientWidth, 1);
  const height = Math.max(host.clientHeight, 1);
  camera.aspect = width / height;
  camera.updateProjectionMatrix();
  renderer.setSize(width, height);
  labelRenderer.setSize(width, height);
  invalidate();
}

function onContextLost(event: Event) {
  event.preventDefault();
  disposeScene();
  webglAvailable.value = false;
  emit('webglUnavailable');
}

function disposeScene() {
  cancelAnimationFrame(animationId);
  animationId = 0;
  resizeObserver?.disconnect();
  resizeObserver = undefined;
  controls?.removeEventListener('change', invalidate);
  controls?.dispose();
  controls = undefined;
  if (renderer) {
    renderer.domElement.removeEventListener('pointerdown', onPointerDown);
    renderer.domElement.removeEventListener('pointermove', onPointerMove);
    renderer.domElement.removeEventListener('pointerleave', clearHover);
    renderer.domElement.removeEventListener('click', onPointerClick);
    renderer.domElement.removeEventListener('dblclick', onPointerDoubleClick);
    renderer.domElement.removeEventListener('webglcontextlost', onContextLost);
  }
  if (scene) disposeObjects(scene);
  renderer?.dispose();
  renderer?.forceContextLoss();
  renderer?.domElement.remove();
  labelRenderer?.domElement.remove();
  renderer = undefined;
  labelRenderer = undefined;
  scene = undefined;
  buildingModel = undefined;
  camera = undefined;
  interactiveObjects = [];
  floorEntries = [];
  clearHover();
}

function disposeObjects(root: THREE.Object3D) {
  const geometries = new Set<THREE.BufferGeometry>();
  const materials = new Set<THREE.Material>();
  root.traverse((object) => {
    if (object instanceof THREE.Mesh || object instanceof THREE.Line || object instanceof THREE.LineSegments || object instanceof THREE.Points) {
      geometries.add(object.geometry);
      (Array.isArray(object.material) ? object.material : [object.material]).forEach((material) => materials.add(material));
    }
    if (object instanceof CSS2DObject) object.element.remove();
  });
  geometries.forEach((geometry) => geometry.dispose());
  materials.forEach((material) => material.dispose());
}

function supportsWebgl() {
  return typeof window.WebGL2RenderingContext === 'function';
}

function buildingBottom(floorCount: number) {
  return -Math.max(floorCount, 1) * FLOOR_HEIGHT / 2;
}

function floorBaseY(index: number, floorCount: number) {
  return buildingBottom(floorCount) + (floorCount - 1 - index) * FLOOR_HEIGHT;
}

onMounted(() => {
  if (props.focusRequest && props.selectedFloorId != null) sceneMode.value = 'cutaway';
  renderDigitalTwin();
});

onUnmounted(disposeScene);
</script>

<template>
  <div class="digital-twin-shell" :data-scene-mode="sceneMode">
    <OperationsFloorView v-if="sceneMode === 'plan' && selectedFloor" :layers="layers" :floor="selectedFloor"
      :plan="selectedPlan" :selected-rack-id="selectedRackId" :focus-request="focusRequest"
      @rack-select="emit('rackSelect', $event)" @rack-open="emit('rackOpen', $event)" @retry="refresh" />
    <div v-if="webglAvailable && data.floors.length" v-show="sceneMode !== 'plan'" ref="canvasHost" class="digital-twin-host"></div>
    <div v-else-if="sceneMode !== 'plan'" class="digital-twin-fallback">
      <strong>浏览器未启用 WebGL</strong>
      <span>已切换为楼层数据概览，三维场景暂不可用</span>
    </div>

    <nav v-if="data.floors.length" class="floor-navigator" aria-label="楼层导航">
      <span class="floor-nav-title">楼层 · 机柜数</span>
      <button
        v-for="floor in data.floors"
        :key="floor.id"
        type="button"
        :class="{ active: Number(floor.id) === Number(selectedFloorId) }"
        :aria-pressed="floor.id === selectedFloorId"
        :aria-label="floorSummary(floor)"
        :title="floorSummary(floor)"
        @click="selectFloorFromNavigator(floor)"
      >
        <i :class="floorState(floor)" aria-hidden="true"></i>
        <strong>{{ floorLabel(floor) }}</strong>
        <small>{{ floor.rack_count }}</small>
        <span class="plan-status" :class="{ failed: plans.get(floor.id)?.status === '加载失败' }">
          {{ plans.get(floor.id)?.status === '已加载' ? (plans.get(floor.id)?.asset?.sourceSheetId ? 'CAD' : '户型图') : plans.get(floor.id)?.status || '等待加载' }}
        </span>
      </button>
    </nav>

    <div v-if="data.floors.length" class="scene-mode-control">
      <button type="button" :aria-pressed="sceneMode === 'building'" @click="setSceneMode('building')">3D 整栋</button>
      <button type="button" :aria-pressed="sceneMode === 'cutaway'" @click="setSceneMode('cutaway')">剖视</button>
      <button type="button" :aria-pressed="sceneMode === 'plan'" @click="setSceneMode('plan')">2D 平面图</button>
      <button v-if="sceneMode === 'building' && webglAvailable" type="button" :aria-pressed="expanded"
        @click="expanded = !expanded">分层展开</button>
      <button v-if="sceneMode !== 'plan' && webglAvailable" type="button" title="恢复默认视角" @click="resetScene">重置</button>
      <button v-if="sceneMode !== 'plan' && webglAvailable" type="button" title="整栋视图自动旋转" :aria-pressed="autoRotate" @click="autoRotate = !autoRotate">自动旋转</button>
    </div>

    <span v-if="sceneMode !== 'plan' && selectedRackId && selectedPlan && !selectedPlan.geometryLoading && !selectedPlan.locations.has(selectedRackId) && selectedPlan.status !== '加载中'"
      class="missing-pin" role="status">所选机柜无可靠坐标，仅列表展示</span>
    <div v-if="hoveredRack && sceneMode !== 'plan'" class="digital-twin-hover-card">
      <strong>{{ hoveredRack.name }}</strong>
      <span>{{ hoveredRack.code }} · {{ hoveredRack.room_name || '未关联机房' }}</span>
      <span>设备 {{ hoveredRack.device_count || 0 }} · DTU {{ hoveredRack.dtu_online || 0 }}/{{ hoveredRack.dtu_total || 0 }}</span>
      <small>双击进入机柜工作台</small>
    </div>
    <div v-else-if="hoveredFloor && sceneMode !== 'plan'" class="digital-twin-hover-card">
      <strong>{{ floorLabel(hoveredFloor) }}</strong>
      <span>房间 {{ hoveredFloor.room_count }} · 机柜 {{ hoveredFloor.rack_count }}</span>
      <span>设备 {{ hoveredFloor.device_count }} · 告警 {{ hoveredFloor.alert_count }}</span>
    </div>
  </div>
</template>

<style scoped>
.digital-twin-shell {
  position: relative;
  display: grid;
  grid-template: auto minmax(0, 1fr) / minmax(90px, 20%) minmax(0, 1fr);
  gap: 8px;
  height: 100%;
  min-height: 0;
}

.digital-twin-host,
.digital-twin-fallback {
  grid-area: 2 / 2;
  position: relative;
  min-width: 0;
  min-height: 0;
  overflow: hidden;
  border: 1px solid var(--ops-border);
  border-radius: var(--spp-radius);
  background: var(--ops-canvas);
}

.digital-twin-fallback {
  display: flex;
  flex-direction: column;
  justify-content: center;
  align-items: center;
  gap: 6px;
  padding: 16px;
  color: var(--ops-muted);
  text-align: center;
}

.digital-twin-fallback strong { color: var(--ops-text); }

:deep(.digital-twin-canvas),
:deep(.digital-twin-label-layer) {
  display: block;
  width: 100%;
  height: 100%;
}

:deep(.twin-floor-label) {
  display: flex;
  flex-direction: column;
  gap: 2px;
  max-width: 150px;
  padding: 4px 7px;
  border-left: 2px solid var(--ops-muted);
  border-radius: var(--spp-radius-small);
  background: var(--ops-panel);
  color: var(--ops-text);
  font-size: 12px;
  pointer-events: none;
}

:deep(.twin-floor-label[data-state="alert"]) { border-color: var(--ops-danger); }
:deep(.twin-floor-label[data-state="offline"]) { border-color: var(--ops-warning); }
:deep(.twin-floor-label[data-state="normal"]) { border-color: var(--ops-good); }
:deep(.twin-floor-label span) { color: var(--ops-muted); font-size: 11px; }

.floor-navigator {
  grid-area: 1 / 1 / 3 / 2;
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-height: 0;
  overflow-y: auto;
  overscroll-behavior: contain;
  padding-right: 3px;
}

.plan-status { grid-column: 2 / -1; color: var(--ops-muted); font-size: 11px; }
.plan-status.failed { color: var(--ops-danger); }
.digital-twin-host { background: radial-gradient(ellipse at 48% 40%, var(--ops-panel), var(--ops-selected)); }
.floor-nav-title {
  padding: 5px 6px;
  color: var(--ops-muted);
  font-size: 12px;
}

.floor-navigator button,
.scene-mode-control button {
  min-height: 30px;
  padding: 4px 7px;
  border: 1px solid var(--ops-border);
  border-radius: var(--spp-radius-small);
  color: var(--ops-text);
  background: var(--ops-panel);
  font: inherit;
  text-align: left;
  cursor: pointer;
}

.floor-navigator button {
  display: grid;
  grid-template-columns: 6px minmax(0, 1fr) auto;
  gap: 5px;
  align-items: center;
}

.floor-navigator button:hover, .scene-mode-control button:hover { border-color: var(--ops-accent); }
.digital-twin-shell button:focus-visible { outline: 2px solid var(--ops-accent); outline-offset: -2px; }
.floor-navigator button[aria-pressed="true"], .scene-mode-control button[aria-pressed="true"] {
  border-color: var(--ops-accent);
  background: var(--ops-selected);
}
.floor-navigator strong { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; font-weight: 500; }
.floor-navigator small { color: var(--ops-muted); }
.floor-navigator i { width: 6px; height: 6px; border-radius: 50%; background: var(--ops-muted); }
.floor-navigator i.alert { background: var(--ops-danger); }
.floor-navigator i.offline { background: var(--ops-warning); }
.floor-navigator i.normal { background: var(--ops-good); }

.scene-mode-control { grid-area: 1 / 2; display: flex; flex-wrap: wrap; justify-content: flex-end; gap: 4px; }

.missing-pin, .digital-twin-hover-card {
  position: absolute;
  left: max(100px, 22%);
  bottom: 8px;
  display: flex;
  flex-direction: column;
  gap: 2px;
  max-width: 76%;
  padding: 8px 10px;
  border: 1px solid var(--ops-border);
  border-radius: var(--spp-radius);
  background: var(--ops-panel);
  color: var(--ops-muted);
  font-size: 12px;
  pointer-events: none;
}

.missing-pin { color: var(--ops-warning); }
.digital-twin-hover-card strong { color: var(--ops-text); }
</style>
