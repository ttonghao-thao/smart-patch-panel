<script setup lang="ts">
import type { Controller } from '../../types/rackDomains';

defineProps<{ controllers: Controller[] }>();
const view = defineModel<string>('view', { required: true });
const dtu = defineModel<number>('dtu');
defineEmits<{ change: [] }>();
</script>

<template>
  <el-radio-group v-model="view" size="small" aria-label="机柜视图">
    <el-radio-button value="single">单机柜</el-radio-button>
    <el-radio-button value="multi">多机柜协同</el-radio-button>
    <el-radio-button value="cascade">RS-485 级联</el-radio-button>
  </el-radio-group>
  <el-select v-model="dtu" class="domain-select" size="small" filterable clearable
    aria-label="DTU 管理域" placeholder="全部 DTU 管理域" @change="$emit('change')">
    <el-option v-for="c in controllers" :key="c.id" :value="c.id" :label="c.code+' · '+c.customer_id" />
  </el-select>
</template>

<style scoped>
.domain-select { width: clamp(148px, 12vw, 190px); }
</style>
