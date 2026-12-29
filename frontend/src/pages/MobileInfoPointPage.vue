<script setup lang="ts">
import SppIcon from "../icons/SppIcon.vue"
import { watch, ref } from 'vue';
import { useRoute } from 'vue-router';
import http from '../api/http';

const route = useRoute();
const loading = ref(false);
const detail = ref<any>();

function plannedPath(id: number) {
  return detail.value.passiveLinks?.some((path: { static_link_id?: number }) => path.static_link_id === id);
}

const failure = ref(false);
let request = 0;
async function loadDetail() {
  const current = ++request;
  detail.value = undefined;
  failure.value = false;
  loading.value = true;
  try {
    const { data } = await http.get(`/mobile/info-points/${encodeURIComponent(String(route.params.code))}`);
    if (current === request) detail.value = data;
  } catch {
    if (current === request) failure.value = true;
  } finally {
    if (current === request) loading.value = false;
  }
}

watch(() => route.params.code, loadDetail, { immediate: true });
</script>

<template>
  <main class="mobile-detail-page" v-loading="loading">
    <el-result v-if="failure" title="未能读取信息点" sub-title="请核对二维码或重试">
      <template #extra><el-button @click="loadDetail">重新加载</el-button></template>
    </el-result>
    <section class="mobile-detail-card" v-if="detail">
      <div class="page-toolbar">
        <div>
          <h2>{{ detail.point.code }}</h2>
          <p><span v-if="detail.point.name && detail.point.name !== detail.point.code">{{ detail.point.name }} · </span>{{ detail.point.building_name || '-' }} / {{ detail.point.floor_name || '-' }}</p>
        </div>
      </div>
      <el-descriptions :column="1" border>
        <el-descriptions-item label="房间">{{ detail.point.room_name || '-' }}</el-descriptions-item>
        <el-descriptions-item label="房间类型">{{ detail.point.room_type_name || '-' }}</el-descriptions-item>
        <el-descriptions-item label="信息点用途"><SppIcon context="point" :code="detail.point.service_type" :icon-key="detail.point.iconKey" :color="detail.point.color" /> {{ detail.point.service_type_name || '-' }}</el-descriptions-item>
      </el-descriptions>
      <article v-for="path in detail.routedLinks" :key="path.id">
        <h3>直连走线</h3>
        <p>{{ path.switch_code }} / {{ path.switch_port }} → {{ path.route_device_code }} · U{{ path.route_start_u }} → {{ detail.point.code }}</p>
      </article>
      <article v-for="path in detail.passiveLinks" :key="[path.static_link_id, path.panel_code, path.panel_port].join('/')">
        <h3>普通配线架 · {{ path.wiring_confirmed_at ? '已人工确认' : '待人工确认' }}</h3>
        <p>{{ path.switch_code }} / {{ path.switch_port }} → {{ path.panel_code }} / {{ path.panel_port }} → {{ detail.point.code }}</p>
      </article>
      <article v-for="link in detail.staticLinks" :key="link.link_code">
        <h3>静态台账 · {{ link.link_code }} · {{ link.status === 'ACTIVE' ? '启用' : link.status }}</h3>
        <p v-if="!plannedPath(link.id)">{{ link.start_label || '起点未登记' }} → {{ link.end_label || '终点未登记' }}</p>
      </article>
      <p v-if="!detail.staticLinks?.length && !detail.passiveLinks?.length && !detail.routedLinks?.length">未登记静态链路</p>
      <p v-if="detail.point.ip_address || detail.point.mac_address">台账 {{ [detail.point.ip_address, detail.point.mac_address].filter(Boolean).join(' · ') }}</p>
      <details class="detail-fold" v-if="detail.point.person_name || detail.point.department || detail.point.phone">
        <summary>联系资料</summary>{{ [detail.point.person_name, detail.point.department, detail.point.phone].filter(Boolean).join(' · ') }}
      </details>
    </section>
  </main>
</template>
