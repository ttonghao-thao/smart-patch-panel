package com.smartpatch.panel.service.vct;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

@Component
public class VctResultParser {

    private static final Pattern ANSI = Pattern.compile("\\u001B\\[[;\\d?]*[ -/]*[@-~]");
    private static final Pattern PAIR_LENGTH = Pattern.compile(
        "(?im)Pair\\s*([ABCD])\\s+length\\s*:\\s*(\\d+(?:\\.\\d+)?)\\s*(?:meters?|metres?|m)"
    );
    private static final Pattern PAIR_STATE = Pattern.compile("(?im)Pair\\s*([ABCD])\\s+state\\s*:\\s*([^\\r\\n]+)");
    private static final Pattern CISCO_PAIR = Pattern.compile(
        "(?im)Pair\\s+([ABCD])\\s+(\\d+(?:\\.\\d+)?)\\s+(?:\\+/-\\s+\\d+(?:\\.\\d+)?\\s+)?meters?\\s+Pair\\s+[ABCD]\\s+([A-Za-z()_-]+)"
    );
    private static final Pattern LEGACY_STATUS = Pattern.compile(
        "(?im)Cable\\s+status\\s*:\\s*([^,\\r\\n]+)(?:,\\s*(\\d+(?:\\.\\d+)?)\\s*(?:meters?|metres?|m))?"
    );
    private static final Pattern CISCO_DIRECT_STATUS = Pattern.compile(
        "(?im)Cable\\s+is\\s+(open|broken|shorted|normal)\\s+at\\s+(\\d+(?:\\.\\d+)?)\\s+meters?"
    );
    private static final Pattern UNSUPPORTED = Pattern.compile(
        "(?i)(not\\s*support(?:ed)?|unsupported|fiber ports? are not supported|notSupport)"
    );
    private static final Pattern IN_PROGRESS = Pattern.compile("(?i)(in[ -]?progress|test is running|testing)");
    private static final Pattern COMMAND_ERROR = Pattern.compile(
        "(?im)(%\\s*(?:invalid input|incomplete command|unknown command)|unrecognized command|wrong parameter|error\\s*:|failed to execute|permission denied|authorization failed|insufficient privilege)"
    );

    public static boolean commandRejected(String output) {
        return commandError(output) != null;
    }

    // Only return a known diagnostic token, never arbitrary CLI text.
    static String commandError(String output) {
        if (output == null) return null;
        Matcher match = COMMAND_ERROR.matcher(ANSI.matcher(output).replaceAll(""));
        return match.find() ? match.group().replaceAll("\\s+", " ").trim() : null;
    }

