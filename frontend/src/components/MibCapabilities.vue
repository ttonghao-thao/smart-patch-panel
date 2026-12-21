<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import http from '../api/http'
import { useAuthStore } from '../stores/auth'
import { errorText } from '../utils/operations'
import { policyOf, readPolicy, type Coverage } from '../utils/mib'
import MibPolicyFields from './MibPolicyFields.vue'
import OpsTime from './operations/OpsTime.vue'
const props=defineProps<{switchId:number}>()
const auth=useAuthStore()
const admin=computed(()=>['ADMIN','SUPER_ADMIN'].includes(auth.user?.role||''))
const visible=ref(false), busy=ref(false), failure=ref('')
const data=ref<Record<string,any>>({})
const coverage=ref<Record<string,Coverage>>({})
const form=ref({...readPolicy(),customerId:undefined as number|undefined})
const api=computed(()=>'/nms/mib/switches/'+props.switchId)
watch(()=>props.switchId,()=>{visible.value=false})
async function refresh() {
  busy.value=true
  data.value={}
  coverage.value={}
  failure.value=''
  try {
    const response=await http.get(api.value)
    data.value=response.data
    coverage.value=JSON.parse(response.data.coverage||'{}')
    form.value={...readPolicy(response.data.policy),customerId:response.data.customer_id}
  } catch(e) { failure.value=errorText(e) }
  finally { busy.value=false }
}
async function apply(action:'save'|'inherit'|'poll') {
  const id=props.switchId
  busy.value=true
  try {
    if(action==='poll') {
      const result=await http.post('/switches/'+id+'/poll',null,{timeout:120000})
      if(result.data.diagnostic) ElMessage.warning(result.data.diagnostic)
    } else {
      await http.put(api.value,{customerId:form.value.customerId,policy:action==='inherit'?null:policyOf(form.value)})
      ElMessage.success('已保存，请重新探测以确认覆盖范围')
    }
    await refresh()
  } catch(e) { ElMessage.error(errorText(e)) }
  finally { busy.value=false }
}
</script>
<template>
  <el-button @click="visible=true">MIB 能力</el-button>
  <el-drawer v-model="visible" append-to-body size="min(680px,96vw)" title="标准 MIB · 探测与网络域" @open="refresh">
    <el-alert v-if="failure" :title="failure" type="error" />
    <div v-else v-loading="busy" style="overflow-wrap:anywhere">
      <strong>{{ data.sys_name }} · {{ data.mgmt_ip }}</strong>
      <p>{{ data.sys_descr }} · {{ data.sys_object_id }}</p>
      <p>最近采样 <OpsTime :value="data.sampled_at" /> · {{ data.collection_status }} {{ data.last_poll_diagnostic }}</p>
      <el-button v-if="admin||auth.user?.role==='OPERATOR'" :disabled="busy" @click="apply('poll')">重新探测</el-button>
      <el-alert v-if="data.agent_reset||data.agent_changed" type="warning" title="设备标识或运行时钟变化，需复核接口绑定" />
      <p v-if="!data.coverage">暂无分域采集证据</p>
      <details v-for="(item,key) in coverage" :key="key">
        <summary>{{ key }} · {{ item.status }} · {{ item.coverageComplete?'已覆盖':'覆盖未确认' }}</summary>
        <p>最近 48 次内有效采集 <OpsTime :value="JSON.parse(data.recent_success||'{}')[key]" /></p>
        {{ item.reason }} {{ item.columns.join(' · ') }}
      </details>
      <details><summary>范围、接口地址与最近库存（可能为历史值）</summary>
        <p>FDB {{ data.ranges || '未知' }}</p><p>本机地址 {{ data.addresses || '未获取' }} · Bridge MAC {{ data.bridge_mac || '未获取' }}</p>
        <p>排除的 FDB 记录（最多 256 行）</p>
        <p v-for="(f,i) in JSON.parse(data.excluded_fdb||'[]')" :key="i">{{ f.context }} · {{ f.mac }} / ifIndex {{ f.ifIndex }} · 状态 {{ f.status }}</p>
        <p>未定位 LLDP {{ data.unmapped || '未获取' }}</p>
        <p v-for="(entity,key) in JSON.parse(data.entities||'{}')" :key="key">#{{ key }} {{ Object.values(entity).filter(Boolean).join(' · ') }}</p>
      </details>
      <details><summary>接口层次和 VLAN 成员</summary>
        <p v-for="(iface,index) in JSON.parse(data.interfaces||'{}')" :key="index">ifIndex {{ index }} · {{ Object.entries(iface).map(([k,v])=>k+' '+v).join(' · ') }}</p>
      </details>
      <h4>{{ data.inherited?'继承 Profile':'设备独立策略' }} · {{ data.policy?.scope || '未指定网络域' }}</h4>
      <el-form v-if="admin" label-position="top">
        <MibPolicyFields :form="form" :locked="!!data.customer_id" />
        <el-button type="primary" :disabled="busy" @click="apply('save')">保存设备策略</el-button>
        <el-button :disabled="busy" @click="apply('inherit')">恢复继承</el-button>
      </el-form>
    </div>
  </el-drawer>
</template>
<style scoped>details{padding:10px 0;border-bottom:1px solid var(--el-border-color-lighter)}summary{cursor:pointer}</style>
