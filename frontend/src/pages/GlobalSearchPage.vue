<script setup lang="ts">
import TypeIcon from "../icons/TypeIcon.vue"
import { Search } from '@element-plus/icons-vue';
import { onMounted, ref } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import http from '../api/http';

const router = useRouter();
const route = useRoute();
const keyword = ref('');
const results = ref<Record<string, any>[]>([]);
const loading = ref(false);

async function search() {
  if (!keyword.value) {
    return;
  }
  loading.value = true;
  try {
    const { data } = await http.get('/search/global', { params: { keyword: keyword.value } });
    results.value = data.records;
  } finally {
    loading.value = false;
  }
}

function locate(row: Record<string, any>) {
  if (row.type === 'INFO_POINT') {
    router.push({ path: '/building-workbench', query: { pointId: row.id, floorId: row.floor_id } });
  }
}

onMounted(() => {
  if (route.query.keyword) {
    keyword.value = String(route.query.keyword);
    search();
  }
});
</script>

<template>
  <section class="page-block">
    <div class="page-toolbar">
      <div aria-hidden="true"></div>
      <div class="toolbar-actions">
        <el-input v-model="keyword" placeholder="输入关键词" class="map-select" @keyup.enter="search" />
        <el-button type="primary" :icon="Search" :loading="loading" @click="search">查询</el-button>
      </div>
    </div>
    <div class="search-hints">
      <span>支持：信息点编号</span>
      <span>姓名</span>
      <span>电话</span>
      <span>部门</span>
      <span>IP</span>
      <span>MAC</span>
    </div>
    <el-table v-loading="loading" :data="results" border stripe>
      <el-table-column prop="type" label="类型" width="130" />
      <el-table-column prop="code" label="编号/IP" />
      <el-table-column label="信息点用途"><template #default="{row}"><TypeIcon v-if="row.type==='INFO_POINT'" point :code="row.service_type" /> {{ row.service_type_name }}</template></el-table-column>
      <el-table-column prop="label" label="名称" />
      <el-table-column label="操作" width="140">
        <template #default="{ row }">
          <el-button size="small" type="primary" :disabled="row.type !== 'INFO_POINT'" @click="locate(row)">地图定位</el-button>
        </template>
      </el-table-column>
      <template #empty>
        <el-empty description="输入关键词后查询资源位置" />
      </template>
    </el-table>
  </section>
</template>
