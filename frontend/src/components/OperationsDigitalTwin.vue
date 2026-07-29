<script setup lang="ts">
import * as THREE from 'three';
import { OrbitControls } from 'three/examples/jsm/controls/OrbitControls.js';
import { CSS2DObject, CSS2DRenderer } from 'three/examples/jsm/renderers/CSS2DRenderer.js';
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue';
import type { DigitalTwinFloor, DigitalTwinRack, DigitalTwinSceneData } from '../types/operationsScreen';
import { rackSceneDimensions, rackScenePositions, sceneSignature } from '../utils/digitalTwin';

type SceneMode = 'building' | 'cutaway';

interface FloorSceneEntry {
  floor: DigitalTwinFloor;
  group: THREE.Group;
  slab: THREE.Mesh;
}

const BUILDING_WIDTH = 8.8;
const BUILDING_DEPTH = 5.35;
const FLOOR_HEIGHT = 1.42;
const FLOOR_SLAB_HEIGHT = 0.13;
const CUTAWAY_OFFSET = 1.55;

const props = defineProps<{
  data: DigitalTwinSceneData;
  selectedFloorId?: number;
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
const signature = computed(() => sceneSignature(props.data));

let mounted = false;
let renderer: THREE.WebGLRenderer | undefined;
let labelRenderer: CSS2DRenderer | undefined;
let scene: THREE.Scene | undefined;
let camera: THREE.PerspectiveCamera | undefined;
let controls: OrbitControls | undefined;
let animationId = 0;
let resizeObserver: ResizeObserver | undefined;
let interactiveObjects: THREE.Object3D[] = [];
let floorEntries: FloorSceneEntry[] = [];
let alertMeshes: THREE.Mesh[] = [];
let hoveredObject: THREE.Object3D | undefined;

watch(signature, async () => {
  if (!mounted) return;
  sceneMode.value = 'building';
  await nextTick();
  renderDigitalTwin();
});

watch(() => props.selectedFloorId, () => {
  updateFloorTargets();
  updateHighlights();
});

function floorLabel(floor: DigitalTwinFloor) {
  if (floor.name) return floor.name;
  if (Number(floor.floor_no) < 0) return `B${Math.abs(Number(floor.floor_no))}`;
  return `${floor.floor_no}F`;
}

function floorState(floor: DigitalTwinFloor) {
  if (Number(floor.alert_count || 0) > 0) return 'alert';
  if (Number(floor.dtu_total || 0) > Number(floor.dtu_online || 0)) return 'offline';
  return 'normal';
}

function renderDigitalTwin() {
  const host = canvasHost.value;
  if (!host) return;
  disposeScene();
  while (host.firstChild) host.removeChild(host.firstChild);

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
    controls.autoRotate = true;
    controls.autoRotateSpeed = 0.22;

    addLighting();
    addBackdrop();
    addBuilding(props.data.floors);
    resetCamera();
    bindPointerEvents();
    updateFloorTargets();
    updateHighlights();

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
  scene.add(new THREE.HemisphereLight(0xa5e5ff, 0x020817, 2.1));
  const key = new THREE.DirectionalLight(0xb7e8ff, 2.65);
  key.position.set(7, 13, 10);
  scene.add(key);
  const rim = new THREE.PointLight(0x168cff, 30, 26, 2);
  rim.position.set(-6, 6, -5);
  scene.add(rim);
  const inner = new THREE.PointLight(0x22d3ee, 14, 16, 2);
  inner.position.set(1, 2, 3);
  scene.add(inner);
}

function addBackdrop() {
  if (!scene) return;
  const grid = new THREE.GridHelper(34, 34, 0x0e8fd2, 0x12325a);
  const materials = Array.isArray(grid.material) ? grid.material : [grid.material];
  materials.forEach((material) => {
    material.transparent = true;
    material.opacity = 0.17;
  });
  grid.position.y = buildingBottom(props.data.floors.length) - 0.26;
  scene.add(grid);
}

function addBuilding(floors: DigitalTwinFloor[]) {
  if (!scene || !floors.length) return;
  const bottom = buildingBottom(floors.length);
  const top = buildingTop(floors.length);
  addBuildingBase(bottom);
  addStructureFrame(bottom, top);

  floors.forEach((floor, index) => {
    const baseY = floorBaseY(index, floors.length);
    const group = new THREE.Group();
    group.userData = { kind: 'floor-group', floor };
    scene!.add(group);

    const floorColor = floorState(floor) === 'alert' ? 0x0c5a78 : 0x075b89;
    const slabMaterial = new THREE.MeshStandardMaterial({
      color: floorColor,
      emissive: 0x0479b4,
      emissiveIntensity: 0.28,
      metalness: 0.42,
      roughness: 0.36,
      transparent: true,
      opacity: 0.82
    });
    const slab = new THREE.Mesh(new THREE.BoxGeometry(BUILDING_WIDTH, FLOOR_SLAB_HEIGHT, BUILDING_DEPTH), slabMaterial);
    slab.position.y = baseY;
    slab.userData = { kind: 'floor', floor, baseOpacity: 0.82 };
    group.add(slab);
    interactiveObjects.push(slab);

    addFloorEdges(group, floor, baseY);
    addFloorWalls(group, baseY);
    addFloorLabel(group, floor, baseY);
    addRacks(group, floor, baseY);
    floorEntries.push({ floor, group, slab });
  });

  addRoof(top);
}

function addBuildingBase(bottom: number) {
  if (!scene) return;
  const plinth = new THREE.Mesh(
    new THREE.BoxGeometry(BUILDING_WIDTH + 1.05, 0.23, BUILDING_DEPTH + 0.9),
    new THREE.MeshStandardMaterial({
      color: 0x052b4b,
      emissive: 0x0369a1,
      emissiveIntensity: 0.24,
      metalness: 0.7,
      roughness: 0.33
    })
  );
  plinth.position.y = bottom - 0.14;
  scene.add(plinth);

  const inset = new THREE.LineSegments(
    new THREE.EdgesGeometry(new THREE.BoxGeometry(BUILDING_WIDTH + 0.66, 0.27, BUILDING_DEPTH + 0.55)),
    new THREE.LineBasicMaterial({ color: 0x22d3ee, transparent: true, opacity: 0.58 })
  );
  inset.position.y = bottom - 0.1;
  scene.add(inset);
}

function addStructureFrame(bottom: number, top: number) {
  if (!scene) return;
  const height = top - bottom;
  const columnGeometry = new THREE.BoxGeometry(0.13, height, 0.13);
  const columnMaterial = new THREE.MeshStandardMaterial({
    color: 0x1b83b5,
    emissive: 0x0ea5e9,
    emissiveIntensity: 0.35,
    metalness: 0.72,
    roughness: 0.25
  });
  [
    [-BUILDING_WIDTH / 2, -BUILDING_DEPTH / 2],
    [BUILDING_WIDTH / 2, -BUILDING_DEPTH / 2],
    [-BUILDING_WIDTH / 2, BUILDING_DEPTH / 2],
    [BUILDING_WIDTH / 2, BUILDING_DEPTH / 2]
  ].forEach(([x, z]) => {
    const column = new THREE.Mesh(columnGeometry, columnMaterial.clone());
    column.position.set(x, bottom + height / 2, z);
    scene!.add(column);
  });

  const facadeMaterial = new THREE.MeshPhysicalMaterial({
    color: 0x0b5c85,
    transparent: true,
    opacity: 0.075,
    roughness: 0.2,
    metalness: 0.05,
    side: THREE.DoubleSide,
    depthWrite: false
  });
  const back = new THREE.Mesh(new THREE.PlaneGeometry(BUILDING_WIDTH, height), facadeMaterial);
  back.position.set(0, bottom + height / 2, -BUILDING_DEPTH / 2);
  scene.add(back);
  const left = new THREE.Mesh(new THREE.PlaneGeometry(BUILDING_DEPTH, height), facadeMaterial.clone());
  left.rotation.y = Math.PI / 2;
  left.position.set(-BUILDING_WIDTH / 2, bottom + height / 2, 0);
  scene.add(left);
}

function addRoof(top: number) {
  if (!scene) return;
  const roof = new THREE.Mesh(
    new THREE.BoxGeometry(BUILDING_WIDTH + 0.18, 0.16, BUILDING_DEPTH + 0.18),
    new THREE.MeshStandardMaterial({
      color: 0x0a4167,
      emissive: 0x0284c7,
      emissiveIntensity: 0.28,
      metalness: 0.55,
      roughness: 0.3,
      transparent: true,
      opacity: 0.82
    })
  );
  roof.position.y = top;
  scene.add(roof);
  const roofEdge = new THREE.LineSegments(
    new THREE.EdgesGeometry(new THREE.BoxGeometry(BUILDING_WIDTH + 0.2, 0.18, BUILDING_DEPTH + 0.2)),
    new THREE.LineBasicMaterial({ color: 0x67e8f9, transparent: true, opacity: 0.68 })
  );
  roofEdge.position.y = top;
  scene.add(roofEdge);
}

function addFloorEdges(group: THREE.Group, floor: DigitalTwinFloor, baseY: number) {
  const state = floorState(floor);
  const color = state === 'alert' ? 0xfb7185 : state === 'offline' ? 0xfbbf24 : 0x38bdf8;
  const edge = new THREE.LineSegments(
    new THREE.EdgesGeometry(new THREE.BoxGeometry(BUILDING_WIDTH, FLOOR_HEIGHT - 0.12, BUILDING_DEPTH)),
    new THREE.LineBasicMaterial({ color, transparent: true, opacity: 0.53 })
  );
  edge.position.y = baseY + (FLOOR_HEIGHT - 0.12) / 2;
  group.add(edge);
}

function addFloorWalls(group: THREE.Group, baseY: number) {
  const material = new THREE.MeshPhysicalMaterial({
    color: 0x0c5b83,
    transparent: true,
    opacity: 0.095,
    roughness: 0.18,
    metalness: 0.04,
    side: THREE.DoubleSide,
    depthWrite: false
  });
  const wallHeight = FLOOR_HEIGHT - 0.2;
  const walls = [
    { geometry: new THREE.PlaneGeometry(BUILDING_WIDTH - 0.14, wallHeight), position: [0, baseY + wallHeight / 2, -BUILDING_DEPTH / 2 + 0.04], rotationY: 0 },
    { geometry: new THREE.PlaneGeometry(BUILDING_DEPTH - 0.14, wallHeight), position: [-BUILDING_WIDTH / 2 + 0.04, baseY + wallHeight / 2, 0], rotationY: Math.PI / 2 },
    { geometry: new THREE.PlaneGeometry(BUILDING_DEPTH - 0.14, wallHeight), position: [BUILDING_WIDTH / 2 - 0.04, baseY + wallHeight / 2, 0], rotationY: Math.PI / 2 }
  ];
  walls.forEach((wall) => {
    const mesh = new THREE.Mesh(wall.geometry, material.clone());
    mesh.position.set(wall.position[0], wall.position[1], wall.position[2]);
    mesh.rotation.y = wall.rotationY;
    group.add(mesh);
  });
}

function addFloorLabel(group: THREE.Group, floor: DigitalTwinFloor, baseY: number) {
  const element = document.createElement('div');
  element.className = 'twin-floor-label';
  const title = document.createElement('strong');
  title.textContent = floorLabel(floor);
  const detail = document.createElement('span');
  detail.textContent = `机柜 ${Number(floor.rack_count || 0)} · 设备 ${Number(floor.device_count || 0)}`;
  element.append(title, detail);
  const label = new CSS2DObject(element);
  label.position.set(-BUILDING_WIDTH / 2 - 0.32, baseY + 0.72, BUILDING_DEPTH / 2 - 0.25);
  group.add(label);
}

function addRacks(group: THREE.Group, floor: DigitalTwinFloor, baseY: number) {
  const positions = rackScenePositions(floor.racks || []);
  floor.racks.forEach((rack, index) => {
    const alert = Number(rack.alert_count || 0) > 0;
    const offline = Number(rack.dtu_total || 0) > Number(rack.dtu_online || 0);
    const statusColor = alert ? 0xfb7185 : offline ? 0xfbbf24 : 0x22d3ee;
    const dimensions = rackSceneDimensions(rack, FLOOR_HEIGHT);
    const rackGroup = new THREE.Group();
    const position = positions[index];
    rackGroup.position.set(position.x, baseY + FLOOR_SLAB_HEIGHT / 2, position.z);
    rackGroup.rotation.y = Number(rack.rotation_y || 0);
    group.add(rackGroup);

    const bodyMaterial = new THREE.MeshStandardMaterial({
      color: 0x102b3c,
      emissive: statusColor,
      emissiveIntensity: alert ? 0.24 : 0.11,
      metalness: 0.76,
      roughness: 0.27
    });
    const body = new THREE.Mesh(new THREE.BoxGeometry(dimensions.width, dimensions.height, dimensions.depth), bodyMaterial);
    body.position.y = dimensions.height / 2;
    body.userData = { kind: 'rack', rack, floor, alert };
    rackGroup.add(body);
    interactiveObjects.push(body);
    if (alert) alertMeshes.push(body);

    const outline = new THREE.LineSegments(
      new THREE.EdgesGeometry(new THREE.BoxGeometry(dimensions.width + 0.01, dimensions.height + 0.01, dimensions.depth + 0.01)),
      new THREE.LineBasicMaterial({ color: 0x8edfff, transparent: true, opacity: 0.72 })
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
        railMaterial.clone()
      );
      body.add(railLine);
    }

    const statusLight = new THREE.Mesh(
      new THREE.SphereGeometry(Math.max(0.018, dimensions.width * 0.055), 10, 8),
      new THREE.MeshBasicMaterial({ color: statusColor })
    );
    statusLight.position.set(dimensions.width * 0.33, dimensions.height * 0.38, dimensions.depth / 2 + 0.025);
    body.add(statusLight);
  });
}

