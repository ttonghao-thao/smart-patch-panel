<script setup lang="ts">
import { computed, useId } from 'vue';
import type { RackGeometry } from '../../utils/rackGeometry';

const props = defineProps<{ geometry: RackGeometry }>();
const id = useId();
const paint = (name: string) => `url(#${id}-${name})`;
const opening = computed(() => {
  const { installation, leftRailX, rightRailX, railWidth, perspectiveInset, perspectiveDepth } = props.geometry;
  const x1 = leftRailX;
  const x2 = rightRailX + railWidth;
  const y1 = installation.y;
  const y2 = y1 + installation.height;
  const rearLeft = x1 + perspectiveInset;
  const rearRight = x2 - perspectiveInset;
  const rearTop = y1 + perspectiveDepth;
  const rearBottom = y2 - perspectiveDepth;
  return {
    rear: { x: rearLeft, y: rearTop, width: rearRight - rearLeft, height: rearBottom - rearTop },
    top: `${x1},${y1} ${x2},${y1} ${rearRight},${rearTop} ${rearLeft},${rearTop}`,
    left: `${x1},${y1} ${rearLeft},${rearTop} ${rearLeft},${rearBottom} ${x1},${y2}`,
    right: `${x2},${y1} ${rearRight},${rearTop} ${rearRight},${rearBottom} ${x2},${y2}`,
    bottom: `${x1},${y2} ${x2},${y2} ${rearRight},${rearBottom} ${rearLeft},${rearBottom}`
  };
});
</script>

<template>
  <svg
    class="rack-structure"
    :width="geometry.outerWidth"
    :height="geometry.outerHeight"
    :viewBox="`0 0 ${geometry.outerWidth} ${geometry.outerHeight}`"
    aria-hidden="true"
    focusable="false"
  >
    <defs>
      <linearGradient v-for="reverse in [false, true]" :id="`${id}-frame-${reverse}`" :key="String(reverse)"
        :x1="reverse ? '100%' : '0%'" :x2="reverse ? '0%' : '100%'">
        <stop offset="0" stop-color="#292929" />
        <stop offset=".15" stop-color="#474747" />
        <stop offset=".25" stop-color="#515151" />
        <stop offset=".29" stop-color="#3d3d3d" />
        <stop offset=".77" stop-color="#4a4a4a" />
        <stop offset=".91" stop-color="#5d5d5d" />
        <stop offset="1" stop-color="#2c2c2c" />
      </linearGradient>
      <linearGradient :id="`${id}-cap`" x2="0%" y2="100%">
        <stop stop-color="#626262" />
        <stop offset=".22" stop-color="#494949" />
        <stop offset="1" stop-color="#2e2e2e" />
      </linearGradient>
      <linearGradient :id="`${id}-ceiling`" x2="0%" y2="100%">
        <stop stop-color="#484848" />
        <stop offset="1" stop-color="#252525" />
      </linearGradient>
      <linearGradient :id="`${id}-floor`" x2="0%" y2="100%">
        <stop stop-color="#707070" />
        <stop offset="1" stop-color="#3c3c3c" />
      </linearGradient>
      <linearGradient v-for="reverse in [false, true]" :id="`${id}-wall-${reverse}`" :key="String(reverse)"
        :x1="reverse ? '100%' : '0%'" :x2="reverse ? '0%' : '100%'">
        <stop stop-color="#595959" />
        <stop offset=".65" stop-color="#777" />
        <stop offset="1" stop-color="#909090" />
      </linearGradient>
      <linearGradient :id="`${id}-back`">
        <stop stop-color="#d8d8d6" />
        <stop offset=".06" stop-color="#ebebea" />
        <stop offset=".94" stop-color="#ebebea" />
        <stop offset="1" stop-color="#d8d8d6" />
      </linearGradient>
      <linearGradient :id="`${id}-rail`">
        <stop stop-color="#686868" />
        <stop offset=".18" stop-color="#474747" />
        <stop offset=".82" stop-color="#404040" />
        <stop offset="1" stop-color="#666" />
      </linearGradient>
    </defs>

    <rect :width="geometry.outerWidth" :height="geometry.outerHeight" fill="#383838" />
    <rect v-bind="opening.rear" :fill="paint('back')" />
    <polygon :points="opening.top" :fill="paint('ceiling')" />
    <polygon :points="opening.bottom" :fill="paint('floor')" />
    <polygon :points="opening.left" :fill="paint('wall-false')" />
    <polygon :points="opening.right" :fill="paint('wall-true')" />

    <rect :width="geometry.leftRailX" :height="geometry.outerHeight" :fill="paint('frame-false')" />
    <rect :x="geometry.outerWidth - geometry.leftRailX" :width="geometry.leftRailX"
      :height="geometry.outerHeight" :fill="paint('frame-true')" />
    <rect :width="geometry.outerWidth" :height="geometry.capHeight" :fill="paint('cap')" />
    <rect :y="geometry.outerHeight - geometry.capHeight" :width="geometry.outerWidth"
      :height="geometry.capHeight" :fill="paint('cap')" />
    <rect v-for="railX in [geometry.leftRailX, geometry.rightRailX]" :key="railX" class="rack-rail"
      :x="railX" :y="geometry.installation.y" :width="geometry.railWidth"
      :height="geometry.installation.height" :fill="paint('rail')" />
    <g v-for="row in geometry.rows" :key="row.unit" :data-rack-unit="row.unit">
      <g v-for="(holes, side) in row.holes" :key="side" :data-rack-rail="side ? 'right' : 'left'">
        <path :d="`M ${side ? geometry.rightRailX : geometry.leftRailX} ${geometry.installation.y + row.top} h ${geometry.railWidth}`"
          stroke="#8b8b8b" :stroke-width="geometry.edgeWidth / 3" />
        <rect v-for="hole in holes" :key="hole.y" class="rack-mount-hole" v-bind="hole"
          fill="#ededea" stroke="#252525" :stroke-width="geometry.edgeWidth / 3" />
      </g>
      <text class="rack-u-label" :x="geometry.leftRailX / 2"
        :y="geometry.installation.y + row.top + geometry.unitHeight / 2"
        :font-size="geometry.labelSize" text-anchor="middle" dominant-baseline="central">U{{ row.unit }}</text>
      <g v-if="row.folded" class="rack-fold-mark" :transform="`translate(0 ${geometry.installation.y + row.top})`">
        <title>上方空闲 U 位已折叠</title>
        <path v-for="x in [geometry.leftRailX / 2, geometry.outerWidth - geometry.leftRailX / 2]" :key="x"
          :d="`M ${x - geometry.labelSize} 0 l ${geometry.labelSize / 2} ${-geometry.edgeWidth} l ${geometry.labelSize} ${geometry.edgeWidth * 2} l ${geometry.labelSize / 2} ${-geometry.edgeWidth}`"
          stroke="#ccc" :stroke-width="geometry.edgeWidth / 2" fill="none" />
      </g>
    </g>
  </svg>
</template>

<style scoped>
.rack-structure {
  position: absolute;
  inset: 0;
  pointer-events: none;
}

.rack-u-label {
  fill: #e1e1df;
  font-family: monospace;
  font-weight: 600;
  user-select: none;
}
</style>
