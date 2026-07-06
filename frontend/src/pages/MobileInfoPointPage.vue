<script setup lang="ts">
import { Tickets } from '@element-plus/icons-vue';
import { onMounted, ref } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import http from '../api/http';

const route = useRoute();
const router = useRouter();
const loading = ref(false);
const detail = ref<any>();

async function loadDetail() {
  loading.value = true;
  try {
    const { data } = await http.get(`/mobile/info-points/${route.params.code}`);
    detail.value = data;
  } finally {
    loading.value = false;
  }
}

onMounted(loadDetail);
</script>

<template>
  <main class="mobile-detail-page" v-loading="loading">
    <section class="mobile-detail-card" v-if="detail">
      <div class="page-toolbar">
        <div>
          <h2>{{ detail.point.code }}</h2>
          <p>{{ detail.point.name }} · {{ detail.point.building_name || '-' }} / {{ detail.point.floor_name || '-' }}</p>
        </div>
        <el-button type="primary" :icon="Tickets" @click="router.push({ path: '/phase3/inspections', query: { qr: detail.point.code } })">扫码巡检</el-button>
      </div>
      <el-descriptions :column="1" border>
        <el-descriptions-item label="房间">{{ detail.point.room_name || '-' }}</el-descriptions-item>
        <el-descriptions-item label="使用人">{{ detail.point.person_name || '-' }}</el-descriptions-item>
        <el-descriptions-item label="部门">{{ detail.point.department || '-' }}</el-descriptions-item>
        <el-descriptions-item label="电话">{{ detail.point.phone || '-' }}</el-descriptions-item>
        <el-descriptions-item label="IP">{{ detail.point.ip_address || '-' }}</el-descriptions-item>
        <el-descriptions-item label="MAC">{{ detail.point.mac_address || '-' }}</el-descriptions-item>
      </el-descriptions>
      <el-table :data="detail.staticLinks" border class="phase2-table">
        <el-table-column prop="link_code" label="静态链路" />
        <el-table-column prop="start_label" label="起点" />
        <el-table-column prop="end_label" label="终点" />
        <el-table-column prop="status" label="状态" />
      </el-table>
      <el-table :data="detail.recentInspections" border class="phase2-table">
        <el-table-column prop="checked_at" label="巡检时间" />
        <el-table-column prop="result" label="结果" />
        <el-table-column prop="inspector" label="巡检人" />
      </el-table>
    </section>
  </main>
</template>
