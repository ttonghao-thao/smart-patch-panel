<script setup lang="ts">
import { Search } from '@element-plus/icons-vue';
import { ElMessage } from 'element-plus';
import { reactive, ref } from 'vue';
import http from '../api/http';
import CrudPage from '../components/CrudPage.vue';
import { resourceConfigs } from './resourceConfigs';

const loading = ref(false);
const form = reactive({ scan_type: 'IP_MAC', target_range: '192.168.1.0/24' });

async function mockScan() {
  loading.value = true;
  try {
    const { data } = await http.post('/scan-jobs/mock', form);
    ElMessage.success(`扫描完成：${data.results.length} 条结果`);
  } finally {
    loading.value = false;
  }
}
</script>

<template>
  <section class="page-block">
    <div class="page-toolbar">
      <div>
        <h2>SNMP / IP-MAC 扫描</h2>
        <p>维护 SNMP 信息并启动 mock IP/MAC 扫描</p>
      </div>
      <div class="toolbar-actions">
        <el-select v-model="form.scan_type" class="map-select">
          <el-option label="Ping 扫描" value="PING" />
          <el-option label="ARP 扫描" value="ARP" />
          <el-option label="MAC 表发现" value="MAC_TABLE" />
          <el-option label="IP/MAC 扫描" value="IP_MAC" />
        </el-select>
        <el-input v-model="form.target_range" class="map-select" />
        <el-button type="primary" :icon="Search" :loading="loading" @click="mockScan">启动扫描</el-button>
      </div>
    </div>
  </section>
  <CrudPage :config="resourceConfigs.snmpProfiles" />
  <CrudPage :config="resourceConfigs.scanJobs" />
  <CrudPage :config="resourceConfigs.scanResults" />
</template>
