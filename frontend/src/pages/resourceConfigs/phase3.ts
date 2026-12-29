import type { ResourceConfigMap } from './shared';

export const phase3ResourceConfigs: ResourceConfigMap = {
  workOrders: {
    title: '工单管理',
    apiPath: '/phase3/work-orders',
    readOnly: true,
    operationWidth: 100,
    columns: [
      { prop: 'id', label: 'ID', width: 80, align: 'center' },
      { prop: 'order_no', label: '工单号', minWidth: 180 },
      { prop: 'title', label: '标题', minWidth: 210 },
      { prop: 'priority', label: '优先级', width: 100, align: 'center' },
      { prop: 'assignee', label: '处理人', minWidth: 120 },
      { prop: 'status', label: '状态', width: 120, align: 'center' }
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
    readOnly: true,
    columns: [
      { prop: 'id', label: 'ID', width: 80, align: 'center' },
      { prop: 'work_order_id', label: '工单 ID', width: 110, align: 'center' },
      { prop: 'action', label: '动作', minWidth: 130 },
      { prop: 'operator_name', label: '操作人', minWidth: 110 },
      { prop: 'message', label: '说明', minWidth: 240 }
    ],
    fields: [
      { prop: 'work_order_id', label: '工单 ID', type: 'number', required: true },
      { prop: 'action', label: '动作', required: true },
      { prop: 'operator_name', label: '操作人' },
      { prop: 'message', label: '说明', type: 'textarea' }
    ]
  }
};
