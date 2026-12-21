export interface Policy {
  scope: string
  gateway: Record<string,number>
  contexts: number[]
}
export interface Coverage {
  status:string
  columns:string[]
  reason:string
  coverageComplete:boolean
}
export interface Observation {
  id:number
  mac_address:string
  network_scope?:string
  vlan_id?:number
  vlan_candidates?:string
  endpoint_ips?:string
  ip_conflict?:boolean
  evidence?:string
  switch_name:string
  switch_mgmt_ip:string
  if_name:string
  location?:string
  registered_mode?:string
  attachment:string
  snapshot_time:string
  info_point_id?:number
}
export function readPolicy(policy?:Policy) {
  return {scope:policy?.scope||'',mapping:Object.entries(policy?.gateway||{}).map(([k,v])=>k+'='+v).join(', '),
    contexts:policy?.contexts?.join(', ')||''}
}
export function policyOf(input:{scope:string;mapping:string;contexts:string}):Policy {
  const split=(s:string)=>s.trim()?s.trim().split(/[,，\s]+/):[]
  const gateway:Record<string,number>={}
  for(const part of split(input.mapping)) {
    const pair=/^([1-9]\d*)=([1-9]\d*)$/.exec(part)
    if(!pair || +pair[1]>2147483647 || +pair[2]>4094 || gateway[pair[1]]) throw Error('请按 ifIndex=VLAN 填写，接口不能重复')
    gateway[pair[1]]=+pair[2]
  }
  if(Object.keys(gateway).length>128) throw Error('最多填写 128 对网关接口映射')
  const values=split(input.contexts)
  if(values.some(value=>!/^\d+$/.test(value))) throw Error('VLAN 必须为十进制整数')
  const contexts=values.map(Number)
  if(contexts.length>32 || contexts.some(n=>!Number.isInteger(n)||n<1||n>4094)) throw Error('最多填写 32 个 VLAN，范围 1–4094')
  if(!/^[A-Za-z0-9_./-]{0,80}$/.test(input.scope.trim()) || input.mapping.trim() && !input.scope.trim()) throw Error('请核对网络域，使用字母、数字及 _ . / -')
  return {scope:input.scope.trim(),gateway,contexts}
}
