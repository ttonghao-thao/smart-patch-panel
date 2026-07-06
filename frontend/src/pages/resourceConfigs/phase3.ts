import type { ResourceConfigMap } from './shared';
import { statusOptions } from './shared';

export const phase3ResourceConfigs: ResourceConfigMap = {
  roomLayouts: {
      title: '3D 房间布局',
      apiPath: '/phase3/room-layouts',
      columns: [
        { prop: 'id', label: 'ID', width: 80 },
        { prop: 'room_id', label: '房间 ID' },
        { prop: 'layout_name', label: '布局名称' },
        { prop: 'width', label: '宽度' },
        { prop: 'depth', label: '深度' },
        { prop: 'height', label: '高度' }
      ],
      fields: [
        { prop: 'room_id', label: '房间 ID', type: 'number', required: true },
        { prop: 'layout_name', label: '布局名称', required: true },
        { prop: 'width', label: '宽度', type: 'number' },
        { prop: 'depth', label: '深度', type: 'number' },
        { prop: 'height', label: '高度', type: 'number' },
        { prop: 'camera_json', label: '相机配置', type: 'textarea' }
      ],
      defaults: { width: 12, depth: 8, height: 3 }
    },
  rackLayouts: {
      title: '机柜 3D 坐标',
      apiPath: '/phase3/rack-layouts',
      columns: [
        { prop: 'id', label: 'ID', width: 80 },
        { prop: 'room_layout_id', label: '布局 ID' },
        { prop: 'rack_id', label: '机柜 ID' },
        { prop: 'x', label: 'X' },
        { prop: 'z', label: 'Z' },
        { prop: 'visual_status', label: '显示状态' }
      ],
      fields: [
        { prop: 'room_layout_id', label: '布局 ID', type: 'number', required: true },
        { prop: 'rack_id', label: '机柜 ID', type: 'number', required: true },
        { prop: 'x', label: 'X', type: 'number' },
        { prop: 'y', label: 'Y', type: 'number' },
        { prop: 'z', label: 'Z', type: 'number' },
        { prop: 'rotation_y', label: '旋转 Y', type: 'number' },
        { prop: 'visual_status', label: '显示状态' }
      ]
    },
  campuses: {
      title: '园区管理',
      apiPath: '/phase3/campuses',
      columns: [
        { prop: 'id', label: 'ID', width: 80 },
        { prop: 'code', label: '编码' },
        { prop: 'name', label: '名称' },
        { prop: 'center_lat', label: '纬度' },
        { prop: 'center_lng', label: '经度' },
        { prop: 'zoom', label: '缩放' }
      ],
      fields: [
        { prop: 'code', label: '编码', required: true },
        { prop: 'name', label: '名称', required: true },
        { prop: 'map_provider', label: '地图类型' },
        { prop: 'center_lat', label: '中心纬度', type: 'number' },
        { prop: 'center_lng', label: '中心经度', type: 'number' },
        { prop: 'zoom', label: '缩放级别', type: 'number' },
        { prop: 'remark', label: '备注', type: 'textarea' }
      ],
      defaults: { map_provider: 'openlayers', zoom: 17 }
    },
  buildingGeo: {
      title: '楼栋 GIS 标注',
      apiPath: '/phase3/building-geo',
      columns: [
        { prop: 'id', label: 'ID', width: 80 },
        { prop: 'campus_id', label: '园区 ID' },
        { prop: 'building_id', label: '楼栋 ID' },
        { prop: 'lat', label: '纬度' },
        { prop: 'lng', label: '经度' }
      ],
      fields: [
        { prop: 'campus_id', label: '园区 ID', type: 'number', required: true },
        { prop: 'building_id', label: '楼栋 ID', type: 'number', required: true },
        { prop: 'lat', label: '纬度', type: 'number', required: true },
        { prop: 'lng', label: '经度', type: 'number', required: true },
        { prop: 'geometry_json', label: '几何数据', type: 'textarea' }
      ]
    },
  ducts: {
      title: '管井管理',
      apiPath: '/phase3/ducts',
      columns: [
        { prop: 'id', label: 'ID', width: 80 },
        { prop: 'code', label: '编码' },
        { prop: 'name', label: '名称' },
        { prop: 'duct_type', label: '类型' },
        { prop: 'status', label: '状态' }
      ],
      fields: [
        { prop: 'campus_id', label: '园区 ID', type: 'number', required: true },
        { prop: 'code', label: '编码', required: true },
        { prop: 'name', label: '名称', required: true },
        { prop: 'lat', label: '纬度', type: 'number', required: true },
        { prop: 'lng', label: '经度', type: 'number', required: true },
        { prop: 'duct_type', label: '类型' },
        { prop: 'status', label: '状态' },
        { prop: 'remark', label: '备注', type: 'textarea' }
      ],
      defaults: { status: 'ACTIVE' }
    },
  cablePaths: {
      title: '光缆路径',
      apiPath: '/phase3/cable-paths',
      columns: [
        { prop: 'id', label: 'ID', width: 80 },
        { prop: 'code', label: '编码' },
        { prop: 'name', label: '名称' },
        { prop: 'path_type', label: '类型' },
        { prop: 'status', label: '状态' }
      ],
      fields: [
        { prop: 'campus_id', label: '园区 ID', type: 'number', required: true },
        { prop: 'code', label: '编码', required: true },
        { prop: 'name', label: '名称', required: true },
        { prop: 'path_json', label: '路径坐标 JSON', type: 'textarea', required: true },
        { prop: 'path_type', label: '类型' },
        { prop: 'status', label: '状态' }
      ],
      defaults: { path_type: 'OPTICAL', status: 'ACTIVE' }
    },
  gisLayers: {
      title: 'GIS 图层管理',
      apiPath: '/phase3/gis-layers',
      description: '维护园区、楼层和 CAD/DXF 转换后的统一图层',
      columns: [
        { prop: 'id', label: 'ID', width: 80 },
        { prop: 'layer_code', label: '图层编码' },
        { prop: 'layer_name', label: '图层名称' },
        { prop: 'layer_type', label: '类型' },
        { prop: 'geometry_type', label: '几何' },
        { prop: 'visible', label: '显示', type: 'boolean' },
        { prop: 'z_index', label: '层级' }
      ],
      fields: [
        { prop: 'campus_id', label: '园区 ID', type: 'number' },
        { prop: 'floor_id', label: '楼层 ID', type: 'number' },
        { prop: 'layer_code', label: '图层编码', required: true },
        { prop: 'layer_name', label: '图层名称', required: true },
        { prop: 'layer_type', label: '图层类型', required: true },
        { prop: 'geometry_type', label: '几何类型' },
        { prop: 'source_type', label: '来源类型' },
        { prop: 'visible', label: '默认显示', type: 'switch' },
        { prop: 'editable', label: '允许编辑', type: 'switch' },
        { prop: 'z_index', label: '层级', type: 'number' },
        { prop: 'style_json', label: '样式 JSON', type: 'textarea' }
      ],
      defaults: { visible: true, editable: true, z_index: 0, source_type: 'MANUAL' }
    },
  gisFeatures: {
      title: 'GIS 要素管理',
      apiPath: '/phase3/gis-features',
      description: '维护点、线、面要素，支持 CAD/DXF 转换结果落库',
      columns: [
        { prop: 'id', label: 'ID', width: 80 },
        { prop: 'layer_id', label: '图层 ID' },
        { prop: 'feature_code', label: '要素编码' },
        { prop: 'feature_name', label: '要素名称' },
        { prop: 'feature_type', label: '类型' },
        { prop: 'source_entity_type', label: '来源' }
      ],
      fields: [
        { prop: 'layer_id', label: '图层 ID', type: 'number', required: true },
        { prop: 'feature_code', label: '要素编码' },
        { prop: 'feature_name', label: '要素名称', required: true },
        { prop: 'feature_type', label: '要素类型', required: true },
        { prop: 'geometry_json', label: '几何 JSON', type: 'textarea', required: true },
        { prop: 'properties_json', label: '属性 JSON', type: 'textarea' },
        { prop: 'source_entity_id', label: '来源实体 ID', type: 'number' },
        { prop: 'source_entity_type', label: '来源实体类型' }
      ],
      defaults: { feature_type: 'CUSTOM' }
    },
  opticalCables: {
      title: '光缆管理',
      apiPath: '/phase3/optical-cables',
      columns: [
        { prop: 'id', label: 'ID', width: 80 },
        { prop: 'code', label: '编码' },
        { prop: 'name', label: '名称' },
        { prop: 'capacity', label: '芯数' },
        { prop: 'used_cores', label: '已用' },
        { prop: 'status', label: '状态' }
      ],
      fields: [
        { prop: 'code', label: '编码', required: true },
        { prop: 'name', label: '名称', required: true },
        { prop: 'start_building_id', label: '起点楼栋 ID', type: 'number' },
        { prop: 'end_building_id', label: '终点楼栋 ID', type: 'number' },
        { prop: 'cable_path_id', label: '路径 ID', type: 'number' },
        { prop: 'capacity', label: '芯数', type: 'number' },
        { prop: 'used_cores', label: '已用芯数', type: 'number' },
        { prop: 'status', label: '状态' },
        { prop: 'remark', label: '备注', type: 'textarea' }
      ],
      defaults: { capacity: 12, used_cores: 0, status: 'ACTIVE' }
    },
  fiberCores: {
      title: '光纤芯管理',
      apiPath: '/phase3/fiber-cores',
      columns: [
        { prop: 'id', label: 'ID', width: 80 },
        { prop: 'optical_cable_id', label: '光缆 ID' },
        { prop: 'core_no', label: '芯号' },
        { prop: 'status', label: '状态' }
      ],
      fields: [
        { prop: 'optical_cable_id', label: '光缆 ID', type: 'number', required: true },
        { prop: 'core_no', label: '芯号', type: 'number', required: true },
        { prop: 'status', label: '状态' },
        { prop: 'remark', label: '备注', type: 'textarea' }
      ],
      defaults: { status: 'FREE' }
    },
  fiberCoreBindings: {
      title: '纤芯链路绑定',
      apiPath: '/phase3/fiber-core-bindings',
      columns: [
        { prop: 'id', label: 'ID', width: 80 },
        { prop: 'fiber_core_id', label: '纤芯 ID' },
        { prop: 'static_link_id', label: '静态链路 ID' },
        { prop: 'link_code', label: '链路编码' },
        { prop: 'business_name', label: '业务名称' }
      ],
      fields: [
        { prop: 'fiber_core_id', label: '纤芯 ID', type: 'number', required: true },
        { prop: 'static_link_id', label: '静态链路 ID', type: 'number' },
        { prop: 'link_code', label: '链路编码' },
        { prop: 'business_name', label: '业务名称' }
      ]
    },
  workOrders: {
      title: '工单管理',
      apiPath: '/phase3/work-orders',
      columns: [
        { prop: 'id', label: 'ID', width: 80 },
        { prop: 'order_no', label: '工单号' },
        { prop: 'title', label: '标题' },
        { prop: 'priority', label: '优先级' },
        { prop: 'assignee', label: '处理人' },
        { prop: 'status', label: '状态' }
      ],
      fields: [
        { prop: 'order_no', label: '工单号', required: true },
        { prop: 'title', label: '标题', required: true },
        { prop: 'source_type', label: '来源类型' },
        { prop: 'source_id', label: '来源 ID', type: 'number' },
        { prop: 'alert_id', label: '告警 ID', type: 'number' },
        { prop: 'priority', label: '优先级' },
        { prop: 'assignee', label: '处理人' },
        { prop: 'status', label: '状态' },
        { prop: 'close_result', label: '关闭结果', type: 'textarea' }
      ],
      defaults: { priority: 'medium', status: 'open' }
    },
  workOrderLogs: {
      title: '工单日志',
      apiPath: '/phase3/work-order-logs',
      columns: [
        { prop: 'id', label: 'ID', width: 80 },
        { prop: 'work_order_id', label: '工单 ID' },
        { prop: 'action', label: '动作' },
        { prop: 'operator_name', label: '操作人' },
        { prop: 'message', label: '说明' }
      ],
      fields: [
        { prop: 'work_order_id', label: '工单 ID', type: 'number', required: true },
        { prop: 'action', label: '动作', required: true },
        { prop: 'operator_name', label: '操作人' },
        { prop: 'message', label: '说明', type: 'textarea' }
      ]
    },
  inspectionTasks: {
      title: '巡检任务',
      apiPath: '/phase3/inspection-tasks',
      columns: [
        { prop: 'id', label: 'ID', width: 80 },
        { prop: 'task_no', label: '任务号' },
        { prop: 'name', label: '名称' },
        { prop: 'assignee', label: '巡检人' },
        { prop: 'status', label: '状态' }
      ],
      fields: [
        { prop: 'task_no', label: '任务号', required: true },
        { prop: 'name', label: '名称', required: true },
        { prop: 'target_type', label: '目标类型' },
        { prop: 'target_id', label: '目标 ID', type: 'number' },
        { prop: 'assignee', label: '巡检人' },
        { prop: 'schedule_rule', label: '周期规则' },
        { prop: 'status', label: '状态' }
      ],
      defaults: { status: 'active' }
    },
  inspectionRecords: {
      title: '巡检记录',
      apiPath: '/phase3/inspection-records',
      columns: [
        { prop: 'id', label: 'ID', width: 80 },
        { prop: 'task_id', label: '任务 ID' },
        { prop: 'qr_code', label: '二维码' },
        { prop: 'target_type', label: '目标类型' },
        { prop: 'result', label: '结果' },
        { prop: 'inspector', label: '巡检人' }
      ],
      fields: [
        { prop: 'task_id', label: '任务 ID', type: 'number' },
        { prop: 'qr_code', label: '二维码' },
        { prop: 'target_type', label: '目标类型' },
        { prop: 'target_id', label: '目标 ID', type: 'number' },
        { prop: 'result', label: '结果' },
        { prop: 'inspector', label: '巡检人' },
        { prop: 'notes', label: '备注', type: 'textarea' }
      ],
      defaults: { result: 'normal' }
    },
  inspectionExceptions: {
      title: '巡检异常',
      apiPath: '/phase3/inspection-exceptions',
      columns: [
        { prop: 'id', label: 'ID', width: 80 },
        { prop: 'record_id', label: '记录 ID' },
        { prop: 'title', label: '标题' },
        { prop: 'severity', label: '级别' },
        { prop: 'status', label: '状态' },
        { prop: 'work_order_id', label: '工单 ID' }
      ],
      fields: [
        { prop: 'record_id', label: '记录 ID', type: 'number' },
        { prop: 'title', label: '标题', required: true },
        { prop: 'severity', label: '级别' },
        { prop: 'status', label: '状态' },
        { prop: 'work_order_id', label: '工单 ID', type: 'number' }
      ],
      defaults: { severity: 'warning', status: 'open' }
    },
  analysisSnapshots: {
      title: '分析快照',
      apiPath: '/phase3/analysis-snapshots',
      columns: [
        { prop: 'id', label: 'ID', width: 80 },
        { prop: 'metric_type', label: '指标类型' },
        { prop: 'metric_key', label: '指标键' },
        { prop: 'metric_value', label: '指标值' },
        { prop: 'bucket_time', label: '时间' }
      ],
      fields: [
        { prop: 'metric_type', label: '指标类型', required: true },
        { prop: 'metric_key', label: '指标键', required: true },
        { prop: 'metric_value', label: '指标值', type: 'number' },
        { prop: 'payload', label: '扩展数据', type: 'textarea' }
      ]
    },
  capacitySuggestions: {
      title: '扩容建议',
      apiPath: '/phase3/capacity-suggestions',
      columns: [
        { prop: 'id', label: 'ID', width: 80 },
        { prop: 'suggestion_type', label: '类型' },
        { prop: 'title', label: '标题' },
        { prop: 'severity', label: '级别' },
        { prop: 'status', label: '状态' }
      ],
      fields: [
        { prop: 'suggestion_type', label: '类型', required: true },
        { prop: 'title', label: '标题', required: true },
        { prop: 'content', label: '内容', type: 'textarea' },
        { prop: 'severity', label: '级别' },
        { prop: 'status', label: '状态' },
        { prop: 'source_type', label: '来源类型' },
        { prop: 'source_id', label: '来源 ID', type: 'number' }
      ],
      defaults: { severity: 'medium', status: 'open' }
    },
  webhooks: {
      title: 'Webhook 配置',
      apiPath: '/phase3/webhooks',
      columns: [
        { prop: 'id', label: 'ID', width: 80 },
        { prop: 'name', label: '名称' },
        { prop: 'endpoint_url', label: '地址' },
        { prop: 'enabled', label: '启用', type: 'boolean' },
        { prop: 'event_types', label: '事件类型' }
      ],
      fields: [
        { prop: 'name', label: '名称', required: true },
        { prop: 'endpoint_url', label: '地址', required: true },
        { prop: 'secret', label: '密钥' },
        { prop: 'enabled', label: '启用', type: 'switch' },
        { prop: 'event_types', label: '事件类型' },
        { prop: 'retry_policy', label: '重试策略' }
      ],
      defaults: { enabled: true, retry_policy: '3x' }
    },
  webhookDeliveries: {
      title: 'Webhook 发送记录',
      apiPath: '/phase3/webhook-deliveries',
      columns: [
        { prop: 'id', label: 'ID', width: 80 },
        { prop: 'webhook_id', label: 'Webhook ID' },
        { prop: 'event_type', label: '事件' },
        { prop: 'response_code', label: '响应码' },
        { prop: 'status', label: '状态' }
      ],
      fields: [
        { prop: 'webhook_id', label: 'Webhook ID', type: 'number', required: true },
        { prop: 'event_type', label: '事件', required: true },
        { prop: 'payload', label: '载荷', type: 'textarea' },
        { prop: 'response_code', label: '响应码', type: 'number' },
        { prop: 'response_body', label: '响应内容', type: 'textarea' },
        { prop: 'retry_count', label: '重试次数', type: 'number' },
        { prop: 'status', label: '状态' }
      ]
    },
  integrationConfigs: {
      title: '系统集成配置',
      apiPath: '/phase3/integration-configs',
      columns: [
        { prop: 'id', label: 'ID', width: 80 },
        { prop: 'integration_type', label: '类型' },
        { prop: 'name', label: '名称' },
        { prop: 'endpoint_url', label: '地址' },
        { prop: 'enabled', label: '启用', type: 'boolean' }
      ],
      fields: [
        { prop: 'integration_type', label: '类型', required: true },
        { prop: 'name', label: '名称', required: true },
        { prop: 'endpoint_url', label: '地址' },
        { prop: 'auth_config', label: '认证配置', type: 'textarea' },
        { prop: 'enabled', label: '启用', type: 'switch' },
        { prop: 'remark', label: '备注', type: 'textarea' }
      ],
      defaults: { enabled: false }
    }
};
