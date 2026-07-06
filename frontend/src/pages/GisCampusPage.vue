<script setup lang="ts">
import { Refresh } from '@element-plus/icons-vue';
import Feature from 'ol/Feature';
import type { FeatureLike } from 'ol/Feature';
import Map from 'ol/Map';
import type MapBrowserEvent from 'ol/MapBrowserEvent';
import View from 'ol/View';
import type { Coordinate } from 'ol/coordinate';
import type Geometry from 'ol/geom/Geometry';
import TileLayer from 'ol/layer/Tile';
import VectorLayer from 'ol/layer/Vector';
import { fromLonLat } from 'ol/proj';
import VectorSource from 'ol/source/Vector';
import XYZ from 'ol/source/XYZ';
import 'ol/ol.css';
import { nextTick, onMounted, onUnmounted, ref } from 'vue';
import { useRouter } from 'vue-router';
import http from '../api/http';
import CrudPage from '../components/CrudPage.vue';
import {
  addFeatureCollectionToSource,
  featureCollectionFrom,
  layerKey,
  parseJson,
  styleForGisFeature,
  type GeoJsonFeatureCollection,
  type GisLayerRecord
} from '../utils/openlayers';
import { resourceConfigs } from './resourceConfigs';

interface LayerOption {
  key: string;
  label: string;
  type: string;
  visible: boolean;
  count: number;
  source: 'legacy' | 'custom';
  style?: Record<string, unknown>;
}

const router = useRouter();
const mapEl = ref<HTMLElement>();
const loading = ref(false);
const selectedFeature = ref<Record<string, unknown> | null>(null);
const layerOptions = ref<LayerOption[]>([]);
const layerVisibility = ref<Record<string, boolean>>({});
const lastGisData = ref<Record<string, any> | null>(null);
let map: Map | undefined;
let baseLayer: TileLayer<XYZ> | undefined;
let vectorSource: VectorSource<Feature<Geometry>> | undefined;
let vectorLayer: VectorLayer<VectorSource<Feature<Geometry>>> | undefined;
const tileUrl = String(import.meta.env.VITE_GIS_TILE_URL || '').trim();

async function loadGis() {
  loading.value = true;
  try {
    const { data } = await http.get('/gis/overview');
    await nextTick();
    renderMap(data);
  } finally {
    loading.value = false;
  }
}

function renderLastGis() {
  if (lastGisData.value) {
    renderMap(lastGisData.value, false);
  }
}

function renderMap(data: Record<string, any>, refreshLayerState = true) {
  if (!mapEl.value) {
    return;
  }
  lastGisData.value = data;
  const campus = data.campus || {};
  const fallbackZoom = Number(campus.zoom || 17);
  const center = fromLonLat([Number(campus.center_lng || 121.4737), Number(campus.center_lat || 31.2304)]);

  if (!map) {
    vectorSource = new VectorSource();
    vectorLayer = new VectorLayer({
      source: vectorSource,
      style: styleForGisFeature
    });
    const layers: Array<TileLayer<XYZ> | VectorLayer<VectorSource<Feature<Geometry>>>> = [];
    if (tileUrl && tileUrl.toLowerCase() !== 'none') {
      baseLayer = new TileLayer({
        source: new XYZ({ url: tileUrl, maxZoom: 19 })
      });
      layers.push(baseLayer);
    }
    layers.push(vectorLayer);
    map = new Map({
      target: mapEl.value,
      layers,
      view: new View({
        center,
        zoom: fallbackZoom
      })
    });
    map.on('singleclick', handleMapClick);
    map.on('pointermove', (event: MapBrowserEvent) => {
      const hit = map?.hasFeatureAtPixel(event.pixel);
      const target = map?.getTargetElement();
      if (target) {
        target.style.cursor = hit ? 'pointer' : '';
      }
    });
  }

  map.getView().setCenter(center);
  map.getView().setZoom(fallbackZoom);
  vectorSource?.clear();

  const nextLayers = buildLayerOptions(data);
  if (refreshLayerState) {
    nextLayers.forEach((item) => {
      if (layerVisibility.value[item.key] === undefined) {
        layerVisibility.value[item.key] = item.visible;
      }
    });
  }
  layerOptions.value = nextLayers;

  nextLayers
    .filter((item) => layerVisibility.value[item.key] !== false)
    .forEach((item) => {
      const collection = getCollection(data, item.key);
      if (!collection.features.length || !vectorSource) {
        return;
      }
      addFeatureCollectionToSource(vectorSource, collection, {
        layerKey: item.key,
        layerName: item.label,
        featureType: item.type,
        projection: 'lonlat',
        style: item.style || layerStyle(data, item.key)
      });
    });

  fitFeatures(center, fallbackZoom);
  map.updateSize();
}

