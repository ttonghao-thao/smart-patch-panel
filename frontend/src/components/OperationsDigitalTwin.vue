<script setup lang="ts">
import * as THREE from 'three';
import { OrbitControls } from 'three/examples/jsm/controls/OrbitControls.js';
import { CSS2DObject, CSS2DRenderer } from 'three/examples/jsm/renderers/CSS2DRenderer.js';
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue';
import type { DigitalTwinFloor, DigitalTwinRack, DigitalTwinSceneData } from '../types/operationsScreen';
import { rackScenePositions, sceneSignature } from '../utils/digitalTwin';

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
let floorMeshes: THREE.Mesh[] = [];
let alertMeshes: THREE.Mesh[] = [];
let flowMaterials: THREE.LineBasicMaterial[] = [];
let pedestalRings: THREE.Mesh[] = [];
let hoveredObject: THREE.Object3D | undefined;

watch(signature, async () => {
  if (!mounted) return;
  await nextTick();
  renderDigitalTwin();
});

watch(() => props.selectedFloorId, updateHighlights);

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
    camera = new THREE.PerspectiveCamera(38, Math.max(host.clientWidth, 1) / Math.max(host.clientHeight, 1), 0.1, 120);
    const floorCount = Math.max(props.data.floors.length, 1);
    camera.position.set(10.5, Math.max(7, floorCount * 1.25 + 3), 13.5);
    camera.lookAt(0, Math.max(0, (floorCount - 1) * 0.38), 0);

    renderer = new THREE.WebGLRenderer({ antialias: true, alpha: true, powerPreference: 'high-performance' });
    renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 1.5));
    renderer.setSize(Math.max(host.clientWidth, 1), Math.max(host.clientHeight, 1));
    renderer.outputColorSpace = THREE.SRGBColorSpace;
    renderer.toneMapping = THREE.ACESFilmicToneMapping;
    renderer.toneMappingExposure = 1.15;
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
    controls.minDistance = 9;
    controls.maxDistance = 26;
    controls.minPolarAngle = Math.PI * 0.19;
    controls.maxPolarAngle = Math.PI * 0.49;
    controls.autoRotate = true;
    controls.autoRotateSpeed = 0.28;
    controls.target.set(0, Math.max(0, (floorCount - 1) * 0.38), 0);

    addLighting();
    addBackdrop();
    addPedestal(floorCount);
    addBuilding(props.data.floors);
    bindPointerEvents();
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
  scene.add(new THREE.HemisphereLight(0x9adfff, 0x020617, 2.25));
  const key = new THREE.DirectionalLight(0x7dd3fc, 2.4);
  key.position.set(7, 13, 9);
  scene.add(key);
  const rim = new THREE.PointLight(0x2563eb, 34, 28, 2);
  rim.position.set(-6, 7, -4);
  scene.add(rim);
  const warm = new THREE.PointLight(0xf59e0b, 8, 12, 2);
  warm.position.set(3, 2, 5);
  scene.add(warm);
}

function addBackdrop() {
  if (!scene) return;
  const grid = new THREE.GridHelper(32, 32, 0x0ea5e9, 0x12325a);
  const materials = Array.isArray(grid.material) ? grid.material : [grid.material];
  materials.forEach((material) => {
    material.transparent = true;
    material.opacity = 0.2;
  });
  grid.position.y = -2.25;
  scene.add(grid);

  const points = new Float32Array(180 * 3);
  for (let i = 0; i < 180; i += 1) {
    points[i * 3] = (Math.random() - 0.5) * 26;
    points[i * 3 + 1] = Math.random() * 14 - 1;
    points[i * 3 + 2] = (Math.random() - 0.5) * 20;
  }
  const geometry = new THREE.BufferGeometry();
  geometry.setAttribute('position', new THREE.BufferAttribute(points, 3));
  scene.add(new THREE.Points(geometry, new THREE.PointsMaterial({ color: 0x38bdf8, size: 0.035, transparent: true, opacity: 0.55 })));
}

function addPedestal(floorCount: number) {
  if (!scene) return;
  const currentScene = scene;
  const bottom = -((floorCount - 1) * 1.5) / 2 - 1.35;
  [3.25, 3.75, 4.45].forEach((radius, index) => {
    const material = new THREE.MeshBasicMaterial({
      color: index === 1 ? 0x22d3ee : 0x2563eb,
      transparent: true,
      opacity: 0.52 - index * 0.08,
      blending: THREE.AdditiveBlending
    });
    const ring = new THREE.Mesh(new THREE.TorusGeometry(radius, 0.035 + index * 0.012, 8, 120), material);
    ring.rotation.x = Math.PI / 2;
    ring.position.y = bottom;
    currentScene.add(ring);
    pedestalRings.push(ring);
  });
  const disc = new THREE.Mesh(
    new THREE.CylinderGeometry(3.15, 3.55, 0.08, 80, 1, true),
    new THREE.MeshBasicMaterial({ color: 0x0284c7, transparent: true, opacity: 0.18, side: THREE.DoubleSide })
  );
  disc.position.y = bottom;
  currentScene.add(disc);
}

