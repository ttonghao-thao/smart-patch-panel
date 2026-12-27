<script setup lang="ts">
import { linkLabel } from '../utils/linkHealth';
import MenuLink from './MenuLink.vue';
import { computed, ref, watch, onUnmounted } from 'vue'
import { ElMessage } from 'element-plus'
import { canView } from '../utils/menuAccess';
import { useAuthStore } from '../stores/auth'
import { errorText, readJson } from '../utils/operations'
import type { Observation } from '../utils/mib'
import http from '../api/http'
import OpsTime from './operations/OpsTime.vue'
const props=defineProps<{pointId?:number;devicePortId?:number;ip?:string;compact?:boolean}>()
const auth=useAuthStore()
const port=ref<Record<string,any>>({})
const attributes = computed(() => readJson(port.value.attributes))
const emit = defineEmits<{ vlan: [value: { pvid: number; observedAt?: string; fresh: boolean } | undefined] }>()
watch(port, row => {
  if (props.compact) emit('vlan', attributes.value.pvid == null ? undefined : {
    pvid: attributes.value.pvid, observedAt: row.observed_at, fresh: !!row.fresh
  })
})
const attributeNames: Record<string, string> = {
  pvid: '默认 VLAN', ifMac: '接口自身 MAC', alias: '接口别名', egress: '出口 VLAN',
  untagged: '无标签 VLAN', staticEgress: '静态出口 VLAN', bridgePort: '网桥端口',
  entity: '实体索引', entityName: '实体名称'
}
const rows=ref<Observation[]>([])
const busy=ref(false), history=ref(false), failure=ref(''), page=ref(1), total=ref(0)
let request:AbortController|undefined
async function load(recheck=false) {
  request?.abort()
  const controller=request=new AbortController()
  const signal=controller.signal
  busy.value=true
  failure.value=''
  rows.value=[]
  total.value=0
  const sw=port.value.switch_id
  port.value={}
  try {
    if(recheck && sw) {
      const result=await http.post('/switches/'+sw+'/poll',null,{signal,timeout:120000})
      if(result.data.diagnostic) ElMessage.warning(result.data.diagnostic)
    }
    if(!props.ip) {
      const result=await http.get('/nms/mib/port',{signal,params:{pointId:props.pointId,devicePortId:props.devicePortId}})
      if(signal.aborted) return
      port.value=result.data[0]||{}
      if(!port.value.device_port_id) return
    }
    const result=await http.get('/nms/mib/observations',{signal,params:{ip:props.ip,devicePortId:port.value.device_port_id,history:history.value,current:page.value,size:10}})
    if(!signal.aborted) { rows.value=result.data.records; total.value=result.data.total }
  } catch(e) { if(!signal.aborted) failure.value=errorText(e) }
  finally { if(!signal.aborted) busy.value=false }
}
watch(()=>[props.pointId,props.devicePortId,props.ip],()=>{page.value=1;history.value=false;void load()},{immediate:true})
onUnmounted(()=>request?.abort())
</script>
<template>
  <section v-loading="busy" class="mib-evidence">
    <el-alert v-if="failure" type="error" :title="failure" />
    <template v-if="!ip">
      <p v-if="compact">MIB 观测时间　<OpsTime :value="port.observed_at" /></p>
      <template v-else>
        <strong>物理台账</strong>
        <p>{{ port.location || port.port_name || '未找到活动规划' }} · {{ port.rfid === 'NOT_APPLICABLE' ? '直连信息点' : 'RFID ' + (port.rfid ? linkLabel(port.rfid) : '无有效证据') }}</p>
        <strong>网络观测</strong>
        <p>{{ port.mgmt_ip || '管理 IP 未获取' }} / {{ port.if_name || '未绑定接口' }}</p>
        <p>管理 / 运行 {{ port.admin_status || '—' }} / {{ port.oper_status || '—' }} · {{ port.speed ?? '—' }} Mbps · MAC {{ port.mac_count ?? '—' }} · <OpsTime :value="port.observed_at" /></p>
      </template>
      <p v-if="!port.fresh" class="warning">观测缺失、过期或覆盖不完整，不能确认接入位置</p>
      <details v-if="port.attributes || port.if_index != null" :open="compact" class="detail-fold"><summary>接口属性</summary>
        <p>ifIndex {{ port.if_index ?? '—' }} · {{ port.binding_method }}</p>
        <p v-for="(value,key) in attributes" :key="key">{{ compact ? attributeNames[key] || key : key }} · {{ Array.isArray(value)?value.join(', '):value }}</p>
      </details>
      <p v-for="n in JSON.parse(port.neighbors||'[]')" :key="n.index">LLDP · {{ n.name || n.chassis }} / {{ n.remotePort }} {{ n.management }}</p>
      <details v-if="port.coverage"><summary>冲突与缺失检查</summary>
        <p v-for="(item,key) in JSON.parse(port.coverage)" :key="key">{{ key }} · {{ item.status }} {{ item.reason }}</p>
      </details>
      <el-button v-if="port.switch_id && auth.canWrite && canView(auth.user, '/nms/topology')" :disabled="busy" link type="primary" @click="load(true)">刷新交换机观测</el-button>
      <MenuLink v-if="port.planned_link_id" :to="{path:'/nms/link-health',query:{linkId:port.planned_link_id}}">复核规划</MenuLink>
    </template>
    <div class="tools"><strong>终端证据 · {{ total }}</strong>
      <el-switch v-model="history" active-text="含历史" @change="page=1;load()" />
      <el-button link @click="load()">重新查询</el-button>
    </div>
    <p v-if="!busy&&!rows.length">未获取可关联的终端观测</p>
    <article v-for="r in rows" :key="r.id">
      <MenuLink keep-text :to="{path:'/nms/mac-monitor',query:{mac:r.mac_address}}">{{ r.mac_address }}</MenuLink>
      <span>{{ r.attachment }} · 登记角色 {{ r.registered_mode || '未知' }}</span>
      <p v-if="r.ip_conflict" class="warning">同域 IP 近期对应多个 MAC，需复核</p>
      <p>{{ r.location || r.switch_name }} / {{ r.if_name }} · 管理 IP {{ r.switch_mgmt_ip }}</p>
      <p>终端 IP {{ r.endpoint_ips || '未获取' }} · {{ r.network_scope || '域未知' }} · VLAN {{ r.vlan_id ?? (r.vlan_candidates?'候选 '+r.vlan_candidates:'未知') }}</p>
      <details><summary>FDB #{{ r.id }} · <OpsTime :value="r.snapshot_time" /></summary>
        <p v-for="n in JSON.parse(r.evidence||'[]')" :key="n.id">{{ n.origin || n.source }} #{{ n.id }} · {{ n.switchId?'交换机 #'+n.switchId:'网关 #'+n.accessId }} · {{ n.ip }} / ifIndex {{ n.ifIndex }} · {{ n.type===4?'静态':'动态' }} / {{ n.state===2?'stale（不能证明在线）':n.state ?? '状态未知' }} · <OpsTime :value="n.observedAt" /></p>
      </details>
      <MenuLink :to="{path:'/nms/topology',query:{q:r.mac_address}}">查看拓扑</MenuLink>
      <MenuLink v-if="r.info_point_id" :to="{path:'/info-points',query:{infoPointId:r.info_point_id}}">信息点</MenuLink>
    </article>
    <el-pagination v-if="total>10" v-model:current-page="page" small layout="prev, pager, next" :page-size="10" :total="total" @current-change="load()" />
  </section>
</template>
<style scoped>
.mib-evidence {padding:12px;background:var(--el-fill-color-light);border-radius:8px;line-height:1.65;overflow-wrap:anywhere;max-height:55vh;overflow:auto}
.tools {display:flex;align-items:center;gap:12px;flex-wrap:wrap}
p {margin:4px 0 8px}
article {border-top:1px solid var(--el-border-color);padding:8px 0}
a {margin-right:10px;color:var(--el-color-primary)}
.warning {color:var(--el-color-warning-dark-2)}
</style>
