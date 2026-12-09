package com.smartpatch.panel.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** Read model for the service-center command history. */
@Service
@RequiredArgsConstructor
public class ServiceCommandQueryService {

    private static final String RECORDS_SQL = """
        select 'DTU_COMMAND' as record_source,
               c.id::text as source_id,
               c.command_no,
               c.command_type,
               'MQTT' as execution_channel,
               'DTU' as target_kind,
               coalesce(dtu.name, dtu.code, c.dtu_code, 'DTU #' || c.target_id::text, '未知 DTU') as target_name,
               coalesce(c.customer_id, dtu.customer_id) as customer_id,
               building.id as building_id, building.name as building_name,
               floor.id as floor_id, floor.name as floor_name, floor.floor_no,
               room.id as room_id, room.name as room_name,
               rack.id as rack_id, rack.name as rack_name, rack.code as rack_code,
               upper(c.status) as status, c.issued_by,
               c.created_at, c.published_at, c.responded_at, c.finished_at,
               c.result_message, 'EXECUTION_RESULT' as result_kind,
               null::bigint as response_count, null::bigint as target_count,
               null::bigint as success_count, null::bigint as failure_count,
               c.error_code::text as error_code, c.error_message,
               c.payload as detail_payload
        from commands c
        left join dtu_controllers dtu
          on dtu.id = c.target_id and upper(coalesce(c.target_type, '')) = 'DTU'
        left join devices device on device.id = dtu.device_id
        left join racks rack on rack.id = coalesce(dtu.rack_id, device.rack_id)
        left join rooms room on room.id = rack.room_id
        left join floors floor on floor.id = room.floor_id
        left join buildings building on building.id = floor.building_id
        where not c.control_test

        union all

        select 'DTU_BROADCAST' as record_source,
               broadcast.id::text as source_id,
               broadcast.message_id as command_no,
               broadcast.operation_type as command_type,
               'MQTT' as execution_channel,
               'DTU_BROADCAST' as target_kind,
               '租户 ' || nullif(broadcast.customer_id, '') || ' 的已注册 DTU' as target_name,
               broadcast.customer_id,
               null::bigint, null::varchar,
               null::bigint, null::varchar, null::integer,
               null::bigint, null::varchar,
               null::bigint, null::varchar, null::varchar,
               upper(broadcast.status) as status, 'system',
               broadcast.created_at, broadcast.published_at, response_summary.last_response_at, broadcast.completed_at,
               '已响应 ' || broadcast.response_count || ' / 目标 DTU ' || broadcast.expected_count,
               'RESPONSE_PROGRESS', broadcast.response_count::bigint, broadcast.expected_count::bigint,
               response_summary.success_count, response_summary.failure_count,
               null::text, broadcast.error_message, broadcast.payload::text
        from mqtt_broadcast_operations broadcast
        left join lateral (
            select max(response.received_at) as last_response_at,
                   count(*) filter (where response.success = true) as success_count,
                   count(*) filter (where response.success = false) as failure_count
            from mqtt_broadcast_responses response
            where response.operation_id = broadcast.id
        ) response_summary on true

        union all

        select 'DTU_DISCOVERY' as record_source,
               discovery.request_id as source_id,
               discovery.request_id as command_no,
               'DISCOVER' as command_type,
               'MQTT' as execution_channel,
               'DTU_BROADCAST' as target_kind,
               case when nullif(discovery.customer_id, '') is null then '全部已注册 DTU' else '租户 ' || discovery.customer_id || ' 的已注册 DTU' end as target_name,
               discovery.customer_id,
               null::bigint, null::varchar,
               null::bigint, null::varchar, null::integer,
               null::bigint, null::varchar,
               null::bigint, null::varchar, null::varchar,
               upper(case when discovery.status = 'FAILED' then 'FAILED'
                          when discovery.response_count > 0 then 'RESPONDED'
                          when discovery.expires_at <= now() then 'TIMED_OUT'
                          else discovery.status end) as status,
               'system',
               discovery.created_at, discovery.published_at, discovery.last_response_at, null::timestamp,
               '已响应 ' || discovery.response_count || ' 台 DTU',
               'RESPONSE_PROGRESS', discovery.response_count::bigint, null::bigint,
               null::bigint, null::bigint,
               null::text, discovery.error_message, json_build_object('topic', discovery.topic, 'expiresAt', discovery.expires_at)::text
        from mqtt_discovery_requests discovery

        union all

        select 'SWITCH_OPERATION' as record_source,
               log.id::text as source_id,
               'NMS-OP-' || log.id as command_no,
               log.action as command_type,
               'SNMP' as execution_channel,
               case when log.target_type = 'SWITCH_PORT' then 'SWITCH_PORT' else 'SWITCH' end as target_kind,
               case when log.action = 'SNMP_POLL_ALL' then '全部交换机'
                    when port.id is not null then coalesce(sw.switch_name, sw.switch_code, '交换机') || ' / ' || coalesce(port.if_name, port.port_no, '端口 #' || port.id)
                    else coalesce(sw.switch_name, sw.switch_code, log.target_id, '未知交换机') end as target_name,
               null::varchar,
               building.id as building_id, building.name as building_name,
               floor.id as floor_id, floor.name as floor_name, floor.floor_no,
               room.id as room_id, room.name as room_name,
               rack.id as rack_id, rack.name as rack_name, rack.code as rack_code,
               upper(log.result_status) as status, log.operator_name as issued_by,
               log.created_at, null::timestamp, null::timestamp, null::timestamp,
               log.message as result_message, 'EXECUTION_RESULT' as result_kind,
               null::bigint, null::bigint, null::bigint, null::bigint,
               null::text, case when log.result_status = 'FAILED' then log.message end as error_message,
               log.request_payload::text as detail_payload
        from nms_operation_logs log
        left join nms_switch_ports port
          on log.target_type = 'SWITCH_PORT'
         and log.target_id ~ '^[0-9]+$'
         and port.id = log.target_id::bigint
        left join nms_switches sw
          on sw.id = coalesce(
              case when log.target_type = 'SWITCH' and log.target_id ~ '^[0-9]+$' then log.target_id::bigint end,
              port.switch_id
          )
        left join racks rack on rack.id = sw.rack_id
        left join rooms room on room.id = rack.room_id
        left join floors floor on floor.id = room.floor_id
        left join buildings building on building.id = floor.building_id
        where log.action in ('SWITCH_SNMP_DISCOVER', 'SWITCH_SNMP_POLL', 'VCT_TEST', 'SNMP_POLL_ALL')
        """;

