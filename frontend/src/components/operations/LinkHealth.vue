<script setup lang="ts">
import { isPassivePanelType } from '../../utils/panelModel';
import MenuLink from '../MenuLink.vue';
import { onUnmounted, ref, watch } from 'vue';
import http from '../../api/http';
import { healthLabels, linkLabel, type LinkFilter, type LinkPage } from '../../utils/linkHealth';
import RfidStatus from '../rack/RfidStatus.vue';
import OpsTime from './OpsTime.vue';
import OpsPagination from './OpsPagination.vue';
import { errorText } from '../../utils/operations';

const props = defineProps<{ filter?: LinkFilter }>();
const result = ref<LinkPage>();
const current = ref(1);
const size = ref(props.filter ? 10 : 20);
const status = ref('');
const search = ref('');
const query = ref('');
const retry = ref(0);
const failure = ref('');
const tick = window.setInterval(() => {
  if (!document.hidden && result.value) retry.value++;
}, 30000);
onUnmounted(() => window.clearInterval(tick));
function refresh() {
  query.value = search.value.trim();
  current.value = 1;
  retry.value++;
}
watch(() => [JSON.stringify(props.filter), status.value, size.value], () => { current.value = 1; });
watch([() => JSON.stringify(props.filter), status, current, size, query, retry], (values, previous, cleanup) => {
  const controller = new AbortController();
  cleanup(() => controller.abort());
  if (values.slice(0,5).some((value,i) => value !== previous[i])) result.value = undefined;
  failure.value = '';
  if (props.filter && !Object.values(props.filter).some(id => Number.isSafeInteger(id) && id > 0)) return;
  http.get<LinkPage>('/link-health', {
    params: { ...props.filter, status: status.value, q: query.value, current: current.value, size: size.value },
    signal: controller.signal
  }).then(({ data }) => { if (!controller.signal.aborted) result.value = data; })
    .catch(error => { if (!controller.signal.aborted) failure.value = '链路诊断读取失败，' + errorText(error); });
}, { immediate: true });
</script>

