<script setup lang="ts">
import SppIcon from "../icons/SppIcon.vue"
import { onMounted, ref } from 'vue';
import { useRoute } from 'vue-router';
import http from '../api/http';

const route = useRoute();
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
      </div>
      <el-descriptions :column="1" border>
        <el-descriptions-item label="房间">{{ detail.point.room_name || '-' }}</el-descriptions-item>
        <el-descriptions-item label="房间类型">{{ detail.point.room_type_name || '-' }}</el-descriptions-item>
        <el-descriptions-item label="信息点用途"><SppIcon context="point" :code="detail.point.service_type" :icon-key="detail.point.iconKey" :color="detail.point.color" /> {{ detail.point.service_type_name || '-' }}</el-descriptions-item>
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
    </section>
  </main>
</template>
