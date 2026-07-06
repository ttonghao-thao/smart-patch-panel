<script setup lang="ts">
import CrudPage from '../components/CrudPage.vue';
import { resourceConfigs } from './resourceConfigs';
</script>

<template>
  <section class="page-block">
    <div class="page-toolbar">
      <div>
        <h2>光缆与光纤芯</h2>
        <p>维护光缆、纤芯占用状态，并绑定跨楼栋静态链路</p>
      </div>
    </div>
  </section>

  <CrudPage :config="resourceConfigs.opticalCables" />
  <CrudPage :config="resourceConfigs.fiberCores" />
  <CrudPage :config="resourceConfigs.fiberCoreBindings" />
</template>
