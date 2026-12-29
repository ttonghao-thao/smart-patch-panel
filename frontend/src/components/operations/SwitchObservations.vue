<script setup lang="ts">
import MenuLink from '../MenuLink.vue';
import LinkHealth from './LinkHealth.vue';
import { computed, ref, watch } from 'vue';
import http from '../../api/http';
import TrapPackets from './TrapPackets.vue';
import OpsTime from './OpsTime.vue';
import { ElMessageBox, ElMessage } from 'element-plus';
import { trapRejections, type TrapRejection, errorText, useOpsPermissions, type OpsRow } from '../../utils/operations';

const props = defineProps<{ traps?:boolean; switchId?:number; devicePortId?:number }>();
const result = ref<OpsRow>();
const rejection = computed<TrapRejection | undefined>(() => result.value?.receiver?.lastRejection);
const selected = ref<OpsRow>();
const failure = ref('');
function sensor(row: OpsRow, key: string, unit: string) {
  if (!row[key]) return row.collection_status === 'COMPLETE' ? '不支持' : '暂无有效值';
  try {
    const entries = Object.entries(JSON.parse(row[key]));
    return entries.map(([index,value]) => (entries.length > 1 ? '#' + index + ' ' : '') + value + unit).join(' / ');
  } catch { return '暂无有效值'; }
}
const {canConfigure} = useOpsPermissions();
async function interval(row: OpsRow) {
  try {
    const {value} = await ElMessageBox.prompt('30 至 86400 秒，0 继承全局设置', '设备采集周期', {
      inputValue:String(row.poll_seconds ?? 0), inputValidator:s => /^\d+$/.test(s) && (+s === 0 || +s >= 30 && +s <= 86400)
    });
    await http.put('/nms/observations/'+row.id+'/interval',null,{params:{seconds:Number(value)}});
    row.poll_seconds = Number(value) || null;
    ElMessage.success('已更新采集周期');
  } catch (e) {
    if (e !== 'cancel' && e !== 'close') ElMessage.error(errorText(e));
  }
}
const fields = { online:'在线', offline:'离线', unknown:'未知或过期', ports:'监控端口', abnormal:'异常端口', suspect:'疑似私接', alerts:'活跃告警' };
const labels:Record<string,string> = { DISABLED:'未启用', ERROR:'启动失败', LISTENING:'监听中', PENDING:'待复查', UNVERIFIED:'未通过校验',
  REVIEWED:'已复查', UNKNOWN:'未知', COMPLETE:'完整', PARTIAL:'部分采集', FAILED:'失败', STALE:'已过期' };
