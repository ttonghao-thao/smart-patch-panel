<script setup lang="ts">
import MenuLink from './MenuLink.vue';
import MibEvidence from './MibEvidence.vue'
import MibPolicyFields from './MibPolicyFields.vue'
import { policyOf, readPolicy } from '../utils/mib'
import { computed, ref } from 'vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import http from '../api/http';
import { canView } from '../utils/menuAccess';
import { useAuthStore } from '../stores/auth';
import { useBasicData } from '../composables/useBasicData';
import { errorText } from '../utils/operations';
import TypeIcon from '../icons/TypeIcon.vue'
import OpsTime from './operations/OpsTime.vue';

const props = defineProps<{pointCode?: string; pointId?:number; historyOnly?:boolean}>();
const emit=defineEmits<{saved:[]}>();
const auth = useAuthStore();
const admin = computed(() => auth.canWrite && canView(auth.user, '/devices'));
const operate = computed(()=>admin.value);
const catalog = useBasicData('device-types');
const api = '/nms/access';
const modes:Record<string,string> = {UNKNOWN:'未知',TERMINAL:'普通终端',PHONE:'IP 电话',BRIDGE:'桥接',TUNNEL:'隧道',NAT:'NAT',SWITCH:'下级交换机',AC:'AC',AP:'AP'};
const roles = {UNKNOWN:'未知',TERMINAL:'普通终端',PHONE:'电话串接',SWITCH:'下级交换机',AC:'无线控制器',AP:'无线接入点'}
const forwarding = {UNKNOWN:'未知',BRIDGE:'桥接',TUNNEL:'隧道',NAT:'NAT'}
const states:Record<string,string> = {PARTIAL:'覆盖不完整',TIMEOUT:'表读取超时',NOT_AVAILABLE:'表不可用',AUTH_ERROR:'访问视图拒绝',TRANSPORT_ERROR:'SNMP 通信失败，请检查管理网连通性',SNMP_ERROR:'SNMP 读取失败，请检查权限及表支持',DUPLICATE_SOURCE:'全局 AC 已采集该地址',READY:'采集成功',NO_EVIDENCE:'未取得有效记录，请核对表支持与权限',PENDING:'等待采集',STALE:'已过期',DISABLED:'已停用',FAILED:'采集失败，请核对 SNMP 访问、只读权限及表支持',CREDENTIAL_ERROR:'凭据读取失败，请核对密钥'};
type Row = Record<string,any>;
const visible = ref(false), editing = ref(false), configuring = ref(false), busy = ref(false);
const devices = ref<Row[]>([]), events = ref<Row[]>([]), points = ref<Row[]>([]);
const form = ref<Row>({}), keyword = ref(''), tab = ref('devices'), failure = ref('');
const assets = ref<Row[]>([])
const linked = ref(false)
const attachment = ref('none')
const advanced = ref(false)
const showForwarding = computed(()=>['AP','SWITCH'].includes(form.value.role))
function role(row:Row) {
  return ['NAT','BRIDGE','TUNNEL'].includes(row.mode) ? 'UNKNOWN' : row.mode
}
function transport(row:Row) {
  return row.forwarding_mode || (['BRIDGE','TUNNEL','NAT'].includes(row.mode) ? row.mode : 'UNKNOWN')
}
async function searchAssets(keyword='') {
  try {
    assets.value=(await http.get(api+'/assets',{params:{keyword,current:form.value.assetId}})).data
  } catch(e) { ElMessage.error(errorText(e)) }
}
function chooseAsset(id?:number) {
  const a=assets.value.find(item=>item.id===id)
  Object.assign(form.value,{assetId:id,typeCode:a?.device_type,brand:a?.brand,model:a?.model,ip:a?.ip_address})
  if (!form.value.id) Object.assign(form.value,{code:a?.device_id,name:a?.device_id})
}
function changeSource() {
  chooseAsset()
  if (linked.value) void searchAssets()
}
function candidates(manager:boolean) {
  const field = manager ? 'supports_management' : 'supports_downstream'
  return devices.value.filter(d=>d.id!==form.value.id && (catalog.byCode.value.get(d.type_code)?.[field]!==false ||
    d.id===(manager ? form.value.managerId : form.value.parentId)))
}
const rows = computed(()=>devices.value.filter(r=>(!props.pointId || r.root_point===props.pointId)
  && [r.code,r.asset_code,r.name,r.path,r.macs,r.ip,r.switch_code,r.point_code,r.samples,modes[r.mode]].join(' ').toLowerCase().includes(keyword.value.trim().toLowerCase())));
