import { isPassivePanelType } from './panelModel';
export const kinds = {
  ACCESS:'接入设备', SWITCH: '交换机', PANEL: '配线架', POINT: '信息点', GROUP: '待确认组', MAC: '终端 MAC',
  AP: '无线 AP', BRIDGE: '邻居网桥', NEIGHBOR: '邻居', DTU: 'DTU', BUS: '管理口'
};
export const views = { combined: '综合', physical: '物理', adjacency:'邻接', access: '接入', management: '管理' };
export type View = keyof typeof views;
export interface Asset {
  identity?:string; type_code?:string; mode?:string; code?:string; depth?: number; id: string; name: string; kind: keyof typeof kinds; status?: string; ip_address?: string;
  management_domain_id?: number; domain_label?:string; rack_id?: number; room_id?: number; building_id?: number; floor_id?: number;
  rack?: string; room?: string; floor?: string; building?: string; start_u?: number;
  switch_id?: number; observed_at?: string; point_type?: string; registered_mac?: string;
}
export function assetKindLabel(asset: Asset) {
  if (isPassivePanelType(asset.type_code)) return '普通配线架';
  if (asset.type_code === 'ELECTRONIC_PATCH_PANEL') return '电子配线架';
  return kinds[asset.kind];
}

export interface Path {
  id: string; nodes: string[]; evidence: 'PLANNED_LINK'|'FDB'|'LLDP'|'RS485'|'AC'|'WIRELESS'|'MANUAL'|'CONFLICT';
  detail: {
    conflict?:string; endpoint_ips?:string; vlan?:string; scope?:string; vlan_candidates?:string; attachment?:string; management?:string; relation?:string; evidence_id?:string;
    interface_name?:string; registered_device?:string; manual_uplink?:boolean; candidates?:string[]; status: string; source_port?: string; panel_port?: string; device_port_id?: number;
    cross_rack?:boolean; switch_path?:string; panel_path?:string; link_domain?:string; planned_link_id?: number; observed_at?: string; role?: string; speed_mbps?: number;
    in_mbps?: number; out_mbps?: number; diagnosis?: string; rfid?: string; oper_status?: string;
    address?: number; position?: number | null; chassis?: string; remote_port?: string;
    reciprocal?: boolean; ap_identity?: string; station_ip?: string; station_type?: string; association_time?: string; alert_id?: number;
  };
}
export interface Graph { nodes: Asset[]; paths: Path[]; wirelessStatus: string }
export const levels = ['building','floor','room','rack'] as const;
export function location(n: Asset) {
  return levels.map(level => n[level]).filter(Boolean).join(' / ');
}
export function scopes(n: Asset) {
  return levels.flatMap(level => n[`${level}_id`] ? [level + ':' + n[`${level}_id`]] : []);
}
export function matches(value: string, input: string) {
  const normalize = (s: string) => s.toLowerCase().replace(/[:.\s-]/g, '');
  return normalize(value).includes(normalize(input));
}
export function project(graph: Graph, view: View, scope: string, query: string, issues: boolean, domain?:number) {
  const byId = new Map(graph.nodes.map(n => [n.id,n]));
  const available = graph.paths.filter(p => view === 'management' ? ['RS485','AC'].includes(p.evidence)
    : !['RS485','AC'].includes(p.evidence) && (view === 'physical' ? p.evidence === 'PLANNED_LINK'
      : view==='adjacency' ? p.evidence==='LLDP' : view !== 'access' || !['LLDP','PLANNED_LINK'].includes(p.evidence)));
  const used = new Set(available.flatMap(p => p.nodes));
  const sources = graph.nodes.filter(n => used.has(n.id) || (view === 'management' ? n.kind === 'DTU'
    : n.kind === 'SWITCH' || (view !== 'access' && ['PANEL','POINT'].includes(n.kind))));
  const inScope = new Set(sources.filter(n => (!scope || scopes(n).includes(scope)) && (!domain || domain===n.management_domain_id)).map(n => n.id));
  const hits = new Set(sources.filter(n => matches([n.name,n.code,n.ip_address,n.registered_mac,location(n)].join(' '),query)).map(n => n.id));
  const abnormal = new Set(sources.filter(n => ['OFFLINE','UNREACHABLE'].includes(n.status || '')).map(n => n.id));
  const paths = available.filter(p => p.nodes.some(id => inScope.has(id))
    && (!issues || !!p.detail.conflict || ['FAULT','WARNING','OFFLINE','UNREACHABLE'].includes(p.detail.status) || p.nodes.some(id => abnormal.has(id)))
    && (!query || p.nodes.some(id => hits.has(id)) || matches([p.detail.source_port,p.detail.panel_port,p.detail.station_ip,p.detail.chassis,p.detail.management,p.detail.endpoint_ips,p.detail.scope,p.detail.vlan].join(' '),query)));
  const visible = new Set(paths.flatMap(p => p.nodes));
  const nodes = sources.filter(n => visible.has(n.id) || (!used.has(n.id) && inScope.has(n.id) && hits.has(n.id)
    && (!issues || abnormal.has(n.id))));
  const rows = paths.map(p => ({ ...p, nodes: view === 'access'
    ? p.nodes.filter(id => byId.get(id)!.kind!=='PANEL' && (byId.get(id)!.kind!=='POINT' || p.nodes.some(key=>byId.get(key)?.kind==='ACCESS'))) : p.nodes }));
  return { nodes, rows, paths, byId };
}

