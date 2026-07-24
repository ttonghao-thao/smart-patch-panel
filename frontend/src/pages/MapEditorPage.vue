<script setup lang="ts">
import { UploadFilled } from '@element-plus/icons-vue';
import type { UploadRequestOptions } from 'element-plus';
import { ElMessage } from 'element-plus';
import Feature from 'ol/Feature';
import type { FeatureLike } from 'ol/Feature';
import Map from 'ol/Map';
import type MapBrowserEvent from 'ol/MapBrowserEvent';
import View from 'ol/View';
import type { Coordinate } from 'ol/coordinate';
import { getCenter } from 'ol/extent';
import type Geometry from 'ol/geom/Geometry';
import Point from 'ol/geom/Point';
import Translate, { type TranslateEvent } from 'ol/interaction/Translate';
import ImageLayer from 'ol/layer/Image';
import VectorLayer from 'ol/layer/Vector';
import Projection from 'ol/proj/Projection';
import ImageStatic from 'ol/source/ImageStatic';
import VectorSource from 'ol/source/Vector';
import 'ol/ol.css';
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue';
import { useRoute } from 'vue-router';
import http, { listResource } from '../api/http';
import { useAuthStore } from '../stores/auth';
import {
  FLOOR_PERCENT_EXTENT,
  addFeatureCollectionToSource,
  featureCollectionFrom,
  layerKey,
  parseJson,
  styleForGisFeature,
  type GeoJsonFeatureCollection,
  type GisLayerRecord
} from '../utils/openlayers';

interface Floor {
  id: number;
  name: string;
  floorNo: number;
}

interface MapAsset {
  id: number;
  floorId: number;
  fileName: string;
  fileUrl: string;
}

interface InfoPoint {
  id: number;
  floorId: number;
  roomId?: number;
  mapAssetId?: number;
  code: string;
  name: string;
  pointType?: string;
  xPercent?: number;
  yPercent?: number;
  status?: string;
}

interface FloorLayerOption {
  key: string;
  label: string;
  type: string;
  visible: boolean;
  count: number;
  style?: Record<string, unknown>;
}

const floors = ref<Floor[]>([]);
const route = useRoute();
const auth = useAuthStore();
const maps = ref<MapAsset[]>([]);
const infoPoints = ref<InfoPoint[]>([]);
const selectedFloorId = ref<number>();
const selectedMapId = ref<number>();
const selectedPointId = ref<number>();
const loading = ref(false);
const uploading = ref(false);
const mapLoadError = ref('');
const mapEl = ref<HTMLElement>();
const floorOverview = ref<Record<string, any> | null>(null);
const floorLayerOptions = ref<FloorLayerOption[]>([]);
const floorLayerVisibility = ref<Record<string, boolean>>({});
let floorMap: Map | undefined;
let imageLayer: ImageLayer<ImageStatic> | undefined;
let vectorSource: VectorSource<Feature<Geometry>> | undefined;
let vectorLayer: VectorLayer<VectorSource<Feature<Geometry>>> | undefined;
let translateInteraction: Translate | undefined;

const floorProjection = new Projection({
  code: 'SMART_PATCH_FLOOR_PERCENT',
  units: 'pixels',
  extent: FLOOR_PERCENT_EXTENT
});

const selectedMap = computed(() => maps.value.find((item) => item.id === selectedMapId.value));
const selectedPoint = computed(() => infoPoints.value.find((item) => item.id === selectedPointId.value));
const selectedFloor = computed(() => floors.value.find((item) => item.id === selectedFloorId.value));
const floorPoints = computed(() => infoPoints.value.filter((item) => item.floorId === selectedFloorId.value));
const positionedCount = computed(() => floorPoints.value.filter((item) => item.xPercent !== undefined && item.yPercent !== undefined).length);
const canOperate = computed(() => ['SUPER_ADMIN', 'ADMIN'].includes(String(auth.user?.role || '').toUpperCase()));

async function loadFloors() {
  const data = await listResource<Floor>('/floors', 1, 500);
  floors.value = data.records;
  if (!selectedFloorId.value && floors.value.length) {
    selectedFloorId.value = floors.value[0].id;
  }
}

