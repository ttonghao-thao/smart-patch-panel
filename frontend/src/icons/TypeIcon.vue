<script setup lang="ts">
import { computed } from 'vue'
import { useBasicData } from '../composables/useBasicData'
import SppIcon from './SppIcon.vue'
const props = defineProps<{ point?: boolean; code?: string | null; size?: number }>()
const catalog = useBasicData(props.point ? 'info-point-types' : 'device-types')
const entry = computed(() => catalog.lookup(props.code))
</script>
<template>
  <SppIcon :context="point ? 'point' : 'device'" :code="code" :color="entry.color" :icon-key="entry.iconKey" :size="size" />
</template>
