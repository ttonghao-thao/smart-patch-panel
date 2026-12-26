<script setup lang="ts">
import { onUnmounted } from 'vue';
import { useAuthStore } from './stores/auth';

const auth = useAuthStore();
let checking = false;
async function refreshAccess() {
  if (!auth.isLoggedIn || !auth.profileLoaded || checking) return;
  checking = true;
  const previous = auth.user;
  try {
    await auth.fetchMe();
    if (previous?.role !== auth.user?.role || previous?.menuPaths !== auth.user?.menuPaths) {
      window.location.reload();
    }
  } catch {
    // The HTTP interceptor handles expired sessions.
  } finally {
    checking = false;
  }
}
window.addEventListener('focus', refreshAccess);
window.addEventListener('access-denied', refreshAccess);
onUnmounted(() => {
  window.removeEventListener('focus', refreshAccess);
  window.removeEventListener('access-denied', refreshAccess);
});
</script>

<template>
  <router-view />
</template>