function addBuilding(floors: DigitalTwinFloor[]) {
  if (!scene) return;
  const resolvedFloors = floors.length ? floors : [];
  const floorGap = 1.5;
  const totalHeight = Math.max(1.25, (Math.max(resolvedFloors.length, 1) - 1) * floorGap + 1.25);

  resolvedFloors.forEach((floor, index) => {
    const y = ((resolvedFloors.length - 1) / 2 - index) * floorGap;
    const floorMaterial = new THREE.MeshStandardMaterial({
      color: Number(floor.alert_count || 0) > 0 ? 0x164e63 : 0x075985,
      emissive: 0x0369a1,
      emissiveIntensity: 0.28,
      metalness: 0.35,
      roughness: 0.42,
      transparent: true,
      opacity: 0.58
    });
    const slab = new THREE.Mesh(new THREE.BoxGeometry(7.8, 0.16, 4.25), floorMaterial);
    slab.position.y = y;
    slab.userData = { kind: 'floor', floor, baseOpacity: 0.58 };
    scene!.add(slab);
    floorMeshes.push(slab);
    interactiveObjects.push(slab);

    const edge = new THREE.LineSegments(
      new THREE.EdgesGeometry(new THREE.BoxGeometry(7.8, 1.18, 4.25)),
      new THREE.LineBasicMaterial({ color: Number(floor.alert_count || 0) > 0 ? 0xf59e0b : 0x38bdf8, transparent: true, opacity: 0.65 })
    );
    edge.position.y = y + 0.55;
    scene!.add(edge);

    addFloorWalls(y);
    addFloorLabel(floor, y);
    addRacks(floor, y);
  });

  const buildingFrame = new THREE.LineSegments(
    new THREE.EdgesGeometry(new THREE.BoxGeometry(8.25, totalHeight, 4.7)),
    new THREE.LineBasicMaterial({ color: 0x60a5fa, transparent: true, opacity: 0.32 })
  );
  buildingFrame.position.y = 0.5;
  scene.add(buildingFrame);

  const spineMaterial = new THREE.LineBasicMaterial({ color: 0x22d3ee, transparent: true, opacity: 0.78 });
  const spine = new THREE.Line(
    new THREE.BufferGeometry().setFromPoints([
      new THREE.Vector3(0, -totalHeight / 2, 0),
      new THREE.Vector3(0, totalHeight / 2 + 1.2, 0)
    ]),
    spineMaterial
  );
  scene.add(spine);
  flowMaterials.push(spineMaterial);
}

function addFloorWalls(y: number) {
  if (!scene) return;
  const material = new THREE.MeshPhysicalMaterial({
    color: 0x0c4a6e,
    transparent: true,
    opacity: 0.105,
    roughness: 0.2,
    metalness: 0.05,
    side: THREE.DoubleSide,
    depthWrite: false
  });
  const walls = [
    { geometry: new THREE.BoxGeometry(7.75, 1.08, 0.025), position: [0, y + 0.56, -2.08] },
    { geometry: new THREE.BoxGeometry(0.025, 1.08, 4.12), position: [-3.86, y + 0.56, 0] },
    { geometry: new THREE.BoxGeometry(0.025, 1.08, 4.12), position: [3.86, y + 0.56, 0] }
  ];
  walls.forEach((wall) => {
    const mesh = new THREE.Mesh(wall.geometry, material.clone());
    mesh.position.set(wall.position[0], wall.position[1], wall.position[2]);
    scene!.add(mesh);
  });
}

function addFloorLabel(floor: DigitalTwinFloor, y: number) {
  if (!scene) return;
  const element = document.createElement('div');
  element.className = 'twin-floor-label';
  element.innerHTML = `<strong>${escapeText(floor.name || `${floor.floor_no}F`)}</strong><span>机柜 ${Number(floor.rack_count || 0)} · 设备 ${Number(floor.device_count || 0)}</span>`;
  const label = new CSS2DObject(element);
  label.position.set(-4.45, y + 0.45, 0);
  scene.add(label);
}

