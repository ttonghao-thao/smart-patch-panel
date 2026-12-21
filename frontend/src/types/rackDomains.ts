export interface DomainRack {
  rack_id: number;
  rack_name: string;
  code: string;
  building_id: number;
  path: string;
  domain_label: string;
  domains?: string;
  default_dtu_id?: number;
  explicit_default?: number;
  switch_count: number;
  direct_count: number;
}
export interface Controller {
  id: number;
  customer_id: string;
  code: string;
  device_id?: number;
  rack_id?: number;
  building_id?: number;
  path?: string;
  start_u?: number;
  online_status: string;
  controlled?: number;
}
export interface Membership {
  dtu_id: number;
  rack_id: number;
  code: string;
  sources: string;
  panel_count: number;
}
export interface Domains { racks: DomainRack[]; controllers: Controller[]; members: Membership[] }
export interface Cascade {
  summary: {
    dtuId: number; code: string; dtuStatus: string;
    controller: { deviceId?: number; rack?: string; startU?: number };
    panels: {
      id?: number; device_id?: number; panel_id?: string; panel_rack?: string; rack_id?: number;
      start_u?: number; position?: number; address?: number; communication: string;
      register_missing?: boolean; runtime_missing?: boolean; last_online_at?: string; offline_since?: string;
    }[];
  };
  orderConfirmed: boolean;
  warning?: string;
  cascadeBoundary?: { lastOnline?: number; firstAffected: number; end: number };
}
export function sourceLabel(member?: Membership) {
  return member?.sources.replace('HOST','DTU 安装').replace('PANEL_CONTROL','面板实控').replace('MANUAL','人工关联') || '未关联';
}

export function rackLabel(domains: Domains | undefined, id?: number | null, fallback?: string | null) {
  const rack = domains?.racks.find(r => r.rack_id === id);
  const name = rack?.rack_name || fallback;
  return [name, rack?.code || (id ? '#' + id : '')].filter(Boolean).join(' · ');
}

export function withRackCodes(data: Domains): Domains {
  const racks = data.racks.map(r => ({ ...r, path: [r.path, r.code].filter(Boolean).join(' · ') }));
  const paths = new Map(racks.map(r => [r.rack_id, r.path]));
  return { ...data, racks, controllers: data.controllers.map(c => ({
    ...c, path: c.rack_id ? paths.get(c.rack_id) || c.path : c.path
  })) };
}