watch(() => [props.traps,props.switchId,props.devicePortId], (_,__,cleanup) => {
  const request = new AbortController();
  result.value = undefined;
  failure.value = '';
  let busy = false;
  async function load() {
    if (busy) return;
    busy = true;
    try {
      const endpoint = props.traps ? '/traps' : props.devicePortId ? '/trend' : '';
      const {data} = await http.get('/nms/observations'+endpoint, { signal:request.signal,
        params:{switchId:props.switchId,devicePortId:props.devicePortId} });
      if (!request.signal.aborted) {
        result.value = Array.isArray(data) ? {rows:data} : data;
        failure.value = '';
      }
    } catch (error) {
      if (!request.signal.aborted) failure.value = errorText(error);
    } finally { busy = false; }
  }
  void load();
  const timer = window.setInterval(load,15000);
  cleanup(() => { request.abort(); window.clearInterval(timer); });
},{immediate:true});
</script>
<template>
  <section class="observation">
    <p v-if="failure" role="alert">{{ failure }}<template v-if="result">，已显示的数据可能过期</template></p>
    <template v-if="result">
      <template v-if="devicePortId">
        <h3>端口性能 · 最近 24 次采集</h3>
        <el-table :data="result.rows" max-height="250" size="small" empty-text="暂无历史样本">
          <el-table-column label="时间" min-width="148"><template #default="{row}"><OpsTime :value="row.sampled_at"/></template></el-table-column>
          <el-table-column v-for="(name,key) in {speed_mbps:'速率 Mbps',utilization:'利用率 %',errors_per_sec:'错误 / 秒'}" :key="key" :label="name" min-width="112" align="right">
            <template #default="{row}">{{row[key] ?? '—'}}</template>
          </el-table-column>
        </el-table>
      </template>
      <template v-else-if="traps">
        <el-drawer v-if="canConfigure && selected" :model-value="true" title="Trap 报文明细" size="min(920px, 96vw)" append-to-body @close="selected = undefined">
          <TrapPackets :groups="selected.packet_groups" :oid="selected.oid" />
        </el-drawer>
        <div class="line">
          <strong>UDP · {{labels[result.receiver.state]}}</strong>
          <span v-if="result.receiver.state === 'LISTENING'">交换机发送到 {{ result.receiver.address }} UDP {{ result.receiver.port }}，版本和团体字须与采集目标一致</span>
          <span v-else-if="result.receiver.state === 'DISABLED'">Linux 部署在 .env 取消 COMPOSE_FILE=docker-compose.yml:compose.trap.yml 的注释，APP_NMS_TRAP_HOST_IP 填宿主管理网 IP，重新部署。默认 UDP 1162。</span>
          <span v-else>请检查管理网 IPv4 地址和 UDP 端口占用</span><span>队列 {{result.receiver.queued}}</span>
          <span>累计拒收 {{result.receiver.rejected}}</span><span>丢弃 {{result.receiver.dropped}}</span><span>处理失败 {{result.receiver.failed}}</span>
          <span>聚合窗口 {{result.window}} 秒 · 最近 100 组</span>
        </div>
        <div v-if="rejection?.source" class="line">
          <strong>最近拒收</strong><OpsTime :value="rejection.time" />
          <span>{{ rejection.source }} · {{ rejection.version }}</span>
          <span>{{ trapRejections[rejection.reason] || rejection.reason }}</span>
        </div>
        <el-table :data="result.rows" max-height="560" empty-text="暂无接收记录">
          <el-table-column type="expand"><template #default="{row}">
            <LinkHealth v-if="row.trap_id" :filter="{trapId:Number(row.trap_id)}" />
            <pre>{{row.oid}} · {{row.bindings}}</pre></template></el-table-column>
          <el-table-column label="最后收到" min-width="170"><template #default="{row}"><OpsTime :value="row.last_seen_at"/></template></el-table-column>
          <el-table-column label="来源" min-width="148"><template #default="{row}">
            <MenuLink keep-text v-if="row.switch_id" :to="{path:'/nms/switch-ops',query:{switchId:row.switch_id}}">{{row.switch_name}}</MenuLink>
            <div>{{row.source_ip}}</div></template></el-table-column>
          <el-table-column prop="version" label="版本" width="76" />
          <el-table-column label="事件" min-width="150">
            <template #default="{row}">{{row.event_type === 'PRIVATE' ? '厂商私有 · 未映射' : row.event_type}}</template>
          </el-table-column>
          <el-table-column v-if="canConfigure" label="参数" width="100">
            <template #default="{row}">
              <el-button v-if="row.packet_groups" link type="primary" @click="selected = row">查看明细</el-button>
              <span v-else>仅摘要</span>
            </template>
          </el-table-column>
          <el-table-column label="ifIndex" min-width="100"><template #default="{row}">{{row.if_index ?? '—'}}</template></el-table-column>
          <el-table-column label="最近端口复查" min-width="150" show-overflow-tooltip>
            <template #default="{row}">{{row.port_check_diagnostic || labels[row.port_check] || row.port_check || '—'}}</template>
          </el-table-column>
          <el-table-column prop="total" label="接收数" min-width="88" align="right" />
          <el-table-column prop="events" label="去重后" min-width="88" align="right" />
          <el-table-column label="处理状态" min-width="112"><template #default="{row}">{{labels[row.state]}}</template></el-table-column>
        </el-table>
      </template>
      <template v-else>
        <div class="metrics">
          <div v-for="(label,key) in fields" :key="key">{{ label }}<b>{{result[key]}}</b></div>
        </div>
        <div class="line">
          <MenuLink to="/nms/traps">Trap · {{labels[result.receiver.state]}}</MenuLink>
          <span>最近成功采集 <OpsTime :value="result.latest"/></span>
          <MenuLink to="/phase2/alerts?active=1">查看活跃告警</MenuLink>
          <details v-if="result.health.length"><summary>设备健康（{{result.health.length}}）</summary>
            <p v-for="s in result.health" :key="s.id">{{s.switch_name}} · {{labels[s.collection_status]}} · 连续无响应 {{s.reach_failures}} · 运行 {{s.ticks == null ? '—' : Math.floor(Number(s.ticks)/6000)+' 分钟'}} · CPU {{sensor(s,'cpu','%')}} · 内存 {{sensor(s,'memory','%')}} · 温度 {{sensor(s,'temperature','℃')}} · {{s.poll_seconds ? s.poll_seconds+' 秒' : '全局周期'}}
              <span v-if="s.last_poll_diagnostic"> · {{ s.last_poll_diagnostic }}</span>
              <el-button v-if="canConfigure" link type="primary" @click="interval(s)">调整周期</el-button>
            </p>
          </details>
        </div>
      </template>
    </template>
  </section>
</template>
<style scoped>
.observation {min-width:0;font-size:13px}
.metrics {display:grid;grid-template-columns:repeat(auto-fit,minmax(94px,1fr));gap:10px}
.metrics div {padding:12px 16px;background:var(--el-fill-color-blank);border:1px solid var(--el-border-color-light);border-radius:8px;color:var(--el-text-color-secondary)}
b {display:block;font-size:24px;margin-top:6px;color:var(--el-text-color-primary)}
.line {display:flex;align-items:baseline;gap:18px;flex-wrap:wrap;padding:12px 0}
a,summary {color:var(--el-color-primary);cursor:pointer}
pre {white-space:pre-wrap;overflow-wrap:anywhere;padding:0 20px}
</style>
