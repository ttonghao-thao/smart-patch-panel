package com.smartpatch.panel.service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;

/** Parameterized filters shared by the SPP operations read APIs. SQL fragments are server-defined. */
public final class OperationsQuery {

    private final List<String> predicates = new ArrayList<>();
    private final List<Object> arguments = new ArrayList<>();

    public OperationsQuery and(String predicate, Object... values) {
        predicates.add(predicate);
        arguments.addAll(Arrays.asList(values));
        return this;
    }

    public OperationsQuery equal(String column, Object value) {
        if (value != null && (!(value instanceof String text) || !text.isBlank())) {
            and(column + " = ?", value);
        }
        return this;
    }

    public OperationsQuery contains(String column, String value) {
        if (value != null && !value.isBlank()) {
            String escaped = value.trim().replace("!", "!!").replace("%", "!%").replace("_", "!_");
            and(column + " ilike ? escape '!'", "%" + escaped + "%");
        }
        return this;
    }

    public OperationsQuery dates(String column, LocalDate from, LocalDate to) {
        if (from != null) {
            and(column + " >= ?", from.atStartOfDay());
        }
        if (to != null) {
            and(column + " < ?", to.plusDays(1).atStartOfDay());
        }
        return this;
    }

    public String where() {
        return predicates.isEmpty() ? "" : " where " + String.join(" and ", predicates);
    }

    public Object[] arguments() {
        return arguments.toArray();
    }

    public Map<String, Object> page(
        JdbcTemplate jdbc, String fields, String from, String order, int current, int size, int maxSize
    ) {
        int page = Math.max(current, 1);
        int limit = Math.min(Math.max(size, 1), maxSize);
        String filtered = from + where();
        Long total = jdbc.queryForObject("select count(*) " + filtered, Long.class, arguments());
        List<Object> pageArgs = new ArrayList<>(arguments);
        pageArgs.add(limit);
        pageArgs.add((long) (page - 1) * limit);
        return Map.of("records", jdbc.queryForList("select " + fields + " " + filtered + " order by " + order
            + " limit ? offset ?", pageArgs.toArray()), "total", total == null ? 0 : total, "current", page, "size", limit);
    }

    public static String normalizedMac(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT).replaceAll("[:.\\-]", "");
    }

    public static String macExpression(String column) {
        return "regexp_replace(upper(btrim(" + column + ")), '[:.-]', '', 'g')";
    }
}
