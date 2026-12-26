package com.smartpatch.panel.controller;

import java.util.Map;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

/** Only the summary columns are returned. Searchable profile fields stay in SQL. */
final class ResourceSearch {
    private ResourceSearch() {}

    static final String POINTS = """
        select 'INFO_POINT' as type, p.id, p.code, coalesce(t.name,p.service_type) as label,
               p.floor_id, p.room_id, null::bigint as job_id,
               concat_ws(' / ',b.name,f.name,concat_ws(' ',r.code,r.name)) as location,
               array[p.code,p.name,t.name,p.service_type,a.phone,a.department,a.person_name,a.ip_address,a.mac_address] as terms,
               regexp_replace(a.phone,'[^0-9]','','g') as phone, a.mac_address as mac,
               null::timestamp as observed_at
        from info_points p left join info_point_profiles a on a.info_point_id=p.id
        left join info_point_types t on t.code=p.service_type
        left join rooms r on r.id=p.room_id left join floors f on f.id=p.floor_id
        left join buildings b on b.id=f.building_id
        """;

    private static final String OTHERS = """
        union all
        select 'ROOM',r.id,r.code,r.name,r.floor_id,r.id,null,concat_ws(' / ',b.name,f.name),
               array[r.code,r.name],null,null,null
        from rooms r join floors f on f.id=r.floor_id left join buildings b on b.id=f.building_id
        union all
        select 'RACK',k.id,k.code,k.name,r.floor_id,r.id,null,concat_ws(' / ',b.name,f.name,r.code,r.name),
               array[k.code,k.name],null,null,null
        from racks k left join rooms r on r.id=k.room_id left join floors f on f.id=r.floor_id
        left join buildings b on b.id=f.building_id
        union all
        select 'DEVICE',d.id,d.device_id,concat_ws(' · ',d.ip_address,d.model),null,null,null,k.name,
               array[d.device_id,d.ip_address,d.model],null,null,null
        from devices d left join racks k on k.id=d.rack_id
        union all
        select 'SCAN_RESULT',s.id,coalesce(s.ip_address,s.mac_address),concat_ws(' · ',s.mac_address,s.hostname),
               null,null,s.job_id,s.port_name,array[s.ip_address,s.mac_address,s.hostname],null,s.mac_address,s.snapshot_time
        from scan_results s join scan_jobs j on j.id=s.job_id and j.scan_type='SNMP_MAC'
        """;

    // Literal substring matching also treats % and _ as ordinary input.
    private static final String MATCH = """
        cross join lateral (
          select min(case when lower(term)=q then 0 when starts_with(lower(term),q) then 1 else 2 end) as priority
          from unnest(terms) term where strpos(lower(term),q)>0
        ) direct
        cross join lateral (
          select case
            when lower(code)=q then 0
            when digits<>'' and phone=digits then 1
            when direct.priority is not null then direct.priority+1
            when digits<>'' and strpos(phone,digits)>0 then 3
            when hex<>'' and strpos(translate(lower(mac),':-.',''),hex)>0 then 3
            when not exists (select from unnest(string_to_array(q,' ')) part
              where strpos(lower(concat_ws(' ',location,code,label)),part)=0) then 4
          end as score
        ) ranked
        where score is not null
        """;

    private static String input(String param) {
        return """
            (select q, case when q ~ '^[+0-9() -]+$' then regexp_replace(q,'[^0-9]','','g') else '' end digits,
                    case when q ~ '^[a-f0-9:.-]+$' then translate(q,':-.','') else '' end hex
             from (select lower(cast(%s as text)) q) raw) input
            """.formatted(param);
    }

    static final String POINT_FILTER = "id in (select id from (" + POINTS + ") resources cross join "
        + input("{0}") + MATCH + ")";

    static Map<String,Object> find(JdbcTemplate jdbc, String keyword, String type, int page, int size) {
        String sql = "with hits as (select type,id,code,label,floor_id,room_id,job_id,location,observed_at,score,"
            + " case when digits<>'' and strpos(phone,digits)>0 then '电话' when score=4 then '位置' end as reason"
            + " from (" + POINTS + OTHERS + ") resources cross join " + input(":keyword") + MATCH
            + " and (:type in ('','ALL') or type=:type)) ";
        String fields = "matched.*, case when type='ROOM' then (select count(*) from info_points ip"
            + " where ip.room_id=matched.id) end point_count";
        String order = "score,observed_at desc nulls last,code,type,id";
        boolean preview = type.isEmpty();
        sql += preview
            ? "select " + fields + " from (select hits.*, count(*) over(partition by type) group_size, row_number() over(partition by type order by " + order
                + ") pos from hits) matched where pos<=3 order by pos," + order + " limit 9"
            : "select " + fields + " from hits matched order by " + order + " limit :limit offset :offset";
        var rows = new NamedParameterJdbcTemplate(jdbc).queryForList(sql,
            Map.of("keyword",keyword,"type",type,"limit",size+1,"offset",(long)(page-1)*size));
        int limit = preview ? 8 : size;
        return Map.of("records",rows.subList(0,Math.min(limit,rows.size())),
            "hasMore",rows.size()>limit || (preview && rows.stream().anyMatch(row -> ((Number)row.get("group_size")).longValue()>3)));
    }
}
