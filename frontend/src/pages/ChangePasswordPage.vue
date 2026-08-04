<script setup lang="ts">
import { Lock } from '@element-plus/icons-vue';
import type { FormInstance } from 'element-plus';
import { ElMessage } from 'element-plus';
import { reactive, ref } from 'vue';
import { useRouter } from 'vue-router';
import http from '../api/http';
import { useAuthStore } from '../stores/auth';

const router = useRouter();
const auth = useAuthStore();
const formRef = ref<FormInstance>();
const loading = ref(false);
const form = reactive({
  oldPassword: '',
  newPassword: '',
  confirmPassword: ''
});

async function submit() {
  await formRef.value?.validate();
  if (form.newPassword !== form.confirmPassword) {
    ElMessage.error('两次输入的新密码不一致');
    return;
  }
  loading.value = true;
  try {
    const { data } = await http.post('/auth/change-password', {
      oldPassword: form.oldPassword,
      newPassword: form.newPassword
    });
    auth.setUser(data);
    ElMessage.success('密码已更新');
    await router.push('/workbench/dtu-monitor');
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
          <h1>修改初始密码</h1>
          <p>首次登录需要设置新的管理员密码</p>
        </div>
      </div>
      <el-form ref="formRef" :model="form" label-position="top" @keyup.enter="submit">
        <el-form-item label="旧密码" prop="oldPassword" :rules="[{ required: true, message: '请输入旧密码' }]">
          <el-input v-model="form.oldPassword" size="large" type="password" show-password :prefix-icon="Lock" />
        </el-form-item>
        <el-form-item
          label="新密码"
          prop="newPassword"
          :rules="[
            { required: true, message: '请输入新密码' },
            { min: 8, message: '新密码至少 8 位' }
          ]"
        >
          <el-input v-model="form.newPassword" size="large" type="password" show-password :prefix-icon="Lock" />
        </el-form-item>
        <el-form-item label="确认新密码" prop="confirmPassword" :rules="[{ required: true, message: '请再次输入新密码' }]">
          <el-input v-model="form.confirmPassword" size="large" type="password" show-password :prefix-icon="Lock" />
        </el-form-item>
        <el-button type="primary" size="large" class="login-button" :loading="loading" @click="submit">
          保存并进入系统
        </el-button>
      </el-form>
    </section>
  </main>
</template>
