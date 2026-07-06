import type { ResourceConfigMap } from './shared';
import { statusOptions } from './shared';

export const phase2ResourceConfigs: ResourceConfigMap = {
  importJobs: {
      title: '导入任务',
      apiPath: '/phase2/import-jobs',
      description: '查看批量导入状态和失败数量',
      columns: [
        { prop: 'id', label: 'ID', width: 80 },
        { prop: 'module', label: '模块' },
        { prop: 'file_name', label: '文件名' },
        { prop: 'status', label: '状态' },
        { prop: 'total_count', label: '总数' },
        { prop: 'failure_count', label: '失败' }
      ],
      fields: [
        { prop: 'module', label: '模块', required: true },
        { prop: 'file_name', label: '文件名' },
        { prop: 'status', label: '状态' },
        { prop: 'remark', label: '备注', type: 'textarea' }
      ]
    },
  importFailures: {
      title: '导入失败明细',
      apiPath: '/phase2/import-failures',
      description: '查看每次导入失败的行号、原始数据和错误原因',
      columns: [
        { prop: 'id', label: 'ID', width: 80 },
        { prop: 'job_id', label: '任务 ID' },
        { prop: 'row_no', label: '行号' },
        { prop: 'source_payload', label: '原始数据' },
        { prop: 'error_message', label: '失败原因' }
      ],
      fields: [
        { prop: 'job_id', label: '任务 ID', type: 'number', required: true },
        { prop: 'row_no', label: '行号', type: 'number', required: true },
        { prop: 'source_payload', label: '原始数据', type: 'textarea' },
        { prop: 'error_message', label: '失败原因', type: 'textarea', required: true }
      ]
    },
  staticLinks: {
      title: '静态链接',
      apiPath: '/phase2/static-links',
      description: '维护信息点到交换机端口的规划链路',
      columns: [
        { prop: 'id', label: 'ID', width: 80 },
        { prop: 'link_code', label: '链路编号' },
        { prop: 'name', label: '名称' },
        { prop: 'info_point_id', label: '信息点 ID' },
        { prop: 'owner_department', label: '部门' },
        { prop: 'status', label: '状态' }
      ],
      fields: [
        { prop: 'link_code', label: '链路编号', required: true },
        { prop: 'name', label: '名称', required: true },
        { prop: 'info_point_id', label: '信息点 ID', type: 'number', min: 1 },
        { prop: 'owner_department', label: '部门' },
        { prop: 'start_label', label: '起点' },
        { prop: 'end_label', label: '终点' },
        { prop: 'status', label: '状态', type: 'select', options: statusOptions },
        { prop: 'remark', label: '备注', type: 'textarea' }
      ],
      defaults: { status: 'ACTIVE' }
    },
  dynamicEvents: {
      title: '动态事件',
      apiPath: '/phase2/dynamic-link-events',
      description: '智能跳线连接、断开和异常事件记录',
      columns: [
        { prop: 'id', label: 'ID', width: 80 },
        { prop: 'event_type', label: '事件类型' },
        { prop: 'source_label', label: '起点' },
        { prop: 'target_label', label: '终点' },
        { prop: 'process_status', label: '处理状态' },
        { prop: 'event_time', label: '时间' }
      ],
      fields: [
        { prop: 'event_type', label: '事件类型', required: true },
        { prop: 'source_type', label: '起点类型' },
        { prop: 'source_id', label: '起点 ID', type: 'number' },
        { prop: 'source_label', label: '起点名称' },
        { prop: 'target_type', label: '终点类型' },
        { prop: 'target_id', label: '终点 ID', type: 'number' },
        { prop: 'target_label', label: '终点名称' }
      ],
      defaults: { event_type: 'CONNECT', source_type: 'INFO_POINT', target_type: 'PORT' }
    },
  dynamicLinks: {
      title: '动态链接',
      apiPath: '/phase2/dynamic-links',
      columns: [
        { prop: 'id', label: 'ID', width: 80 },
        { prop: 'source_label', label: '起点' },
        { prop: 'target_label', label: '终点' },
        { prop: 'status', label: '状态' }
      ],
      fields: [
        { prop: 'source_type', label: '起点类型' },
        { prop: 'source_id', label: '起点 ID', type: 'number' },
        { prop: 'source_label', label: '起点名称' },
        { prop: 'target_type', label: '终点类型' },
        { prop: 'target_id', label: '终点 ID', type: 'number' },
        { prop: 'target_label', label: '终点名称' },
        { prop: 'status', label: '状态' }
      ]
    },
  linkComparisons: {
      title: '静动链接对比',
      apiPath: '/phase2/link-comparisons',
      columns: [
        { prop: 'id', label: 'ID', width: 80 },
        { prop: 'static_link_id', label: '静态链路' },
        { prop: 'dynamic_link_id', label: '动态链路' },
        { prop: 'result_type', label: '结果' },
        { prop: 'message', label: '说明' }
      ],
      fields: [
        { prop: 'static_link_id', label: '静态链路 ID', type: 'number' },
        { prop: 'dynamic_link_id', label: '动态链路 ID', type: 'number' },
        { prop: 'result_type', label: '结果', required: true },
        { prop: 'message', label: '说明', type: 'textarea' }
      ]
    },
  dtus: {
      title: 'DTU 控制器',
      apiPath: '/phase2/dtus',
      columns: [
        { prop: 'id', label: 'ID', width: 80 },
        { prop: 'code', label: '编码' },
        { prop: 'name', label: '名称' },
        { prop: 'ip_address', label: 'IP' },
        { prop: 'online_status', label: '在线状态' },
        { prop: 'alarm_status', label: '告警状态' }
      ],
      fields: [
        { prop: 'code', label: '编码', required: true },
        { prop: 'name', label: '名称', required: true },
        { prop: 'ip_address', label: 'IP' },
        { prop: 'serial_no', label: '序列号' },
        { prop: 'firmware_version', label: '固件版本' },
        { prop: 'online_status', label: '在线状态' },
        { prop: 'alarm_status', label: '告警状态' },
        { prop: 'remark', label: '备注', type: 'textarea' }
      ],
      defaults: { online_status: 'OFFLINE', alarm_status: 'NORMAL' }
    },
  mqttConfigs: {
      title: 'MQTT 客户端配置',
      apiPath: '/phase2/mqtt-configs',
      description: '维护 NMS 作为 MQTT 客户端连接 Broker 的配置；租户ID 即 MQTT 规范中的 customer_id，每条配置绑定一个租户',
      columns: [
        { prop: 'id', label: 'ID', width: 80 },
        { prop: 'config_name', label: '配置名称', width: 150 },
        { prop: 'broker_uri', label: 'Broker URI', width: 190 },
        { prop: 'client_id', label: '客户端 ID', width: 190 },
        { prop: 'root_topic', label: '根 Topic', width: 120 },
        { prop: 'customer_id', label: '租户ID', width: 150 },
        { prop: 'customer_type', label: '租户类型', width: 120, options: [
          { label: '系统默认', value: 0 },
          { label: '普通', value: 1 }
        ] },
        { prop: 'qos', label: 'QoS', width: 80 },
        { prop: 'status', label: '启用', width: 100 }
      ],
      fields: [
        { prop: 'config_name', label: '配置名称', required: true },
        { prop: 'broker_uri', label: 'Broker URI', required: true, placeholder: '例如 tcp://mosquitto:1883' },
        { prop: 'client_id', label: '客户端 ID', required: true },
        { prop: 'username', label: '用户名' },
        { prop: 'password', label: '密码', type: 'password' },
        { prop: 'root_topic', label: '根 Topic', required: true },
        { prop: 'customer_id', label: '租户ID', required: true, placeholder: '即 MQTT 规范中的 customer_id，例如 CUST_001' },
        { prop: 'customer_type', label: '租户类型', type: 'select', required: true, options: [
          { label: '系统默认', value: 0 },
          { label: '普通', value: 1 }
        ] },
        { prop: 'qos', label: 'QoS', type: 'select', options: [
          { label: '0', value: 0 },
          { label: '1', value: 1 },
          { label: '2', value: 2 }
        ] },
        { prop: 'keep_alive_seconds', label: 'Keep Alive 秒', type: 'number', min: 10 },
        { prop: 'clean_session', label: 'Clean Session', type: 'switch' },
        { prop: 'tls_enabled', label: '启用 TLS', type: 'switch' },
        { prop: 'enabled', label: '启用连接', type: 'switch' },
        { prop: 'status', label: '状态', type: 'select', options: [
          { label: 'ACTIVE', value: 'ACTIVE' },
          { label: 'INACTIVE', value: 'INACTIVE' },
          { label: 'FAILED', value: 'FAILED' }
        ] },
        { prop: 'remark', label: '备注', type: 'textarea' }
      ],
      defaults: {
        config_name: '默认 MQTT 客户端',
        broker_uri: 'tcp://mosquitto:1883',
        client_id: 'smart-patch-panel-nms',
        root_topic: '线架系统',
        customer_id: 'CUST_001',
        customer_type: 1,
        qos: 1,
        keep_alive_seconds: 60,
        clean_session: true,
        tls_enabled: false,
        enabled: true,
        status: 'ACTIVE'
      }
    },
  dtuBindings: {
      title: 'DTU 绑定',
      apiPath: '/phase2/dtu-bindings',
      description: '绑定 DTU、机柜和智能配线架设备',
      columns: [
        { prop: 'id', label: 'ID', width: 80 },
        { prop: 'dtu_id', label: 'DTU ID' },
        { prop: 'rack_id', label: '机柜 ID' },
        { prop: 'device_id', label: '配线架设备 ID' },
        { prop: 'patch_panel_name', label: '智能配线架' }
      ],
      fields: [
        { prop: 'dtu_id', label: 'DTU ID', type: 'number', required: true },
        { prop: 'rack_id', label: '机柜 ID', type: 'number' },
        { prop: 'device_id', label: '配线架设备 ID', type: 'number' },
        { prop: 'patch_panel_name', label: '智能配线架名称' }
      ]
    },
  commands: {
      title: '指令管理',
      apiPath: '/phase2/commands',
      columns: [
        { prop: 'id', label: 'ID', width: 80 },
        { prop: 'command_no', label: '指令编号' },
        { prop: 'command_type', label: '类型' },
        { prop: 'target_type', label: '目标类型' },
        { prop: 'status', label: '状态' },
        { prop: 'issued_by', label: '下发人' }
      ],
      fields: [
        { prop: 'command_no', label: '指令编号', required: true },
        { prop: 'command_type', label: '类型', type: 'select', options: [
          { label: '新建连接', value: 'CONNECT' },
          { label: '断开连接', value: 'DISCONNECT' },
          { label: '同步状态', value: 'SYNC_STATUS' },
          { label: '扫描端口', value: 'SCAN_PORTS' }
        ] },
        { prop: 'target_type', label: '目标类型' },
        { prop: 'target_id', label: '目标 ID', type: 'number' },
        { prop: 'status', label: '状态', type: 'select', options: [
          { label: 'pending', value: 'pending' },
          { label: 'running', value: 'running' },
          { label: 'success', value: 'success' },
          { label: 'failed', value: 'failed' }
        ] },
        { prop: 'payload', label: '参数', type: 'textarea' },
        { prop: 'issued_by', label: '下发人' }
      ],
      defaults: { status: 'pending', command_type: 'SYNC_STATUS' }
    },
  commandLogs: {
      title: '指令日志',
      apiPath: '/phase2/command-logs',
      description: '记录指令状态变化和执行结果',
      columns: [
        { prop: 'id', label: 'ID', width: 80 },
        { prop: 'command_id', label: '指令 ID' },
        { prop: 'status', label: '状态' },
        { prop: 'message', label: '消息' }
      ],
      fields: [
        { prop: 'command_id', label: '指令 ID', type: 'number', required: true },
        { prop: 'status', label: '状态', required: true },
        { prop: 'message', label: '消息', type: 'textarea' }
      ]
    },
  alerts: {
      title: '告警中心',
      apiPath: '/phase2/alerts',
      columns: [
        { prop: 'id', label: 'ID', width: 80 },
        { prop: 'alert_no', label: '告警编号' },
        { prop: 'alert_type', label: '类型' },
        { prop: 'severity', label: '级别' },
        { prop: 'title', label: '标题' },
        { prop: 'status', label: '状态' }
      ],
      fields: [
        { prop: 'alert_no', label: '告警编号', required: true },
        { prop: 'alert_type', label: '类型', required: true },
        { prop: 'severity', label: '级别' },
        { prop: 'title', label: '标题', required: true },
        { prop: 'content', label: '内容', type: 'textarea' },
        { prop: 'status', label: '状态' }
      ],
      defaults: { status: 'unhandled', severity: 'warning' }
    },
  deviceBrands: {
      title: '设备品牌',
      apiPath: '/phase2/device-brands',
      columns: [
        { prop: 'id', label: 'ID', width: 80 },
        { prop: 'name', label: '品牌名称' },
        { prop: 'remark', label: '备注' }
      ],
      fields: [
        { prop: 'name', label: '品牌名称', required: true },
        { prop: 'remark', label: '备注', type: 'textarea' }
      ]
    },
  deviceModels: {
      title: '设备型号',
      apiPath: '/phase2/device-models',
      columns: [
        { prop: 'id', label: 'ID', width: 80 },
        { prop: 'brand_id', label: '品牌 ID' },
        { prop: 'name', label: '型号' },
        { prop: 'device_category', label: '类别' },
        { prop: 'port_count', label: '端口数' },
        { prop: 'u_height', label: 'U 高度' },
        { prop: 'panel_layout', label: '布局模板' }
      ],
      fields: [
        { prop: 'brand_id', label: '品牌 ID', type: 'number' },
        { prop: 'name', label: '型号', required: true },
        { prop: 'device_category', label: '类别' },
        { prop: 'panel_image_url', label: '前面板图片' },
        { prop: 'port_count', label: '端口数', type: 'number' },
        { prop: 'u_height', label: 'U 高度', type: 'number' },
        {
          prop: 'panel_layout',
          label: '布局模板',
          type: 'select',
          options: [
            { label: '通用', value: 'GENERIC' },
            { label: '24口交换机 + 4个SFP', value: 'SWITCH_24_4' },
            { label: '24口电子配线架', value: 'ELECTRONIC_PATCH_24' },
            { label: 'DTU 1U管理单元', value: 'DTU_RACK_1U' }
          ]
        },
        { prop: 'remark', label: '备注', type: 'textarea' }
      ],
      defaults: { port_count: 24, u_height: 1 }
    },
  deviceModelPorts: {
      title: '模板端口坐标',
      apiPath: '/phase2/device-model-ports',
      description: '维护设备型号前面板端口坐标',
      columns: [
        { prop: 'id', label: 'ID', width: 80 },
        { prop: 'model_id', label: '型号 ID' },
        { prop: 'port_name', label: '端口名' },
        { prop: 'port_type', label: '类型' },
        { prop: 'port_order', label: '顺序' },
        { prop: 'x_percent', label: 'X%' },
        { prop: 'y_percent', label: 'Y%' },
        { prop: 'width_percent', label: '宽%' },
        { prop: 'height_percent', label: '高%' }
      ],
      fields: [
        { prop: 'model_id', label: '型号 ID', type: 'number', required: true },
        { prop: 'port_name', label: '端口名', required: true },
        { prop: 'port_type', label: '类型' },
        { prop: 'port_order', label: '顺序', type: 'number', required: true },
        { prop: 'x_percent', label: 'X 坐标百分比', type: 'number' },
        { prop: 'y_percent', label: 'Y 坐标百分比', type: 'number' },
        { prop: 'width_percent', label: '端口宽度百分比', type: 'number' },
        { prop: 'height_percent', label: '端口高度百分比', type: 'number' },
        { prop: 'indicator_x_percent', label: '状态灯 X%', type: 'number' },
        { prop: 'indicator_y_percent', label: '状态灯 Y%', type: 'number' },
        { prop: 'indicator_size_percent', label: '状态灯大小%', type: 'number' }
      ],
      defaults: { port_type: 'RJ45', y_percent: 50, width_percent: 2.4, height_percent: 18 }
    },
  snmpProfiles: {
      title: 'SNMP 配置',
      apiPath: '/phase2/snmp-profiles',
      columns: [
        { prop: 'id', label: 'ID', width: 80 },
        { prop: 'name', label: '名称' },
        { prop: 'version', label: '版本' },
        { prop: 'target_range', label: '扫描范围' },
        { prop: 'status', label: '状态' }
      ],
      fields: [
        { prop: 'name', label: '名称', required: true },
        { prop: 'version', label: '版本' },
        { prop: 'community', label: 'Community' },
        { prop: 'target_range', label: '扫描范围' },
        { prop: 'status', label: '状态' },
        { prop: 'remark', label: '备注', type: 'textarea' }
      ],
      defaults: { version: 'v2c', status: 'ACTIVE' }
    },
  scanJobs: {
      title: '扫描任务',
      apiPath: '/phase2/scan-jobs',
      columns: [
        { prop: 'id', label: 'ID', width: 80 },
        { prop: 'scan_type', label: '类型' },
        { prop: 'target_range', label: '范围' },
        { prop: 'status', label: '状态' },
        { prop: 'success_count', label: '成功数' }
      ],
      fields: [
        { prop: 'scan_type', label: '类型', required: true },
        { prop: 'target_range', label: '范围' },
        { prop: 'status', label: '状态' }
      ],
      defaults: { scan_type: 'IP_MAC', status: 'pending' }
    },
  scanResults: {
      title: '扫描结果',
      apiPath: '/phase2/scan-results',
      description: '展示 Ping、ARP、MAC 表和 IP/MAC 扫描发现结果',
      columns: [
        { prop: 'id', label: 'ID', width: 80 },
        { prop: 'job_id', label: '任务 ID' },
        { prop: 'ip_address', label: 'IP' },
        { prop: 'mac_address', label: 'MAC' },
        { prop: 'hostname', label: '主机名' },
        { prop: 'source', label: '来源' }
      ],
      fields: [
        { prop: 'job_id', label: '任务 ID', type: 'number' },
        { prop: 'ip_address', label: 'IP' },
        { prop: 'mac_address', label: 'MAC' },
        { prop: 'hostname', label: '主机名' },
        { prop: 'device_name', label: '设备名' },
        { prop: 'port_name', label: '端口名' },
        { prop: 'vlan', label: 'VLAN' },
        { prop: 'source', label: '来源' }
      ]
    },
  notificationConfigs: {
      title: '邮件通知配置',
      apiPath: '/phase2/notification-configs',
      description: '配置 SMTP 后，告警会推送给已绑定邮箱的启用用户',
      columns: [
        { prop: 'id', label: 'ID', width: 80 },
        { prop: 'config_key', label: '配置键' },
        { prop: 'smtp_host', label: 'SMTP' },
        { prop: 'from_address', label: '发件人' },
        { prop: 'enabled', label: '启用', type: 'boolean' }
      ],
      fields: [
        { prop: 'config_key', label: '配置键', required: true },
        { prop: 'smtp_host', label: 'SMTP 主机' },
        { prop: 'smtp_port', label: '端口', type: 'number', min: 1 },
        { prop: 'smtp_username', label: '账号' },
        { prop: 'smtp_password', label: '密码', type: 'password' },
        { prop: 'from_address', label: '发件人' },
        { prop: 'enabled', label: '启用', type: 'switch' },
        { prop: 'remark', label: '备注', type: 'textarea' }
      ],
      defaults: { config_key: 'default-mail', smtp_port: 25, enabled: false }
    },
  notificationEvents: {
      title: '通知事件',
      apiPath: '/phase2/notification-events',
      columns: [
        { prop: 'id', label: 'ID', width: 80 },
        { prop: 'event_type', label: '事件' },
        { prop: 'target_email', label: '邮箱' },
        { prop: 'title', label: '标题' },
        { prop: 'status', label: '状态' },
        { prop: 'error_message', label: '失败原因' }
      ],
      fields: [
        { prop: 'event_type', label: '事件', required: true },
        { prop: 'target_user_id', label: '用户 ID', type: 'number' },
        { prop: 'target_email', label: '邮箱' },
        { prop: 'title', label: '标题', required: true },
        { prop: 'content', label: '内容', type: 'textarea' },
        { prop: 'status', label: '状态' },
        { prop: 'error_message', label: '失败原因', type: 'textarea' }
      ]
    },
  helpDocuments: {
      title: '帮助文档',
      apiPath: '/phase2/help-documents',
      columns: [
        { prop: 'id', label: 'ID', width: 80 },
        { prop: 'doc_key', label: '文档键' },
        { prop: 'title', label: '标题' },
        { prop: 'sort_order', label: '排序' }
      ],
      fields: [
        { prop: 'doc_key', label: '文档键', required: true },
        { prop: 'title', label: '标题', required: true },
        { prop: 'content', label: '内容', type: 'textarea' },
        { prop: 'sort_order', label: '排序', type: 'number' }
      ]
    }
};
