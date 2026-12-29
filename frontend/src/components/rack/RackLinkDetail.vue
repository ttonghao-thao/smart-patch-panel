<script setup lang="ts">
import MenuLink from '../MenuLink.vue';
import { computed, ref } from 'vue';
import { Monitor, SetUp, Location } from '@element-plus/icons-vue';
import { rackLabel, type Domains } from '../../types/rackDomains';
import type { PortLink, RackRecord, RackRfid } from '../../types/rackVisualization';
import { linkLabel, type LinkPage } from '../../utils/linkHealth';
import { verificationReasonText } from '../../utils/portOverview';
import RfidStatus from './RfidStatus.vue';
import OpsTime from '../operations/OpsTime.vue';

const props = defineProps<{
  link: PortLink;
  rack: RackRecord;
  sample?: RackRfid | null;
  domains?: Domains;
  result?: LinkPage;
  failure: string;
  mappingLabel: string;
}>();
defineEmits<{ refresh: [] }>();
const passive = computed(() => props.link.verification_state === 'PASSIVE');
const tab = ref(props.link.port_b_id && !passive.value ? 'rfid' : 'switch');
const row = computed(() => props.failure ? undefined : props.result?.rows.find(r => r.planned_link_id === props.link.id));
const evidence = computed(() => row.value?.evidence);
const location = computed(() => {
  const r = props.rack;
  return [r.buildingName, r.floorName, r.roomName, [r.name, r.code].filter(Boolean).join(' · ')].filter(Boolean).join(' / ');
});
const switchLabels = {
  UNBOUND: 'SNMP 端口未绑定', OFFLINE: '交换机离线', STALE: 'SNMP 观测已过期', OBSERVED: '已采集绑定端口状态'
};
function units(start?: number | null, height?: number | null) {
  if (!start) return 'U 位未登记';
  return height && height > 1 ? 'U' + start + ' – U' + (start + height - 1) : 'U' + start;
}
function sameSample(a?: string | null, b?: string | null) {
  // Keep unzoned service wall time distinct from an offset timestamp.
  if (!a || !b) return false;
  const normalize = (value: string) => value.replace(' ', 'T').replace(/\.0+$/, '');
  return normalize(a) === normalize(b);
}
const sampledAt = computed(() => {
  const time = props.sample?.sampledAt;
  return time && Number.isFinite(new Date(time).getTime()) ? new Date(time).toISOString() : undefined;
});
const sameUid = computed(() => !!evidence.value?.uid && evidence.value.uid === props.link.panel_jumper_uid
  && sameSample(evidence.value.panel_observed_at, props.link.panel_observed_at));
const samePort = computed(() => !!evidence.value?.business && evidence.value.business === props.link.switch_oper_status
  && sameSample(evidence.value.last_poll_time, props.link.switch_observed_at));
</script>

