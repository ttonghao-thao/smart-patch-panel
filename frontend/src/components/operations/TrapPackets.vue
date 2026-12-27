<script setup lang="ts">
import { ref, watch } from 'vue';
import http from '../../api/http';
import OpsTime from './OpsTime.vue';

interface Binding {
  oid: string;
  name?: string;
  syntax: string;
  tag: number;
  value?: string;
  hex?: string;
  meaning?: string;
}
interface Packet {
  packet_id: string;
  received_at: string;
  detail: string;
}
const props = defineProps<{ groups: string; oid: string }>();
const ids = props.groups.split(',');
const group = ref(ids[0]);
const packets = ref<(Packet & { parsed: { header: Record<string,string | number>; bindings: Binding[] } })[]>([]);
const loading = ref(false);
const failed = ref(false);
const before = ref<string>();
const nextBefore = ref<string>();
const retry = ref(0);
watch([group,before,retry], async (_,__,cleanup) => {
  const request = new AbortController();
  cleanup(() => request.abort());
  loading.value = true;
  failed.value = false;
  nextBefore.value = undefined;
  packets.value = [];
  try {
    const { data } = await http.get<{ rows: Packet[]; nextBefore?: string }>('/nms/observations/traps/'+group.value+'/packets', {
      signal: request.signal, params: { before: before.value }
    });
    if (request.signal.aborted) return;
    packets.value = data.rows.map(packet => ({ ...packet, parsed: JSON.parse(packet.detail) }));
    nextBefore.value = data.nextBefore;
  } catch {
    if (!request.signal.aborted) failed.value = true;
  } finally {
    if (!request.signal.aborted) loading.value = false;
  }
}, { immediate: true });
</script>

<template>
  <section v-loading="loading" class="packets">
    <strong>事件 OID · {{ oid }}</strong>
    <p>按接收时间倒序排列，原始参数可能包含敏感信息。</p>
    <el-select v-model="group" aria-label="去重事件" @change="before = undefined">
      <el-option v-for="id in ids" :key="id" :value="id" :label="'去重事件 #'+id" />
    </el-select>
    <p v-if="failed" role="alert">读取失败 <el-button link type="primary" @click="retry++">重试</el-button></p>
    <p v-else-if="!loading && !packets.length">无可用明细，记录可能已过保留期。</p>
    <article v-for="packet in packets" :key="packet.packet_id">
      <h4>#{{packet.packet_id}} · <OpsTime :value="packet.received_at" /></h4>
      <span v-for="(value,key) in packet.parsed.header" :key="key">{{key}} = {{value}}　</span>
      <el-table :data="packet.parsed.bindings" size="small" empty-text="无变量">
        <el-table-column type="index" width="50" />
        <el-table-column label="参数 / 数字 OID" min-width="180">
          <template #default="{row}"><b>{{row.name}}</b><div>{{row.oid}}</div></template>
        </el-table-column>
        <el-table-column label="类型" min-width="110">
          <template #default="{row}">{{row.syntax}} ({{row.tag}})</template>
        </el-table-column>
        <el-table-column label="原始值 / 标准释义" min-width="210">
          <template #default="{row}">
            {{ row.meaning }}
            <details><summary>原始参数</summary>
              <code>{{row.value ?? '二进制'}}</code>
            <div v-if="row.hex != null">HEX · <code>{{row.hex || '空字节串'}}</code></div>
            </details>
          </template>
        </el-table-column>
      </el-table>
    </article>
    <el-button v-if="before" @click="before = undefined">回到最新</el-button>
    <el-button v-if="nextBefore" @click="before = nextBefore">更早的报文</el-button>
  </section>
</template>

<style scoped>
.packets { overflow-wrap:anywhere; min-height:150px }
article { margin:20px 0 }
code { white-space:pre-wrap; word-break:break-all }
</style>
