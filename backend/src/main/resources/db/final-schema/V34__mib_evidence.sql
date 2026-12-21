alter table nms_switches add column mib_policy jsonb;
alter table nms_mac_snapshots
    add column network_scope text,
    add column bridge_port integer,
    add column fdb_id bigint,
    add column fdb_status integer,
    add column vlan_candidates integer[],
    add column mib_context text;
create index ix_mib_port_history on nms_mac_snapshots(device_port_id,snapshot_time desc,id desc);
create index ix_mib_scope_lookup on nms_mac_snapshots(mac_address,snapshot_time desc);
create index ix_mib_fdb on nms_mac_snapshots(customer_id,network_scope,vlan_id,mac_address,snapshot_time desc);
comment on column scan_results.ip_address is 'Legacy switch management IP, never an endpoint IP';
alter table access_sources drop constraint access_sources_protocol_check,
    add check(protocol in ('CAPWAP','FDB','IP')),
    add column mib_policy jsonb,
    add column customer_id bigint references nms_customers on delete set null,
    add column coverage jsonb;
create table mib_neighbors (
    id bigserial primary key,
    switch_id bigint references nms_switches on delete cascade,
    access_id bigint references access_devices(id) on delete cascade,
    customer_id bigint references nms_customers on delete set null,
    network_scope text not null, vlan_id integer,
    if_index integer not null, ip inet not null, mac text not null,
    kind integer, state integer, agent_ticks bigint, origin text not null,
    observed_at timestamp not null default now(),
    check(num_nonnulls(switch_id,access_id)=1)
);
create index ix_neighbor_mac on mib_neighbors(customer_id,network_scope,vlan_id,mac,observed_at desc);
create index ix_neighbor_scope on mib_neighbors(mac,network_scope,vlan_id,observed_at desc);
create index ix_neighbor_ip on mib_neighbors(ip,observed_at desc);
create index ix_neighbor_expiry on mib_neighbors(observed_at);
create index ix_neighbor_switch on mib_neighbors(switch_id,observed_at desc);
create index ix_neighbor_access on mib_neighbors(access_id,observed_at desc);

-- A scope is an operator-confirmed L2/VRF pair. Unassigned customers can
-- correlate on the same agent only. Keep the observed interface for link-local IPs.
create view mib_endpoint_evidence as
select f.id,f.network_scope,f.vlan_id,f.fdb_id,f.fdb_status,f.mib_context,
    array_to_string(f.vlan_candidates,',') vlan_candidates,
    f.switch_id,f.switch_port_id,f.device_port_id,f.mac_address,f.snapshot_time,f.scan_job_id,
    f.customer_id,f.source,ip.endpoint_ips,ip.evidence,ip.ip_conflict,
    case when f.fdb_status=3 then 'OBSERVED_REACHABILITY' else 'UNKNOWN' end relation
from nms_mac_snapshots f
left join lateral (
    select bool_or(exists (
            select 1 from mib_neighbors other
            where other.ip=n.ip and other.mac<>n.mac and other.network_scope=n.network_scope
              and other.vlan_id=n.vlan_id and other.kind in (3,4)
              and (other.customer_id=n.customer_id or (n.customer_id is null and other.switch_id=n.switch_id))
              and other.observed_at between n.observed_at-interval '5 minutes' and n.observed_at+interval '5 minutes'
              and other.observed_at<=now()
              and (not (n.ip <<= 'fe80::/10'::inet) or
                  (other.if_index=n.if_index and other.switch_id is not distinct from n.switch_id
                    and other.access_id is not distinct from n.access_id))
        )) ip_conflict,
        string_agg(distinct host(n.ip),', ' order by host(n.ip)) endpoint_ips,
        jsonb_agg(jsonb_build_object('id',n.id,'ip',host(n.ip),'ifIndex',n.if_index,'source',n.origin,
            'switchId',n.switch_id,'accessId',n.access_id,'observedAt',n.observed_at,'type',n.kind,
            'state',n.state,'ticks',n.agent_ticks) order by n.observed_at desc)::text evidence
    from (
        select distinct on (g.switch_id,g.access_id,g.if_index,g.ip) g.*
        from mib_neighbors g
        left join access_sources a on a.device_id=g.access_id
        left join nms_switches w on w.id=g.switch_id
        where f.network_scope<>'' and f.fdb_status=3 and g.network_scope=f.network_scope
          and g.mac=f.mac_address and g.vlan_id=f.vlan_id
          and (g.customer_id=f.customer_id or (g.customer_id is null and f.customer_id is null and g.switch_id=f.switch_id))
          and g.kind in (3,4) and (g.origin='ARP' or g.state in (1,2,3,4,6))
          and g.observed_at<=now() and g.observed_at between f.snapshot_time-interval '5 minutes' and f.snapshot_time+interval '5 minutes'
          and (f.snapshot_time<now()-interval '10 minutes' and not exists(
                select 1 from nms_switches owner where owner.id=f.switch_id and owner.last_successful_poll_at=f.snapshot_time
                and owner.online_status='ONLINE' and f.snapshot_time>=now()-make_interval(secs=>2*coalesce(owner.poll_seconds,300)))
            or (a.enabled and a.state='READY' and a.customer_id=g.customer_id and a.last_success=g.observed_at
                and a.last_success>=now()-make_interval(secs=>a.period_seconds*2))
            or (w.online_status='ONLINE' and w.last_successful_poll_at=g.observed_at
                and w.customer_id is not distinct from g.customer_id and w.last_poll_time=w.last_successful_poll_at
                and w.last_successful_poll_at>=now()-make_interval(secs=>coalesce(w.poll_seconds,300)*2)))
        order by g.switch_id,g.access_id,g.if_index,g.ip,g.observed_at desc limit 64
    ) n
) ip on true;


