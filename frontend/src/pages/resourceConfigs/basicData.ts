import type { CrudConfig, CrudField } from '../../types/resource';
import type { ResourceConfigMap } from './shared';

function catalog(key: string, title: string, fields: CrudField[] = [], defaults: Record<string, unknown> = {}): CrudConfig {
  const icons = key === 'device-types' || key === 'info-point-types'
  return {
    title,
    apiPath: '/system/' + key,
    writeRoles: ['SUPER_ADMIN', 'ADMIN'],
    columns: [
      ...(icons ? [{ prop:'iconKey', label:'图标', width:80 }] : []),
      ...(key === 'device-types' ? [{prop:'category_name',label:'设备分类',width:120}] : []),
      ...(key === 'info-point-types' ? [{ prop:'color', label:'显示颜色', width:115 }] : []),
      { prop: 'code', label: '编码', width: 230 },
      { prop: 'name', label: '名称' },
      { prop: 'builtin', label: '内置', type: 'boolean' },
      { prop: 'enabled', label: '已启用', type: 'boolean' },
      { prop: 'sort_order', label: '排序' },
      { prop: 'remark', label: '备注' }
    ],
    fields: [
      { prop: 'code', label: '编码', required: true, readonlyOnEdit: true },
      { prop: 'name', label: '名称', required: true },
      ...(icons ? [{ prop:'iconKey', label:'图标' }] : []),
      ...fields,
      { prop: 'enabled', label: '启用', type: 'switch' },
      { prop: 'sort_order', label: '排序', type: 'number' },
      { prop: 'remark', label: '备注', type: 'textarea' }
    ],
    defaults: { enabled: true, sort_order: 0, ...defaults }
  };
}

export const basicDataResourceConfigs: ResourceConfigMap = {
  deviceTypes: catalog('device-types', '设备类型', [
    { prop: 'category_name', label: '设备分类', placeholder: '如网络设备、办公终端、安防设备' },
    { prop: 'supports_access', label: '允许接入登记', type: 'switch' },
    { prop: 'supports_downstream', label: '允许下挂设备', type: 'switch' },
    { prop: 'supports_management', label: '可管理设备', type: 'switch' },
    { prop: 'supports_rack', label: '支持上架', type: 'switch' },
    { prop: 'supports_ports', label: '支持端口', type: 'switch' },
    { prop: 'supports_ip', label: '支持管理 IP', type: 'switch' }
  ], { supports_access:true, supports_downstream:false, supports_management:false, supports_rack: true, supports_ports: true, supports_ip: true }),
  portTypes: catalog('port-types', '端口类型', [
    { prop: 'interface_category', label: '接口分类', type: 'select', required: true, options: [
      { value: 'COPPER', label: '铜缆接口' },
      { value: 'SLOT', label: '模块插槽' },
      { value: 'FIBER', label: '光纤接口' },
      { value: 'CONTROL', label: '控制接口' },
      { value: 'POWER', label: '电源接口' },
      { value: 'LEGACY', label: '其他或历史兼容' }
    ] },
    { prop: 'media', label: '支持介质', type: 'select', multipleCsv: true, required: true, options: [
      { value: 'COPPER', label: '铜缆' }, { value: 'FIBER', label: '光纤' },
      { value: 'POWER', label: '电源线' }, { value: 'OTHER', label: '其他' }, { value: 'UNKNOWN', label: '未知' }
    ] }
  ], { interface_category: 'LEGACY', media: 'UNKNOWN' }),
  infoPointTypes: catalog('info-point-types', '信息点用途', [
    { prop: 'color', label: '显示颜色', placeholder: '#2563eb' }
  ]),
  roomTypes: catalog('room-types', '房间类型', [
    { prop: 'base_category', label: '基础类别', type: 'select', required: true, options: [
      { value: 'NORMAL', label: '普通房间' },
      { value: 'WIRING', label: '配线间（允许机柜）' }
    ] }
  ], { base_category: 'NORMAL' })
};