async function loadFloorOverview() {
  if (!selectedFloorId.value) {
    maps.value = [];
    infoPoints.value = [];
    floorOverview.value = null;
    await nextTick();
    renderFloorMap();
    return;
  }
  const { data } = await http.get(`/gis/floors/${selectedFloorId.value}/overview`);
  floorOverview.value = data;
  infoPoints.value = (data.infoPoints || []).map(normalizeInfoPoint);
  await loadMapAssets(selectedMapId.value);
  if (selectedPointId.value && !floorPoints.value.some((item) => item.id === selectedPointId.value)) {
    selectedPointId.value = undefined;
  }
  if (!selectedPointId.value && floorPoints.value.length) {
    selectedPointId.value = floorPoints.value[0].id;
  }
  await nextTick();
  renderFloorMap();
}

async function loadMapAssets(preferredMapId?: number) {
  if (!selectedFloorId.value) {
    maps.value = [];
    selectedMapId.value = undefined;
    return;
  }
  const { data } = await http.get<{ records: Record<string, any>[] }>('/maps', {
    params: { current: 1, size: 200, floorId: selectedFloorId.value }
  });
  maps.value = (data.records || []).map(normalizeMapAsset);
  if (preferredMapId && maps.value.some((item) => item.id === preferredMapId)) {
    selectedMapId.value = preferredMapId;
  } else if (selectedMapId.value && !maps.value.some((item) => item.id === selectedMapId.value)) {
    selectedMapId.value = maps.value[0]?.id;
  } else if (!selectedMapId.value && maps.value.length) {
    selectedMapId.value = maps.value[0].id;
  }
}

async function uploadMap(options: UploadRequestOptions) {
  if (!canOperate.value) {
    ElMessage.error('当前账号没有上传底图权限');
    options.onError?.(uploadAjaxError('当前账号没有上传底图权限'));
    return;
  }
  if (!selectedFloorId.value) {
    ElMessage.warning('请先选择楼层');
    options.onError?.(uploadAjaxError('请选择楼层'));
    return;
  }
  const fileName = options.file.name || '';
  const contentType = options.file.type || '';
  if (!/\.(png|jpe?g)$/i.test(fileName) || !['image/png', 'image/jpeg'].includes(contentType.toLowerCase())) {
    ElMessage.error('楼层底图仅支持 JPG、JPEG、PNG 格式');
    options.onError?.(uploadAjaxError('楼层底图仅支持 JPG、JPEG、PNG 格式'));
    return;
  }
  uploading.value = true;
  try {
    const formData = new FormData();
    formData.append('file', options.file);
    const { data } = await http.post<MapAsset>('/maps/upload', formData, {
      params: { floorId: selectedFloorId.value, replace: true },
      headers: uploadAuthHeaders(),
      timeout: 60000
    });
    const uploaded = normalizeMapAsset(data as unknown as Record<string, any>);
    selectedMapId.value = uploaded.id;
    await loadFloorOverview();
    await loadMapAssets(uploaded.id);
    await nextTick();
    renderFloorMap();
    options.onSuccess?.(data);
    ElMessage.success(`底图已上传：${uploaded.fileName}`);
  } catch (error) {
    const message = readUploadError(error);
    options.onError?.(uploadAjaxError(message));
    ElMessage.error(message);
  } finally {
    uploading.value = false;
  }
}

function renderFloorMap() {
  if (!mapEl.value || !ensureFloorMap()) {
    return;
  }
  const mapAsset = selectedMap.value;
  mapLoadError.value = '';
  imageLayer?.setSource(
    mapAsset?.fileUrl
      ? new ImageStatic({
          url: mapAsset.fileUrl,
          projection: floorProjection,
          imageExtent: FLOOR_PERCENT_EXTENT,
          imageLoadFunction: (image, src) => {
            const element = image.getImage() as HTMLImageElement;
            element.onload = () => {
              mapLoadError.value = '';
            };
            element.onerror = () => {
              mapLoadError.value = `底图加载失败：${src}`;
            };
            element.src = src;
          }
        })
      : null
  );
  vectorSource?.clear();

  const nextLayers = buildFloorLayerOptions();
  nextLayers.forEach((item) => {
    if (floorLayerVisibility.value[item.key] === undefined) {
      floorLayerVisibility.value[item.key] = item.visible;
    }
  });
  floorLayerOptions.value = nextLayers;

  nextLayers
    .filter((item) => floorLayerVisibility.value[item.key] !== false)
    .forEach((item) => {
      const collection = getFloorCollection(item.key);
      if (!collection.features.length || !vectorSource) {
        return;
      }
      addFeatureCollectionToSource(vectorSource, collection, {
        layerKey: item.key,
        layerName: item.label,
        featureType: item.type,
        projection: 'percent',
        style: item.style
      });
    });

  markSelectedPoint();
  floorMap?.getView().fit(FLOOR_PERCENT_EXTENT, {
    padding: [28, 28, 28, 28],
    duration: 180
  });
  floorMap?.updateSize();
}

