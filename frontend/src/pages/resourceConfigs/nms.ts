import type { ResourceConfigMap } from './shared';

const statusOptions = [
  { label: '启用', value: 'ACTIVE' },
  { label: '在线', value: 'ONLINE' },
  { label: '离线', value: 'OFFLINE' },
  { label: '未知', value: 'UNKNOWN' },
  { label: '停用', value: 'DISABLED' }
];

export const nmsResourceConfigs: ResourceConfigMap = {
  nmsCustomers: {
    title: 'NMS 客户',
    apiPath: '/nms/customers',
    description: '维护 NMS 多客户/租户基础信息，DTU Topic 中的 customer_id 会自动写入这里',
    columns: [
      { prop: 'id', label: 'ID', width: 80 },
      { prop: 'customer_code', label: '客户编码' },
      { prop: 'customer_name', label: '客户名称' },
      { prop: 'contact_name', label: '联系人' },
      { prop: 'contact_phone', label: '电话' },
      { prop: 'status', label: '状态' }
    ],
    fields: [
      { prop: 'customer_code', label: '客户编码', required: true },
      { prop: 'customer_name', label: '客户名称', required: true },
      { prop: 'contact_name', label: '联系人' },
      { prop: 'contact_phone', label: '电话' },
      { prop: 'status', label: '状态', type: 'select', options: statusOptions },
      { prop: 'remark', label: '备注', type: 'textarea' }
    ],
    defaults: { status: 'ACTIVE' }
  },
  nmsSwitches: {
    title: 'NMS 交换机',
    apiPath: '/nms/switches',
    description: '维护被 NMS 通过 SNMP 管理的交换机台账',
    columns: [
      { prop: 'id', label: 'ID', width: 80 },
      { prop: 'switch_code', label: '交换机编码' },
      { prop: 'switch_name', label: '名称' },
      { prop: 'mgmt_ip', label: '管理 IP' },
      { prop: 'vendor', label: '厂商' },
      { prop: 'online_status', label: '在线状态' },
      { prop: 'last_poll_time', label: '最后采集', type: 'datetime' }
    ],
    fields: [
      { prop: 'customer_id', label: '客户', type: 'select', optionsApiPath: '/nms/customers', optionLabelFields: ['customer_code', 'customer_name'] },
      { prop: 'switch_code', label: '交换机编码', required: true },
      { prop: 'switch_name', label: '名称', required: true },
      { prop: 'mgmt_ip', label: '管理 IP', required: true },
      { prop: 'vendor', label: '厂商' },
      { prop: 'model', label: '型号' },
      { prop: 'snmp_version', label: 'SNMP 版本', type: 'select', options: [
        { label: 'v2c', value: 'v2c' },
        { label: 'v3', value: 'v3' }
      ] },
      { prop: 'snmp_community', label: 'SNMP 团体字', type: 'password' },
      { prop: 'mib_profile_id', label: 'MIB 模板', type: 'select', optionsApiPath: '/nms/mib-profiles', optionLabelFields: ['vendor', 'profile_name'] },
      { prop: 'rack_id', label: '所属机柜', type: 'select', optionsApiPath: '/racks', optionLabelFields: ['code', 'name'] },
      { prop: 'u_position', label: 'U 位', type: 'number', min: 1 },
      { prop: 'online_status', label: '在线状态', type: 'select', options: statusOptions },
      { prop: 'polling_enabled', label: '启用采集', type: 'switch' },
      { prop: 'remark', label: '备注', type: 'textarea' }
    ],
    defaults: { snmp_version: 'v2c', online_status: 'UNKNOWN', polling_enabled: true }
  },
  nmsSwitchPorts: {
    title: '交换机端口',
    apiPath: '/nms/switch-ports',
    description: '维护交换机端口、ifIndex、运行状态、VLAN 和 MAC 采集结果',
    columns: [
      { prop: 'id', label: 'ID', width: 80 },
      { prop: 'switch_id', label: '交换机', lookupApiPath: '/nms/switches', lookupLabelFields: ['switch_code', 'switch_name'] },
      { prop: 'if_index', label: 'ifIndex' },
      { prop: 'if_name', label: '端口名' },
      { prop: 'admin_status', label: '管理状态' },
      { prop: 'oper_status', label: '运行状态' },
      { prop: 'last_mac', label: '最近 MAC' }
    ],
    fields: [
      { prop: 'customer_id', label: '客户', type: 'select', optionsApiPath: '/nms/customers', optionLabelFields: ['customer_code', 'customer_name'] },
      { prop: 'switch_id', label: '交换机', type: 'select', required: true, optionsApiPath: '/nms/switches', optionLabelFields: ['switch_code', 'switch_name'] },
      { prop: 'if_index', label: 'ifIndex', type: 'number' },
      { prop: 'if_name', label: '端口名', required: true },
      { prop: 'if_descr', label: '端口描述' },
      { prop: 'port_no', label: '面板编号' },
      { prop: 'port_type', label: '端口类型' },
      { prop: 'admin_status', label: '管理状态', type: 'select', options: [
        { label: 'UP', value: 'UP' },
        { label: 'DOWN', value: 'DOWN' },
        { label: 'UNKNOWN', value: 'UNKNOWN' }
      ] },
      { prop: 'oper_status', label: '运行状态', type: 'select', options: [
        { label: 'UP', value: 'UP' },
        { label: 'DOWN', value: 'DOWN' },
        { label: 'UNKNOWN', value: 'UNKNOWN' }
      ] },
      { prop: 'speed_mbps', label: '速率 Mbps', type: 'number' },
      { prop: 'vlan_id', label: 'VLAN', type: 'number' },
      { prop: 'last_mac', label: '最近 MAC' }
    ],
    defaults: { port_type: 'RJ45', admin_status: 'UNKNOWN', oper_status: 'UNKNOWN', status: 'UNKNOWN' }
  },
  nmsPatchPanels: {
    title: '电子配线架',
    apiPath: '/nms/patch-panels',
    description: '维护智能电子配线架、所属 DTU、RS-485 地址、机柜和 U 位',
    columns: [
      { prop: 'id', label: 'ID', width: 80 },
      { prop: 'panel_code', label: '线架编码' },
      { prop: 'panel_name', label: '名称' },
      { prop: 'dtu_id', label: 'DTU', lookupApiPath: '/phase2/dtus', lookupLabelFields: ['code', 'name'] },
      { prop: 'rack_id', label: '机柜', lookupApiPath: '/racks', lookupLabelFields: ['code', 'name'] },
      { prop: 'modbus_address', label: '地址' },
      { prop: 'online_status', label: '在线状态' }
    ],
    fields: [
      { prop: 'customer_id', label: '客户', type: 'select', optionsApiPath: '/nms/customers', optionLabelFields: ['customer_code', 'customer_name'] },
      { prop: 'panel_code', label: '线架编码', required: true },
      { prop: 'panel_name', label: '名称', required: true },
      { prop: 'panel_uid', label: '线架 UID' },
      { prop: 'dtu_id', label: 'DTU', type: 'select', optionsApiPath: '/phase2/dtus', optionLabelFields: ['code', 'name'] },
      { prop: 'rack_id', label: '机柜', type: 'select', optionsApiPath: '/racks', optionLabelFields: ['code', 'name'] },
      { prop: 'device_id', label: '设备', type: 'select', optionsApiPath: '/devices', optionLabelFields: ['device_id', 'ip_address'] },
      { prop: 'port_count', label: '端口数', type: 'number', min: 1 },
      { prop: 'u_position', label: 'U 位', type: 'number', min: 1 },
      { prop: 'modbus_address', label: 'RS-485 地址', type: 'number', min: 1 },
      { prop: 'chain_position', label: '链路顺序', type: 'number', min: 1 },
      { prop: 'online_status', label: '在线状态', type: 'select', options: statusOptions },
      { prop: 'rs485_status', label: 'RS-485 状态', type: 'select', options: statusOptions },
      { prop: 'remark', label: '备注', type: 'textarea' }
    ],
    defaults: { panel_type: 'ELECTRONIC_PATCH_PANEL', port_count: 24, online_status: 'UNKNOWN', rs485_status: 'UNKNOWN' }
  },
  nmsRs485Nodes: {
    title: 'DTU RS-485 节点',
    apiPath: '/nms/dtu-rs485-nodes',
    description: '维护一个 DTU 串接多个电子配线架的总线顺序、地址和机柜位置',
    columns: [
      { prop: 'id', label: 'ID', width: 80 },
      { prop: 'dtu_id', label: 'DTU', lookupApiPath: '/phase2/dtus', lookupLabelFields: ['code', 'name'] },
      { prop: 'bus_no', label: '总线' },
      { prop: 'panel_id', label: '线架 ID' },
      { prop: 'modbus_address', label: '地址' },
      { prop: 'chain_position', label: '顺序' },
      { prop: 'online', label: '在线', type: 'boolean' },
      { prop: 'status', label: '状态' }
    ],
    fields: [
      { prop: 'customer_id', label: '客户', type: 'select', optionsApiPath: '/nms/customers', optionLabelFields: ['customer_code', 'customer_name'] },
      { prop: 'dtu_id', label: 'DTU', type: 'select', required: true, optionsApiPath: '/phase2/dtus', optionLabelFields: ['code', 'name'] },
      { prop: 'bus_no', label: '总线号', type: 'number', min: 1 },
      { prop: 'patch_panel_id', label: '电子配线架', type: 'select', optionsApiPath: '/nms/patch-panels', optionLabelFields: ['panel_code', 'panel_name'] },
      { prop: 'panel_id', label: '线架 ID', required: true },
      { prop: 'panel_uid', label: '线架 UID' },
      { prop: 'modbus_address', label: 'RS-485 地址', type: 'number', min: 1 },
      { prop: 'chain_position', label: '链路顺序', type: 'number', min: 1 },
      { prop: 'cabinet_id', label: '机柜', type: 'select', optionsApiPath: '/racks', optionLabelFields: ['code', 'name'] },
      { prop: 'u_position', label: 'U 位', type: 'number', min: 1 },
      { prop: 'online', label: '在线', type: 'switch' },
      { prop: 'status', label: '状态', type: 'select', options: statusOptions },
      { prop: 'remark', label: '备注', type: 'textarea' }
    ],
    defaults: { bus_no: 1, chain_position: 1, online: false, status: 'UNKNOWN' }
  },
  nmsPatchPanelPorts: {
    title: '配线架端口',
    apiPath: '/nms/patch-panel-ports',
    description: '维护电子配线架端口的期望跳线、实际跳线和 DTU 上报状态',
    columns: [
      { prop: 'id', label: 'ID', width: 80 },
      { prop: 'panel_id', label: '线架 ID' },
      { prop: 'port_no', label: '端口号' },
      { prop: 'expected_jumper_uid', label: '期望跳线' },
      { prop: 'actual_jumper_uid', label: '实际跳线' },
      { prop: 'physical_status', label: '物理状态' },
      { prop: 'compliance_status', label: '合规状态' }
    ],
    fields: [
      { prop: 'customer_id', label: '客户', type: 'select', optionsApiPath: '/nms/customers', optionLabelFields: ['customer_code', 'customer_name'] },
      { prop: 'patch_panel_id', label: '电子配线架', type: 'select', optionsApiPath: '/nms/patch-panels', optionLabelFields: ['panel_code', 'panel_name'] },
      { prop: 'dtu_id', label: 'DTU', type: 'select', optionsApiPath: '/phase2/dtus', optionLabelFields: ['code', 'name'] },
      { prop: 'panel_id', label: '线架 ID', required: true },
      { prop: 'port_no', label: '端口号', type: 'number', required: true, min: 1 },
      { prop: 'port_label', label: '端口标签' },
      { prop: 'expected_jumper_uid', label: '期望跳线 UID' },
      { prop: 'actual_jumper_uid', label: '实际跳线 UID' },
      { prop: 'raw_dtu_status', label: 'DTU 原始状态' },
      { prop: 'physical_status', label: '物理状态' },
      { prop: 'compliance_status', label: '合规状态' },
      { prop: 'active_alarm_type', label: '当前告警类型' },
      { prop: 'alarm_active', label: '告警活跃', type: 'switch' },
      { prop: 'remark', label: '备注', type: 'textarea' }
    ],
    defaults: { raw_dtu_status: 'UNKNOWN', physical_status: 'UNKNOWN', compliance_status: 'UNKNOWN', alarm_active: false, status: 'UNKNOWN' }
  },
  nmsPortRelations: {
    title: '端口关联',
    apiPath: '/nms/port-relations',
    description: '维护信息点、配线架端口和交换机端口之间的静态关联关系',
    columns: [
      { prop: 'id', label: 'ID', width: 80 },
      { prop: 'relation_code', label: '关联编码' },
      { prop: 'info_point_id', label: '信息点', lookupApiPath: '/info-points', lookupLabelFields: ['code', 'name'] },
      { prop: 'patch_panel_port_id', label: '配线架端口' },
      { prop: 'switch_port_id', label: '交换机端口' },
      { prop: 'expected_jumper_uid', label: '期望跳线' },
      { prop: 'relation_status', label: '状态' }
    ],
    fields: [
      { prop: 'customer_id', label: '客户', type: 'select', optionsApiPath: '/nms/customers', optionLabelFields: ['customer_code', 'customer_name'] },
      { prop: 'relation_code', label: '关联编码', required: true },
      { prop: 'info_point_id', label: '信息点', type: 'select', optionsApiPath: '/info-points', optionLabelFields: ['code', 'name'] },
      { prop: 'patch_panel_id', label: '电子配线架', type: 'select', optionsApiPath: '/nms/patch-panels', optionLabelFields: ['panel_code', 'panel_name'] },
      { prop: 'patch_panel_port_id', label: '配线架端口', type: 'select', optionsApiPath: '/nms/patch-panel-ports', optionLabelFields: ['panel_id', 'port_no'] },
      { prop: 'switch_id', label: '交换机', type: 'select', optionsApiPath: '/nms/switches', optionLabelFields: ['switch_code', 'switch_name'] },
      { prop: 'switch_port_id', label: '交换机端口', type: 'select', optionsApiPath: '/nms/switch-ports', optionLabelFields: ['if_name', 'port_no'] },
      { prop: 'expected_jumper_uid', label: '期望跳线 UID' },
      { prop: 'port_role', label: '端口角色', type: 'select', options: [
        { label: '普通终端', value: 'NORMAL_TERMINAL' },
        { label: 'AP 桥接', value: 'AP_BRIDGE' },
        { label: '上联端口', value: 'UPLINK' }
      ] },
      { prop: 'mac_policy', label: 'MAC 策略', type: 'select', options: [
        { label: '严格单 MAC', value: 'STRICT_SINGLE' },
        { label: '允许多 MAC', value: 'ALLOW_MULTI' },
        { label: '仅记录', value: 'MONITOR_ONLY' }
      ] },
      { prop: 'mac_limit', label: 'MAC 上限', type: 'number', min: 1 },
      { prop: 'vlan_id', label: 'VLAN', type: 'number' },
      { prop: 'relation_status', label: '状态' },
      { prop: 'remark', label: '备注', type: 'textarea' }
    ],
    defaults: { port_role: 'NORMAL_TERMINAL', mac_policy: 'STRICT_SINGLE', mac_limit: 1, relation_status: 'PLANNED' }
  },
  nmsMibProfiles: {
    title: 'MIB 模板',
    apiPath: '/nms/mib-profiles',
    description: '维护厂商 MIB 能力模板，用于 SNMP 采集适配',
    columns: [
      { prop: 'id', label: 'ID', width: 80 },
      { prop: 'vendor', label: '厂商' },
      { prop: 'profile_name', label: '模板名称' },
      { prop: 'sys_object_id_prefix', label: 'sysObjectID 前缀' },
      { prop: 'status', label: '状态' }
    ],
    fields: [
      { prop: 'vendor', label: '厂商', required: true },
      { prop: 'profile_name', label: '模板名称', required: true },
      { prop: 'sys_object_id_prefix', label: 'sysObjectID 前缀' },
      { prop: 'capability_json', label: '能力 JSON', type: 'textarea' },
      { prop: 'status', label: '状态', type: 'select', options: statusOptions },
      { prop: 'remark', label: '备注', type: 'textarea' }
    ],
    defaults: { status: 'ACTIVE', capability_json: '{"ifStatus":true,"macTable":true,"vlan":true,"lldp":true,"vct":false}' }
  },
  nmsTerminalMacs: {
    title: '终端 MAC',
    apiPath: '/nms/terminal-macs',
    columns: [
      { prop: 'id', label: 'ID', width: 80 },
      { prop: 'mac_address', label: 'MAC' },
      { prop: 'ip_address', label: 'IP' },
      { prop: 'hostname', label: '主机名' },
      { prop: 'department', label: '部门' },
      { prop: 'baseline', label: '基线', type: 'boolean' },
      { prop: 'status', label: '状态' }
    ],
    fields: [
      { prop: 'customer_id', label: '客户', type: 'select', optionsApiPath: '/nms/customers', optionLabelFields: ['customer_code', 'customer_name'] },
      { prop: 'relation_id', label: '端口关联', type: 'select', optionsApiPath: '/nms/port-relations', optionLabelFields: ['relation_code'] },
      { prop: 'switch_port_id', label: '交换机端口', type: 'select', optionsApiPath: '/nms/switch-ports', optionLabelFields: ['if_name', 'port_no'] },
      { prop: 'mac_address', label: 'MAC', required: true },
      { prop: 'ip_address', label: 'IP' },
      { prop: 'hostname', label: '主机名' },
      { prop: 'department', label: '部门' },
      { prop: 'owner_name', label: '使用人' },
      { prop: 'baseline', label: '设为基线', type: 'switch' },
      { prop: 'status', label: '状态', type: 'select', options: statusOptions }
    ],
    defaults: { baseline: false, status: 'ACTIVE' }
  },
  nmsMacEvents: {
    title: 'MAC 事件',
    apiPath: '/nms/mac-events',
    columns: [
      { prop: 'id', label: 'ID', width: 80 },
      { prop: 'event_type', label: '事件类型' },
      { prop: 'mac_address', label: 'MAC' },
      { prop: 'message', label: '说明' },
      { prop: 'event_time', label: '时间', type: 'datetime' },
      { prop: 'status', label: '状态' }
    ],
    fields: [
      { prop: 'customer_id', label: '客户', type: 'select', optionsApiPath: '/nms/customers', optionLabelFields: ['customer_code', 'customer_name'] },
      { prop: 'relation_id', label: '端口关联', type: 'select', optionsApiPath: '/nms/port-relations', optionLabelFields: ['relation_code'] },
      { prop: 'switch_port_id', label: '交换机端口', type: 'select', optionsApiPath: '/nms/switch-ports', optionLabelFields: ['if_name', 'port_no'] },
      { prop: 'event_type', label: '事件类型', required: true },
      { prop: 'mac_address', label: 'MAC', required: true },
      { prop: 'message', label: '说明', type: 'textarea' },
      { prop: 'status', label: '状态' }
    ],
    defaults: { event_type: 'MAC_CHANGED', status: 'OPEN' }
  },
  nmsVctTests: {
    title: 'VCT 检测记录',
    apiPath: '/nms/vct-tests',
    columns: [
      { prop: 'id', label: 'ID', width: 80 },
      { prop: 'switch_port_id', label: '交换机端口' },
      { prop: 'trigger_type', label: '触发方式' },
      { prop: 'cable_length_m', label: '长度(m)' },
      { prop: 'fault_distance_m', label: '故障距离(m)' },
      { prop: 'result_status', label: '结果' },
      { prop: 'test_time', label: '检测时间', type: 'datetime' }
    ],
    fields: [
      { prop: 'customer_id', label: '客户', type: 'select', optionsApiPath: '/nms/customers', optionLabelFields: ['customer_code', 'customer_name'] },
      { prop: 'switch_id', label: '交换机', type: 'select', optionsApiPath: '/nms/switches', optionLabelFields: ['switch_code', 'switch_name'] },
      { prop: 'switch_port_id', label: '交换机端口', type: 'select', optionsApiPath: '/nms/switch-ports', optionLabelFields: ['if_name', 'port_no'] },
      { prop: 'trigger_type', label: '触发方式' },
      { prop: 'pair_status_json', label: '线对状态 JSON', type: 'textarea' },
      { prop: 'cable_length_m', label: '长度(m)', type: 'number' },
      { prop: 'fault_distance_m', label: '故障距离(m)', type: 'number' },
      { prop: 'raw_result', label: '原始结果 JSON', type: 'textarea' },
      { prop: 'result_status', label: '结果状态' },
      { prop: 'tested_by', label: '检测人' }
    ],
    defaults: { trigger_type: 'MANUAL', result_status: 'UNKNOWN', pair_status_json: '{}', raw_result: '{}' }
  }
};
