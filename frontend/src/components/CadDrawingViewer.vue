<script setup lang="ts">
import ImageLayer from 'ol/layer/Image';
import OlMap from 'ol/Map';
import Projection from 'ol/proj/Projection';
import Static from 'ol/source/ImageStatic';
import View from 'ol/View';
import { nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue';

const props = defineProps<{ url?: string }>();
const target = ref<HTMLElement>();
let map: OlMap | undefined;
let source: Static | undefined;
let extent = [0, 0, 100, 100];

async function imageExtent(url: string) {
  return new Promise<number[]>((resolve) => {
    const image = new window.Image();
    image.onload = () => resolve([0, 0, Math.max(image.naturalWidth, 1), Math.max(image.naturalHeight, 1)]);
    image.onerror = () => resolve([0, 0, 100, 100]);
    image.src = url;
  });
}

async function buildMap() {
  if (!target.value || !props.url) return;
  extent = await imageExtent(props.url);
  if (!target.value) return;
  const projection = new Projection({ code: `CAD_STATIC_${Date.now()}`, units: 'pixels', extent });
  source = new Static({ url: props.url, projection, imageExtent: extent });
  map = new OlMap({
    target: target.value,
    layers: [new ImageLayer({ source })],
    view: new View({ projection, center: [(extent[2] || 100) / 2, (extent[3] || 100) / 2], zoom: 2, minZoom: 1, maxZoom: 8 })
  });
  map.getView().fit(extent, { padding: [20, 20, 20, 20] });
}

function reset() {
  map?.getView().fit(extent, { padding: [20, 20, 20, 20], duration: 180 });
}

function zoom(delta: number) {
  const view = map?.getView();
  if (!view) return;
  view.animate({ zoom: (view.getZoom() || 2) + delta, duration: 120 });
}

watch(() => props.url, async (url) => {
  if (!url) return;
  map?.setTarget(undefined);
  map = undefined;
  await nextTick();
  buildMap();
});

onMounted(() => void buildMap());
onBeforeUnmount(() => map?.setTarget(undefined));
</script>

<template>
  <div class="cad-viewer">
    <div ref="target" class="cad-viewer__canvas" />
    <div class="cad-viewer__tools">
      <el-button size="small" aria-label="放大CAD图" @click="zoom(1)">＋</el-button>
      <el-button size="small" aria-label="缩小CAD图" @click="zoom(-1)">－</el-button>
      <el-button size="small" @click="reset">适应窗口</el-button>
    </div>
  </div>
</template>

<style scoped>
.cad-viewer { position: relative; min-height: 430px; overflow: hidden; border: 1px solid var(--el-border-color); border-radius: 6px; background: #f4f7fb; }
.cad-viewer__canvas { width: 100%; height: 430px; }
.cad-viewer__tools { position: absolute; z-index: 2; top: 12px; right: 12px; display: flex; gap: 8px; }
.cad-viewer__tools :deep(.el-button + .el-button) { margin-left: 0; }
</style>
