<script setup lang="ts">
import { Lock, User } from '@element-plus/icons-vue';
import type { FormInstance } from 'element-plus';
import { ElMessage } from 'element-plus';
import { reactive, ref } from 'vue';
import { useRouter } from 'vue-router';
import { useAuthStore } from '../stores/auth';

const router = useRouter();
const auth = useAuthStore();
const formRef = ref<FormInstance>();
const loading = ref(false);
const form = reactive({
  username: 'admin',
  password: ''
});

async function submit() {
  await formRef.value?.validate();
  loading.value = true;
  try {
    await auth.login(form.username, form.password);
    await router.push(auth.user?.passwordChangeRequired ? '/change-password' : '/screen');
  } catch {
    ElMessage.error('用户名或密码错误');
  } finally {
    loading.value = false;
  }
}
</script>

<template>
  <main class="login-page">
    <section class="login-panel">
      <div class="login-title">
        <span class="brand-mark">SP</span>
        <div>
          <h1>Smart Patch Panel</h1>
          <p>综合布线资源管理后台</p>
        </div>
      </div>
      <el-form ref="formRef" :model="form" label-position="top" @keyup.enter="submit">
        <el-form-item label="用户名" prop="username" :rules="[{ required: true, message: '请输入用户名' }]">
          <el-input v-model="form.username" size="large" :prefix-icon="User" />
        </el-form-item>
        <el-form-item label="密码" prop="password" :rules="[{ required: true, message: '请输入密码' }]">
          <el-input v-model="form.password" size="large" type="password" show-password :prefix-icon="Lock" />
        </el-form-item>
        <el-button type="primary" size="large" class="login-button" :loading="loading" @click="submit">
          登录
        </el-button>
      </el-form>
      <p class="login-hint">初始密码由部署环境配置，首次登录后需要修改</p>
    </section>
  </main>
</template>