function setSceneMode(mode: SceneMode) {
  sceneMode.value = mode;
  if (mode === 'cutaway' && !props.selectedFloorId && props.data.floors[0]) {
    emit('floorSelect', props.data.floors[0]);
  }
  updateFloorTargets();
  updateHighlights();
}

function selectFloorFromNavigator(floor: DigitalTwinFloor) {
  sceneMode.value = 'cutaway';
  emit('floorSelect', floor);
  updateFloorTargets(Number(floor.id));
  updateHighlights(Number(floor.id));
}

function resetScene() {
  sceneMode.value = 'building';
  updateFloorTargets();
  updateHighlights();
  resetCamera();
}

function updateFloorTargets(selectedId = props.selectedFloorId) {
  floorEntries.forEach((entry) => {
    const active = Number(entry.floor.id) === Number(selectedId);
    entry.group.userData.targetX = sceneMode.value === 'cutaway' && active ? CUTAWAY_OFFSET : 0;
  });
}

function updateHighlights(selectedId = props.selectedFloorId) {
  floorEntries.forEach((entry) => {
    const material = entry.slab.material as THREE.MeshStandardMaterial;
    const active = Number(entry.floor.id) === Number(selectedId);
    const hovered = Number(entry.floor.id) === Number(hoveredFloor.value?.id);
    const dimmed = sceneMode.value === 'cutaway' && !active;
    material.opacity = dimmed ? 0.34 : active || hovered ? 0.96 : Number(entry.slab.userData.baseOpacity || 0.82);
    material.emissiveIntensity = active || hovered ? 0.66 : dimmed ? 0.12 : 0.28;
    entry.group.traverse((object) => {
      if (object !== entry.slab && object instanceof THREE.Mesh && object.material instanceof THREE.Material) {
        object.visible = !dimmed || object.userData.kind !== 'rack';
      }
    });
  });
}

