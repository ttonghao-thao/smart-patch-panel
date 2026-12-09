<script setup lang="ts">
import { computed } from 'vue';
import { useRoute } from 'vue-router';
import CrudPage from '../components/CrudPage.vue';
import { resourceConfigs } from './resourceConfigs';

const route = useRoute();
const config = computed(() => resourceConfigs[String(route.meta.resourceKey)]);
</script>

<template>
  <CrudPage v-if="config" :key="config.apiPath" :config="config" hide-page-heading />
</template>
