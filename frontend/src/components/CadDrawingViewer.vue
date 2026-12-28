<script setup lang="ts">
import DrawingScaleBar from './DrawingScaleBar.vue';
import ImageLayer from 'ol/layer/Image';
import OlMap from 'ol/Map';
import Projection from 'ol/proj/Projection';
import Static from 'ol/source/ImageStatic';
import View from 'ol/View';
import Feature from 'ol/Feature';
import Point from 'ol/geom/Point';
import Polygon from 'ol/geom/Polygon';
import LineString from 'ol/geom/LineString';
import DragBox from 'ol/interaction/DragBox';
import Draw from 'ol/interaction/Draw';
import Modify from 'ol/interaction/Modify';
import Translate from 'ol/interaction/Translate';
import type { CadBounds, CadPosition, CadShape } from '../types/cadRecognition';
import VectorLayer from 'ol/layer/Vector';
import VectorSource from 'ol/source/Vector';
import { markerImage } from '../icons/registry'
import { useBasicData } from '../composables/useBasicData'
import { Icon, Circle as CircleStyle, Fill, Stroke, Style, Text } from 'ol/style';
import { nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue';

const catalog = useBasicData('info-point-types')
const props = defineProps<{ url?: string; backgroundOpacity?: number; picking?: boolean; reference?: CadPosition[]; widthMeters?: number; markers?: { key: string; x: number; y: number; label: string; serviceType?: string; confirmed: boolean; highlight?: boolean; textOnly?: boolean }[]; selectedKey?: string; shapes?: CadShape[];
  interaction?: 'box' | 'draw-room' | 'edit-room' | 'move-marker'; interactionKey?: string }>();
const emit = defineEmits<{
  dimensions: [width: number, height: number];
  select: [key: string]; pick: [x: number, y: number]; box: [bounds: CadBounds];
  polygon: [coordinates: CadPosition[][]]; move: [key: string, position: CadPosition]
}>();
let generation = 0;
const vectors = new VectorSource();
const shapes = new VectorSource<Feature<Polygon | LineString>>();
let interaction: DragBox | Draw | Modify | Translate | undefined;

function world(point: CadPosition): CadPosition {
  return [point[0] / 100 * extent[2]!, (100 - point[1]) / 100 * extent[3]!];
}

function fromWorld(point: number[]): CadPosition {
  return [Math.max(0, Math.min(100, point[0]! / extent[2]! * 100)),
    Math.max(0, Math.min(100, 100 - point[1]! / extent[3]! * 100))];
}

function drawShapes() {
  shapes.clear();
  for (const row of props.shapes || []) {
    const geometry = row.geometry.type === 'Polygon'
      ? new Polygon(row.geometry.coordinates.map(ring => ring.map(world)))
      : new LineString(row.geometry.coordinates.map(world));
    const f = new Feature(geometry);
    f.setId(row.key);
    const selected = row.key === props.selectedKey;
    const color = selected ? '#2563eb' : row.kind === 'room' && !row.wiring ? '#1d70c2' : '#087f75';
    f.setStyle(new Style({
      stroke: new Stroke({ color, width: selected || row.kind === 'route' ? 3 : 1.5, lineDash: row.uncertain ? [5, 4] : undefined }),
      fill: row.kind === 'room' ? new Fill({ color: selected ? '#2563eb38' : row.wiring ? '#087f752b' : '#1d70c21c' }) : undefined
    }));
    shapes.addFeature(f);
  }
}

function configureInteraction() {
  if (!map) return;
  if (interaction) map.removeInteraction(interaction);
  if (props.interaction === 'box') {
    const box = new DragBox({ condition: () => true });
    box.on('boxend', () => {
      const extent = box.getGeometry().getExtent();
      const top = fromWorld([extent[0]!, extent[3]!]);
      const bottom = fromWorld([extent[2]!, extent[1]!]);
      if (bottom[0] > top[0] && bottom[1] > top[1]) emit('box', [...top, ...bottom]);
    });
    interaction = box;
  } else if (props.interaction === 'draw-room') {
    const draw = new Draw({ type: 'Polygon' });
    draw.on('drawend', e => {
      emit('polygon', (e.feature.getGeometry() as Polygon).getCoordinates().map(ring => ring.map(fromWorld)));
    });
    interaction = draw;
  } else if (props.interaction === 'edit-room') {
    const modify = new Modify({ source: shapes, filter: feature => feature.getId() === props.interactionKey });
    modify.on('modifyend', e => {
      const polygon = e.features.item(0)?.getGeometry();
      if (polygon instanceof Polygon) emit('polygon', polygon.getCoordinates().map(ring => ring.map(fromWorld)));
    });
    interaction = modify;
  } else if (props.interaction === 'move-marker') {
    const move = new Translate({ filter: (feature) => feature.getId() === props.interactionKey });
    move.on('translateend', e => {
      const feature = e.features.item(0);
      const point = feature?.getGeometry();
      if (point instanceof Point) emit('move', String(feature.getId()), fromWorld(point.getCoordinates()));
    });
    interaction = move;
  } else {
    interaction = undefined;
  }
  if (interaction) map.addInteraction(interaction);
}
function drawMarkers() {
  vectors.clear();
  const reference = props.reference || [];
  if (reference.length === 2) {
    const segment = new Feature(new LineString(reference.map(world)));
    segment.setStyle([new Style({ stroke: new Stroke({ color: '#fff', width: 6 }) }),
      new Style({ stroke: new Stroke({ color: '#075cc8', width: 3 }) })]);
    vectors.addFeature(segment);
  }
  reference.forEach((pos, i) => {
    const point = new Feature(new Point(world(pos)));
    point.setStyle(new Style({ zIndex: 5, image: new CircleStyle({ radius: 6, declutterMode: 'none',
      fill: new Fill({ color: '#075cc8' }), stroke: new Stroke({ color: '#fff', width: 2 }) }),
      text: new Text({ text: i ? '终点' : '起点', offsetY: -17, declutterMode: 'none',
        fill: new Fill({ color: '#fff' }), backgroundFill: new Fill({ color: '#075cc8' }), padding: [2,4,2,4] }) }));
    vectors.addFeature(point);
  });
  for (const marker of props.markers || []) {
    const feature = new Feature(new Point([marker.x / 100 * extent[2]!, (100 - marker.y) / 100 * extent[3]!]));
    feature.setId(marker.key);
    const selected = marker.key === props.selectedKey;
    if (marker.key.startsWith('R') || marker.textOnly) {
      const bounded = props.shapes?.some(shape => shape.key === marker.key);
      const active = selected || marker.highlight;
      feature.setStyle(new Style({ zIndex: active ? 3 : 0, text: new Text({
        text: marker.textOnly ? (marker.confirmed ? '已确认 · ' : '待核 · ') + marker.label : marker.label,
        font: active ? 'bold 13px sans-serif' : '12px sans-serif',
        fill: new Fill({ color: active ? '#164fc6' : '#163d5a' }),
        backgroundFill: new Fill({ color: active ? '#deebff' : '#ffffffeb' }),
        backgroundStroke: new Stroke({ color: active ? '#2563eb' : '#7399b7', lineDash: bounded ? undefined : [3, 3] }),
        padding: [3, 5, 3, 5], declutterMode: active ? 'none' : 'declutter'
      }) }));
      vectors.addFeature(feature);
      continue;
    }
    const image = marker.serviceType?.trim()
      ? new Icon({src:markerImage(catalog.lookup(marker.serviceType),marker.confirmed), declutterMode:'none', scale:selected ? .44 : .32, anchor:[.5,.5]})
      : new CircleStyle({ radius: selected ? 9 : 5, fill: new Fill({ color: marker.confirmed ? '#16804a' : '#df6b16' }), stroke: new Stroke({ color: '#fff', width: 2 }) });
    // Batch proposals wear a ring so the reviewer can spot every candidate a list would change.
    const ring = marker.highlight || selected ? new Style({ image: new CircleStyle({ radius: 15, declutterMode: 'none', fill: undefined, stroke: new Stroke({ color: '#2563eb', width: 3 }) }) }) : undefined;
    const caption = selected || marker.highlight ? new Style({ text: new Text({ text: marker.label, declutterMode: selected ? 'none' : 'declutter', offsetY: -18, fill: new Fill({ color: '#111' }), stroke: new Stroke({ color: '#fff', width: 3 }) }) }) : undefined;
    const styles = [new Style({ image, zIndex: 2 })];
    if (ring) styles.push(ring);
    if (caption) styles.push(caption);
    feature.setStyle(styles);
    vectors.addFeature(feature);
  }
}
const target = ref<HTMLElement>();
let map: OlMap | undefined;
const drawingPixels = ref(0);
const imageError = ref(false);
let source: Static | undefined;
let extent = [0, 0, 100, 100];

async function imageExtent(url: string) {
  return new Promise<number[]>((resolve) => {
    const image = new window.Image();
    image.onload = () => resolve([0, 0, Math.max(image.naturalWidth, 1), Math.max(image.naturalHeight, 1)]);
    image.onerror = () => resolve([]);
    image.src = url;
  });
}

let background: ImageLayer<Static> | undefined;
watch(() => props.backgroundOpacity, opacity => background?.setOpacity(opacity ?? 1));

async function buildMap() {
  if (!target.value || !props.url) return;
  const revision = ++generation;
  const url = props.url;
  const dimensions = await imageExtent(url);
  if (!target.value || revision !== generation) return;
  imageError.value = !dimensions.length;
  if (imageError.value) return;
  extent = dimensions;
  emit('dimensions', extent[2]!, extent[3]!);
  const projection = new Projection({ code: `CAD_STATIC_${Date.now()}`, units: 'pixels', extent });
  source = new Static({ url, projection, imageExtent: extent });
  background = new ImageLayer({ source, opacity: props.backgroundOpacity ?? 1 });
  source.on('imageloaderror', () => { if (generation === revision) imageError.value = true; });
  map = new OlMap({
    target: target.value,
    controls: [],
    layers: [background, new VectorLayer({ source: shapes }), new VectorLayer({ source: vectors, declutter: true })],
    view: new View({ projection, center: [(extent[2] || 100) / 2, (extent[3] || 100) / 2], zoom: 2, minZoom: 1, maxZoom: 8 })
  });
  map.getView().fit(extent, { padding: [20, 20, 20, 20] });
  const view = map.getView();
  const resizeScale = () => { drawingPixels.value = extent[2]! / (view.getResolution() || 1); };
  view.on('change:resolution', resizeScale);
  resizeScale();
  map.on('singleclick', (event) => {
    if (props.interaction) return;
    const feature = map?.forEachFeatureAtPixel(event.pixel, (item) => item);
    if (feature && !props.picking) emit('select', String(feature.getId()));
    else {
      const x = event.coordinate[0]! / extent[2]! * 100;
      const y = 100 - event.coordinate[1]! / extent[3]! * 100;
      if (x >= 0 && x <= 100 && y >= 0 && y <= 100) emit('pick', x, y);
    }
  });
  drawMarkers();
  drawShapes();
  configureInteraction();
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
  drawingPixels.value = 0;
  imageError.value = false;
  if (!url) return;
  await nextTick();
  buildMap();
});

