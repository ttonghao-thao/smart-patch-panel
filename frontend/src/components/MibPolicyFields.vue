<script setup lang="ts">
import { onMounted, ref } from 'vue'
import http from '../api/http'
import { errorText } from '../utils/operations'
defineProps<{form:{scope:string;mapping:string;contexts:string;customerId?:number};access?:boolean;locked?:boolean}>()
const customers=ref<{id:number;customer_name:string;customer_code:string}[]>([])
const failure=ref('')
onMounted(async()=>{
  try { customers.value=(await http.get('/nms/mib/customers')).data }
  catch(e) { failure.value=errorText(e) }
})
</script>
<template>
  <el-alert v-if="failure" :title="failure" type="error" />
  <el-form-item label="网络客户">
    <el-select v-model="form.customerId" :disabled="locked" filterable placeholder="跨设备关联需明确客户">
      <el-option v-for="c in customers" :key="c.id" :value="c.id" :label="c.customer_code+' · '+c.customer_name" />
    </el-select>
  </el-form-item>
  <el-form-item label="网络域（已确认的二层域 / VRF）"><el-input v-model="form.scope" placeholder="同一网络使用相同标识，如 campus/blue" /></el-form-item>
  <el-form-item label="授权网关接口 ifIndex=VLAN"><el-input v-model="form.mapping" placeholder="如 18=100, 20=200，留空关闭邻居采集" /></el-form-item>
  <el-form-item v-if="!access" label="VLAN community indexing（按需启用）">
    <el-input v-model="form.contexts" placeholder="仅填已授权 VLAN，如 100,200。留空使用默认表" />
  </el-form-item>
</template>