export const colors: Record<string,string> = {
  ONLINE:'#138369', NORMAL:'#138369', FAULT:'#c63b46', WARNING:'#bc7611', OFFLINE:'#c63b46', UNREACHABLE:'#bc7611', UNKNOWN:'#8594a9'
};
export function layout(data: ReturnType<typeof project>, expanded: Set<string>, showAll: boolean, selected?: Path) {
  const children = new Map<string,Set<string>>();
  const edges = new Map<string,{ from:string; to:string; paths: Path[]; active:boolean; type:string }>();
  const visible = new Set<string>();
  const incoming = new Set<string>();
  for (const row of data.rows) {
    const active = !!selected && (selected.id === row.id || (selected.detail.device_port_id != null
      && selected.detail.device_port_id === row.detail.device_port_id && row.evidence === 'PLANNED_LINK'));
    let open = true;
    row.nodes.forEach((id,i) => {
      if (i === 0) { visible.add(id); return; }
      const parent = row.nodes[i-1];
      incoming.add(id);
      if (!children.has(parent)) children.set(parent,new Set());
      children.get(parent)!.add(id);
      open = open && (showAll || expanded.has(parent) || active);
      if (!open) return;
      visible.add(id);
      const key = parent + '>' + id;
      const type = data.byId.get(id)?.kind==='ACCESS' ? (row.evidence==='AC'?'AC':'MANUAL') : row.evidence==='WIRELESS' && data.byId.get(id)?.kind==='AP' ? 'LLDP'
        : i === row.nodes.length-1 || data.byId.get(id)?.kind === 'GROUP' ? row.evidence
        : row.evidence === 'RS485' ? 'RS485' : 'PLANNED_LINK';
      if (!edges.has(key)) edges.set(key,{from:parent,to:id,paths:[],active:false,type});
      const edge = edges.get(key)!;
      edge.paths.push(row);
      edge.active ||= active;
    });
  }
  const depth: Record<Asset['kind'],number> = {ACCESS:3,SWITCH:0,DTU:0,BUS:1,PANEL:1,POINT:2,AP:3,BRIDGE:3,NEIGHBOR:3,GROUP:3,MAC:4};
  const dynamic = new Map<string,number>();
  for (const row of data.rows) {
    let last = 0;
    for (const id of row.nodes) {
      const node=data.byId.get(id)!;
      if (node.kind==='ACCESS') last=2+(node.depth||1);
      else if (node.kind==='MAC' && last) dynamic.set(id,last+1);
    }
  }
  const layers = new Map<number,Asset[]>();
  const connected = new Set(data.paths.flatMap(p=>p.nodes));
  for (const n of data.nodes) {
    if (!visible.has(n.id) && (incoming.has(n.id) || connected.has(n.id))) continue;
    const level = n.kind==='ACCESS' ? 2+(n.depth||1) : dynamic.get(n.id) ?? (n.kind === 'PANEL' && data.rows[0]?.evidence === 'RS485' ? 2 : depth[n.kind]);
    if (!layers.has(level)) layers.set(level,[]);
    layers.get(level)!.push(n);
  }
  const columns = Math.max(1,...Array.from(layers.values(),list=>list.length));
  const width = columns*232;
  const positions = new Map<string,{x:number;y:number}>();
  const nodes = [...layers.keys()].sort((a,b)=>a-b).flatMap((level,i) => {
    const layer = layers.get(level)!;
    return layer.map((n,j) => {
      const xy = {x:width*(j+0.5)/layer.length,y:76+i*158};
      positions.set(n.id,xy);
      return {...n,...xy,count:children.get(n.id)?.size || 0};
    });
  });
  const rows = new Map<number, number>();
  for (const n of nodes) rows.set(n.y,(rows.get(n.y) || 0)+1);
  return {nodes,width,height:layers.size*158+6,edges:[...edges.values()].map(e => {
    const a = positions.get(e.from)!, b = positions.get(e.to)!;
    const status = ['WIRELESS','LLDP','FDB'].includes(e.type) ? 'UNKNOWN'
      : ['FAULT','OFFLINE','WARNING','UNREACHABLE','UNKNOWN','NORMAL','ONLINE'].find(s=>e.paths.some(p=>p.detail.status===s));
    const ports = new Set(e.paths.map(p=>p.detail.source_port).filter(Boolean));
    // Reserve lanes between cards for direct links that skip a layer.
    const points = [a];
    const direction = Math.sign(b.y-a.y);
    for (let y=a.y+direction*158; direction && y!==b.y; y+=direction*158) {
      const size = rows.get(y)!;
      const target = a.x+(b.x-a.x)*(y-a.y)/(b.y-a.y);
      const lane = Math.round(target*size/width)*width/size;
      points.push({x:Math.max(6,Math.min(width-6,lane)),y});
    }
    points.push(b);
    let route = 'M'+a.x+' '+(a.y+35*direction);
    if (!direction) route = 'M'+a.x+' '+(a.y-35)+'q0 -30 30 -30H'+(b.x-30)+'q30 0 30 30';
    else for (let i=1;i<points.length;i++) {
      const prev=points[i-1], next=points[i];
      const mid=(prev.y+next.y)/2;
      route+=' C'+prev.x+' '+mid+' '+next.x+' '+mid+' '+next.x+' '+(next.y-35*direction);
      if (i<points.length-1) route+=' V'+(next.y+35*direction);
    }
    const label = ports.size>1 ? ports.size+' 个端口' : [...ports][0];
    return {...e,a,b,route,color:colors[status || 'UNKNOWN'],label:data.byId.get(e.from)?.kind==='SWITCH' ? label : undefined};
  })};
}

