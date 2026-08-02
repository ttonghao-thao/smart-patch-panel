package com.smartpatch.panel.importing;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

public enum ImportModule {
    INFO_POINTS("info-points", List.of(
        "编号",
        "位置",
        "MAC地址",
        "IP地址",
        "归属部门",
        "联系人",
        "电话",
        "等级（重要/普通）",
        "类型（数据/语音）"
    )),
    STATIC_LINKS("static-links", List.of("SwitchPortInfo", "PannelPortInfo", "PointInfo", "PointLevel")),
    DEVICES("devices", List.of("device_id", "rack_id", "device_type", "vendor", "model", "ip_address", "start_u", "u_height", "status")),
    NMS_PORT_RELATIONS("nms-port-relations", List.of(
        "customer_code",
        "relation_code",
        "info_point_code",
        "panel_code",
        "panel_port_no",
        "switch_code",
        "switch_if_name",
        "expected_jumper_uid",
        "port_role",
        "mac_policy",
        "mac_limit",
        "vlan_id",
        "remark"
    ));

    private final String key;
    private final List<String> headers;

    ImportModule(String key, List<String> headers) {
        this.key = key;
        this.headers = headers;
    }

    public String key() {
        return key;
    }

    public List<String> headers() {
        return headers;
    }

    public static Optional<ImportModule> find(String key) {
        return Arrays.stream(values()).filter(module -> module.key.equals(key)).findFirst();
    }
}
