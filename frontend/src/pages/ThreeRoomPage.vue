<script setup lang="ts">
import { Refresh } from '@element-plus/icons-vue';
import * as THREE from 'three';
import { nextTick, onMounted, onUnmounted, ref } from 'vue';
import { useRouter } from 'vue-router';
import http, { listResource } from '../api/http';
import CrudPage from '../components/CrudPage.vue';
import { resourceConfigs } from './resourceConfigs';

interface Room {
  id: number;
  code: string;
  name: string;
}

interface SceneRack {
  id: number;
  code: string;
  name: string;
  status?: string;
  visual_status?: string;
  x: number;
  y: number;
  z: number;
  width: number;
  depth: number;
  height: number;
  alert_count: number;
  device_count: number;
}

const router = useRouter();
const rooms = ref<Room[]>([]);
const selectedRoomId = ref<number>();
const selectedRack = ref<SceneRack>();
const loading = ref(false);
const canvasHost = ref<HTMLElement>();
let renderer: THREE.WebGLRenderer | undefined;
let scene: THREE.Scene | undefined;
let camera: THREE.PerspectiveCamera | undefined;
let animationId = 0;
let rackMeshes: THREE.Mesh[] = [];

async function loadRooms() {
  const data = await listResource<Room>('/rooms', 1, 100);
  rooms.value = data.records;
  if (!selectedRoomId.value && rooms.value.length) {
    selectedRoomId.value = rooms.value[0].id;
  }
}

async function loadScene() {
  if (!selectedRoomId.value) {
    return;
  }
  loading.value = true;
  try {
    const { data } = await http.get(`/rooms/${selectedRoomId.value}/three-scene`);
    await nextTick();
    renderScene(data.racks || []);
  } finally {
    loading.value = false;
  }
}

function renderScene(racks: SceneRack[]) {
  const host = canvasHost.value;
  if (!host) {
    return;
  }
  disposeScene();
  scene = new THREE.Scene();
  scene.background = new THREE.Color(0xf4f7fb);
  camera = new THREE.PerspectiveCamera(50, host.clientWidth / host.clientHeight, 0.1, 100);
  camera.position.set(6, 5, 9);
  camera.lookAt(0, 1, 0);
  renderer = new THREE.WebGLRenderer({ antialias: true });
  renderer.setPixelRatio(window.devicePixelRatio);
  renderer.setSize(host.clientWidth, host.clientHeight);
  while (host.firstChild) {
    host.removeChild(host.firstChild);
  }
  host.appendChild(renderer.domElement);

  const floor = new THREE.Mesh(new THREE.PlaneGeometry(14, 10), new THREE.MeshStandardMaterial({ color: 0xe8eef7 }));
  floor.rotation.x = -Math.PI / 2;
  scene.add(floor);
  scene.add(new THREE.HemisphereLight(0xffffff, 0x7a8798, 2.1));
  const directional = new THREE.DirectionalLight(0xffffff, 1.4);
  directional.position.set(3, 6, 4);
  scene.add(directional);

  rackMeshes = racks.map((rack, index) => {
    const hasAlert = Number(rack.alert_count || 0) > 0;
    const material = new THREE.MeshStandardMaterial({
      color: hasAlert ? 0xdc2626 : rack.visual_status === 'DISABLED' ? 0x6b7280 : 0x2f6fed,
      metalness: 0.25,
      roughness: 0.55
    });
    const mesh = new THREE.Mesh(new THREE.BoxGeometry(Number(rack.width || 0.8), Number(rack.height || 2.1), Number(rack.depth || 1.1)), material);
    mesh.position.set(Number(rack.x ?? index * 1.4), Number(rack.height || 2.1) / 2, Number(rack.z ?? 0));
    mesh.userData = { rack, hasAlert };
    scene?.add(mesh);
    return mesh;
  });

  const raycaster = new THREE.Raycaster();
  const pointer = new THREE.Vector2();
  renderer.domElement.onclick = (event: MouseEvent) => {
    const rect = renderer!.domElement.getBoundingClientRect();
    pointer.x = ((event.clientX - rect.left) / rect.width) * 2 - 1;
    pointer.y = -((event.clientY - rect.top) / rect.height) * 2 + 1;
    raycaster.setFromCamera(pointer, camera!);
    const hit = raycaster.intersectObjects(rackMeshes)[0];
    selectedRack.value = hit?.object.userData.rack;
  };
  renderer.domElement.ondblclick = () => {
    if (selectedRack.value) {
      router.push({ path: '/racks', query: { rackId: selectedRack.value.id } });
    }
  };
  animate();
}

function animate() {
  animationId = requestAnimationFrame(animate);
  const now = Date.now();
  rackMeshes.forEach((mesh) => {
    if (mesh.userData.hasAlert) {
      const material = mesh.material as THREE.MeshStandardMaterial;
      material.emissive = new THREE.Color(now % 800 < 400 ? 0x7f1d1d : 0x000000);
    }
  });
  renderer?.render(scene!, camera!);
}

function handleResize() {
  const host = canvasHost.value;
  if (!host || !renderer || !camera) {
    return;
  }
  camera.aspect = host.clientWidth / host.clientHeight;
  camera.updateProjectionMatrix();
  renderer.setSize(host.clientWidth, host.clientHeight);
}

function disposeScene() {
  cancelAnimationFrame(animationId);
  animationId = 0;
  scene?.traverse((object: THREE.Object3D) => {
    if (object instanceof THREE.Mesh) {
      object.geometry.dispose();
      const materials = Array.isArray(object.material) ? object.material : [object.material];
      materials.forEach((material: THREE.Material) => material.dispose());
    }
  });
  rackMeshes = [];
  renderer?.domElement.remove();
  renderer?.dispose();
  renderer = undefined;
  scene = undefined;
  camera = undefined;
}

onMounted(async () => {
  await loadRooms();
  await loadScene();
  window.addEventListener('resize', handleResize);
});

onUnmounted(() => {
  window.removeEventListener('resize', handleResize);
  disposeScene();
});
</script>

<template>
  <section class="three-room-page" v-loading="loading">
    <div class="page-toolbar three-toolbar">
      <div>
        <h2>3D 机房</h2>
        <p>房间内机柜三维展示、状态变色、告警闪烁和双击进入 2D 机柜</p>
      </div>
      <div class="toolbar-actions">
        <el-select v-model="selectedRoomId" class="map-select" @change="loadScene">
          <el-option v-for="room in rooms" :key="room.id" :label="`${room.code} · ${room.name}`" :value="room.id" />
        </el-select>
        <el-button :icon="Refresh" @click="loadScene">刷新</el-button>
      </div>
    </div>
    <div ref="canvasHost" class="three-canvas"></div>
    <aside v-if="selectedRack" class="three-detail">
      <h3>{{ selectedRack.name }}</h3>
      <p>{{ selectedRack.code }} · {{ selectedRack.device_count }} 台设备 · {{ selectedRack.alert_count }} 条告警</p>
    </aside>
  </section>

  <CrudPage :config="resourceConfigs.roomLayouts" />
  <CrudPage :config="resourceConfigs.rackLayouts" />
</template>
