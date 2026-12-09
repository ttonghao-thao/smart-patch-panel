<script setup lang="ts">
defineProps<{ error?: string }>();
defineEmits<{ retry: [] }>();
</script>
<template>
  <el-alert v-if="error" :title="error" type="error" :closable="false" show-icon class="ops-error">
    <el-button link type="primary" @click="$emit('retry')">重试查询</el-button>
  </el-alert>
</template>
