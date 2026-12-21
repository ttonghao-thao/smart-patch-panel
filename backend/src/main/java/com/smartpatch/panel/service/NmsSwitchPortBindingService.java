package com.smartpatch.panel.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Binds SNMP-observed physical interfaces to stable device ports without using
 * ifIndex as a front-panel port number.
 */
@Service
@RequiredArgsConstructor
public class NmsSwitchPortBindingService {

    private static final Pattern PHYSICAL_PORT_NAME = Pattern.compile(
        "^(?:GE|GI|GIGE|GIGABITETHERNET|XGE|XGIGABITETHERNET|TE|TENGIGABITETHERNET|TWENTYFIVEGIGE|HUNDREDGIGE|FA|FASTETHERNET|ETH|ETHERNET)(?:\\d+/)*([1-9]\\d*)$",
        Pattern.CASE_INSENSITIVE
    );

    private final JdbcTemplate jdbcTemplate;

    public int rebuildBindings(Long switchId) {
        jdbcTemplate.update(
            "update nms_switch_ports set device_port_id = null, binding_method = null, medium_type = 'UNKNOWN' where switch_id = ?",
            switchId
        );
        List<Map<String, Object>> observed = jdbcTemplate.queryForList(
            """
            select id, if_index, if_name, if_descr, if_type, physical_interface,
                (select metrics->'interfaces'->sp.if_index::text->>'entityName' from switch_metrics
                    where switch_id=sp.switch_id and sampled_at=sp.last_poll_time limit 1) entity_name,
                (select metrics->'interfaces'->sp.if_index::text->>'ambiguous' from switch_metrics
                    where switch_id=sp.switch_id and sampled_at=sp.last_poll_time limit 1) ambiguous
            from nms_switch_ports sp
            where switch_id = ? and status <> 'STALE'
            order by id
            """,
            switchId
        );
        List<Map<String, Object>> configured = jdbcTemplate.queryForList(
            """
            select port.id, port.port_id, port.port_name, port.port_type
            from nms_switches sw
            join ports port on port.device_id = sw.device_id
            where sw.id = ?
            order by port.port_id, port.id
            """,
            switchId
        );

        Map<String, List<Map<String, Object>>> configuredByName = new HashMap<>();
        Map<Integer, List<Map<String, Object>>> configuredByNumber = new HashMap<>();
        for (Map<String, Object> port : configured) {
            configuredByName.computeIfAbsent(normalizeName(port.get("port_name")), ignored -> new ArrayList<>()).add(port);
            configuredByNumber.computeIfAbsent(integer(port.get("port_id")), ignored -> new ArrayList<>()).add(port);
        }
        Map<Integer, Integer> observedNumberCounts = new HashMap<>();
        for (Map<String, Object> port : observed) {
            Integer number = physicalPortNumber(port);
            if (number != null) {
                observedNumberCounts.merge(number, 1, Integer::sum);
            }
        }

        Map<Long,List<Match>> claims=new HashMap<>();
        Map<Long,Match> proposed=new HashMap<>();
        int bound = 0;
        for (Map<String, Object> observedPort : observed) {
            if (!Boolean.TRUE.equals(observedPort.get("physical_interface"))) {
                continue;
            }
            if ("true".equals(observedPort.get("ambiguous"))) continue;
            Map<Long,Match> matches=new HashMap<>();
            boolean ambiguous=false;
            for (String field:List.of("if_name","if_descr","entity_name")) {
                String key=normalizeName(observedPort.get(field));
                if (key.isBlank()) continue;
                var candidates=configuredByName.getOrDefault(key,List.of());
                if (candidates.size()>1) ambiguous=true;
                for (var candidate:candidates) matches.put(number(candidate.get("id")),
                    new Match(candidate,field.equals("entity_name")?"ENTITY_ALIAS":"IF_NAME_EXACT"));
            }
            if (ambiguous || matches.size()>1) continue;
            Match match = matches.values().stream().findFirst().orElse(null);
            if (match == null) {
                Integer number = physicalPortNumber(observedPort);
                List<Map<String, Object>> candidates = number == null ? List.of() : configuredByNumber.getOrDefault(number, List.of());
                if (number != null && observedNumberCounts.getOrDefault(number, 0) == 1 && candidates.size() == 1) {
                    match = new Match(candidates.get(0), "PHYSICAL_PORT_NUMBER_UNIQUE");
                }
            }
            if (match == null) {
                continue;
            }
            proposed.put(number(observedPort.get("id")),match);
            claims.computeIfAbsent(number(match.configured().get("id")),k->new ArrayList<>()).add(match);
        }
        for (var observedPort:observed) {
            Match match=proposed.get(number(observedPort.get("id")));
            if(match==null || claims.get(number(match.configured().get("id"))).size()!=1) continue;
            int updated = jdbcTemplate.update(
                """
                update nms_switch_ports
                set device_port_id = ?, binding_method = ?, medium_type = ?,
                    port_type = ?, updated_at = now()
                where id = ? and switch_id = ? and device_port_id is null
                """,
                number(match.configured().get("id")),
                match.method(),
                mediumType(match.configured().get("port_type")),
                text(match.configured().get("port_type"), "UNKNOWN"),
                number(observedPort.get("id")),
                switchId
            );
            bound += updated;
        }
        jdbcTemplate.update(
            """
            update nms_mac_policies policy
            set switch_port_id = null, updated_at = now()
            from ports port
            join nms_switches sw on sw.device_id = port.device_id
            where policy.device_port_id = port.id
              and sw.id = ?
              and policy.switch_port_id is not null
            """,
            switchId
        );
        jdbcTemplate.update(
            """
            update nms_mac_policies policy
            set switch_port_id = observed.id, updated_at = now()
            from nms_switch_ports observed
            where policy.device_port_id = observed.device_port_id
              and observed.switch_id = ?
              and observed.device_port_id is not null
              and policy.switch_port_id is distinct from observed.id
            """,
            switchId
        );
        return bound;
    }