function buildLayerOptions(data: Record<string, any>) {
  const layerStyles = data.layerStyles || {};
  const legacyLayers: LayerOption[] = [
    {
      key: 'legacy-buildings',
      label: '楼栋',
      type: 'BUILDING',
      visible: true,
      count: getCollection(data, 'legacy-buildings').features.length,
      source: 'legacy' as const
    },
    {
      key: 'legacy-ducts',
      label: '管井',
      type: 'DUCT',
      visible: true,
      count: getCollection(data, 'legacy-ducts').features.length,
      source: 'legacy' as const
    },
    {
      key: 'legacy-cable-paths',
      label: '光缆路径',
      type: 'CABLE_PATH',
      visible: true,
      count: getCollection(data, 'legacy-cable-paths').features.length,
      source: 'legacy' as const
    }
  ].filter((item) => item.count > 0);

  const customLayers = ((data.layers || []) as GisLayerRecord[]).map((layer) => {
    const key = layerKey(layer);
    return {
      key,
      label: String(layer.layer_name || layer.layer_code || key),
      type: String(layer.layer_type || 'CUSTOM'),
      visible: layer.visible !== false,
      count: getCollection(data, key).features.length,
      source: 'custom' as const,
      style: parseJson<Record<string, unknown>>(layer.style_json || layerStyles[key], {})
    };
  });

  const seen = new Set<string>();
  return [...legacyLayers, ...customLayers].filter((item) => {
    if (seen.has(item.key)) {
      return false;
    }
    seen.add(item.key);
    return true;
  });
}

function getCollection(data: Record<string, any>, key: string): GeoJsonFeatureCollection {
  const fromApi = data.features?.[key];
  if (fromApi) {
    return featureCollectionFrom(fromApi);
  }
  if (key === 'legacy-buildings') {
    return legacyPointCollection(data.buildings || [], 'BUILDING', 'building_name', 'lng', 'lat');
  }
  if (key === 'legacy-ducts') {
    return legacyPointCollection(data.ducts || [], 'DUCT', 'name', 'lng', 'lat');
  }
  if (key === 'legacy-cable-paths') {
    return legacyCablePathCollection(data.cablePaths || []);
  }
  return { type: 'FeatureCollection', features: [] };
}

function legacyPointCollection(rows: Record<string, any>[], type: string, labelColumn: string, lngColumn: string, latColumn: string) {
  return {
    type: 'FeatureCollection' as const,
    features: rows
      .map((row) => {
        const lng = Number(row[lngColumn]);
        const lat = Number(row[latColumn]);
        if (!Number.isFinite(lng) || !Number.isFinite(lat)) {
          return null;
        }
        return {
          type: 'Feature' as const,
          id: row.id,
          geometry: { type: 'Point', coordinates: [lng, lat] },
          properties: {
            ...row,
            featureType: type,
            label: String(row[labelColumn] || row.code || '')
          }
        };
      })
      .filter((item): item is NonNullable<typeof item> => Boolean(item))
  };
}

