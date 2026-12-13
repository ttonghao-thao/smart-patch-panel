<script setup lang="ts">
import OpsWorkspace from '../components/operations/OpsWorkspace.vue';
import SwitchObservations from '../components/operations/SwitchObservations.vue';
</script>
<template>
  <OpsWorkspace title="Trap 事件" description="仅校验通过的已知事件安排 SNMP 复查。资产状态以有效采集为准。">
    <SwitchObservations traps />
  </OpsWorkspace>
</template>
