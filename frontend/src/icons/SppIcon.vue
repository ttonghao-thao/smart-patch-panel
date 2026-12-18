<script setup lang="ts">
import { computed } from 'vue'
import { background, ink, resolveIcon, type Context } from './registry'
const props = withDefaults(defineProps<{
  context?: Context; code?: string | null; iconKey?: string | null; size?: number; color?: string | null; label?: string
}>(), { context: 'device', size: 19 })
const icon = computed(() => resolveIcon(props.context, {code:props.code ?? '',iconKey:props.iconKey}))
</script>
<template>
  <svg :data-icon="icon.key" :width="size" :height="size" viewBox="0 0 24 24"
    :aria-label="label" :role="label ? 'img' : undefined" :aria-hidden="!label"
    :style="{background:background(color),fill:ink(color)}">
    <path :d="icon.path" />
  </svg>
</template>
<style scoped>
svg { flex:none; vertical-align:middle; border-radius:4px; pointer-events:none; }
</style>
