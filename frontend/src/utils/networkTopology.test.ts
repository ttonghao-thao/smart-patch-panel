import { describe, expect, it } from 'vitest';
import { assetKindLabel, layout, pointProjection, project, roaming, type Graph } from './networkTopology';

it('uses the recorded panel type in topology without inferring it from connectivity', () => {
  const panel = { id: 'p', kind: 'PANEL', name: 'PP' } as const;
  expect(assetKindLabel(panel)).toBe('配线架');
  expect(assetKindLabel({ ...panel, type_code: 'PASSIVE_PATCH_PANEL' })).toBe('普通配线架');
  expect(assetKindLabel({ ...panel, type_code: 'ELECTRONIC_PATCH_PANEL' })).toBe('电子配线架');
});

const graph:Graph = {
  wirelessStatus:'DISABLED',
  nodes:[
    {id:'a',kind:'SWITCH',name:'A',rack_id:1},
    {id:'b',kind:'SWITCH',name:'B',rack_id:2},
    {id:'p',kind:'PANEL',name:'PP',rack_id:3},
    {id:'x',kind:'POINT',name:'X',floor_id:5},
    {id:'y',kind:'POINT',name:'Y',floor_id:6},
    {id:'z',kind:'POINT',name:'Z',floor_id:6},
    {id:'m',kind:'MAC',name:'AA:11:22:33:44:55'},
    {id:'d',kind:'DTU',name:'D'}
  ],
  paths:[
    {id:'1',nodes:['a','p','x'],detail:{status:'NORMAL',device_port_id:1},evidence:'PLANNED_LINK'},
    {id:'2',nodes:['b','p','y'],detail:{status:'FAULT',device_port_id:2},evidence:'PLANNED_LINK'},
    {id:'3',nodes:['a','z'],detail:{status:'UNKNOWN',device_port_id:3},evidence:'PLANNED_LINK'},
    {id:'4',nodes:['a','p','x','m'],detail:{status:'NORMAL',device_port_id:1},evidence:'FDB'},
    {id:'5',nodes:['d','p'],detail:{status:'OFFLINE'},evidence:'RS485'}
  ]
};

describe('network topology',()=>{
  it('keeps shared assets unique, routes around skipped layers and highlights only one port',()=>{
    const data = project(graph,'combined','','',false);
    const scene = layout(data,new Set(),true,graph.paths[3]);
    expect(scene.nodes.filter(n=>n.id==='p')).toHaveLength(1);
    expect(scene.edges.filter(e=>e.active).map(e=>e.to)).toEqual(['p','x','m']);
    expect(scene.edges.find(e=>e.to==='z')?.route).toContain(' V');
    expect(scene.nodes.some(n=>n.kind==='DTU')).toBe(false);
  });
  it('retains full cross-rack paths without leaking unrelated ports',()=>{
    expect(project(graph,'physical','rack:2','',false).nodes.map(n=>n.id)).toEqual(['b','p','y']);
    expect(project(graph,'combined','','',true).paths.map(p=>p.id)).toEqual(['2']);
    expect(project(graph,'management','','',false).paths.map(p=>p.id)).toEqual(['5']);
  });
  it('searches normalized MACs and keeps evidence when projecting access only',()=>{
    const data = project(graph,'access','floor:5','aa11.2233.4455',false);
    expect(data.rows[0].nodes).toEqual(['a','m']);
    expect(data.paths[0].nodes).toEqual(['a','p','x','m']);
  });
  it('expands one level and bounds reciprocal links without recursion',()=>{
    const data = project(graph,'physical','','',false);
    expect(layout(data,new Set(['a']),false).nodes.map(n=>n.id)).toEqual(['a','b','p','z']);
    data.rows.push({id:'6',nodes:['a','b'],detail:{status:'UNKNOWN'},evidence:'LLDP'},
      {id:'7',nodes:['b','a'],detail:{status:'UNKNOWN'},evidence:'LLDP'});
    expect(layout(data,new Set(),true).edges).toHaveLength(7);
  });
});

it('reports AP changes only across positive wireless observations',()=>{
  const snapshot = (id:string):Graph => ({
    wirelessStatus:'READY',
    nodes:[{id,name:id,kind:'AP'},{id:'m',name:'AA1122334455',kind:'MAC'}],
    paths:[{id:'w',evidence:'WIRELESS',nodes:[id,'m'],detail:{status:'UNKNOWN'}}]
  });
  expect(roaming(snapshot('a'),snapshot('b'))).toEqual([{mac:'AA1122334455',from:'a',to:'b'}]);
  expect(roaming(snapshot('a'),graph)).toEqual([]);
});

it('retains point anchors and separates cascading devices from management links',()=>{
  const extended:Graph={...graph,nodes:[...graph.nodes,
    {id:'phone',name:'Phone',kind:'ACCESS',depth:1},
    {id:'pc',name:'PC',kind:'ACCESS',depth:2}],
    paths:[...graph.paths,
      {id:'registered',nodes:['a','p','x','phone','pc'],evidence:'MANUAL',detail:{status:'UNKNOWN'}},
      {id:'managed',nodes:['phone','pc'],evidence:'AC',detail:{status:'UNKNOWN'}}]};
  const data=project(extended,'access','floor:5','PC',false);
  expect(data.rows.map(p=>p.nodes)).toEqual([['a','x','phone','pc']]);
  const scene=layout(data,new Set(),true);
  expect(scene.nodes.find(n=>n.id==='pc')!.y).toBeGreaterThan(scene.nodes.find(n=>n.id==='phone')!.y);
  expect(project(extended,'management','','',false).paths.map(p=>p.id)).toEqual(['5','managed']);
});

it('expands only exact point paths including observations, direct and isolated points', () => {
  const focus = pointProjection(graph,'x');
  expect(focus.paths.map(p=>p.id)).toEqual(['1','4']);
  expect(layout(focus,new Set(),true).nodes.map(n=>n.id).sort()).toEqual(['a','m','p','x']);
  expect(pointProjection(graph,'z').paths[0].nodes).toEqual(['a','z']);
  expect(pointProjection({...graph,paths:[]},'x').nodes.map(n=>n.id)).toEqual(['x']);
  expect(pointProjection(graph,'missing').nodes).toEqual([]);
});