function ensureFloorMap() {
  if (!mapEl.value) {
    return false;
  }
  if (floorMap) {
    return true;
  }
  imageLayer = new ImageLayer<ImageStatic>();
  vectorSource = new VectorSource();
  vectorLayer = new VectorLayer({
    source: vectorSource,
    style: styleForGisFeature
  });
  floorMap = new Map({
    target: mapEl.value,
    layers: [imageLayer, vectorLayer],
    view: new View({
      projection: floorProjection,
      center: getCenter(FLOOR_PERCENT_EXTENT),
      zoom: 2,
      minZoom: 1,
      maxZoom: 8,
      extent: FLOOR_PERCENT_EXTENT
    })
  });
  floorMap.on('singleclick', handleFloorClick);
  floorMap.on('pointermove', (event: MapBrowserEvent) => {
    const hit = floorMap?.hasFeatureAtPixel(event.pixel);
    const target = floorMap?.getTargetElement();
    if (target) {
      target.style.cursor = hit ? 'pointer' : 'crosshair';
    }
  });
  translateInteraction = new Translate({
    layers: vectorLayer ? [vectorLayer] : undefined,
    filter: (feature) => canOperate.value && isInfoPointFeature(feature),
    hitTolerance: 8
  });
  translateInteraction.on('translatestart', (event: TranslateEvent) => {
    const feature = event.features.item(0);
    const id = Number(feature?.get('id'));
    if (Number.isFinite(id)) {
      selectedPointId.value = id;
    }
  });
  translateInteraction.on('translateend', handleTranslateEnd);
  floorMap.addInteraction(translateInteraction);
  return true;
}

function buildFloorLayerOptions() {
  const overview = floorOverview.value || {};
  const infoCount = getFloorCollection('info-points').features.length;
  const layers: FloorLayerOption[] = [
    {
      key: 'info-points',
      label: '信息点',
      type: 'INFO_POINT',
      visible: true,
      count: infoCount
    }
  ];
  const customLayers = ((overview.layers || []) as GisLayerRecord[]).map((layer) => {
    const key = layerKey(layer);
    return {
      key,
      label: String(layer.layer_name || layer.layer_code || key),
      type: String(layer.layer_type || 'CUSTOM'),
      visible: layer.visible !== false,
      count: getFloorCollection(key).features.length,
      style: parseJson<Record<string, unknown>>(layer.style_json || overview.layerStyles?.[key], {})
    };
  });
  return [...layers, ...customLayers].filter((item) => item.count > 0 || item.key !== 'info-points');
}

function getFloorCollection(key: string): GeoJsonFeatureCollection {
  const overview = floorOverview.value || {};
  const fromApi = overview.features?.[key];
  if (fromApi) {
    return featureCollectionFrom(fromApi);
  }
  if (key === 'info-points') {
    return {
      type: 'FeatureCollection',
      features: floorPoints.value
        .map((point) => {
          const x = Number(point.xPercent);
          const y = Number(point.yPercent);
          if (!Number.isFinite(x) || !Number.isFinite(y)) {
            return null;
          }
          return {
            type: 'Feature' as const,
            id: point.id,
            geometry: { type: 'Point', coordinates: [x, 100 - y] },
            properties: {
              ...point,
              featureType: 'INFO_POINT',
              label: point.code
            }
          };
        })
        .filter((item): item is NonNullable<typeof item> => Boolean(item))
    };
  }
  return { type: 'FeatureCollection', features: [] };
}

