<script setup lang="ts">
import { Connection, Cpu, Refresh, Search, Tools } from '@element-plus/icons-vue';
import { ElMessage } from 'element-plus';
import { computed, onMounted, reactive, ref } from 'vue';
import http from '../api/http';
import { useAuthStore } from '../stores/auth';

const auth = useAuthStore();
const canOperate = computed(() => ['SUPER_ADMIN', 'ADMIN', 'OPERATOR'].includes(String(auth.user?.role || '').toUpperCase()));
const loading = ref(false);
const switches = ref<Record<string, any>[]>([]);
const ports = ref<Record<string, any>[]>([]);
const macRows = ref<Record<string, any>[]>([]);
const selectedSwitch = ref<Record<string, any>>();
const query = reactive({ keyword: '' });

async function loadSwitches() {
  loading.value = true;
  try {
    const { data } = await http.get('/switches', { params: { current: 1, size: 100, keyword: query.keyword || undefined } });
    switches.value = data.records || [];
    if (!selectedSwitch.value && switches.value.length) {
      selectedSwitch.value = switches.value[0];
      await loadSwitchDetail();
    }
  } finally {
    loading.value = false;
  }
}

async function selectSwitch(row?: Record<string, any>) {
  selectedSwitch.value = row;
  await loadSwitchDetail();
}

async function loadSwitchDetail() {
  if (!selectedSwitch.value?.id) {
    ports.value = [];
    macRows.value = [];
    return;
  }
  const [portResponse, macResponse] = await Promise.all([
    http.get(`/switches/${selectedSwitch.value.id}/ports`),
    http.get(`/switches/${selectedSwitch.value.id}/mac-table`, { params: { limit: 100 } })
  ]);
  ports.value = portResponse.data.records || [];
  macRows.value = macResponse.data.records || [];
}

async function pollSwitch(row: Record<string, any>) {
  const { data } = await http.post(`/switches/${row.id}/poll`);
  ElMessage.success(`SNMP 采集完成：端口 ${data.ports}，MAC ${data.macs}`);
  selectedSwitch.value = row;
  await loadSwitchDetail();
}

async function discoverSwitch(row: Record<string, any>) {
  const { data } = await http.post(`/switches/${row.id}/discover`);
  ElMessage.success(`发现完成：${data.status}`);
  selectedSwitch.value = row;
  await loadSwitchDetail();
}

async function runVct(row: Record<string, any>) {
  const { data } = await http.post(`/switch-ports/${row.id}/vct-test`);
  ElMessage.success(`VCT 检测已记录：${data.status || data.result_status || '完成'}`);
}

function statusTag(status: string) {
  const value = String(status || '').toUpperCase();
  if (['ONLINE', 'UP', 'ACTIVE', 'NORMAL'].includes(value)) {
    return 'success';
  }
  if (['OFFLINE', 'DOWN', 'FAILED', 'ERROR'].includes(value)) {
    return 'danger';
  }
  return 'warning';
}

onMounted(loadSwitches);
</script>

<template>
  <section class="page-block switch-ops" v-loading="loading">
    <div class="page-toolbar">
      <div aria-hidden="true"></div>
      <div class="toolbar-actions">
        <el-input v-model="query.keyword" class="map-select" placeholder="搜索交换机编码 / 名称 / IP" clearable @keyup.enter="loadSwitches">
          <template #prefix>
            <el-icon><Search /></el-icon>
          </template>
        </el-input>
        <el-button type="primary" :icon="Refresh" @click="loadSwitches">刷新</el-button>
      </div>
    </div>

    <el-row :gutter="16">
      <el-col :span="10">
        <el-table :data="switches" border stripe table-layout="fixed" highlight-current-row @current-change="selectSwitch">
          <el-table-column prop="switch_code" label="编码" min-width="120" />
          <el-table-column prop="switch_name" label="名称" min-width="140" />
          <el-table-column prop="mgmt_ip" label="管理 IP" min-width="120" />
          <el-table-column prop="online_status" label="状态" width="96">
            <template #default="{ row }">
              <el-tag :type="statusTag(row.online_status)">{{ row.online_status }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column v-if="canOperate" label="操作" width="190" fixed="right">
            <template #default="{ row }">
              <el-button size="small" :icon="Search" @click="discoverSwitch(row)">发现</el-button>
              <el-button size="small" :icon="Cpu" @click="pollSwitch(row)">采集</el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-col>

      <el-col :span="14">
        <el-tabs>
          <el-tab-pane label="端口状态">
            <el-table :data="ports" border stripe table-layout="fixed" max-height="520">
              <el-table-column prop="if_index" label="ifIndex" width="90" />
              <el-table-column prop="if_name" label="端口" min-width="130" />
              <el-table-column prop="if_descr" label="描述" min-width="160" />
              <el-table-column prop="admin_status" label="管理" width="90">
                <template #default="{ row }">
                  <el-tag :type="statusTag(row.admin_status)">{{ row.admin_status }}</el-tag>
                </template>
              </el-table-column>
              <el-table-column prop="oper_status" label="运行" width="90">
                <template #default="{ row }">
                  <el-tag :type="statusTag(row.oper_status)">{{ row.oper_status }}</el-tag>
                </template>
              </el-table-column>
              <el-table-column prop="mac_count" label="MAC 数" width="90" />
              <el-table-column prop="last_mac" label="最近 MAC" min-width="150" />
              <el-table-column v-if="canOperate" label="检测" width="110" fixed="right">
                <template #default="{ row }">
                  <el-button size="small" :icon="Tools" @click="runVct(row)">VCT</el-button>
                </template>
              </el-table-column>
            </el-table>
          </el-tab-pane>
          <el-tab-pane label="MAC 表">
            <el-table :data="macRows" border stripe table-layout="fixed" max-height="520">
              <el-table-column prop="snapshot_time" label="采集时间" min-width="160" />
              <el-table-column prop="if_name" label="端口" min-width="130" />
              <el-table-column prop="mac_address" label="MAC" min-width="160" />
              <el-table-column prop="vlan_id" label="VLAN" width="90" />
              <el-table-column prop="source" label="来源" width="100" />
            </el-table>
          </el-tab-pane>
        </el-tabs>
      </el-col>
    </el-row>
  </section>
</template>

<style scoped>
.switch-ops {
  display: grid;
  gap: 16px;
}
</style>