function resetCamera() {
  if (!camera || !controls) return;
  const floorCount = Math.max(props.data.floors.length, 1);
  const sceneHeight = Math.max(FLOOR_HEIGHT * floorCount, 2.2);
  const targetY = buildingBottom(floorCount) + sceneHeight * 0.52;
  const target = new THREE.Vector3(0.1, targetY, 0);
  const buildingRadius = Math.sqrt(
    (BUILDING_WIDTH / 2) ** 2
    + (BUILDING_DEPTH / 2) ** 2
    + ((FLOOR_HEIGHT * floorCount + 0.45) / 2) ** 2
  );
  const fitDistance = buildingRadius / Math.sin(THREE.MathUtils.degToRad(camera.fov / 2)) * 1.04;
  const distance = floorCount <= 2 ? 14 : Math.max(14, fitDistance);
  const viewDirection = new THREE.Vector3(0.53, 0.42, 0.73).normalize();
  const position = target.clone().add(viewDirection.multiplyScalar(distance));
  camera.position.copy(position);
  controls.target.copy(target);
  camera.lookAt(target);
  controls.update();
}

function bindPointerEvents() {
  if (!renderer) return;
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

function onPointerClick(event: MouseEvent) {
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
  return raycaster.intersectObjects(interactiveObjects, false)[0]?.object;
}

function animate() {
  animationId = requestAnimationFrame(animate);
  if (document.hidden || !renderer || !scene || !camera) return;
  const elapsed = performance.now() / 1000;
  floorEntries.forEach((entry) => {
    entry.group.position.x = THREE.MathUtils.lerp(entry.group.position.x, Number(entry.group.userData.targetX || 0), 0.08);
  });
  alertMeshes.forEach((mesh, index) => {
    (mesh.material as THREE.MeshStandardMaterial).emissiveIntensity = 0.22 + (Math.sin(elapsed * 4.4 + index) + 1) * 0.17;
  });
  if (controls) {
    controls.autoRotate = sceneMode.value === 'building' && !hoveredObject;
    controls.update();
  }
  renderer.render(scene, camera);
  labelRenderer?.render(scene, camera);
}

function handleResize() {
  const host = canvasHost.value;
  if (!host || !renderer || !labelRenderer || !camera) return;
  const width = Math.max(host.clientWidth, 1);
  const height = Math.max(host.clientHeight, 1);
  camera.aspect = width / height;
  camera.updateProjectionMatrix();
  renderer.setSize(width, height);
  labelRenderer.setSize(width, height);
}

function onContextLost(event: Event) {
  event.preventDefault();
  webglAvailable.value = false;
  emit('webglUnavailable');
}

function disposeScene() {
  cancelAnimationFrame(animationId);
  animationId = 0;
  resizeObserver?.disconnect();
  resizeObserver = undefined;
  controls?.dispose();
  controls = undefined;
  if (renderer) {
    renderer.domElement.removeEventListener('pointermove', onPointerMove);
    renderer.domElement.removeEventListener('pointerleave', clearHover);
    renderer.domElement.removeEventListener('click', onPointerClick);
    renderer.domElement.removeEventListener('dblclick', onPointerDoubleClick);
    renderer.domElement.removeEventListener('webglcontextlost', onContextLost);
  }
  scene?.traverse((object) => {
    if (object instanceof THREE.Mesh || object instanceof THREE.Line || object instanceof THREE.LineSegments || object instanceof THREE.Points) {
      object.geometry.dispose();
      const materials = Array.isArray(object.material) ? object.material : [object.material];
      materials.forEach((material) => material.dispose());
    }
    if (object instanceof CSS2DObject) object.element.remove();
  });
  renderer?.dispose();
  renderer?.domElement.remove();
  labelRenderer?.domElement.remove();
  renderer = undefined;
  labelRenderer = undefined;
  scene = undefined;
  camera = undefined;
  interactiveObjects = [];
  floorEntries = [];
  alertMeshes = [];
  hoveredObject = undefined;
}

function supportsWebgl() {
  try {
    const canvas = document.createElement('canvas');
    return Boolean(window.WebGLRenderingContext && (canvas.getContext('webgl2') || canvas.getContext('webgl')));
  } catch {
    return false;
  }
}

function buildingBottom(floorCount: number) {
  return -Math.max(floorCount, 1) * FLOOR_HEIGHT / 2;
}

function buildingTop(floorCount: number) {
  return buildingBottom(floorCount) + Math.max(floorCount, 1) * FLOOR_HEIGHT + 0.08;
}

function floorBaseY(index: number, floorCount: number) {
  return buildingBottom(floorCount) + (floorCount - 1 - index) * FLOOR_HEIGHT;
}

onMounted(async () => {
  mounted = true;
  await nextTick();
  renderDigitalTwin();
});

onUnmounted(() => {
  mounted = false;
  disposeScene();
});
</script>

<template>
  <div class="digital-twin-shell">
    <div v-if="webglAvailable && data.floors.length" ref="canvasHost" class="digital-twin-host"></div>
    <div v-else-if="webglAvailable" class="digital-twin-empty">
      <span>当前楼栋暂无楼层与机柜数据</span>
    </div>
    <div v-else class="digital-twin-fallback">
      <strong>浏览器未启用 WebGL</strong>
      <span>已切换为楼层数据概览，三维场景暂不可用</span>
      <button
        v-for="floor in data.floors"
        :key="floor.id"
        type="button"
        class="fallback-floor"
        @click="selectFloorFromNavigator(floor)"
      >
        <b>{{ floorLabel(floor) }}</b>
        <span>机柜 {{ floor.rack_count }} · 设备 {{ floor.device_count }}</span>
      </button>
    </div>

    <nav v-if="data.floors.length" class="floor-navigator" aria-label="楼层导航">
      <span class="floor-nav-title">楼层</span>
      <button
        v-for="floor in data.floors"
        :key="floor.id"
        type="button"
        :class="{ active: Number(floor.id) === Number(selectedFloorId) }"
        :title="`${floorLabel(floor)}：机柜 ${floor.rack_count}，设备 ${floor.device_count}`"
        @click="selectFloorFromNavigator(floor)"
      >
        <i :class="floorState(floor)"></i>
        <strong>{{ floorLabel(floor) }}</strong>
        <small>{{ floor.rack_count }}</small>
      </button>
    </nav>

    <div v-if="data.floors.length && webglAvailable" class="scene-mode-control">
      <button type="button" :class="{ active: sceneMode === 'building' }" @click="setSceneMode('building')">整栋</button>
      <button type="button" :class="{ active: sceneMode === 'cutaway' }" @click="setSceneMode('cutaway')">剖视</button>
      <button type="button" title="恢复默认视角" @click="resetScene">重置</button>
    </div>

    <div v-if="hoveredRack" class="digital-twin-hover-card">
      <strong>{{ hoveredRack.name }}</strong>
      <span>{{ hoveredRack.code }} · {{ hoveredRack.room_name || '未关联机房' }}</span>
      <span>设备 {{ hoveredRack.device_count || 0 }} · DTU {{ hoveredRack.dtu_online || 0 }}/{{ hoveredRack.dtu_total || 0 }}</span>
      <small>双击进入机柜工作台</small>
    </div>
    <div v-else-if="hoveredFloor" class="digital-twin-hover-card">
      <strong>{{ floorLabel(hoveredFloor) }}</strong>
      <span>房间 {{ hoveredFloor.room_count }} · 机柜 {{ hoveredFloor.rack_count }}</span>
      <span>设备 {{ hoveredFloor.device_count }} · 告警 {{ hoveredFloor.alert_count }}</span>
    </div>
  </div>
</template>

<style scoped>
.digital-twin-shell,
.digital-twin-host {
  position: relative;
  width: 100%;
  height: 100%;
  min-height: 520px;
}

.digital-twin-host {
  overflow: hidden;
}

:deep(.digital-twin-canvas),
:deep(.digital-twin-label-layer) {
  display: block;
  width: 100%;
  height: 100%;
}

:global(.twin-floor-label) {
  display: flex;
  flex-direction: column;
  min-width: 88px;
  padding: 5px 8px;
  border-left: 2px solid #22d3ee;
  background: linear-gradient(90deg, rgba(3, 24, 50, 0.9), rgba(3, 24, 50, 0.2));
  color: #e0f2fe;
  opacity: 0.92;
  pointer-events: none;
}

:global(.twin-floor-label strong) {
  color: #67e8f9;
  font-size: 11px;
}

:global(.twin-floor-label span) {
  margin-top: 2px;
  color: #8ba8c3;
  font-size: 8px;
}

.floor-navigator {
  position: absolute;
  z-index: 5;
  top: 66px;
  left: 16px;
  display: flex;
  flex-direction: column;
  width: 78px;
  max-height: calc(100% - 142px);
  padding: 8px 6px;
  overflow-y: auto;
  border-left: 1px solid rgba(43, 220, 255, 0.56);
  background: linear-gradient(90deg, rgba(2, 20, 42, 0.88), rgba(2, 20, 42, 0.28));
}

.floor-nav-title {
  padding: 0 6px 7px;
  color: #578ba7;
  font-size: 9px;
  letter-spacing: 2px;
}

.floor-navigator button {
  display: grid;
  grid-template-columns: 7px 1fr auto;
  align-items: center;
  gap: 6px;
  min-height: 31px;
  padding: 5px 6px;
  border: 0;
  border-left: 2px solid transparent;
  color: #87a9bd;
  background: transparent;
  cursor: pointer;
  text-align: left;
}

.floor-navigator button:hover,
.floor-navigator button.active {
  border-left-color: #35ddff;
  color: #effcff;
  background: linear-gradient(90deg, rgba(25, 132, 210, 0.35), transparent);
}

.floor-navigator i {
  width: 6px;
  height: 6px;
  border-radius: 50%;
}

.floor-navigator i.normal { background: #2de4ff; box-shadow: 0 0 6px #2de4ff; }
.floor-navigator i.offline { background: #fbbf24; box-shadow: 0 0 6px #fbbf24; }
.floor-navigator i.alert { background: #fb7185; box-shadow: 0 0 6px #fb7185; }
.floor-navigator strong { overflow: hidden; font-size: 11px; text-overflow: ellipsis; white-space: nowrap; }
.floor-navigator small { color: #517b94; font-size: 9px; }

.scene-mode-control {
  position: absolute;
  z-index: 6;
  top: 16px;
  right: 16px;
  display: flex;
  border: 1px solid rgba(54, 191, 245, 0.32);
  background: rgba(3, 22, 45, 0.82);
}

.scene-mode-control button {
  min-width: 48px;
  height: 28px;
  padding: 0 10px;
  border: 0;
  border-right: 1px solid rgba(54, 191, 245, 0.2);
  color: #79a9be;
  background: transparent;
  cursor: pointer;
  font-size: 11px;
}

.scene-mode-control button:last-child { border-right: 0; }
.scene-mode-control button:hover { color: #e6fbff; }
.scene-mode-control button.active { color: #fff; background: rgba(28, 144, 226, 0.42); box-shadow: inset 0 -2px #2bdcff; }

.digital-twin-hover-card {
  position: absolute;
  z-index: 6;
  top: 54px;
  right: 16px;
  display: flex;
  flex-direction: column;
  min-width: 184px;
  padding: 10px 12px;
  border: 1px solid rgba(34, 211, 238, 0.42);
  border-radius: 3px;
  background: rgba(2, 15, 34, 0.9);
  box-shadow: 0 0 24px rgba(14, 165, 233, 0.16);
  pointer-events: none;
}

.digital-twin-hover-card strong { color: #f8fafc; }
.digital-twin-hover-card span { margin-top: 4px; color: #9fb5cb; font-size: 11px; }
.digital-twin-hover-card small { margin-top: 7px; color: #22d3ee; }

.digital-twin-empty,
.digital-twin-fallback {
  display: grid;
  min-height: 520px;
  place-content: center;
  color: #7088a4;
  text-align: center;
}

.digital-twin-fallback {
  gap: 8px;
}

.fallback-floor {
  display: flex;
  justify-content: space-between;
  gap: 18px;
  min-width: 300px;
  padding: 10px 14px;
  border: 1px solid rgba(56, 189, 248, 0.22);
  color: #9fb5cb;
  background: rgba(4, 34, 65, 0.55);
  cursor: pointer;
}

.fallback-floor b { color: #67e8f9; }

@media (max-width: 1280px) {
  .digital-twin-shell,
  .digital-twin-host,
  .digital-twin-empty,
  .digital-twin-fallback {
    min-height: 460px;
  }
}

@media (max-width: 620px) {
  .floor-navigator {
    top: 54px;
    left: 9px;
    width: 67px;
  }

  .scene-mode-control {
    top: 10px;
    right: 9px;
  }

  .scene-mode-control button {
    min-width: 43px;
    padding: 0 7px;
  }

  .digital-twin-hover-card {
    display: none;
  }
}
</style>