<template>
  <article class="selected-link-detail">
    <header>
      <strong>{{ link.switch_device_id }} / {{ link.switch_port_name }} → <template v-if="link.route_device_code">{{ link.route_device_code }} → </template>{{ link.info_point_code || link.panel_device_id || '未绑定信息点' }}</strong>
      <el-tag v-if="link.status" size="small">{{ link.status === 'ACTIVE' ? '规划生效' : link.status }}</el-tag>
      <span>{{ location || row?.location }}</span>
      <el-button link type="primary" @click="$emit('refresh')">{{ failure ? '重试' : '刷新诊断' }}</el-button>
    </header>
    <div class="states">
      <span>业务链路 <b :class="evidence?.business">{{ linkLabel(evidence?.business) }}</b></span>
      <span v-if="passive">接线 <b>{{ link.wiring_confirmed_at ? '已人工确认' : link.info_point_id ? '待人工确认' : '待绑定信息点' }}</b>
        {{ link.wiring_confirmed_by }} <OpsTime v-if="link.wiring_confirmed_at" :value="link.wiring_confirmed_at" />
      </span>
      <span v-else-if="link.port_b_id">RFID 核验 <b><RfidStatus :state="sample?.displayStatus ?? row?.rfid?.displayStatus ?? evidence?.rfid" /></b></span>
      <span v-if="link.port_b_id && !passive">DTU 管理通信 <b :class="evidence?.management">{{ linkLabel(evidence?.management) }}</b></span>
    </div>
    <div class="conclusion" :class="row?.status" aria-live="polite">
      <template v-if="row">
        <strong>统一诊断 {{ linkLabel(row.status) }} · {{ linkLabel(evidence?.diagnosis) }}</strong>
        <span v-if="row.computed_at">诊断计算 <OpsTime :value="row.computed_at" /></span>
        <div v-if="evidence?.business === 'DOWN'">端口 DOWN 无法单独确定物理布线故障。</div>
      </template>
      <span v-else-if="failure" role="alert">{{ failure }}</span>
      <span v-else>{{ result ? '暂无匹配的当前规划链路' : '正在读取诊断…' }}</span>
    </div>

    <div v-if="link.port_b_id && sample?.warning" class="sample-warning">
      端口观测 · {{ sample.warning }} <OpsTime :value="sampledAt" />
    </div>

    <details>
      <summary>规划路径 <span>{{ link.source === 'STATIC' ? '静态导入' : link.source === 'MANUAL' ? '手动创建' : '' }} · 查看端口与位置</span></summary>
      <p v-if="evidence?.switch_port_id">SNMP 端口 #{{ evidence.switch_port_id }}</p>
      <p>链路 #{{ link.id }} · 交换机端口 ID {{ link.switch_port_id ?? '—' }} <template v-if="link.port_b_id"> · 配线架端口 ID {{ link.panel_port_id ?? '—' }}</template></p>
      <p v-if="row?.link_domain && !passive">{{ link.port_b_id ? '实控 DTU' : '直连默认域' }} {{ row.link_domain }}</p>
      <MenuLink v-if="row?.cross_rack" :to="{path:'/racks',query:{rackId:row.panel_rack_id,portId:row.port_b_id}}">定位配线架</MenuLink>
    </details>
    <div class="path" aria-label="规划路径">
      <div>
        <el-icon><Monitor /></el-icon>交换机
        <b>{{ link.switch_device_id || '—' }} / {{ link.switch_port_name || '—' }}</b>
        <small>{{ units(link.switch_start_u, link.switch_u_height) }}</small>
        <small v-if="link.crossRack || row?.cross_rack">{{ rackLabel(domains,link.switchRackId,link.switchRackName) || row?.switch_path }}</small>
      </div>
      <span :class="{unbound: !link.port_b_id && !link.info_point_id}">{{ link.route_device_code ? '途经' : passive ? '普通跳线' : link.port_b_id ? '跳线' : '直连信息点' }}</span>
      <template v-if="link.route_device_code">
        <div>走线设备<b>{{ link.route_device_code }}</b><small>U{{ link.route_start_u }} · 不占用端口</small></div>
        <span>直连</span>
      </template>
      <template v-if="link.port_b_id">
        <div>
          <el-icon><SetUp /></el-icon>{{ passive ? '普通配线架' : '电子配线架' }}
          <b>{{ link.panel_device_id || '—' }} / {{ link.panel_port_name || '—' }}</b>
          <small>{{ units(link.panel_start_u, link.panel_u_height) }}</small>
          <small v-if="link.crossRack || row?.cross_rack">{{ rackLabel(domains,link.panelRackId,link.panelRackName) || row?.panel_path }}</small>
        </div>
        <span :class="{unbound: !link.info_point_id}">{{ link.info_point_id ? '固定布线' : '待绑定' }}</span>
      </template>
      <div>
        <el-icon><Location /></el-icon>信息点
        <b>{{ link.info_point_code || (link.info_point_id ? '#' + link.info_point_id : '未绑定信息点') }}</b>
        <small>{{ [link.info_point_building_name,link.info_point_floor_name,link.info_point_room_name].filter(Boolean).join(' / ') }}</small>
      </div>
    </div>

    <el-tabs v-model="tab">
      <el-tab-pane v-if="link.port_b_id && !passive" label="RFID 核验" name="rfid">
          <dl>
            <dt>台账核验结论</dt><dd :title="link.verification_reason_code">{{ verificationReasonText(link.verification_reason_code) }} <OpsTime v-if="link.verified_at" :value="link.verified_at" /></dd>
            <template v-if="sample">
              <dt>端口实测 UID</dt><dd>{{ sample.physicalStatus === 'UNKNOWN' && sample.sampledAt ? '读取失败' : sample.uid || '—' }} <small>{{ sample.evidenceFresh ? '' : '时效不足' }} <OpsTime :value="sampledAt" /></small></dd>
            </template>
            <template v-if="!sample || sample.uid !== link.mapping_actual_jumper_uid">
              <dt>映射快照实测 UID</dt><dd>{{ link.mapping_actual_jumper_uid || '—' }} <small>采样时间未知</small></dd>
            </template>
            <template v-if="link.panel_jumper_uid || link.panel_observed_at">
              <dt>{{ sameUid ? '核验与诊断 UID' : '台账核验 UID' }}</dt><dd>{{ link.panel_jumper_uid || '—' }} <OpsTime :value="link.panel_observed_at" /></dd>
            </template>
            <template v-if="!sameUid && (evidence?.uid || evidence?.panel_observed_at)">
              <dt>诊断采样 UID</dt><dd>{{ evidence.uid || '—' }} <OpsTime :value="evidence.panel_observed_at" /></dd>
            </template>
            <dt>平台期望 UID</dt><dd>{{ link.mapping_expected_jumper_uid || '未设置' }} <small v-if="link.mapping_version">请求版本 v{{ link.mapping_version }}</small></dd>
            <dt>设备已确认 UID</dt><dd>{{ link.applied_mapping_version ? link.mapping_applied_jumper_uid || '已清除约束' : '尚无设备确认记录' }}
              <small v-if="link.applied_mapping_version">确认版本 v{{ link.applied_mapping_version }} <OpsTime v-if="link.mapping_applied_at" :value="link.mapping_applied_at" /></small>
            </dd>
          </dl>
          <h4>期望映射</h4>
          <dl>
            <dt>控制器</dt><dd>{{ link.dtu_code || link.dtu_id || '未绑定' }}</dd>
            <dt>设备上报</dt><dd>{{ link.raw_dtu_status || '—' }} {{ link.alarm_active ? link.active_alarm_type || '告警中' : '' }}</dd>
            <dt>下发状态</dt><dd>{{ link.mapping_version ? mappingLabel : '未配置' }}</dd>
            <template v-if="link.mapping_sync_status === 'FAILED'">
              <dt>失败原因</dt><dd>{{ link.mapping_last_error_message || '未记录' }} {{ link.mapping_last_error_code }}</dd>
            </template>
          </dl>
          <small>UID 匹配仅表示配线架侧核验通过。<template v-if="link.dtu_id">采用当前 UID 时将重新采集硬件数据并复核变更。</template></small>
      </el-tab-pane>
      <el-tab-pane label="交换机诊断" name="switch">
        <dl>
          <dt>端口观测</dt><dd>{{ link.switch_diagnostic_status ? switchLabels[link.switch_diagnostic_status] : '未知' }}</dd>
          <template v-if="!samePort">
            <dt>统一诊断 · 轮询</dt><dd>业务 {{ linkLabel(evidence?.business) }} <OpsTime :value="evidence?.last_poll_time" /></dd>
          </template>
          <dt>{{ samePort ? '诊断与机柜 SNMP' : '机柜 · SNMP' }}</dt>
          <dd>管理 {{ link.switch_admin_status || '—' }} / 运行 {{ link.switch_oper_status || '—' }} <OpsTime :value="link.switch_observed_at" /></dd>
          <template v-if="link.switch_changed_at">
            <dt>最近观测变化</dt><dd>管理 {{ link.previous_admin_status }} → {{ link.changed_admin_status }}，运行 {{ link.previous_oper_status }} → {{ link.changed_oper_status }} <OpsTime :value="link.switch_changed_at" /></dd>
          </template>
        </dl>
        <p v-if="evidence?.business && link.switch_oper_status && evidence.business !== link.switch_oper_status" class="notice">两处状态不同，请核对采样时间。顶部业务链路来自统一诊断。</p>
        <dl>
          <dt>质量</dt><dd>{{ linkLabel(evidence?.quality) }}</dd>
          <dt>协商速率 / 基线</dt><dd>{{ evidence?.speed_mbps ?? '—' }} / {{ evidence?.baseline_mbps ?? '—' }} Mbps</dd>
          <dt>CRC 增量</dt><dd>{{ evidence?.crc_delta ?? '—' }}</dd>
          <dt>最近 VCT</dt><dd>{{ evidence?.vct || (row ? '无记录' : '未知') }} <OpsTime v-if="evidence?.test_time" :value="evidence.test_time" /></dd>
        </dl>
      </el-tab-pane>
      <el-tab-pane label="终端信息" name="terminal">
        <dl>
          <dt>登记接入</dt><dd>{{ row?.registered_count ?? '—' }} 台</dd>
          <dt>登记 MAC</dt><dd>{{ evidence?.expected_mac || '—' }}</dd>
          <dt>终端观测</dt><dd>{{ linkLabel(evidence?.terminal) }} <OpsTime v-if="evidence?.last_poll_time" :value="evidence.last_poll_time" /> <small v-if="evidence?.lost_event_id">MAC 事件 #{{ evidence.lost_event_id }}</small></dd>
          <dt>候选交换机端口</dt><dd>{{ (evidence?.candidate_names?.length ? evidence.candidate_names : evidence?.candidates)?.join('、') || '—' }}</dd>
        </dl>
        <p v-if="evidence?.candidates?.length">候选端口仅供人工核对。</p>
        <p v-if="evidence?.terminal === 'LOST'">未观测到登记 MAC，无法据此确认终端离线。</p>
        <MenuLink v-if="link.info_point_id" :to="{path:'/info-points',query:{infoPointId:link.info_point_id}}">查看信息点接入详情 ›</MenuLink>
      </el-tab-pane>
      <el-tab-pane label="历史事件" name="history">
        <template v-if="row">
          <p>当前规划版本 · {{ row.timeline.length ? '最多显示最近 10 条' : '暂无事件' }}</p>
          <ol>
            <li v-for="event in row.timeline" :key="event.id">
              <OpsTime :value="event.observed_at" />
              <div>
                <b>{{ linkLabel(event.diagnosis) }}</b>
                <div v-if="event.fact_id">RFID #{{ event.fact_id }} {{ event.uid }}</div>
                <div v-if="event.trap_id">Trap #{{ event.trap_id }} · 定向复查 {{ event.port_check_diagnostic || (event.port_check ? linkLabel(event.port_check) : '暂无结果') }}
                  <OpsTime v-if="event.checked_at" :value="event.checked_at" />
                </div>
                <div v-if="event.mac_event_id">MAC #{{ event.mac_event_id }} {{ event.mac }} <span v-if="event.candidates?.length">· 候选 {{ event.candidates.join('、') }}</span></div>
              </div>
            </li>
          </ol>
        </template>
      </el-tab-pane>
    </el-tabs>
  </article>