    private final JdbcTemplate jdbcTemplate;

    public Map<String, Object> query(QueryRequest request) {
        int current = Math.max(request.current(), 1);
        int size = Math.min(Math.max(request.size(), 1), 200);
        List<Object> args = new ArrayList<>();
        String where = whereClause(request, args);
        String source = " from (" + RECORDS_SQL + ") command_records " + where;
        Long total = jdbcTemplate.queryForObject("select count(*)" + source, Long.class, args.toArray());
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(size);
        pageArgs.add((current - 1) * size);
        List<Map<String, Object>> records = jdbcTemplate.queryForList(
            "select *" + source + " order by created_at desc, record_source, source_id desc limit ? offset ?",
            pageArgs.toArray()
        );
        return Map.of("records", records, "total", total == null ? 0 : total, "current", current, "size", size);
    }

    public Map<String, Object> options() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("buildings", jdbcTemplate.queryForList("select id, code, name from buildings order by code, id"));
        result.put("floors", jdbcTemplate.queryForList("select id, building_id, floor_no, name from floors order by building_id, floor_no, id"));
        result.put("rooms", jdbcTemplate.queryForList("select id, floor_id, code, name from rooms order by floor_id, code, id"));
        result.put("racks", jdbcTemplate.queryForList("select id, room_id, code, name from racks order by room_id, code, id"));
        result.put("commandTypes", jdbcTemplate.queryForList("""
            select command_type from (
                select distinct command_type from commands where not control_test
                union
                select distinct operation_type as command_type from mqtt_broadcast_operations
                union
                select 'DISCOVER' as command_type from mqtt_discovery_requests
                union
                select distinct action as command_type from nms_operation_logs
                 where action in ('SWITCH_SNMP_DISCOVER', 'SWITCH_SNMP_POLL', 'VCT_TEST', 'SNMP_POLL_ALL')
            ) types
            order by command_type
            """).stream().map(row -> row.get("command_type")).toList());
        return result;
    }

    private String whereClause(QueryRequest request, List<Object> args) {
        List<String> conditions = new ArrayList<>();
        equals(conditions, args, "target_kind", request.targetKind());
        equals(conditions, args, "command_type", request.commandType());
        status(conditions, args, request.status());
        equals(conditions, args, "building_id", request.buildingId());
        equals(conditions, args, "floor_id", request.floorId());
        equals(conditions, args, "room_id", request.roomId());
        equals(conditions, args, "rack_id", request.rackId());
        if (request.keyword() != null && !request.keyword().isBlank()) {
            conditions.add("(command_no ilike ? or command_type ilike ? or target_name ilike ? or customer_id ilike ? or issued_by ilike ?)");
            String keyword = "%" + request.keyword().trim() + "%";
            for (int index = 0; index < 5; index++) {
                args.add(keyword);
            }
        }
        String timeColumn = switch (request.timeField() == null ? "createdAt" : request.timeField()) {
            case "publishedAt" -> "published_at";
            case "respondedAt" -> "responded_at";
            case "finishedAt" -> "finished_at";
            default -> "created_at";
        };
        if (request.start() != null && !request.start().isBlank()) {
            conditions.add(timeColumn + " >= ?::timestamp");
            args.add(request.start());
        }
        if (request.end() != null && !request.end().isBlank()) {
            conditions.add(timeColumn + " <= ?::timestamp");
            args.add(request.end());
        }
        return conditions.isEmpty() ? "" : " where " + String.join(" and ", conditions);
    }

    private void equals(List<String> conditions, List<Object> args, String column, Object value) {
        if (value != null && !String.valueOf(value).isBlank()) {
            conditions.add(column + " = ?");
            args.add(value);
        }
    }

    private void status(List<String> conditions, List<Object> args, String status) {
        if (status == null || status.isBlank()) {
            return;
        }
        switch (status) {
            case "SUCCESS" -> conditions.add("status in ('SUCCESS', 'COMPLETED', 'RESPONDED', 'APPLIED')");
            case "FAILED" -> conditions.add("status in ('FAILED', 'ERROR', 'PARTIAL_TIMEOUT')");
            case "PUBLISHED" -> conditions.add("status in ('PENDING', 'PUBLISHING', 'PUBLISHED', 'RUNNING')");
            default -> {
                conditions.add("status = ?");
                args.add(status);
            }
        }
    }

    public record QueryRequest(
        int current,
        int size,
        String keyword,
        String targetKind,
        String commandType,
        String status,
        Long buildingId,
        Long floorId,
        Long roomId,
        Long rackId,
        String timeField,
        String start,
        String end
    ) {
    }
}
