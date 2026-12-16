<script setup lang="ts">
import { computed, ref } from 'vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import http from '../api/http';
import { useAuthStore } from '../stores/auth';
import { useBasicData } from '../composables/useBasicData';
import { errorText } from '../utils/operations';
import OpsTime from './operations/OpsTime.vue';

const props = defineProps<{pointId?:number; assets?:Record<string,any>[]; historyOnly?:boolean}>();
const emit=defineEmits<{saved:[]}>();
const auth = useAuthStore();
const admin = computed(()=>['ADMIN','SUPER_ADMIN'].includes(auth.user?.role || ''));
const operate = computed(()=>admin.value || auth.user?.role==='OPERATOR');
const catalog = useBasicData('device-types');
const api = '/nms/access';
const modes:Record<string,string> = {UNKNOWN:'未知',TERMINAL:'普通终端',PHONE:'IP 电话',BRIDGE:'桥接',TUNNEL:'隧道',NAT:'NAT',SWITCH:'下级交换机',AC:'AC',AP:'AP'};
const states:Record<string,string> = {TRANSPORT_ERROR:'SNMP 通信失败，请检查管理网连通性',SNMP_ERROR:'SNMP 读取失败，请检查权限及表支持',DUPLICATE_SOURCE:'全局 AC 已采集该地址',READY:'采集成功',NO_EVIDENCE:'未取得有效记录，请核对表支持与权限',PENDING:'等待采集',STALE:'已过期',DISABLED:'已停用',FAILED:'采集失败，请核对 SNMP 访问、只读权限及表支持',CREDENTIAL_ERROR:'凭据读取失败，请核对密钥'};
type Row = Record<string,any>;
const visible = ref(false), editing = ref(false), configuring = ref(false), busy = ref(false);
const devices = ref<Row[]>([]), events = ref<Row[]>([]), points = ref<Row[]>([]);
const form = ref<Row>({}), keyword = ref(''), tab = ref('devices'), failure = ref('');
const rows = computed(()=>devices.value.filter(r=>(!props.pointId || r.root_point===props.pointId)
  && [r.code,r.path,r.macs,r.ip,r.switch_code,r.point_code,r.samples,modes[r.mode]].join(' ').toLowerCase().includes(keyword.value.trim().toLowerCase())));
