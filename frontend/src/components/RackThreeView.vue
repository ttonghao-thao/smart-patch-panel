<script setup lang="ts">
import * as THREE from 'three';
import { OrbitControls } from 'three/examples/jsm/controls/OrbitControls.js';
import { nextTick, onMounted, onUnmounted, ref, watch } from 'vue';
import type {
  PortLinkState,
  RackDevice,
  RackPort,
  RackVisualizationSnapshot
} from '../types/rackVisualization';

const props = defineProps<{
  snapshot: RackVisualizationSnapshot;
  selectedPortId?: number;
  showCables?: boolean;
}>();

const emit = defineEmits<{
  portClick: [port: RackPort];
  deviceClick: [device: RackDevice];
}>();

const host = ref<HTMLElement>();
let renderer: THREE.WebGLRenderer | undefined;
let scene: THREE.Scene | undefined;
let camera: THREE.PerspectiveCamera | undefined;
let controls: OrbitControls | undefined;
let frame = 0;
let resizeObserver: ResizeObserver | undefined;
let clickable: THREE.Object3D[] = [];

function stateColor(state: PortLinkState | undefined) {
  return {
    IDLE: 0x94a3b8,
    CORRECT: 0x22c55e,
    ERROR: 0xef4444,
    UNKNOWN: 0xeab308
  }[state || 'IDLE'];
}

function render() {
  const element = host.value;
  if (!element) {
    return;
  }
  dispose();
  scene = new THREE.Scene();
  scene.background = new THREE.Color(0xf4f7fb);
  camera = new THREE.PerspectiveCamera(42, element.clientWidth / element.clientHeight, 0.1, 100);
  camera.position.set(6.8, 4.6, 8.4);
  renderer = new THREE.WebGLRenderer({ antialias: true });
  renderer.setPixelRatio(Math.min(window.devicePixelRatio, 2));
  renderer.setSize(element.clientWidth, element.clientHeight);
  element.replaceChildren(renderer.domElement);
  controls = new OrbitControls(camera, renderer.domElement);
  controls.enableDamping = true;
  controls.target.set(0, 0, 0);

  scene.add(new THREE.HemisphereLight(0xffffff, 0x64748b, 2.4));
  const light = new THREE.DirectionalLight(0xffffff, 1.8);
  light.position.set(4, 7, 6);
  scene.add(light);

  const rackWidth = 4.6;
  const rackHeight = 7.4;
  const rackDepth = 2.4;
  const frameMaterial = new THREE.MeshStandardMaterial({ color: 0x253247, metalness: 0.65, roughness: 0.35 });
  const railWidth = 0.12;
  [
    [-rackWidth / 2, 0], [rackWidth / 2, 0]
  ].forEach(([x]) => {
    const rail = new THREE.Mesh(new THREE.BoxGeometry(railWidth, rackHeight, railWidth), frameMaterial);
    rail.position.set(x, 0, rackDepth / 2);
    scene?.add(rail);
  });
  [-rackHeight / 2, rackHeight / 2].forEach((y) => {
    const beam = new THREE.Mesh(new THREE.BoxGeometry(rackWidth, railWidth, rackDepth), frameMaterial);
    beam.position.set(0, y, 0);
    scene?.add(beam);
  });

  const portPositions = new Map<number, THREE.Vector3>();
  props.snapshot.deviceDetails.forEach((detail) => {
    const device = detail.device;
    const deviceHeight = rackHeight * Math.max(1, device.uHeight) / props.snapshot.rack.capacityU;
    const y = -rackHeight / 2 + rackHeight * (device.startU - 1 + device.uHeight / 2) / props.snapshot.rack.capacityU;
    const depth = Math.min(rackDepth * 0.9, rackDepth * Number(device.depthMm || props.snapshot.rack.depthMm || 900) / Number(props.snapshot.rack.depthMm || 1000));
    const material = new THREE.MeshStandardMaterial({
      color: device.status === 'OFFLINE' ? 0x64748b : device.status === 'ABNORMAL' ? 0xdc2626 : 0x26364d,
      metalness: 0.35,
      roughness: 0.58
    });
    const mesh = new THREE.Mesh(new THREE.BoxGeometry(rackWidth - 0.3, Math.max(0.08, deviceHeight - 0.03), depth), material);
    mesh.position.set(0, y, (rackDepth - depth) / 2);
    mesh.userData = { kind: 'device', device };
    clickable.push(mesh);
    scene?.add(mesh);

    detail.ports.forEach((port, index) => {
      const xPercent = Number(port.x_percent ?? (((index % 24) + 1) * 100 / Math.min(Math.max(detail.ports.length, 1), 24)));
      const yPercent = Number(port.y_percent ?? (detail.ports.length > 24 && index >= 24 ? 68 : 35));
      const indicatorXPercent = port.indicator_x_percent == null ? undefined : Number(port.indicator_x_percent);
      const indicatorYPercent = port.indicator_y_percent == null ? undefined : Number(port.indicator_y_percent);
      const portWidth = Math.max(0.045, (rackWidth - 0.4) * Number(port.width_percent ?? 2.4) / 100);
      const portHeight = Math.max(0.035, deviceHeight * Number(port.height_percent ?? 18) / 100);
      const portMesh = new THREE.Mesh(
        new THREE.BoxGeometry(portWidth, portHeight, 0.035),
        new THREE.MeshStandardMaterial({
          color: stateColor(port.link_state),
          emissive: props.selectedPortId === port.id ? 0x665500 : 0x000000
        })
      );
      portMesh.position.set(
        -rackWidth / 2 + 0.2 + (rackWidth - 0.4) * xPercent / 100,
        y + deviceHeight * (0.5 - yPercent / 100),
        rackDepth / 2 + 0.03
      );
      portMesh.userData = { kind: 'port', port };
      portPositions.set(port.id, portMesh.position.clone());
      clickable.push(portMesh);
      scene?.add(portMesh);
      if (indicatorXPercent !== undefined && indicatorYPercent !== undefined) {
        const indicatorMesh = new THREE.Mesh(
          new THREE.SphereGeometry(Math.max(0.035, (rackWidth - 0.4) * Number(port.indicator_size_percent ?? 1.35) / 180), 12, 8),
          new THREE.MeshStandardMaterial({
            color: stateColor(port.link_state),
            emissive: stateColor(port.link_state),
            emissiveIntensity: port.link_state === 'ERROR' ? 0.45 : 0.25
          })
        );
        indicatorMesh.position.set(
          -rackWidth / 2 + 0.2 + (rackWidth - 0.4) * indicatorXPercent / 100,
          y + deviceHeight * (0.5 - indicatorYPercent / 100),
          rackDepth / 2 + 0.065
        );
        indicatorMesh.userData = { kind: 'port', port };
        clickable.push(indicatorMesh);
        scene?.add(indicatorMesh);
      }
    });
  });

  if (props.showCables) {
    props.snapshot.actualLinks.forEach((link) => {
      const from = portPositions.get(Number(link.port_a_id));
      const to = portPositions.get(Number(link.port_b_id));
      if (!from || !to) {
        return;
      }
      const error = props.snapshot.portStatuses.some((status) =>
        (status.portId === link.port_a_id || status.portId === link.port_b_id) && status.state === 'ERROR'
      );
      addCable(from, to, error ? 0xef4444 : 0x22c55e, false);
    });
    props.snapshot.plannedLinks.forEach((link) => {
      const from = portPositions.get(Number(link.port_a_id));
      const to = portPositions.get(Number(link.port_b_id));
      if (from && to) {
        addCable(from, to, 0x3b82f6, true);
      }
    });
  }

  const raycaster = new THREE.Raycaster();
  const pointer = new THREE.Vector2();
  renderer.domElement.onclick = (event) => {
    const rect = renderer!.domElement.getBoundingClientRect();
    pointer.x = ((event.clientX - rect.left) / rect.width) * 2 - 1;
    pointer.y = -((event.clientY - rect.top) / rect.height) * 2 + 1;
    raycaster.setFromCamera(pointer, camera!);
    const hit = raycaster.intersectObjects(clickable, false)[0]?.object;
    if (hit?.userData.kind === 'port') {
      emit('portClick', hit.userData.port as RackPort);
    } else if (hit?.userData.kind === 'device') {
      emit('deviceClick', hit.userData.device as RackDevice);
    }
  };
  animate();
}

