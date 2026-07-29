<script setup lang="ts">
import CrudPage from '../components/CrudPage.vue';
import { resourceConfigs } from './resourceConfigs';
</script>

<template>
  <CrudPage :config="resourceConfigs.opticalCables" />
  <CrudPage :config="resourceConfigs.fiberCores" />
  <CrudPage :config="resourceConfigs.fiberCoreBindings" />
</template>