<template>
  <slot :result="result" :failure="failure" :refresh="refresh">
  <section class="link-health" aria-label="链路诊断">
    <div class="line">
      <strong>链路诊断</strong>
      <template v-if="!filter || filter.dtuId">
        <el-input v-model="search" clearable placeholder="位置、设备或信息点" maxlength="160" @keyup.enter="refresh" @clear="refresh" />
        <el-select v-model="status" clearable placeholder="全部状态">
          <el-option v-for="(label, key) in healthLabels" :key="key" :label="label" :value="key" />
        </el-select>
      </template>
      <el-button link type="primary" @click="refresh">{{ failure ? '重试' : '刷新' }}</el-button>
    </div>
    <p v-if="failure" role="alert">{{ failure }}</p>
    <template v-else-if="result">
      <div v-for="a in result.alerts" :key="a.id" class="line">
        <MenuLink keep-text :to="{path:'/phase2/alerts',query:{alertId:a.id}}">
          {{ a.parent_alert_id ? '关联告警' : result.alerts.length > 1 ? '主告警' : '告警' }} #{{ a.id }} · {{ a.title }}
        </MenuLink>
        {{ a.lifecycle_status }}
        <span v-if="a.recovered_at">恢复于 <OpsTime :value="a.recovered_at" /></span>
      </div>
      <p v-for="entry in result.history" :key="entry.planned_link_id">
        事件发生时 · #{{ entry.planned_link_id }} {{ entry.location }} · {{ linkLabel(entry.diagnosis) }}
        <OpsTime :value="entry.observed_at" /> · 规划版本 <OpsTime :value="entry.plan_version" />
        <span v-if="entry.port_check_diagnostic"> · {{ entry.port_check_diagnostic }}</span>
      </p>
      <p v-if="!result.rows.length">暂无匹配的当前规划链路</p>
      <details v-for="row in result.rows" :key="row.planned_link_id" :open="!!filter && !filter.alertId && result.rows.length === 1">
        <summary>
          <el-tag :type="({FAULT:'danger', WARNING:'warning', NORMAL:'success', UNKNOWN:'info'} as const)[row.status]">{{ linkLabel(row.status) }}</el-tag>
          <span v-if="row.registered_count">登记接入 {{ row.registered_count }} 台</span>
          #{{ row.planned_link_id }} · {{ row.location }}
          <span v-if="row.cross_rack">跨柜规划 · {{ row.switch_path }} → {{ row.panel_path }}</span>
          <span v-if="isPassivePanelType(row.panel_type)">普通配线架 · {{ row.wiring_confirmed_at ? '已人工确认' : row.info_point_id ? '待人工确认' : '待绑定信息点' }}</span>
          <span v-else-if="row.link_domain">{{ row.port_b_id ? '实控 DTU' : '直连默认域' }} {{ row.link_domain }}</span>
          <span><template v-if="!isPassivePanelType(row.panel_type)">管理 {{ linkLabel(row.evidence.management) }} · </template>业务 {{ linkLabel(row.evidence.business) }}</span>
          <strong>{{ linkLabel(row.evidence.diagnosis) }}</strong>
        </summary>
        <div class="line">
          <MenuLink :to="{path:'/racks',query:{rackId:row.rack_id,portId:row.port_a_id}}">定位机柜</MenuLink>
          <MenuLink v-if="row.cross_rack" :to="{path:'/racks',query:{rackId:row.panel_rack_id,portId:row.port_b_id}}">定位配线架</MenuLink>
          计算于 <OpsTime :value="row.computed_at" />
        </div>
        <div class="metrics">
          <MenuLink v-if="row.info_point_id" :to="{path:'/info-points',query:{infoPointId:row.info_point_id}}">信息点接入详情</MenuLink>
          <div v-if="isPassivePanelType(row.panel_type)">
            <template v-if="row.wiring_confirmed_at">接线确认 · {{ row.wiring_confirmed_by }} <OpsTime :value="row.wiring_confirmed_at" /></template>
            <template v-else-if="!row.info_point_id">请先在机柜管理中绑定信息点</template>
            <template v-else>请在机柜管理中核对接线并确认</template>
          </div>
          <div v-else-if="row.port_b_id">RFID · <RfidStatus :state="row.rfid?.displayStatus ?? row.evidence.rfid" />
            <template v-if="row.rfid">{{ row.rfid.uid }} <OpsTime v-if="row.rfid.sampledAt" :value="new Date(row.rfid.sampledAt).toISOString()" /></template>
            <template v-else>{{ row.evidence.uid }} <OpsTime :value="row.evidence.panel_observed_at" /></template></div>
          <div v-else>直连信息点</div>
          <div>交换机端口{{ row.evidence.switch_port_id ? ' #' + row.evidence.switch_port_id : '（暂无 SNMP 端口记录）' }} · {{ linkLabel(row.evidence.business) }} <OpsTime :value="row.evidence.last_poll_time" /></div>
          <div>登记 MAC · {{ row.evidence.expected_mac || '—' }} · {{ linkLabel(row.evidence.terminal) }}
            <span v-if="row.evidence.lost_event_id">事件 #{{ row.evidence.lost_event_id }}</span>
          </div>
          <div>质量 · {{ linkLabel(row.evidence.quality) }}</div>
        </div>
        <details>
          <summary>质量基线、候选端口与 VCT</summary>
          <div>协商 / 基线 {{ row.evidence.speed_mbps ?? '—' }} / {{ row.evidence.baseline_mbps ?? '—' }} Mbps · CRC 增量 {{ row.evidence.crc_delta ?? '—' }}</div>
          <div>最近 VCT · {{ row.evidence.vct || '无记录' }} <OpsTime v-if="row.evidence.test_time" :value="row.evidence.test_time" /></div>
        <p v-if="row.evidence.candidates?.length">候选交换机端口 · {{ (row.evidence.candidate_names || row.evidence.candidates).join('、') }}，仅供人工核对</p>
        </details>
        <details v-if="row.timeline?.length" :open="!!filter?.alertId">
          <summary>诊断时间线 · {{ row.timeline.length }}</summary>
        <div v-for="e in row.timeline" :key="e.id" class="line evidence">
          <OpsTime :value="e.observed_at" /> {{ linkLabel(e.diagnosis) }}
          <span v-if="e.fact_id">RFID #{{ e.fact_id }} {{ e.uid }}</span>
          <span v-if="e.trap_id">Trap #{{ e.trap_id }} · 定向复查 {{ e.port_check_diagnostic || (e.port_check ? linkLabel(e.port_check) : '暂无结果') }} <OpsTime v-if="e.checked_at" :value="e.checked_at" /></span>
          <span v-if="e.mac_event_id">MAC #{{ e.mac_event_id }} {{ e.mac }} · 候选 {{ e.candidates.join('、') }}</span>
        </div>
        </details>
      </details>
      <OpsPagination v-if="result.total > 10" v-model:current="current" v-model:size="size" :total="result.total" />
    </template>
    <span v-else>正在读取诊断…</span>
  </section>
  </slot>
</template>

<style scoped>
.link-health { min-width:0; padding:12px; color:var(--el-text-color-primary); background:var(--el-bg-color); border:1px solid var(--el-border-color-light); border-radius:8px; font-size:13px; overflow-wrap:anywhere; }
.line, .metrics { display:flex; align-items:center; flex-wrap:wrap; gap:8px 16px; padding:6px 0; }
.metrics > div { flex:1 1 240px; padding:8px; background:var(--el-fill-color-light); border-radius:4px; }
.el-input { width:220px; }
.el-select { width:130px; }
details, .evidence { border-top:1px solid var(--el-border-color-lighter); }
summary { cursor:pointer; line-height:2; padding:8px 0; }
summary span, summary strong { display:inline-block; margin-inline:6px; }
</style>
