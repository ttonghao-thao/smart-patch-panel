package com.smartpatch.panel.service.vct;

import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

public enum VctVendorProfile {
    HUAWEI_VRP("Huawei VRP"),
    H3C_COMWARE("H3C Comware"),
    CISCO_IOS("Cisco IOS");

    private static final Pattern SAFE_INTERFACE = Pattern.compile("[A-Za-z][A-Za-z0-9./_-]{0,63}");
    private final String displayName;

    VctVendorProfile(String displayName) {
        this.displayName = displayName;
    }

    public String displayName() {
        return displayName;
    }

    public List<CliCommandStep> vctCommands(String interfaceName) {
        String safeInterface = validateInterface(interfaceName);
        return switch (this) {
            case HUAWEI_VRP -> List.of(
                step("screen-length 0 temporary", 400),
                step("system-view", 400),
                step("interface " + safeInterface, 400),
                step("virtual-cable-test", 5_000),
                step("quit", 400),
                step("display interface " + safeInterface + " virtual-cable-test", 1_200)
            );
            case H3C_COMWARE -> List.of(
                new CliCommandStep("screen-length disable", Duration.ZERO, View.USER),
                new CliCommandStep("system-view", Duration.ZERO, View.SYSTEM),
                new CliCommandStep("interface " + safeInterface, Duration.ZERO, View.INTERFACE),
                new CliCommandStep("virtual-cable-test", Duration.ZERO, View.INTERFACE)
            );
            case CISCO_IOS -> List.of(
                step("terminal length 0", 400),
                step("test cable-diagnostics tdr interface " + safeInterface, 7_000),
                step("show cable-diagnostics tdr interface " + safeInterface, 1_200)
            );
        };
    }

    public List<CliCommandStep> connectionTestCommands() {
        return switch (this) {
            case HUAWEI_VRP -> List.of(step("screen-length 0 temporary", 300), step("display version", 800));
            case H3C_COMWARE -> List.of(step("screen-length disable", 300), step("display version", 800));
            case CISCO_IOS -> List.of(step("terminal length 0", 300), step("show version", 800));
        };
    }

    public static VctVendorProfile parse(String value) {
        if (value == null) {
            throw new IllegalArgumentException("请选择 CLI 厂商适配器");
        }
        try {
            return valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException error) {
            throw new IllegalArgumentException("不支持的 CLI 厂商适配器：" + value);
        }
    }

    private String validateInterface(String interfaceName) {
        String value = interfaceName == null ? "" : interfaceName.trim();
        if (!SAFE_INTERFACE.matcher(value).matches()) {
            throw new IllegalArgumentException("交换机端口名称不符合 CLI 安全格式：" + value);
        }
        return value;
    }

    private static CliCommandStep step(String command, long waitMillis) {
        return new CliCommandStep(command, Duration.ofMillis(waitMillis));
    }

    enum View { USER, SYSTEM, INTERFACE }

    public record CliCommandStep(String command, Duration minimumWait, View expectedView) {
        public CliCommandStep(String command, Duration minimumWait) {
            this(command, minimumWait, null);
        }
    }
}
