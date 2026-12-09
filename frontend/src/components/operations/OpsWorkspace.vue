<script setup lang="ts">
import zhCn from 'element-plus/es/locale/lang/zh-cn';
import './operations.css';
defineProps<{ title: string; description?: string }>();
</script>

<template>
  <el-config-provider :locale="zhCn">
    <section class="ops-workspace" data-ops-page :aria-label="title">
      <header class="ops-heading">
        <div>
          <p v-if="description">{{ description }}</p>
        </div>
        <div class="ops-actions"><slot name="actions" /></div>
      </header>
      <slot />
    </section>
  </el-config-provider>
</template>
