<script setup lang="ts">
import { Refresh, Search, Tools } from '@element-plus/icons-vue';
import { ElMessage } from 'element-plus';
import { computed, onMounted, reactive, ref } from 'vue';
import http from '../api/http';
import { useAuthStore } from '../stores/auth';

const auth = useAuthStore();
const canOperate = computed(() => ['SUPER_ADMIN', 'ADMIN', 'OPERATOR'].includes(String(auth.user?.role || '').toUpperCase()));
const loading = ref(false);
const records = ref<Record<string, any>[]>([]);
const total = ref(0);
const query = reactive({
  switchPortId: undefined as number | undefined,
  current: 1,
  size: 20
});

async function loadHistory() {
  loading.value = true;
  try {
    const { data } = await http.get('/nms-vct/history', {
      params: {
        switchPortId: query.switchPortId || undefined,
        current: query.current,
        size: query.size
      }
    });
    records.value = data.records || [];
    total.value = data.total || 0;
  } finally {
    loading.value = false;
  }
}

async function runManualTest() {
  if (!query.switchPortId) {
    ElMessage.warning('请先输入交换机端口 ID');
    return;
  }
  const { data } = await http.post('/nms-vct/manual', null, { params: { switchPortId: query.switchPortId } });
  ElMessage.success(`VCT 检测完成：${data.result_status || data.status}`);
  await loadHistory();
}

function resultTag(status: string) {
  const value = String(status || '').toUpperCase();
  if (value === 'NORMAL' || value === 'COMPLETED') {
    return 'success';
  }
  if (value === 'UNSUPPORTED') {
    return 'info';
  }
  if (value === 'FAILED' || value.includes('FAULT')) {
    return 'danger';
  }
  return 'warning';
}

onMounted(loadHistory);
</script>

<template>
  <section class="page-block vct-page" v-loading="loading">
    <div class="page-toolbar">
      <div aria-hidden="true"></div>
      <div class="toolbar-actions">
        <el-input-number v-model="query.switchPortId" :min="1" placeholder="交换机端口 ID" />
        <el-button :icon="Search" @click="loadHistory">查询历史</el-button>
        <el-button v-if="canOperate" type="primary" :icon="Tools" @click="runManualTest">手动检测</el-button>
        <el-button :icon="Refresh" @click="loadHistory">刷新</el-button>
      </div>
    </div>

    <el-table :data="records" border stripe table-layout="fixed">
      <el-table-column prop="test_time" label="检测时间" min-width="160" />
      <el-table-column prop="switch_name" label="交换机" min-width="140" />
      <el-table-column prop="if_name" label="端口" min-width="130" />
      <el-table-column prop="trigger_type" label="触发来源" min-width="120" />
      <el-table-column prop="result_status" label="结果" width="120">
        <template #default="{ row }">
          <el-tag :type="resultTag(row.result_status)">{{ row.result_status }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="cable_length_m" label="线缆长度(m)" width="120" />
      <el-table-column prop="fault_distance_m" label="故障距离(m)" width="120" />
      <el-table-column prop="tested_by" label="操作人" width="120" />
    </el-table>

    <div class="pagination-row">
      <el-pagination
        v-model:current-page="query.current"
        v-model:page-size="query.size"
        :page-sizes="[20, 50, 100]"
        layout="total, sizes, prev, pager, next"
        :total="total"
        @current-change="loadHistory"
        @size-change="loadHistory"
      />
    </div>
  </section>
</template>

<style scoped>
.vct-page {
  display: grid;
  gap: 16px;
}
</style>