    public VctParsedResult parse(String rawOutput) {
        String output = sanitize(rawOutput);
        if (UNSUPPORTED.matcher(output).find()) {
            return new VctParsedResult("UNSUPPORTED", Map.of(), null, null, "当前端口或交换机软件不支持 VCT");
        }

        Map<String, MutablePair> pairs = new LinkedHashMap<>();
        Matcher lengthMatcher = PAIR_LENGTH.matcher(output);
        while (lengthMatcher.find()) {
            pair(pairs, lengthMatcher.group(1)).length = decimal(lengthMatcher.group(2));
        }
        Matcher stateMatcher = PAIR_STATE.matcher(output);
        while (stateMatcher.find()) {
            pair(pairs, stateMatcher.group(1)).state = normalizeState(stateMatcher.group(2));
        }
        Matcher ciscoMatcher = CISCO_PAIR.matcher(output);
        while (ciscoMatcher.find()) {
            MutablePair pair = pair(pairs, ciscoMatcher.group(1));
            pair.length = decimal(ciscoMatcher.group(2));
            pair.state = normalizeState(ciscoMatcher.group(3));
        }

        if (pairs.isEmpty()) {
            Matcher legacy = LEGACY_STATUS.matcher(output);
            if (legacy.find()) {
                MutablePair overall = new MutablePair();
                overall.state = normalizeState(legacy.group(1));
                overall.length = decimal(legacy.group(2));
                pairs.put("overall", overall);
            }
        }
        if (pairs.isEmpty()) {
            Matcher direct = CISCO_DIRECT_STATUS.matcher(output);
            if (direct.find()) {
                MutablePair overall = new MutablePair();
                overall.state = normalizeState(direct.group(1));
                overall.length = decimal(direct.group(2));
                pairs.put("overall", overall);
            }
        }

        Map<String, VctParsedResult.PairResult> normalizedPairs = new LinkedHashMap<>();
        List<BigDecimal> normalLengths = new ArrayList<>();
        List<BigDecimal> faultLengths = new ArrayList<>();
        boolean hasFault = false;
        boolean allNormal = !pairs.isEmpty();
        for (Map.Entry<String, MutablePair> entry : pairs.entrySet()) {
            String state = entry.getValue().state == null ? "UNKNOWN" : entry.getValue().state;
            BigDecimal length = entry.getValue().length;
            normalizedPairs.put(entry.getKey(), new VctParsedResult.PairResult(state, length));
            if ("NORMAL".equals(state)) {
                if (length != null) {
                    normalLengths.add(length);
                }
            } else {
                allNormal = false;
                if (isFault(state)) {
                    hasFault = true;
                    if (length != null) {
                        faultLengths.add(length);
                    }
                }
            }
        }

        String status;
        String message;
        if (hasFault) {
            status = "FAULT";
            message = "检测到线缆开路、短路、串扰或断线";
        } else if (allNormal) {
            status = "NORMAL";
            message = "全部线对检测正常";
        } else if (IN_PROGRESS.matcher(output).find()) {
            status = "IN_PROGRESS";
            message = "交换机仍在执行 VCT，请稍后重试";
        } else if (commandRejected(output)) {
            status = "FAILED";
            message = "交换机拒绝或无法识别 VCT CLI 命令";
        } else {
            status = "UNKNOWN";
            message = "CLI 已返回，但未解析出受支持的 VCT 结果";
        }

        return new VctParsedResult(
            status,
            normalizedPairs,
            average(normalLengths),
            minimum(faultLengths),
            message
        );
    }

    private MutablePair pair(Map<String, MutablePair> pairs, String pairName) {
        return pairs.computeIfAbsent("pair" + pairName.toUpperCase(Locale.ROOT), ignored -> new MutablePair());
    }

    private String normalizeState(String rawState) {
        String value = rawState == null ? "" : rawState.trim().toUpperCase(Locale.ROOT).replaceAll("\\s+", "_");
        if (value.equals("OK") || value.equals("NORMAL") || value.equals("TERMINATED")) {
            return "NORMAL";
        }
        if (value.contains("OPEN")) {
            return "OPEN";
        }
        if (value.contains("SHORT")) {
            return "SHORT";
        }
        if (value.contains("CROSSTALK")) {
            return "CROSSTALK";
        }
        if (value.contains("BROKEN")) {
            return "BROKEN";
        }
        if (value.contains("INVALID") || value.contains("FAIL")) {
            return "FAILED";
        }
        if (value.contains("NOT_TEST") || value.contains("NOT TEST")) {
            return "NOT_TESTED";
        }
        return value.isBlank() ? "UNKNOWN" : value;
    }

    private boolean isFault(String state) {
        return List.of("OPEN", "SHORT", "CROSSTALK", "BROKEN").contains(state);
    }

    private BigDecimal average(List<BigDecimal> values) {
        if (values.isEmpty()) {
            return null;
        }
        BigDecimal sum = values.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        return sum.divide(BigDecimal.valueOf(values.size()), 2, RoundingMode.HALF_UP);
    }

    private BigDecimal minimum(List<BigDecimal> values) {
        return values.stream().min(BigDecimal::compareTo).orElse(null);
    }

    private BigDecimal decimal(String value) {
        return value == null || value.isBlank() ? null : new BigDecimal(value.trim());
    }

    private String sanitize(String rawOutput) {
        String value = rawOutput == null ? "" : rawOutput;
        return ANSI.matcher(value).replaceAll("").replace("--More--", "").replace('\b', ' ');
    }

    private static final class MutablePair {
        private String state;
        private BigDecimal length;
    }
}