onMounted(() => void buildMap());
watch(() => [props.shapes, props.selectedKey], () => { drawShapes(); drawMarkers(); }, { deep: true });
watch(() => [props.interaction, props.interactionKey], configureInteraction);
watch(catalog.entries, drawMarkers);
watch(() => [props.markers, props.selectedKey, props.reference], drawMarkers, { deep: true });
watch(() => props.selectedKey, (key) => {
  const marker = props.markers?.find((item) => item.key === key);
  if (!marker || !map) return;
  const center = world([marker.x, marker.y]);
  const pixel = map.getPixelFromCoordinate(center);
  const size = map.getSize();
  if (size && pixel && pixel[0] > 32 && pixel[1] > 32 && pixel[0] < size[0] - 32 && pixel[1] < size[1] - 32) return;
  map.getView().animate({ center, duration: 180 });
});
onBeforeUnmount(() => { generation++; map?.setTarget(undefined); });
</script>

<template>
  <div class="cad-viewer" :class="{ boxing: props.interaction === 'box' }">
    <div ref="target" class="cad-viewer__canvas" />
    <DrawingScaleBar class="cad-scale" :meters="widthMeters" :pixels="drawingPixels" />
    <span v-if="imageError" class="cad-scale">图纸加载失败，请检查底图 <el-button link type="primary" @click="map?.setTarget(undefined); buildMap()">重新加载</el-button></span>
    <div class="cad-viewer__tools">
      <el-button size="small" aria-label="放大CAD图" @click="zoom(1)">＋</el-button>
      <el-button size="small" aria-label="缩小CAD图" @click="zoom(-1)">－</el-button>
      <el-button size="small" @click="reset">适应窗口</el-button>
    </div>
  </div>
</template>

<style scoped>
.boxing { cursor: crosshair; }
.boxing :deep(.ol-dragbox) { border: 2px solid var(--el-color-primary); background: rgb(37 99 235 / 14%); }
.cad-scale { position:absolute; left:14px; bottom:14px; z-index:2; }
.cad-viewer { position: relative; min-height: 430px; overflow: hidden; border: 1px solid var(--el-border-color); border-radius: 6px; background: #f4f7fb; }
.cad-viewer__canvas { width: 100%; height: clamp(430px, 55vh, 800px); }
.cad-viewer__tools { position: absolute; z-index: 2; top: 12px; right: 12px; display: flex; gap: 8px; }
.cad-viewer__tools :deep(.el-button + .el-button) { margin-left: 0; }
</style>