-- IF/LLDP remain usable when another domain fails. Only complete FDB
-- observations can be used as negative evidence by link diagnostics.
create or replace view link_port_observations as
select sp.id,sp.device_port_id,sp.switch_id,sp.oper_status,sp.admin_status,sp.mac_count,
    sp.last_poll_time,sw.customer_id,sp.if_name,sw.switch_name,policy.baseline_mbps,
    policy.terminal and coalesce((m.metrics->>'fdbComplete')::boolean,true) and sp.physical_interface and sp.if_type is distinct from 161 and sp.admin_status='UP' and sp.mac_count<=1
        and (m.metrics->'bridges'->>sp.if_index::text) is null as terminal,
    sw.poll_seconds,change.changed_at,change.previous_oper_status,
    sample.speed_mbps,sample.crc_delta,prior.speed_mbps as prior_speed,prior.crc_delta as prior_crc,
    prior.sampled_at as prior_time,prior.oper_status as prior_oper
from nms_switch_ports sp join nms_switches sw on sw.id=sp.switch_id
join devices d on d.id=sw.device_id and d.status='ACTIVE'
join ports p on p.id=sp.device_port_id and p.device_id=d.id
left join switch_port_state_changes change on change.device_port_id=p.id
left join switch_metrics m on m.switch_id=sw.id and m.sampled_at=sp.last_poll_time
left join lateral (
    select count(*)=1 and bool_and(port_role in ('NORMAL_TERMINAL','PRINTER','CAMERA','ACCESS_CONTROL')
        and mac_limit=1 and mac_policy='STRICT_SINGLE') as terminal,max(baseline_mbps) as baseline_mbps
    from nms_mac_policies where device_port_id=p.id and status='ACTIVE'
) policy on true
left join switch_port_samples sample on sample.switch_port_id=sp.id and sample.sampled_at=sp.last_poll_time
left join lateral (
    select * from switch_port_samples s where s.switch_port_id=sp.id and s.device_port_id=p.id
    and s.sampled_at<sp.last_poll_time order by s.sampled_at desc limit 1
) prior on true
where sw.online_status='ONLINE' and (sw.collection_status='COMPLETE' or (sw.collection_status='PARTIAL'
    and m.metrics#>>'{coverage,IF,status}'='SUCCESS_DATA')) and sp.status<>'STALE'
    and sp.last_poll_time=sw.last_successful_poll_at and sw.last_poll_time=sw.last_successful_poll_at
    and sp.last_poll_time<=now();

-- Scope and port guards are shared by analysis and recovery. Preserve the
-- old semantics only for samples predating domain coverage.
create function mib_edge_sample(agent bigint, sample timestamp, idx integer) returns boolean
language sql stable as $$
    select not exists (
        select 1 from switch_metrics m where switch_id=agent and sampled_at=sample
          and (metrics->>'fdbComplete'='false' or metrics->'bridges'->idx::text is not null
            or jsonb_path_exists(coalesce(metrics->'neighbors'->idx::text,'[]'::jsonb),
                '$[*] ? (@.kind == "BRIDGE" || @.kind == "AP")'))
    )
$$;
