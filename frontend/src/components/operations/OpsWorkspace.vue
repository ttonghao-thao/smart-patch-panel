<script setup lang="ts">
import './operations.css';
defineProps<{ title: string; description?: string }>();
</script>

<template>
  <section class="ops-workspace" data-ops-page :aria-label="title">
    <header class="ops-heading">
      <div>
        <p v-if="description">{{ description }}</p>
      </div>
      <div class="ops-actions"><slot name="actions" /></div>
    </header>
    <slot />
  </section>
</template>