</template>

<style scoped>
.selected-link-detail {
  color: var(--el-text-color-primary);
  font-size: 14px;
  overflow-wrap: anywhere;
  line-height: 1.6;
  --muted: var(--el-text-color-regular);
}
header, .states, .conclusion, dd { display: flex; align-items: center; flex-wrap: wrap; gap: 6px 14px; }
header strong { font-size: 21px; }
header span { flex: 1 1 210px; }
header span, small, dt, p, li, .path, .states { color: var(--muted); }
.states { margin: 14px 0; }
.states span { flex: 1 1 auto; }
b { color: var(--el-text-color-primary); }
.states b { margin-left: 6px; font-size: 15px; }
.UP, .ONLINE, .CORRECT { color: #097961; }
.DOWN, .ERROR, .OFFLINE, .UNREACHABLE { color: var(--el-color-danger-dark-2); }
.conclusion, .notice { background: var(--el-fill-color-light); padding: 10px 14px; border-radius: 6px; }
.conclusion { justify-content: space-between; border-left: 3px solid currentColor; }
.conclusion div { width: 100%; }
.NORMAL { background: var(--el-color-success-light-9); color: #097961; }
.WARNING { background: var(--el-color-warning-light-9); color: #945009; }
.FAULT { background: var(--el-color-danger-light-9); color: var(--el-color-danger-dark-2); }
summary { cursor: pointer; margin: 18px 0 10px; font-weight: 600; font-size: 16px; }
summary span { float: right; font-weight: 400; }
summary span, a, .notice { color: var(--el-color-primary); }
.path { display: flex; padding: 14px 8px; border-radius: 8px; background: var(--el-fill-color-light); margin: 10px 0; text-align: center; }
.path div { display: grid; justify-items: center; align-content: start; flex: 1; min-width: 0; gap: 2px; }
.path span { width: 14%; height: 23px; border-bottom: 2px solid #a9bfd9; font-size: 12px; }
.path .unbound { border-style: none none dashed; }
.sample-warning { margin-top: 8px; color: var(--muted); }
.path .el-icon { font-size: 23px; background: var(--el-color-primary-light-9); padding: 8px 14px; box-sizing: content-box; border-radius: 8px; color: var(--el-color-primary); }
.path b, .path small { max-width: 100%; }
.path div, small, summary span, li, .conclusion span { font-size: 13px; }
.path b, li b { font-size: 14px; }
dl { display: grid; grid-template-columns: minmax(100px, 22%) minmax(0, 1fr); gap: 13px 10px; margin: 10px 0 18px; }
dd { margin: 0; justify-content: space-between; }
h4 { border-top: 1px solid var(--el-border-color-light); padding-top: 14px; margin: 0; }
ol { padding: 0; list-style: none; }
li { display: grid; grid-template-columns: 170px 1fr; align-items: start; }
li > div { position: relative; border-left: 2px solid var(--el-border-color-light); padding: 0 0 22px 20px; }
li:last-child > div { border-color: transparent; }
li > div::before { content: ''; position: absolute; top: 6px; left: -6px; width: 10px; height: 10px; border-radius: 50%; background: var(--el-color-primary-light-5); }
li:first-child > div::before { background: var(--el-color-primary); }
:deep(.ops-time) { border: 0; padding: 0; background: none; cursor: copy; font: inherit; font-size: 13px; color: inherit; text-align: left; }
@media (max-width: 580px) {
  .path { flex-direction: column; align-items: center; }
  .path span { width: auto; border: 0; border-left: 2px solid #a9bfd9; padding-left: 6px; margin: 6px; }
  li, dl { grid-template-columns: 1fr; gap: 4px; }
  summary span { float: none; display: block; }
}
</style>
