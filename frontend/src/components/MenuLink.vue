<script setup lang="ts">
import { computed } from 'vue';
import { useRouter, type RouteLocationRaw } from 'vue-router';
import { useAuthStore } from '../stores/auth';
import { canView } from '../utils/menuAccess';

const props = defineProps<{ to: RouteLocationRaw; keepText?: boolean }>();
const router = useRouter();
const auth = useAuthStore();
const allowed = computed(() => canView(auth.user, router.resolve(props.to).path));
</script>

<template>
  <RouterLink v-if="allowed" :to="to"><slot /></RouterLink>
  <span v-else-if="keepText"><slot /></span>
</template>
