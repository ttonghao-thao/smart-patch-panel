import { describe, expect, it } from 'vitest'
import { policyOf, readPolicy } from './mib'
import { project, type Graph } from './networkTopology'

describe('标准 MIB',()=>{
  it('round-trips an explicit domain, gateway and bounded contexts',()=>{
    const p={scope:'lab/blue',gateway:{18:10,20:11},contexts:[10,11]}
    expect(policyOf(readPolicy(p))).toEqual(p)
    for (const mapping of ['2=1,2=3','2=4095','3=0','2','4.1=42'])
      expect(()=>policyOf({...readPolicy(p),mapping})).toThrow()
    expect(()=>policyOf({...readPolicy(p),scope:''})).toThrow()
  })
  it('rejects excessive gateway interfaces and ambiguous VLAN notation',()=>{
    const mapping=Array.from({length:129},(_,i)=>(i+1)+'=10').join(',')
    expect(()=>policyOf({scope:'lab',mapping,contexts:''})).toThrow()
    for(const contexts of ['1e2','0x10','1.0'])
      expect(()=>policyOf({scope:'lab',mapping:'',contexts})).toThrow()
  })
  it('searches IP and keeps adjacency separate from forwarding and ledger',()=>{
    const graph:Graph={wirelessStatus:'DISABLED',nodes:[{id:'s',kind:'SWITCH',name:'s'},{id:'m',kind:'MAC',name:'m'}],
      paths:[{id:'1',nodes:['s','m'],evidence:'FDB',detail:{status:'UNKNOWN',endpoint_ips:'192.0.2.10, fe80::a'}},
        {id:'2',nodes:['s','m'],evidence:'LLDP',detail:{status:'UNKNOWN',management:'192.0.2.11'}}]}
    expect(project(graph,'adjacency','','',false).paths.map(p=>p.id)).toEqual(['2'])
    expect(project(graph,'access','','fe80::a',false).paths.map(p=>p.id)).toEqual(['1'])
    expect(project(graph,'physical','','192.0.2.10',false).paths).toHaveLength(0)
  })
})