async function perform(action:()=>Promise<void>) {
  busy.value=true;
  failure.value='';
  try { await action(); }
  catch(e) { failure.value=errorText(e); ElMessage.error(failure.value); }
  finally { busy.value=false; }
}
async function refresh(more=false) {
  if(tab.value==='events') {
    const {data}=await http.get(api+'/events',{params:{pointId:props.pointId,keyword:keyword.value,before:more?events.value[events.value.length-1]?.id:0}});
    events.value=more ? [...events.value,...data] : data;
  } else devices.value=(await http.get(api,{params:{pointId:admin.value ? undefined : props.pointId}})).data;
}
function open() {
  visible.value=true;
  tab.value=props.historyOnly?'events':'devices';
  keyword.value='';
  devices.value=[];
  events.value=[];
  void perform(()=>refresh());
}
async function searchPoints(keyword:string,infoPointId?:number) {
  try { points.value=(await http.get('/info-points/options',{params:{current:1,size:50,keyword,infoPointId}})).data.records; }
  catch(e) { ElMessage.error(errorText(e)); }
}
function edit(r:Row={}) {
  form.value={...r,typeCode:r.type_code,mode:r.mode||'UNKNOWN',assetId:r.asset_id,
    parentId:r.parent_id,managerId:r.manager_id,pointId:r.id?r.point_id:props.pointId,
    interfaceName:r.interface_name,reason:''};
  linked.value=!!r.asset_id
  form.value.role=role(form.value)
  form.value.forwardingMode=transport(form.value)
  advanced.value=!!(r.manager_id || r.interface_name || form.value.forwardingMode!=='UNKNOWN')
  attachment.value=form.value.pointId?'point':r.parent_id?'parent':'none'
  editing.value=true
  if (linked.value) void searchAssets()
  void searchPoints(r.point_code || '',form.value.pointId);
}
function source(r:Row) {
  form.value={...readPolicy(JSON.parse(r.mib_policy||'null')),customerId:r.customer_id,id:r.id,watchMac:r.watch_mac,host:r.host||r.ip,protocol:r.protocol||'CAPWAP',seconds:r.period_seconds||60,enabled:r.enabled??true,community:''};
  configuring.value=true;
}
async function save(archive=false) {
  if (!configuring.value && !archive) {
    if (linked.value && !form.value.assetId) return ElMessage.warning('请选择已有资产')
    if (attachment.value==='point' && !form.value.pointId) return ElMessage.warning('请选择信息点')
    if (attachment.value==='parent' && !form.value.parentId) return ElMessage.warning('请选择上级设备')
  }
  if(archive) {
    try { await ElMessageBox.confirm('归档后将停止并移除该设备的采集配置，保留历史。','确认归档'); }
    catch { return; }
  }
  await perform(async()=>{
    if(configuring.value) {
      const v=form.value
      await http.post(api+'/'+v.id+'/source',{host:v.host,protocol:v.protocol,seconds:v.seconds,enabled:v.enabled,
        watchMac:v.watchMac,community:v.community,customerId:v.customerId,
        policy:v.protocol==='IP'?policyOf({scope:v.scope,mapping:v.mapping,contexts:''}):null})
    }
    else {
      const d=form.value
      // Keep V23 legacy mode when opening an existing registration without changing its network settings.
      const mode=d.role===role(d) && d.forwardingMode===transport(d) ? d.mode : d.role
      await http.post(api,{
        id:d.id,version:d.version,code:d.code,name:d.name,typeCode:d.typeCode,mode,forwardingMode:d.forwardingMode,
        brand:d.brand,model:d.model,ip:d.ip,macs:d.macs,assetId:d.assetId,managerId:d.managerId,
        interfaceName:d.interfaceName,reason:d.reason,archived:archive,
        pointId:attachment.value==='point'?d.pointId:null,
        parentId:attachment.value==='parent'?d.parentId:null})
    }
    configuring.value=editing.value=false;
    form.value={};
    emit('saved');
    ElMessage.success('保存成功');
    await refresh();
  });
}
async function poll(r:Row) {
  const {data}=await http.post(api+'/'+r.id+'/poll');
  ElMessage.info('已受理任务 #'+data.id+'，请刷新查看执行结果');
  tab.value='devices';
  await refresh();
}
</script>

