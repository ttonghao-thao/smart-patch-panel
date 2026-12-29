<script setup lang="ts">
import MenuLink from './MenuLink.vue';
import { computed, ref, watch } from 'vue';
import http from '../api/http';
import OpsTime from './operations/OpsTime.vue';
import { peerLabel, verificationReasonText } from '../utils/portOverview';
import { panelPeer, wiringLabel } from '../utils/switchPort';
import { readApiErrorMessage } from '../utils/apiError';

type Row = Record<string, any>;
const props = defineProps<{ port?: Row; portId?: number }>();
const loaded = ref<Row>();
const port = computed(() => props.port || loaded.value);
const panel = ref<Row>();
const failure = ref('');
const expanded = ref(false);
const sampleTime = computed(() => {
  const value = panel.value?.physicalSample;
  const date = new Date(Number(value));
  return value && Number.isFinite(date.getTime()) ? date.toISOString() : undefined;
});

watch(() => props.portId, async (id, _, cleanup) => {
  loaded.value = undefined;
  failure.value = '';
  if (!id) return;
  const controller = new AbortController();
  cleanup(() => controller.abort());
  try {
    const { data } = await http.get('/port-overview/ports/' + id, { signal: controller.signal });
    if (!controller.signal.aborted) loaded.value = data;
  } catch (error) {
    if (!controller.signal.aborted) failure.value = readApiErrorMessage(error, '规划读取失败');
  }
}, { immediate: true });

watch([port, expanded], async ([source, open], _, cleanup) => {
  panel.value = undefined;
  if (!source) return;
  failure.value = '';
  if (!open || !panelPeer(source)) return;
  const controller = new AbortController();
  cleanup(() => controller.abort());
  try {
    const { data } = await http.get('/port-overview/ports/' + source.plannedPeerPortId, { signal: controller.signal });
    if (controller.signal.aborted) return;
    if (data.deviceType !== 'ELECTRONIC_PATCH_PANEL' || data.plannedPeerPortId !== source.id) {
      failure.value = '配线架关联已变化，请刷新规划。';
    } else panel.value = data;
  } catch (error) {
    if (!controller.signal.aborted) failure.value = readApiErrorMessage(error, '配线架证据读取失败');
  }
});
</script>
<template>
  <section class="switch-plan">
    <h3>规划与核验</h3>
    <template v-if="port">
      <p v-if="port.state === 'DIRECT'">
        <template v-if="port.routeDeviceCode">经 {{ port.routeDeviceCode }} · U{{ port.routeStartU }} → </template>直连信息点 {{ port.infoPointCode }}
      </p>
      <template v-else-if="port.plannedPeerPortId">
        <p>规划对端　{{ peerLabel(port) }}</p>
        <p v-if="port.infoPointCode">信息点　{{ port.infoPointCode }}</p>
        <MenuLink v-if="port.crossRack" :to="{path:'/racks',query:{rackId:port.peerRackId,portId:port.plannedPeerPortId}}">
          跨柜 · {{ port.peerRackName }}
        </MenuLink>
        <p v-if="port.state === 'PASSIVE'">普通配线架 · {{ port.wiringConfirmedAt ? '已人工确认' : port.infoPointCode ? '待人工确认' : '待绑定信息点' }}</p>
        <template v-else-if="panelPeer(port)">
          <p>
            <b :class="{ matched: port.state === 'CORRECT' }">配线架 {{ wiringLabel(port) }}</b>
            <small v-if="port.verifiedAt">　核验于 <OpsTime :value="port.verifiedAt" /></small>
          </p>
          <p v-if="port.state !== 'CORRECT'">{{ verificationReasonText(port.verificationReasonCode) }}</p>
          <small>核验仅限配线架侧，无法据此确认交换机实际插接或业务连通。</small>
          <details @toggle="expanded = ($event.target as HTMLDetailsElement).open">
            <summary>配线架核验证据</summary>
            <template v-if="panel">
              <p>期望 UID　{{ panel.expectedJumperUid || '未配置' }}</p>
              <p v-if="panel.sampleOnline === false || panel.state === 'UNKNOWN'">当前采样不可用，以下为上次记录。</p>
              <p v-if="panel.physicalStatus === 'UNKNOWN' && panel.physicalSample">读取失败</p>
              <p v-else>实测 UID　{{ panel.jumperUid || '暂无读数' }}</p>
              <p>采样时间　<OpsTime v-if="sampleTime" :value="sampleTime" /><span v-else>暂无有效采样</span></p>
              <p>核验依据　{{ verificationReasonText(port.verificationReasonCode) }}</p>
              <MenuLink v-if="panel.rackId && portId" :to="{path:'/racks',query:{rackId:panel.rackId,portId:panel.id,deviceId:panel.deviceDbId}}">在机柜中查看关联配线架</MenuLink>
            </template>
            <p v-else-if="!failure">正在读取配线架证据…</p>
          </details>
        </template>
      </template>
      <p v-else>未配置规划关系</p>
    </template>
    <p v-else-if="!failure">正在读取规划…</p>
    <p v-if="failure" role="alert">{{ failure }}</p>
  </section>
</template>
<style scoped>
.switch-plan { overflow-wrap: anywhere; line-height: 1.6; font-size: 14px; }
h3 { margin: 0 0 8px; font-size: 16px; }
p { margin: 5px 0; }
small { font-size: 13px; color: var(--el-text-color-secondary); }
summary, a { color: var(--el-color-primary); cursor: pointer; margin-top: 8px; }
.matched { color: #147553; }
[role=alert] { color: var(--el-color-danger); }
</style>