    static boolean isPhysicalInterface(Integer ifType, String ifName, String ifDescr) {
        if (ifType == null || ifType != 6) {
            return false;
        }
        String value = normalizeInterface(firstText(ifName, ifDescr));
        return PHYSICAL_PORT_NAME.matcher(value).matches();
    }

    private Integer physicalPortNumber(Map<String, Object> observed) {
        String value = normalizeInterface(firstText(observed.get("if_name"), observed.get("if_descr")));
        Matcher matcher = PHYSICAL_PORT_NAME.matcher(value);
        return matcher.matches() ? Integer.valueOf(matcher.group(1)) : null;
    }

    private String normalizeName(Object value) {
        return value == null ? "" : String.valueOf(value).replaceAll("[^A-Za-z0-9]", "").toUpperCase(Locale.ROOT);
    }

    private static String normalizeInterface(String value) {
        return value == null ? "" : value.replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT);
    }

    private static String firstText(Object first, Object second) {
        String value = text(first, null);
        return value == null ? text(second, "") : value;
    }

    private static String mediumType(Object value) {
        String type = text(value, "").toUpperCase(Locale.ROOT);
        if (type.contains("RJ45") || type.equals("GE") || type.contains("COPPER")) {
            return "COPPER";
        }
        if (type.contains("SFP") || type.contains("FIBER") || type.contains("OPTICAL")) {
            return "FIBER";
        }
        return "UNKNOWN";
    }

    private static String text(Object value, String fallback) {
        return value == null || String.valueOf(value).isBlank() ? fallback : String.valueOf(value).trim();
    }

    private static Long number(Object value) {
        return value instanceof Number number ? number.longValue() : Long.valueOf(String.valueOf(value));
    }

    private static Integer integer(Object value) {
        return value instanceof Number number ? number.intValue() : Integer.valueOf(String.valueOf(value));
    }

    private record Match(Map<String, Object> configured, String method) {
    }
}