function addRacks(floor: DigitalTwinFloor, y: number) {
  if (!scene) return;
  const positions = rackScenePositions(floor.racks || []);
  floor.racks.forEach((rack, index) => {
    const alert = Number(rack.alert_count || 0) > 0;
    const offline = Number(rack.dtu_total || 0) > Number(rack.dtu_online || 0);
    const color = alert ? 0xf97316 : offline ? 0xf59e0b : 0x22d3ee;
    const material = new THREE.MeshStandardMaterial({
      color,
      emissive: color,
      emissiveIntensity: alert ? 0.75 : 0.32,
      metalness: 0.72,
      roughness: 0.27
    });
    const position = positions[index];
    const mesh = new THREE.Mesh(new THREE.BoxGeometry(0.42, 0.72, 0.5), material);
    mesh.position.set(position.x, y + 0.45, position.z);
    mesh.rotation.y = Number(rack.rotation_y || 0);
    mesh.userData = { kind: 'rack', rack, alert, baseScale: 1 };
    scene!.add(mesh);
    interactiveObjects.push(mesh);
    if (alert) alertMeshes.push(mesh);

    const front = new THREE.LineSegments(
      new THREE.EdgesGeometry(new THREE.BoxGeometry(0.43, 0.73, 0.51)),
      new THREE.LineBasicMaterial({ color: 0xe0f2fe, transparent: true, opacity: 0.7 })
    );
    mesh.add(front);

    const branchMaterial = new THREE.LineBasicMaterial({ color, transparent: true, opacity: 0.48 });
    const branch = new THREE.Line(
      new THREE.BufferGeometry().setFromPoints([
        new THREE.Vector3(0, y + 0.82, 0),
        new THREE.Vector3(position.x, y + 0.82, position.z)
      ]),
      branchMaterial
    );
    scene!.add(branch);
    flowMaterials.push(branchMaterial);
  });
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
  hoveredFloor.value = object?.userData.kind === 'floor' ? object.userData.floor : undefined;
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
  if (object?.userData.kind === 'rack') emit('rackSelect', object.userData.rack);
  if (object?.userData.kind === 'floor') emit('floorSelect', object.userData.floor);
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

function updateHighlights() {
  floorMeshes.forEach((mesh) => {
    const material = mesh.material as THREE.MeshStandardMaterial;
    const floor = mesh.userData.floor as DigitalTwinFloor;
    const active = floor.id === props.selectedFloorId || floor.id === hoveredFloor.value?.id;
    material.opacity = active ? 0.86 : Number(mesh.userData.baseOpacity || 0.58);
    material.emissiveIntensity = active ? 0.75 : 0.28;
  });
}

function animate() {
  animationId = requestAnimationFrame(animate);
  if (document.hidden || !renderer || !scene || !camera) return;
  const elapsed = performance.now() / 1000;
  alertMeshes.forEach((mesh, index) => {
    const pulse = 1 + Math.sin(elapsed * 4.2 + index) * 0.08;
    mesh.scale.setScalar(pulse);
    (mesh.material as THREE.MeshStandardMaterial).emissiveIntensity = 0.7 + Math.sin(elapsed * 5 + index) * 0.25;
  });
  flowMaterials.forEach((material, index) => {
    material.opacity = 0.38 + (Math.sin(elapsed * 2 + index * 0.7) + 1) * 0.18;
  });
  pedestalRings.forEach((ring, index) => {
    ring.rotation.z += (index % 2 === 0 ? 1 : -1) * (0.0009 + index * 0.00035);
  });
  if (controls) {
    controls.autoRotate = !hoveredObject;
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
  floorMeshes = [];
  alertMeshes = [];
  flowMaterials = [];
  pedestalRings = [];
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

function escapeText(value: string) {
  return value.replace(/[&<>'"]/g, (character) => ({
    '&': '&amp;',
    '<': '&lt;',
    '>': '&gt;',
    "'": '&#39;',
    '"': '&quot;'
  })[character] || character);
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
      <div v-for="floor in data.floors" :key="floor.id" class="fallback-floor">
        <b>{{ floor.name || `${floor.floor_no}F` }}</b>
        <span>机柜 {{ floor.rack_count }} · 设备 {{ floor.device_count }}</span>
      </div>
    </div>

    <div v-if="hoveredRack" class="digital-twin-hover-card">
      <strong>{{ hoveredRack.name }}</strong>
      <span>{{ hoveredRack.code }} · {{ hoveredRack.room_name || '未关联机房' }}</span>
      <span>设备 {{ hoveredRack.device_count || 0 }} · DTU {{ hoveredRack.dtu_online || 0 }}/{{ hoveredRack.dtu_total || 0 }}</span>
      <small>双击进入机柜工作台</small>
    </div>
    <div v-else-if="hoveredFloor" class="digital-twin-hover-card">
      <strong>{{ hoveredFloor.name || `${hoveredFloor.floor_no}F` }}</strong>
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
  min-width: 104px;
  padding: 7px 10px;
  border-left: 2px solid #22d3ee;
  background: linear-gradient(90deg, rgba(3, 24, 50, 0.92), rgba(3, 24, 50, 0.34));
  box-shadow: 0 0 18px rgba(34, 211, 238, 0.12);
  color: #e0f2fe;
  pointer-events: none;
}

:global(.twin-floor-label strong) {
  color: #67e8f9;
  font-size: 13px;
}

:global(.twin-floor-label span) {
  margin-top: 2px;
  color: #8ba8c3;
  font-size: 9px;
}

.digital-twin-hover-card {
  position: absolute;
  right: 18px;
  bottom: 18px;
  display: flex;
  flex-direction: column;
  min-width: 190px;
  padding: 12px 14px;
  border: 1px solid rgba(34, 211, 238, 0.48);
  border-radius: 4px;
  background: rgba(2, 15, 34, 0.9);
  box-shadow: 0 0 24px rgba(14, 165, 233, 0.18);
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
</style>