function markSelectedPoint() {
  const selectedId = selectedPointId.value ? String(selectedPointId.value) : '';
  const locatingId = route.query.pointId ? String(route.query.pointId) : '';
  vectorSource?.getFeatures().forEach((feature) => {
    const isInfoPoint = String(feature.get('featureType') || '').toUpperCase() === 'INFO_POINT';
    const id = String(feature.get('id') || '');
    feature.set('active', isInfoPoint && id === selectedId);
    feature.set('locating', isInfoPoint && id === locatingId);
    feature.changed();
  });
}

async function handleFloorClick(event: MapBrowserEvent) {
  const feature = floorMap?.forEachFeatureAtPixel(event.pixel, (item: FeatureLike) => item as Feature<Geometry>);
  if (feature) {
    const id = Number(feature.get('id'));
    if (isInfoPointFeature(feature) && Number.isFinite(id)) {
      selectedPointId.value = id;
    }
    return;
  }
  const point = selectedPoint.value;
  if (!point || !canOperate.value) {
    return;
  }
  const coordinate = event.coordinate as Coordinate;
  await savePointCoordinate(point, coordinate);
}

async function handleTranslateEnd(event: TranslateEvent) {
  const feature = event.features.item(0) as Feature<Geometry> | undefined;
  if (!feature || !isInfoPointFeature(feature)) {
    return;
  }
  const geometry = feature.getGeometry();
  if (!(geometry instanceof Point)) {
    return;
  }
  const id = Number(feature.get('id'));
  const point = infoPoints.value.find((item) => item.id === id);
  if (!point) {
    return;
  }
  selectedPointId.value = id;
  await savePointCoordinate(point, geometry.getCoordinates());
}

async function savePointCoordinate(point: InfoPoint, coordinate: Coordinate) {
  const mapAsset = selectedMap.value;
  if (!mapAsset || !canOperate.value) {
    return;
  }
  const xPercent = clampPercent(coordinate[0]);
  const yPercent = clampPercent(100 - coordinate[1]);
  const nextPoint = {
    floorId: selectedFloorId.value,
    mapAssetId: mapAsset.id,
    xPercent: Number(xPercent.toFixed(4)),
    yPercent: Number(yPercent.toFixed(4))
  };
  await http.put(`/info-points/${point.id}/position`, nextPoint);
  Object.assign(point, nextPoint);
  ElMessage.success('坐标已保存');
  renderFloorMap();
}

function isInfoPointFeature(feature: FeatureLike) {
  return String(feature.get('featureType') || '').toUpperCase() === 'INFO_POINT';
}

function clampPercent(value: number) {
  if (!Number.isFinite(value)) {
    return 0;
  }
  return Math.min(100, Math.max(0, value));
}

function normalizeMapAsset(row: Record<string, any>): MapAsset {
  return {
    id: Number(row.id),
    floorId: Number(row.floorId ?? row.floor_id),
    fileName: String(row.fileName ?? row.file_name ?? ''),
    fileUrl: String(row.fileUrl ?? row.file_url ?? ''),
  };
}

function normalizeInfoPoint(row: Record<string, any>): InfoPoint {
  return {
    id: Number(row.id),
    floorId: Number(row.floorId ?? row.floor_id),
    roomId: row.roomId ?? row.room_id,
    mapAssetId: row.mapAssetId ?? row.map_asset_id,
    code: String(row.code ?? ''),
    name: String(row.name ?? ''),
    pointType: row.pointType ?? row.point_type,
    xPercent: row.xPercent ?? row.x_percent,
    yPercent: row.yPercent ?? row.y_percent,
    status: row.status
  };
}

function readUploadError(error: unknown) {
  const responseData = (error as { response?: { data?: unknown } }).response?.data;
  if (typeof responseData === 'string') {
    return responseData;
  }
  if (responseData && typeof responseData === 'object') {
    return (responseData as { message?: string; detail?: string; error?: string }).message
      || (responseData as { detail?: string }).detail
      || (responseData as { error?: string }).error
      || '底图上传失败';
  }
  return '底图上传失败';
}

function uploadAjaxError(message: string) {
  return Object.assign(new Error(message), {
    status: 0,
    method: 'POST',
    url: '/maps/upload'
  });
}

function uploadAuthHeaders() {
  const token = localStorage.getItem('smart_patch_token');
  return token ? { Authorization: `Bearer ${token}` } : undefined;
}

watch(selectedFloorId, async () => {
  selectedMapId.value = undefined;
  selectedPointId.value = undefined;
  await loadFloorOverview();
});