async function perform(action:()=>Promise<void>) {
  busy.value=true;
  failure.value='';
  try { await action(); }
  catch(e) { failure.value=errorText(e); ElMessage.error(failure.value); }
  finally { busy.value=false; }
}
async function refresh(more=false) {
  if(tab.value==='events') {
    const {data}=await http.get(api+'/events',{params:{keyword:keyword.value,before:more?events.value[events.value.length-1]?.id:0}});
    events.value=more ? [...events.value,...data] : data;
  } else devices.value=(await http.get(api)).data;
}
function open() {
  visible.value=true;
  tab.value=props.historyOnly?'events':'devices';
  keyword.value='';
  devices.value=[];
  events.value=[];
  void perform(()=>refresh());
}
async function searchPoints(keyword:string) {
  try { points.value=(await http.get('/info-points',{params:{current:1,size:50,keyword}})).data.records; }
  catch(e) { ElMessage.error(errorText(e)); }
}
function edit(r:Row={}) {
  form.value={...r,typeCode:r.type_code,mode:r.mode||'UNKNOWN',assetId:r.asset_id,
    parentId:r.parent_id,managerId:r.manager_id,pointId:r.id?r.point_id:props.pointId,
    interfaceName:r.interface_name,reason:''};
  editing.value=true;
  void searchPoints(r.point_code||'');
}
function source(r:Row) {
  form.value={id:r.id,watchMac:r.watch_mac,host:r.host||r.ip,protocol:r.protocol||'CAPWAP',seconds:r.period_seconds||60,enabled:r.enabled??true,community:''};
  configuring.value=true;
}
async function save(archive=false) {
  if(archive) {
    try { await ElMessageBox.confirm('归档后将停止并移除该设备的采集配置，保留历史。','确认归档'); }
    catch { return; }
  }
  await perform(async()=>{
    if(configuring.value) await http.post(api+'/'+form.value.id+'/source',form.value);
    else await http.post(api,{...form.value,archived:archive});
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
  <el-drawer v-model="visible" append-to-body size="min(1160px, 96vw)" :title="pointId?'信息点接入':'接入设备与变化'">
    <el-alert v-if="failure" type="error" :title="failure" />
    <el-tabs v-if="!historyOnly" v-model="tab" @tab-change="keyword='';perform(()=>refresh())">
      <el-tab-pane name="devices" label="接入设备" />
      <el-tab-pane name="events" label="全局变化历史" />
    </el-tabs>
    <el-space wrap>
      <el-input v-model="keyword" clearable placeholder="名称、位置、IP 或 MAC" @keyup.enter="perform(()=>refresh())" />
      <el-button :loading="busy" @click="perform(()=>refresh())">查询</el-button>
      <el-button v-if="admin && tab==='devices'" type="primary" @click="edit()">登记设备</el-button>
    </el-space>
    <template v-if="tab==='devices'">
      <p>登记路径仅代表人工确认。展开查看采集结果，未取得证据时下挂数量未知。</p>
      <el-table :data="rows" stripe max-height="65vh" row-key="id">
        <el-table-column type="expand"><template #default="{row}">
          <p v-if="row.job_id">手动任务 #{{ row.job_id }} · {{ states[row.job_state] || row.job_state }}</p>
          <p>最近尝试 <OpsTime :value="row.last_attempt" /> · 最近有效记录 <OpsTime :value="row.last_success" /></p>
          <p>登记 MAC {{ row.macs || '未填写' }} · 接口 {{ row.interface_name || '未知' }}</p>
          <template v-if="row.samples">
            <strong>{{ row.protocol==='FDB'?'MAC → 观测接口':'STA → AP 标识' }}</strong>
            <div v-for="(value,key) in JSON.parse(row.samples)" :key="key">{{ key }} → {{ value }}</div>
          </template>
          <router-link to="/nms/topology">查看全局拓扑</router-link>
        </template></el-table-column>
        <el-table-column prop="code" label="编码" min-width="110" />
        <el-table-column label="规划位置" min-width="150"><template #default="{row}">{{ [row.switch_code,row.port_name,row.point_code].filter(Boolean).join(' / ') || '未绑定' }}</template></el-table-column>
        <el-table-column prop="path" label="登记路径" min-width="180" />
        <el-table-column label="工作模式" width="105"><template #default="{row}">{{ modes[row.mode] }}</template></el-table-column>
        <el-table-column prop="ip" label="管理 IP" width="145" />
        <el-table-column label="采集状态" min-width="130"><template #default="{row}">{{ states[row.state] || '未配置' }}</template></el-table-column>
        <el-table-column v-if="operate" label="操作" width="200" fixed="right"><template #default="{row}">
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
        <el-table-column prop="kind" label="事件" width="130" />
        <el-table-column prop="identity" label="身份" />
        <el-table-column prop="previous_value" label="变化前" show-overflow-tooltip />
        <el-table-column prop="current_value" label="变化后" show-overflow-tooltip />
        <el-table-column prop="actor" label="来源" />
      </el-table>
      <el-button v-if="events.length && events.length%100===0" :loading="busy" @click="perform(()=>refresh(true))">加载更多</el-button>
    </template>
  </el-drawer>
  <el-dialog v-model="editing" append-to-body title="登记接入关系" width="min(660px,96vw)">
    <el-form label-position="top" class="access-fields">
      <el-form-item v-for="(label,key) in {code:'编码',name:'名称',brand:'品牌',model:'型号',ip:'管理 IP',macs:'MAC / WTP 标识，逗号分隔',interfaceName:'接口',reason:'变更原因（必填）'}" :key="key" :label="label"><el-input v-model="form[key]" /></el-form-item>
      <el-form-item label="设备类型"><el-select v-model="form.typeCode" filterable clearable><el-option v-for="t in catalog.options(form.typeCode)" :key="t.code" :value="t.code" :label="t.name" /></el-select></el-form-item>
      <el-form-item label="工作模式"><el-select v-model="form.mode"><el-option v-for="(label,key) in modes" :key="key" :value="key" :label="label" /></el-select></el-form-item>
      <el-form-item label="直接接入信息点"><el-select v-model="form.pointId" :disabled="!!form.parentId" clearable filterable remote :remote-method="searchPoints"><el-option v-for="p in points" :key="p.id" :value="p.id" :label="p.code" /></el-select></el-form-item>
      <el-form-item v-for="(label,key) in {parentId:'上级设备',managerId:'管理设备'}" :key="key" :label="label">
        <el-select v-model="form[key]" :disabled="key==='parentId' && !!form.pointId" filterable clearable><el-option v-for="d in devices.filter(d=>d.id!==form.id)" :key="d.id" :label="d.code+' · '+d.name" :value="d.id" /></el-select>
      </el-form-item>
      <el-form-item v-if="assets" label="关联已有资产"><el-select v-model="form.assetId" filterable clearable><el-option v-for="a in assets" :key="a.id" :value="a.id" :label="a.deviceId" /></el-select></el-form-item>
    </el-form>
    <template #footer><el-button v-if="form.id" type="danger" plain :disabled="busy" @click="save(true)">归档</el-button><el-button type="primary" :loading="busy" @click="save()">保存</el-button></template>
  </el-dialog>
  <el-dialog v-model="configuring" title="只读 SNMP v2c 采集" append-to-body width="min(480px,96vw)" @closed="form.community=''">
    <el-form label-position="top">
      <el-form-item label="管理 IPv4"><el-input v-model="form.host" /></el-form-item>
      <el-form-item label="采集能力"><el-radio-group v-model="form.protocol"><el-radio value="CAPWAP">CAPWAP 关联表</el-radio><el-radio value="FDB">桥接 MAC 表</el-radio></el-radio-group></el-form-item>
      <el-form-item label="只读团体字（原地址留空保留）"><el-input v-model="form.community" type="password" autocomplete="new-password" /></el-form-item>
      <el-form-item label="重点观测 MAC（选填，连续两次有效采集缺失告警）"><el-input v-model="form.watchMac" /></el-form-item>
      <el-form-item label="周期（秒）"><el-input-number v-model="form.seconds" :min="30" :max="86400" /></el-form-item>
      <el-switch v-model="form.enabled" active-text="启用" />
    </el-form>
    <template #footer><el-button type="primary" :loading="busy" @click="save()">保存配置</el-button></template>
  </el-dialog>
</template>
<style scoped>
.access-fields { display:grid; grid-template-columns:repeat(auto-fit,minmax(210px,1fr)); gap:0 16px; }
.evidence { white-space:pre-wrap; overflow-wrap:anywhere; }
</style>
