<script setup lang="ts">
import SppIcon from '../icons/SppIcon.vue'
import { useBasicData } from '../composables/useBasicData'
import { background } from '../icons/registry'
import type { FloorMarker, InfoPointDetail, ProjectedFeature } from '../utils/floorPlan';

const catalog = useBasicData('info-point-types')
defineProps<{
  src: string;
  alt: string;
  features: ProjectedFeature[];
  markers: FloorMarker[];
  points: InfoPointDetail[];
  markerTitle?: (marker: FloorMarker) => string;
  pointTitle?: (point: InfoPointDetail) => string;
  selectedMarker?: number;
  selectedPoint?: number;
  editable?: boolean;
}>();
const emit = defineEmits<{
  dragStart: [event: PointerEvent, kind: 'marker' | 'info-point', id: number];
  markerSelect: [marker: FloorMarker];
  markerOpen: [marker: FloorMarker];
  pointSelect: [point: InfoPointDetail];
  pointOpen: [point: InfoPointDetail];
}>();
</script>

<template>
  <img class="plan-image" draggable="false" :src="src" :alt="alt" />
  <svg v-if="features.length" class="published-cad-geometry" viewBox="0 0 100 100"
    preserveAspectRatio="none" role="img" aria-label="已发布的 CAD 空间和规划">
    <template v-for="item in features" :key="item.id">
      <path v-if="item.path" :d="item.path" fill-rule="evenodd" vector-effect="non-scaling-stroke"
        :class="item.featureType === 'ROOM' ? 'room' : 'route'" />
      <rect v-if="item.position" :x="item.position[0] - 0.65" :y="item.position[1] - 0.65"
        width="1.3" height="1.3" class="asset" vector-effect="non-scaling-stroke" />
    </template>
  </svg>
  <el-tooltip v-for="marker in markers" :key="marker.id"
    :content="markerTitle?.(marker) || marker.targetName || marker.label" placement="top">
    <button type="button" class="floor-marker"
      :class="[marker.markerType === 'WIRING_ROOM' ? 'marker-wiring' : 'marker-normal',
        { selected: marker.id === selectedMarker, editable }]"
      :style="{ left: marker.xPercent + '%', top: marker.yPercent + '%' }"
      :aria-label="markerTitle?.(marker) || marker.targetName || marker.label"
      @pointerdown.stop="editable && emit('dragStart', $event, 'marker', marker.id)"
      @click.stop="emit('markerSelect', marker)" @dblclick.stop="emit('markerOpen', marker)">
      {{ marker.markerType === 'WIRING_ROOM' ? '配' : '房' }}
    </button>
  </el-tooltip>
  <el-tooltip v-for="point in points" :key="'info-' + point.id"
    :content="pointTitle?.(point) || point.code || point.name" placement="top">
    <button type="button" class="floor-marker marker-info" :class="{ selected: point.id === selectedPoint, editable }"
      :style="{ background: background(catalog.lookup(point.serviceType).color), left: point.xPercent + '%', top: point.yPercent + '%' }"
      :aria-label="pointTitle?.(point) || point.code || point.name"
      @pointerdown.stop="editable && emit('dragStart', $event, 'info-point', Number(point.id))"
      @click.stop="emit('pointSelect', point)" @dblclick.stop="emit('pointOpen', point)">
      <SppIcon context="point" :code="point.serviceType" :icon-key="catalog.lookup(point.serviceType).iconKey" :color="catalog.lookup(point.serviceType).color" />
    </button>
  </el-tooltip>
  <slot />
</template>

<style scoped>
.plan-image {
  display: block;
  width: 100%;
  height: auto;
}

.published-cad-geometry { position: absolute; inset: 0; width: 100%; height: 100%; pointer-events: none; }
.published-cad-geometry .room { fill: #3675ba24; stroke: #2490d0; stroke-width: 1.5; }
.published-cad-geometry .route { fill: none; stroke: #087f75; stroke-width: 2; }
.published-cad-geometry .asset { fill: #ffc266; stroke: #8a4c08; stroke-width: 1.5; }

.floor-marker {
  position: absolute;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 30px;
  height: 30px;
  color: #ffffff;
  font-size: 12px;
  font-weight: 700;
  border: 2px solid #ffffff;
  border-radius: 6px;
  box-shadow: 0 6px 16px rgba(20, 33, 61, 0.22);
  transform: translate(-50%, -50%);
  cursor: help;
  touch-action: none;
  user-select: none;
}

.floor-marker.editable { cursor: grab; }
.floor-marker.editable:active {
  cursor: grabbing;
}

.floor-marker.selected {
  outline: 3px solid rgba(47, 111, 237, 0.35);
}

.marker-info { padding:0; }
.marker-info svg {
  width:80%; height:80%;
}

.marker-normal {
  background: #24a35a;
}

.marker-wiring {
  background: #d92d0b;
}

</style>