watch([selectedMapId, selectedPointId], async () => {
  await nextTick();
  renderFloorMap();
});

watch(
  () => [route.query.floorId, route.query.pointId],
  async ([floorId, pointId]) => {
    if (floorId && Number(floorId) !== selectedFloorId.value) {
      selectedFloorId.value = Number(floorId);
      await loadFloorOverview();
    }
    if (pointId) {
      selectedPointId.value = Number(pointId);
    }
    await nextTick();
    renderFloorMap();
  }
);

onMounted(async () => {
  loading.value = true;
  try {
    await loadFloors();
    if (route.query.floorId) {
      selectedFloorId.value = Number(route.query.floorId);
    }
    await loadFloorOverview();
    if (route.query.pointId) {
      selectedPointId.value = Number(route.query.pointId);
    }
    await nextTick();
    renderFloorMap();
  } finally {
    loading.value = false;
  }
});

onUnmounted(() => {
  vectorSource?.clear();
  floorMap?.setTarget(undefined);
  floorMap = undefined;
  imageLayer = undefined;
  vectorLayer = undefined;
  vectorSource = undefined;
  translateInteraction = undefined;
});
</script>

<template>
  <section class="page-block map-page" v-loading="loading">
    <div class="page-toolbar">
      <div>
        <h2>地图底图与信息点坐标</h2>
        <p>上传楼层底图，选择信息点后点击图面标注，也可拖动已标注点位微调</p>
      </div>
      <div class="map-toolbar">
        <el-select v-model="selectedFloorId" placeholder="楼层" class="map-select">
          <el-option v-for="floor in floors" :key="floor.id" :label="`${floor.name} · ${floor.floorNo}F`" :value="floor.id" />
        </el-select>
        <el-select v-model="selectedMapId" placeholder="底图" class="map-select" :disabled="!maps.length" clearable>
          <el-option v-for="map in maps" :key="map.id" :label="`${map.fileName} · #${map.id}`" :value="map.id" />
        </el-select>
        <el-upload v-if="canOperate" :show-file-list="false" :http-request="uploadMap" accept=".png,.jpg,.jpeg">
          <el-button type="primary" :icon="UploadFilled" :loading="uploading">上传底图</el-button>
        </el-upload>
      </div>
    </div>

    <div class="map-layout">
      <aside class="point-list">
        <div class="point-list-header">
          <h3>信息点</h3>
          <el-tag>{{ positionedCount }}/{{ floorPoints.length }}</el-tag>
        </div>
        <div class="context-strip vertical">
          <span>楼层：{{ selectedFloor?.name || '-' }}</span>
          <span>底图：{{ selectedMap?.fileName || '未选择' }}</span>
          <span>当前：{{ selectedPoint?.code || '未选择信息点' }}</span>
        </div>
        <el-radio-group v-model="selectedPointId" class="point-radio-group">
          <el-radio-button v-for="point in floorPoints" :key="point.id" :label="point.id">
            {{ point.code }} · {{ point.name }}
          </el-radio-button>
        </el-radio-group>
      </aside>

      <div class="map-canvas floor-map-shell">
        <div class="map-floating-meta">
          <span>{{ selectedFloor?.name || '未选择楼层' }}</span>
          <strong>{{ selectedPoint?.code || '请选择信息点' }}</strong>
          <el-tag size="small" effect="plain">{{ maps.length }} 张底图</el-tag>
        </div>
        <img v-if="selectedMap?.fileUrl" class="floor-image-fallback" :src="selectedMap.fileUrl" alt="" />
        <div ref="mapEl" class="floor-openlayers-map"></div>
        <div v-if="!selectedMap" class="map-empty floor-map-empty">请选择或上传楼层底图</div>
        <div v-if="mapLoadError" class="map-load-error">{{ mapLoadError }}</div>
        <div v-if="floorLayerOptions.length" class="map-layer-panel">
          <div class="gis-panel-title">图层</div>
          <el-checkbox
            v-for="layer in floorLayerOptions"
            :key="layer.key"
            v-model="floorLayerVisibility[layer.key]"
            @change="renderFloorMap"
          >
            <span>{{ layer.label }}</span>
            <el-tag size="small" effect="plain">{{ layer.count }}</el-tag>
          </el-checkbox>
        </div>
      </div>
    </div>
  </section>
</template>
