import type { ResourceConfigMap } from './shared';

export const phase2ResourceConfigs: ResourceConfigMap = {
  dtus: {
      title: 'DTU 控制器',
      apiPath: '/phase2/dtus',
      readOnly: true,
      columns: [
        { prop: 'id', label: 'ID', minWidth: 80 },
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
      apiPath: '/system/mqtt-configs',
      defaultsApiPath: '/system/mqtt-configs/defaults',
      description: '维护 smart-patch-panel MQTT 客户端；同时只能启用一条运行配置，启用新配置会自动停用原配置',
      columns: [
        { prop: 'broker_uri', label: 'Broker URI', minWidth: 168 },
        { prop: 'customer_id', label: '租户ID', minWidth: 100 },
        { prop: 'enabled', label: '状态', width: 80, align: 'center', type: 'boolean' },
        { prop: 'mqtt_status', label: '连接 / 探测', width: 100, align: 'center', options: [
          { label: '正常', value: 'NORMAL' },
          { label: '异常', value: 'ABNORMAL' },
          { label: '未测试', value: 'UNKNOWN' }
        ] },
        { prop: 'last_tested_at', label: '状态时间', width: 170, type: 'datetime' },
        { prop: 'last_test_message', label: '连接说明', minWidth: 170 }
      ],
      fields: [
        { prop: 'client_id', label: '客户端 ID', required: true, readonly: true, placeholder: '本系统全局唯一，取自环境变量 APP_MQTT_CLIENT_ID，新增与编辑均只读' },
        { prop: 'broker_uri', label: 'Broker URI', required: true, placeholder: '例如 mqtt://broker.example:1883 或 tcp://mosquitto:1883' },
        { prop: 'username', label: '用户' },
        { prop: 'password', label: '密码', type: 'password', editMaskFrom: 'password_configured', placeholder: '已配置时显示 ********；输入新密码即可替换' },
        { prop: 'root_topic', label: '根 Topic', required: true },
        { prop: 'customer_id', label: '租户ID', placeholder: '选填；留空表示不绑定租户，DTU 发现将面向所有租户' },
        { prop: 'enabled', label: '是否启用', type: 'switch' }
      ],
      defaults: {
        enabled: false
      },
      operationWidth: 300,
      operationItemsEqual: true,
      writeRoles: ['SUPER_ADMIN', 'ADMIN']
    },
  dtuBindings: {
      title: 'DTU 绑定',
      apiPath: '/phase2/dtu-bindings',
      description: '绑定 DTU、机柜和智能配线架设备',
      columns: [
        { prop: 'id', label: 'ID', minWidth: 80 },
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
      ],
      writeRoles: ['SUPER_ADMIN', 'ADMIN']
    },
  commands: {
      title: '指令管理',
      apiPath: '/phase2/commands',
      readOnly: true,
      description: '只读展示控制接口产生的真实指令记录；下发请使用受控业务入口',
      operationWidth: 108,
      columns: [
        { prop: 'id', label: 'ID', width: 80, align: 'center' },
        { prop: 'command_no', label: '指令编号', minWidth: 200 },
        { prop: 'command_type', label: '类型', minWidth: 156 },
        { prop: 'target_type', label: '目标类型', minWidth: 130 },
        { prop: 'status', label: '状态', width: 130, align: 'center' },
        { prop: 'issued_by', label: '下发人', minWidth: 110 }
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
      readOnly: true,
      columns: [
        { prop: 'id', label: 'ID', width: 80, align: 'center' },
        { prop: 'command_id', label: '指令 ID', width: 110, align: 'center' },
        { prop: 'status', label: '状态', width: 130, align: 'center' },
        { prop: 'message', label: '消息', minWidth: 260 }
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
      readOnly: true,
      columns: [
        { prop: 'id', label: 'ID', minWidth: 80 },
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
        { prop: 'id', label: 'ID', minWidth: 80 },
        { prop: 'code', label: '品牌编号' },
        { prop: 'name', label: '品牌名称' },
        { prop: 'remark', label: '备注' }
      ],
      fields: [
        { prop: 'code', label: '品牌编号', required: true },
        { prop: 'name', label: '品牌名称', required: true },
        { prop: 'remark', label: '备注', type: 'textarea' }
      ],
      writeRoles: ['SUPER_ADMIN', 'ADMIN']
    },
  deviceModels: {
      title: '设备型号管理',
      apiPath: '/phase2/device-models',
      readOnly: true,
      columns: [
        { prop: 'id', label: 'ID', minWidth: 80 },
        { prop: 'brand_id', label: '品牌 ID' },
        { prop: 'model_code', label: '设备型号' },
        { prop: 'device_category', label: '类别' },
        { prop: 'port_count', label: '端口数' },
        { prop: 'u_height', label: 'U 高度' },
        { prop: 'panel_layout', label: '布局模板' }
      ],
      fields: [
        { prop: 'brand_id', label: '品牌 ID', type: 'number' },
        { prop: 'model_code', label: '设备型号', required: true },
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
      readOnly: true,
      description: '维护设备型号前面板端口坐标',
      columns: [
        { prop: 'id', label: 'ID', minWidth: 80 },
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
  notificationConfigs: {
      title: '邮件通知配置',
      apiPath: '/phase2/notification-configs',
      description: '配置 SMTP 后，告警会推送给已绑定邮箱的启用用户',
      operationWidth: 244,
      columns: [
        { prop: 'id', label: 'ID', width: 80, align: 'center' },
        { prop: 'config_key', label: '配置键', minWidth: 150 },
        { prop: 'smtp_host', label: 'SMTP', minWidth: 190 },
        { prop: 'from_address', label: '发件人', minWidth: 210 },
        { prop: 'enabled', label: '启用', width: 88, align: 'center', type: 'boolean' }
      ],
      fields: [
        { prop: 'config_key', label: '配置键', required: true },
        { prop: 'smtp_host', label: 'SMTP 主机' },
        { prop: 'smtp_port', label: '端口', type: 'number', min: 1 },
        { prop: 'smtp_security', label: '连接加密', type: 'select', required: true, options: [
          { label: 'STARTTLS（必须）', value: 'STARTTLS' },
          { label: 'TLS（隐式）', value: 'TLS' },
          { label: 'STARTTLS（服务器支持时）', value: 'STARTTLS_OPTIONAL' },
          { label: '无加密', value: 'NONE' }
        ] },
        { prop: 'smtp_username', label: '账号' },
        { prop: 'smtp_password', label: '密码', type: 'password', editMaskFrom: 'smtp_password_configured', placeholder: '已配置时显示 ********；留空保留原密码' },
        { prop: 'from_address', label: '发件人' },
        { prop: 'enabled', label: '启用', type: 'switch' },
        { prop: 'remark', label: '备注', type: 'textarea' }
      ],
      defaults: { config_key: 'default-mail', smtp_port: 25, smtp_security: 'STARTTLS_OPTIONAL', enabled: false },
      writeRoles: ['SUPER_ADMIN', 'ADMIN']
    },
  notificationEvents: {
      title: '通知记录',
      apiPath: '/system/notifications',
      readOnly: true,
      columns: [
        { prop: 'created_at', label: '记录时间', width: 176, type: 'datetime' },
        { prop: 'target_email', label: '目标邮箱', minWidth: 190 },
        { prop: 'status', label: '投递阶段', width: 130, align: 'center', options: [
          { value: 'pending', label: '待发送' }, { value: 'success', label: 'SMTP 已接受' },
          { value: 'failed', label: '失败' }, { value: 'skipped', label: '已跳过' }
        ] },
        { prop: 'error_message', label: '失败原因', minWidth: 210 },
        { prop: 'title', label: '标题', minWidth: 180 },
        { prop: 'sent_at', label: 'SMTP 接受时间', width: 176, type: 'datetime' }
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
        { prop: 'id', label: 'ID', minWidth: 80 },
        { prop: 'doc_key', label: '文档键' },
        { prop: 'title', label: '标题' },
        { prop: 'sort_order', label: '排序' }
      ],
      fields: [
        { prop: 'doc_key', label: '文档键', required: true },
        { prop: 'title', label: '标题', required: true },
        { prop: 'content', label: '内容', type: 'textarea' },
        { prop: 'sort_order', label: '排序', type: 'number' }
      ],
      writeRoles: ['SUPER_ADMIN', 'ADMIN']
    }
};