// Only compare positive associations. A missing poll is not a disconnection.
export function roaming(before: Graph, after: Graph) {
  function stations(graph: Graph) {
    const byId = new Map(graph.nodes.map(n=>[n.id,n]));
    const result = new Map<string,Asset>();
    for (const path of graph.paths) {
      if (path.evidence!=='WIRELESS') continue;
      const ap = byId.get(path.nodes[path.nodes.length-2]);
      const station = byId.get(path.nodes[path.nodes.length-1]);
      if (ap && station) result.set(station.name,ap);
    }
    return result;
  }
  const previous = stations(before);
  return [...stations(after)].flatMap(([mac,ap])=>{
    const old = previous.get(mac);
    return old && old.id!==ap.id ? [{mac,from:old.name,to:ap.name}] : [];
  });
}

// Project only paths containing the exact asset. Keep unlinked points visible.
export function pointProjection(graph: Graph, id: string) {
  const paths = graph.nodes.some(n => n.kind === 'POINT' && n.id === id)
    ? graph.paths.filter(p => p.nodes.includes(id) && !['AC','RS485'].includes(p.evidence)) : [];
  const visible = new Set([id, ...paths.flatMap(p => p.nodes)]);
  return project({ ...graph, paths, nodes: graph.nodes.filter(n => visible.has(n.id)) }, 'combined', '', '', false);
}