function addCable(from: THREE.Vector3, to: THREE.Vector3, color: number, planned: boolean) {
  const forward = Math.max(from.z, to.z) + (planned ? 0.35 : 0.65);
  const curve = new THREE.CubicBezierCurve3(
    from,
    new THREE.Vector3(from.x, from.y, forward),
    new THREE.Vector3(to.x, to.y, forward),
    to
  );
  const tube = new THREE.Mesh(
    new THREE.TubeGeometry(curve, 28, planned ? 0.012 : 0.022, 6, false),
    new THREE.MeshStandardMaterial({ color, transparent: planned, opacity: planned ? 0.55 : 0.92 })
  );
  scene?.add(tube);
}

function animate() {
  frame = requestAnimationFrame(animate);
  controls?.update();
  renderer?.render(scene!, camera!);
}

function resize() {
  if (!host.value || !renderer || !camera) {
    return;
  }
  camera.aspect = host.value.clientWidth / host.value.clientHeight;
  camera.updateProjectionMatrix();
  renderer.setSize(host.value.clientWidth, host.value.clientHeight);
}

function resetCamera() {
  if (!camera || !controls) {
    return;
  }
  camera.position.set(6.8, 4.6, 8.4);
  controls.target.set(0, 0, 0);
  controls.update();
}

function dispose() {
  cancelAnimationFrame(frame);
  frame = 0;
  scene?.traverse((object) => {
    if (object instanceof THREE.Mesh) {
      object.geometry.dispose();
      const materials = Array.isArray(object.material) ? object.material : [object.material];
      materials.forEach((material) => material.dispose());
    }
  });
  controls?.dispose();
  renderer?.dispose();
  renderer?.domElement.remove();
  clickable = [];
  controls = undefined;
  renderer = undefined;
  scene = undefined;
  camera = undefined;
}

watch(
  () => [props.snapshot, props.selectedPortId, props.showCables],
  () => nextTick(render),
  { deep: true }
);

onMounted(() => {
  render();
  resizeObserver = new ResizeObserver(resize);
  if (host.value) {
    resizeObserver.observe(host.value);
  }
});

onUnmounted(() => {
  resizeObserver?.disconnect();
  dispose();
});

defineExpose({ resetCamera });
</script>

<template>
  <div ref="host" class="rack-three-view" aria-label="机柜 3D 视图"></div>
</template>