<template>
  <el-button @click="open">{{ historyOnly?'接入变化':pointId?'查看接入':'接入设备' }}</el-button>
  <el-drawer v-model="visible" append-to-body size="min(880px, 96vw)" :title="pointId ? '信息点接入' + (pointCode ? ' · ' + pointCode : '') : '接入设备与变化'">
    <el-alert v-if="failure" type="error" :title="failure" />
    <el-tabs v-if="!historyOnly" v-model="tab" @tab-change="keyword='';perform(()=>refresh())">
      <el-tab-pane name="devices" label="接入设备" />
      <el-tab-pane name="events" :label="pointId?'该点变化历史':'全局变化历史'" />
    </el-tabs>
    <el-space wrap>
      <el-input v-model="keyword" clearable placeholder="名称、位置、IP 或 MAC" @keyup.enter="perform(()=>refresh())" />
      <el-button :loading="busy" @click="perform(()=>refresh())">查询</el-button>
      <el-button v-if="admin && tab==='devices'" type="primary" @click="edit()">登记设备</el-button>
    </el-space>
    <template v-if="tab==='devices'">
      <MibEvidence v-if="pointId && visible" :point-id="pointId" />
      <el-table :data="rows" stripe max-height="65vh" row-key="id">
        <el-table-column type="expand"><template #default="{row}">
          <p v-if="row.job_id">手动任务 #{{ row.job_id }} · {{ states[row.job_state] || row.job_state }}</p>
          <p>最近尝试 <OpsTime :value="row.last_attempt" /> · 最近有效记录 <OpsTime :value="row.last_success" /></p>
          <p>品牌 / 型号 {{ [row.brand,row.model].filter(Boolean).join(' / ') || '未填写' }}</p>
          <p>登记 MAC {{ row.macs || '未填写' }} · 接口 {{ row.interface_name || '未知' }}</p>
          <p v-if="row.protocol==='IP'">网关 ARP / NDP · {{ JSON.parse(row.mib_policy||'{}').scope }} · {{ row.coverage || '未探测' }}</p>
          <p v-else-if="row.protocol==='FDB' && row.coverage">{{ JSON.parse(row.coverage).FDB?.reason }}</p>
          <template v-if="row.protocol!=='IP' && row.samples">
            <strong>{{ row.protocol==='FDB'?'MAC → 观测接口':'STA → AP 标识' }}</strong>
            <div v-for="(value,key) in JSON.parse(row.samples)" :key="key">{{ key }} → {{ value }}</div>
          </template>
          <MenuLink keep-text v-if="row.root_point" :to="{path:'/info-points',query:{infoPointId:row.root_point}}">信息点 {{ row.point_code }}</MenuLink>
          <MenuLink style="margin-left:12px" to="/nms/topology">查看全局拓扑</MenuLink>
        </template></el-table-column>
        <el-table-column label="设备 / 类型" min-width="160"><template #default="{row}">
          <TypeIcon :code="row.type_code" /> {{ row.code }} · {{ catalog.label(row.type_code) }}
          <div v-if="row.asset_code">资产 {{ row.asset_code }}</div>
        </template></el-table-column>
        <el-table-column label="规划位置" min-width="150"><template #default="{row}">{{ [row.switch_code,row.port_name,row.point_code].filter(Boolean).join(' / ') || '未绑定' }}</template></el-table-column>
        <el-table-column prop="path" label="登记路径" min-width="200" show-overflow-tooltip />
        <el-table-column label="角色 / 转发" min-width="140"><template #default="{row}">{{ modes[role(row)] }} / {{ modes[transport(row)] }}</template></el-table-column>
        <el-table-column prop="ip" label="管理 IP" width="145" show-overflow-tooltip />
        <el-table-column label="采集状态" align="center" min-width="130"><template #default="{row}">{{ states[row.state] || '未配置' }}</template></el-table-column>
        <el-table-column v-if="operate" label="操作" align="center" width="200" fixed="right"><template #default="{row}">
          <el-button v-if="admin" link type="primary" @click="edit(row)">编辑</el-button>
          <el-button v-if="admin" link @click="source(row)">配置</el-button>
          <el-button v-if="row.enabled" link :disabled="busy" @click="perform(()=>poll(row))">立即采集</el-button>
        </template></el-table-column>
      </el-table>
    </template>
    <template v-else>
      <el-table :data="events" max-height="62vh" stripe>
        <el-table-column type="expand"><template #default="{row}"><pre class="evidence">{{ row.context }}</pre></template></el-table-column>
        <el-table-column label="时间" width="178"><template #default="{row}"><OpsTime :value="row.at_time" /></template></el-table-column>
        <el-table-column prop="kind" label="事件" width="130" show-overflow-tooltip />
        <el-table-column prop="identity" label="身份" min-width="170" show-overflow-tooltip />
        <el-table-column prop="previous_value" label="变化前" min-width="160" show-overflow-tooltip />
        <el-table-column prop="current_value" label="变化后" min-width="160" show-overflow-tooltip />
        <el-table-column prop="actor" label="来源" min-width="120" show-overflow-tooltip />
      </el-table>
      <el-button v-if="events.length && events.length%100===0" :loading="busy" @click="perform(()=>refresh(true))">加载更多</el-button>
    </template>
  </el-drawer>
  <el-dialog v-model="editing" append-to-body title="登记接入关系" width="min(660px,96vw)">
    <el-form label-position="top" class="access-fields">
      <section>
        <strong>设备来源</strong>
        <el-radio-group v-model="linked" @change="changeSource">
          <el-radio :value="false">轻量登记</el-radio><el-radio :value="true">关联已有资产</el-radio>
        </el-radio-group>
      </section>
      <el-form-item v-if="linked" label="选择资产">
        <el-select v-model="form.assetId" filterable remote :remote-method="searchAssets" @change="chooseAsset" placeholder="搜索设备编码">
          <el-option v-for="a in assets" :key="a.id" :value="a.id" :label="a.device_id" :disabled="a.id!==form.assetId && catalog.byCode.value.get(a.device_type)?.supports_access===false" />
        </el-select>
      </el-form-item>
      <el-form-item v-for="(label,key) in {code:'登记编码',name:'名称'}" :key="key" :label="label" required>
        <el-input v-model="form[key]" :disabled="linked && !form.id" />
      </el-form-item>
      <el-form-item label="设备类型">
        <el-select v-model="form.typeCode" :disabled="linked" filterable clearable placeholder="选择设备类型">
          <template #prefix><TypeIcon :code="form.typeCode" /></template>
          <el-option v-for="t in catalog.options(form.typeCode).filter(t=>t.supports_access!==false || t.code===form.typeCode)" :key="t.code" :value="t.code" :label="t.name" :disabled="!t.enabled || t.supports_access===false" />
        </el-select>
      </el-form-item>
      <el-form-item label="接入角色">
        <el-select v-model="form.role">
          <el-option v-for="(label,key) in roles" :key="key" :value="key" :label="label" />
        </el-select>
      </el-form-item>
      <el-form-item v-for="(label,key) in {brand:'品牌',model:'型号',ip:'设备 IP'}" :key="key" :label="label">
        <el-input v-model="form[key]" :disabled="linked" />
      </el-form-item>
      <el-form-item :label="form.role==='AP'?'MAC / WTP 标识':'MAC 地址'"><el-input v-model="form.macs" placeholder="多个标识用逗号分隔" /></el-form-item>
      <section><strong>接入位置</strong>
        <el-radio-group v-model="attachment">
          <el-radio value="point">直连信息点</el-radio><el-radio value="parent">接入上级设备</el-radio><el-radio value="none">暂未接入</el-radio>
        </el-radio-group>
      </section>
      <el-form-item v-if="attachment==='point'" label="信息点">
        <el-select v-model="form.pointId" filterable remote :remote-method="(text:string)=>searchPoints(text)" placeholder="搜索信息点编号">
          <el-option v-for="p in points" :key="p.id" :value="p.id" :label="[p.code,p.location].filter(Boolean).join(' · ')" />
        </el-select>
      </el-form-item>
      <el-form-item v-if="attachment==='parent'" label="上级设备">
        <el-select v-model="form.parentId" filterable placeholder="选择上级设备">
          <el-option v-for="d in candidates(false)" :key="d.id" :label="d.code+' · '+d.name" :value="d.id" />
        </el-select>
      </el-form-item>
      <el-form-item v-if="attachment==='parent' || advanced" label="接口"><el-input v-model="form.interfaceName" /></el-form-item>
      <el-form-item v-if="showForwarding || advanced" label="转发模式">
        <el-select v-model="form.forwardingMode"><el-option v-for="(label,key) in forwarding" :key="key" :value="key" :label="label" /></el-select>
      </el-form-item>
      <el-form-item v-if="form.role==='AP' || advanced" label="管理设备（独立于上联）">
        <el-select v-model="form.managerId" filterable clearable placeholder="选择管理设备">
          <el-option v-for="d in candidates(true)" :key="d.id" :label="d.code+' · '+d.name" :value="d.id" />
        </el-select>
      </el-form-item>
      <section><el-checkbox v-model="advanced">显示全部网络属性</el-checkbox></section>
      <el-form-item label="变更原因" required style="grid-column:1/-1"><el-input v-model="form.reason" /></el-form-item>
    </el-form>
    <template #footer><el-button v-if="form.id" type="danger" plain :disabled="busy" @click="save(true)">归档</el-button><el-button type="primary" :loading="busy" @click="save()">保存</el-button></template>
  </el-dialog>
  <el-dialog v-model="configuring" title="只读 SNMP v2c 采集" append-to-body width="min(480px,96vw)" @closed="form.community=''">
    <el-form label-position="top">
      <el-form-item label="管理 IPv4"><el-input v-model="form.host" /></el-form-item>
      <el-form-item label="采集能力"><el-radio-group v-model="form.protocol"><el-radio value="CAPWAP">CAPWAP 关联表</el-radio><el-radio value="FDB">桥接 MAC 表</el-radio><el-radio value="IP">网关 ARP / NDP</el-radio></el-radio-group></el-form-item>
      <el-form-item label="只读团体字（原地址留空保留）"><el-input v-model="form.community" type="password" autocomplete="new-password" /></el-form-item>
      <MibPolicyFields v-if="form.protocol==='IP'" :form="form as any" access />
      <el-form-item v-else label="重点观测 MAC（选填，连续两次有效采集缺失告警）"><el-input v-model="form.watchMac" /></el-form-item>
      <el-form-item label="周期（秒）"><el-input-number v-model="form.seconds" :min="30" :max="86400" /></el-form-item>
      <el-switch v-model="form.enabled" active-text="启用" />
    </el-form>
    <template #footer><el-button type="primary" :loading="busy" @click="save()">保存配置</el-button></template>
  </el-dialog>
</template>
<style scoped>
.access-fields { display:grid; grid-template-columns:repeat(auto-fit,minmax(210px,1fr)); gap:0 16px; }
.access-fields section { grid-column:1/-1; display:flex; align-items:center; gap:20px; flex-wrap:wrap; margin-bottom:10px; }
.evidence { white-space:pre-wrap; overflow-wrap:anywhere; }
</style>
