<script setup lang="ts">
export interface CablePoint {
  x: number;
  y: number;
}

export interface CableLine {
  id: number | string;
  from: CablePoint;
  to: CablePoint;
  status?: 'normal' | 'wrong' | 'missing' | 'unknown' | string;
  cableNo?: string;
}

defineProps<{
  lines: CableLine[];
}>();

const emit = defineEmits<{
  cableHover: [line?: CableLine];
  cableClick: [line: CableLine];
}>();

function pathFor(line: CableLine) {
  const midY = (line.from.y + line.to.y) / 2;
  return `M ${line.from.x} ${line.from.y} C ${line.from.x} ${midY}, ${line.to.x} ${midY}, ${line.to.x} ${line.to.y}`;
}

function cableClass(line: CableLine) {
  return {
    'is-wrong': line.status === 'wrong',
    'is-missing': line.status === 'missing',
    'is-unknown': line.status === 'unknown'
  };
}
</script>

<template>
  <g class="cable-svg-layer">
    <path
      v-for="line in lines"
      :key="line.id"
      :d="pathFor(line)"
      class="cable-svg-layer__line-hit"
      fill="none"
      @mouseenter="emit('cableHover', line)"
      @mouseleave="emit('cableHover', undefined)"
      @click="emit('cableClick', line)"
    />
    <path
      v-for="line in lines"
      :key="`visible-${line.id}`"
      :d="pathFor(line)"
      class="cable-svg-layer__line"
      :class="cableClass(line)"
      fill="none"
      pointer-events="none"
    >
      <title>{{ line.cableNo || line.id }} · {{ line.status || 'normal' }}</title>
    </path>
  </g>
</template>

<style scoped>
.cable-svg-layer__line-hit {
  stroke: transparent;
  stroke-width: 28;
  cursor: pointer;
}

.cable-svg-layer__line {
  stroke: #16a34a;
  stroke-width: 7;
  stroke-linecap: round;
  fill: none;
}

.cable-svg-layer__line.is-wrong {
  stroke: #dc2626;
}

.cable-svg-layer__line.is-missing {
  stroke: #f59e0b;
  stroke-dasharray: 18 12;
}

.cable-svg-layer__line.is-unknown {
  stroke: #64748b;
  stroke-dasharray: 10 10;
}
</style>
