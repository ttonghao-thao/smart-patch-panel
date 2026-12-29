package com.smartpatch.panel.topology;

final class TopologySql {
    private TopologySql() {}

    static final String ASSETS = """
        with assets as (
            select 'device:'||d.id id,case when upper(d.device_type) like '%SWITCH%' or d.device_type like '%交换机%'
                then 'SWITCH' else 'PANEL' end kind,d.device_id name,d.rack_id,null::bigint room_id,null::bigint floor_id,
                d.start_u,d.ip_address,sw.id switch_id,sw.sys_name,sw.customer_id,
                case when sw.id is not null then case when sw.online_status='ONLINE' and sw.collection_status='COMPLETE'
                    and sw.last_poll_time=sw.last_successful_poll_at and sw.last_poll_time between
                    now()-2*coalesce(sw.poll_seconds*1000,?)*interval '1 millisecond' and now()
                    then 'ONLINE' else 'UNKNOWN' end when is_passive_panel_type(d.device_type) then 'NOT_APPLICABLE' else runtime.communication end status,
                coalesce(sw.last_poll_time,runtime.last_success_at) observed_at,null::text point_type,null::text registered_mac,d.device_type type_code
            from devices d left join nms_switches sw on sw.device_id=d.id
            left join (select device_id,min(communication) communication,max(last_success_at) last_success_at
                from panel_runtime where active group by device_id having count(*)=1) runtime on runtime.device_id=d.id
            where d.status='ACTIVE' and (upper(d.device_type) ~ 'SWITCH|PATCH|PANEL|交换机|配线'
                or exists(select 1 from ports p join planned_port_links l on p.id in (l.port_a_id,l.port_b_id)
                    where p.device_id=d.id and l.status='ACTIVE'))
            union all
            select 'point:'||i.id,'POINT',concat_ws(' · ',i.code,nullif(i.name,i.code)),null,i.room_id,i.floor_id,
                null,pr.ip_address,null,null,null,null,null,coalesce(i.service_type,i.point_type),pr.mac_address,i.service_type
            from info_points i left join info_point_profiles pr on pr.info_point_id=i.id where i.status='ACTIVE'
            union all
            select 'dtu:'||d.id,'DTU',d.code||' · '||d.name,a.rack_id,null,null,
                a.start_u,d.ip_address,null,null,null,d.online_status,d.heartbeat_time,null,null,coalesce(a.device_type,'DTU')
            from dtu_controllers d left join devices a on a.id=d.device_id where not d.archived
        )
        select a.*,rd.domain_label,rd.default_dtu_id,
            case when a.kind='DTU' then split_part(a.id,':',2)::bigint
                 when a.kind='PANEL' then (select dtu_id from panel_asset_ownership where 'device:'||device_id=a.id)
                 when a.kind='POINT' then (select management_domain_id from rack_link_locations where 'point:'||info_point_id=a.id)
                 when a.kind='SWITCH' then rd.default_dtu_id end as management_domain_id,r.name rack,m.id room_id,m.name room,f.id floor_id,f.name floor,b.id building_id,b.name building
        from assets a left join rack_domains rd on rd.rack_id=a.rack_id left join racks r on r.id=a.rack_id left join rooms m on m.id=coalesce(r.room_id,a.room_id)
        left join floors f on f.id=coalesce(m.floor_id,a.floor_id) left join buildings b on b.id=f.building_id
        order by a.id
        """;

    static final String PORTS = """
        with samples as materialized (
            select m.switch_id,m.metrics,prev.metrics previous,prev.sampled_at prior_time,
                extract(epoch from m.sampled_at-prev.sampled_at) seconds
            from nms_switches sw join switch_metrics m on m.switch_id=sw.id and m.sampled_at=sw.last_successful_poll_at
            left join lateral (select metrics,sampled_at from switch_metrics where switch_id=sw.id
                and sampled_at<m.sampled_at order by sampled_at desc limit 1) prev on true
        ), fresh as (
            select o.*,sp.if_index::text idx from link_port_observations o join nms_switch_ports sp on sp.id=o.id
            where o.last_poll_time>now()-2*coalesce(o.poll_seconds*1000,?)*interval '1 millisecond'
        )
        select 'device:'||a.device_id root,a.id device_port_id,a.port_name source_port,l.planned_link_id,
            loc.cross_rack,loc.switch_path,loc.panel_path,loc.link_domain,
            'device:'||p.device_id panel,p.port_name panel_port,'point:'||l.info_point_id point,
            coalesce(h.status,'UNKNOWN') status,h.evidence->>'rfid' rfid,h.evidence->>'diagnosis' diagnosis,
            h.evidence->>'business' business,h.computed_at,l.plan_version,
            (select max(id) from alerts where source_type='PLANNED_LINK' and source_id=l.planned_link_id
                and lifecycle_status in ('ACTIVE','ACKED','PROCESSING') and first_seen_at>=l.plan_version) alert_id,
            s.metrics->>'localChassis' local_chassis,f.id switch_port_id,f.if_name,f.oper_status,f.last_poll_time observed_at,f.speed_mbps,policy.role,
            case when prior.id is not null then round(switch_delta(s.previous,s.metrics,'hcIn',f.idx)*8/s.seconds/1000000,4) end in_mbps,
            case when prior.id is not null then round(switch_delta(s.previous,s.metrics,'hcOut',f.idx)*8/s.seconds/1000000,4) end out_mbps,
            (s.metrics->'neighbors'->f.idx)::text neighbors,s.metrics->'bridges'->>f.idx bridge,
            (select jsonb_agg(jsonb_build_object('mac',mac_address,'vlan',vlan_id,'scope',network_scope,
                    'endpoint_ips',endpoint_ips,'ip_conflict',ip_conflict,'vlan_candidates',vlan_candidates,'evidence_id',id,
                    'relation',relation,'fdb_id',fdb_id,'customer',customer_id,'fdb_status',fdb_status) order by id)::text
                from mib_endpoint_evidence where switch_port_id=f.id and device_port_id=a.id and switch_id=f.switch_id
                and snapshot_time=f.last_poll_time and source='SNMP') macs
        from ports a left join link_endpoints l on l.port_a_id=a.id
        left join rack_link_locations loc on loc.id=l.planned_link_id
        left join ports p on p.id=l.port_b_id
        left join link_health_states h on h.planned_link_id=l.planned_link_id and h.plan_version=l.plan_version
            and h.computed_at between now()-interval '1 minute' and now()
        left join fresh f on f.device_port_id=a.id and (l.plan_version is null or f.last_poll_time>=l.plan_version)
        left join samples s on s.switch_id=f.switch_id
        left join switch_port_samples prior on prior.switch_port_id=f.id and prior.device_port_id=a.id
            and prior.sampled_at=s.prior_time and s.seconds>0 and s.seconds<=2*coalesce(f.poll_seconds,?/1000.0)
            and (l.plan_version is null or s.prior_time>=l.plan_version)
        left join lateral (select case when count(*)=1 then min(port_role) when count(*)>1 then 'CONFLICT' end role
            from nms_mac_policies where device_port_id=a.id and status='ACTIVE') policy on true
        where l.planned_link_id is not null or f.id is not null order by a.id
        """;

    static final String MANAGEMENT = """
        select 'dtu:'||d.id root,1 bus,p.id binding_id,
            p.panel_id,'device:'||p.device_id panel,p.address,p.position,p.communication status,
            p.last_success_at observed_at
        from dtu_controllers d left join panel_runtime p on p.dtu_id=d.id and p.active
        where not d.archived order by d.id,bus,p.position
        """;
}