function legacyCablePathCollection(rows: Record<string, any>[]) {
  return {
    type: 'FeatureCollection' as const,
    features: rows
      .map((row) => {
        const coordinates = parseJson<[unknown, unknown][]>(row.path_json, [])
          .map(([lat, lng]) => [Number(lng), Number(lat)])
          .filter(([lng, lat]) => Number.isFinite(lng) && Number.isFinite(lat));
        if (!coordinates.length) {
          return null;
        }
        return {
          type: 'Feature' as const,
          id: row.id,
          geometry: { type: 'LineString', coordinates },
          properties: {
            ...row,
            featureType: 'CABLE_PATH',
            label: String(row.name || row.code || '')
          }
        };
      })
      .filter((item): item is NonNullable<typeof item> => Boolean(item))
  };
}

function layerStyle(data: Record<string, any>, key: string) {
  return parseJson<Record<string, unknown>>(data.layerStyles?.[key], {});
}

function fitFeatures(fallbackCenter: Coordinate, fallbackZoom: number) {
  const extent = vectorSource?.getExtent();
  if (!extent || !Number.isFinite(extent[0])) {
    map?.getView().setCenter(fallbackCenter);
    map?.getView().setZoom(fallbackZoom);
    return;
  }
  map?.getView().fit(extent, {
    padding: [64, 64, 64, 64],
    maxZoom: Math.max(fallbackZoom, 17),
    duration: 250
  });
}

function handleMapClick(event: MapBrowserEvent) {
  const feature = map?.forEachFeatureAtPixel(event.pixel, (item: FeatureLike) => item as Feature<Geometry>);
  if (!feature) {
    selectedFeature.value = null;
    return;
  }
  const data = feature.getProperties() as Record<string, unknown>;
  selectedFeature.value = {
    type: feature.get('featureType'),
    label: feature.get('label'),
    data
  };
  if (String(feature.get('featureType')).toUpperCase() === 'BUILDING' && data.first_floor_id) {
    router.push({ path: '/maps', query: { floorId: String(data.first_floor_id) } });
  }
}

onMounted(loadGis);
onUnmounted(() => {
  vectorSource?.clear();
  map?.setTarget(undefined);
  map = undefined;
  baseLayer = undefined;
  vectorLayer = undefined;
  vectorSource = undefined;
});
</script>

<template>
  <section class="page-block" v-loading="loading">
    <div class="page-toolbar">
      <div>
        <h2>GIS 园区</h2>
        <p>园区地图、楼栋标注、管井标注、光缆路径和跨楼栋链路展示</p>
      </div>
      <el-button :icon="Refresh" @click="loadGis">刷新</el-button>
    </div>
    <div class="gis-map-wrap">
      <div ref="mapEl" class="gis-map"></div>
      <div v-if="layerOptions.length" class="gis-layer-panel">
        <div class="gis-panel-title">图层</div>
        <el-checkbox
          v-for="layer in layerOptions"
          :key="layer.key"
          v-model="layerVisibility[layer.key]"
          @change="renderLastGis"
        >
          <span>{{ layer.label }}</span>
          <el-tag size="small" effect="plain">{{ layer.count }}</el-tag>
        </el-checkbox>
      </div>
      <div class="gis-legend">
        <span><i class="legend-dot building"></i>楼栋</span>
        <span><i class="legend-dot duct"></i>管井</span>
        <span><i class="legend-line"></i>光缆路径</span>
      </div>
      <div v-if="selectedFeature" class="gis-feature-card">
        <h3>{{ selectedFeature.label }}</h3>
        <p>{{ selectedFeature.type }}</p>
      </div>
    </div>
  </section>

  <CrudPage :config="resourceConfigs.campuses" />
  <CrudPage :config="resourceConfigs.buildingGeo" />
  <CrudPage :config="resourceConfigs.ducts" />
  <CrudPage :config="resourceConfigs.cablePaths" />
  <CrudPage :config="resourceConfigs.gisLayers" />
  <CrudPage :config="resourceConfigs.gisFeatures" />
</template>
