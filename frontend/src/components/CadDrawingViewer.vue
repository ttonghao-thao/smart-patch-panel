<script setup lang="ts">
import ImageLayer from 'ol/layer/Image';
import OlMap from 'ol/Map';
import Projection from 'ol/proj/Projection';
import Static from 'ol/source/ImageStatic';
import View from 'ol/View';
import Feature from 'ol/Feature';
import Point from 'ol/geom/Point';
import VectorLayer from 'ol/layer/Vector';
import VectorSource from 'ol/source/Vector';
import { Circle as CircleStyle, Fill, Stroke, Style, Text } from 'ol/style';
import { nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue';

const props = defineProps<{ url?: string; markers?: { key: string; x: number; y: number; label: string; confirmed: boolean }[]; selectedKey?: string }>();
const emit = defineEmits<{ select: [key: string]; pick: [x: number, y: number] }>();
let generation = 0;
const vectors = new VectorSource();
function drawMarkers() {
  vectors.clear();
  for (const marker of props.markers || []) {
    const feature = new Feature(new Point([marker.x / 100 * extent[2]!, (100 - marker.y) / 100 * extent[3]!]));
    feature.setId(marker.key);
    feature.setStyle(new Style({ image: new CircleStyle({ radius: marker.key === props.selectedKey ? 9 : 5, fill: new Fill({ color: marker.confirmed ? '#16804a' : '#df6b16' }), stroke: new Stroke({ color: '#fff', width: 2 }) }), text: marker.key === props.selectedKey ? new Text({ text: marker.label, offsetY: -18, fill: new Fill({ color: '#111' }), stroke: new Stroke({ color: '#fff', width: 3 }) }) : undefined }));
    vectors.addFeature(feature);
  }
}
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
  const revision = ++generation;
  const url = props.url;
  const dimensions = await imageExtent(url);
  if (!target.value || revision !== generation) return;
  extent = dimensions;
  const projection = new Projection({ code: `CAD_STATIC_${Date.now()}`, units: 'pixels', extent });
  source = new Static({ url, projection, imageExtent: extent });
  map = new OlMap({
    target: target.value,
    layers: [new ImageLayer({ source }), new VectorLayer({ source: vectors })],
    view: new View({ projection, center: [(extent[2] || 100) / 2, (extent[3] || 100) / 2], zoom: 2, minZoom: 1, maxZoom: 8 })
  });
  map.getView().fit(extent, { padding: [20, 20, 20, 20] });
  map.on('singleclick', (event) => {
    const feature = map?.forEachFeatureAtPixel(event.pixel, (item) => item);
    if (feature) emit('select', String(feature.getId()));
    else {
      const x = event.coordinate[0]! / extent[2]! * 100;
      const y = 100 - event.coordinate[1]! / extent[3]! * 100;
      if (x >= 0 && x <= 100 && y >= 0 && y <= 100) emit('pick', x, y);
    }
  });
  drawMarkers();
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
  generation++;
  map?.setTarget(undefined);
  map = undefined;
  if (!url) return;
  await nextTick();
  buildMap();
});

onMounted(() => void buildMap());
watch(() => [props.markers, props.selectedKey], drawMarkers, { deep: true });
watch(() => props.selectedKey, (key) => {
  const marker = props.markers?.find((item) => item.key === key);
  if (marker) map?.getView().animate({ center: [marker.x / 100 * extent[2]!, (100 - marker.y) / 100 * extent[3]!], duration: 180 });
});
onBeforeUnmount(() => { generation++; map?.setTarget(undefined); });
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
