<script setup lang="ts">
const current = defineModel<number>('current', { required: true });
const size = defineModel<number>('size', { required: true });
defineProps<{ total: number }>();
</script>
<template>
  <el-pagination class="ops-pagination" v-model:current-page="current" v-model:page-size="size"
    :page-sizes="[10, 20, 50, 100]" :total="total" :pager-count="5" background
    layout="total, sizes, prev, pager, next" />
</template>
