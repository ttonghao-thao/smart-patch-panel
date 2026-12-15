<script setup lang="ts">
import OpsWorkspace from '../components/operations/OpsWorkspace.vue';
import LinkHealth from '../components/operations/LinkHealth.vue';
import { computed } from 'vue';
import { useRoute } from 'vue-router';
import { queryId } from '../utils/operations';

const route = useRoute();
const linkId = computed(() => queryId(route.query.linkId));
</script>
<template>
  <OpsWorkspace title="链路诊断" description="按故障、预警、未知、正常排序。展开查看关联证据，规划变更请在机柜管理中操作。">
    <LinkHealth :filter="linkId ? { linkId } : undefined" />
  </OpsWorkspace>
</template>
