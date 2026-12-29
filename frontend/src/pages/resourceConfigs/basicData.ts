import type { CrudConfig, CrudField } from '../../types/resource';
import type { ResourceConfigMap } from './shared';

function catalog(key: string, title: string, fields: CrudField[] = [], defaults: Record<string, unknown> = {}): CrudConfig {
  const deviceTypes = key === 'device-types';
  const icons = key === 'device-types' || key === 'info-point-types'
  return {
    title,
    apiPath: '/system/' + key,
    writeRoles: ['SUPER_ADMIN', 'ADMIN'],
    columns: [
      ...(icons ? [{ prop: 'iconKey', label: '图标', width: 64, align: 'center' as const }] : []),
      { prop: 'code', label: '编码', width: deviceTypes ? 230 : 160 },
      { prop: 'name', label: '名称', minWidth: 180 },
      { prop: 'builtin', label: '来源', width: 100, align: 'center', type: 'boolean' },
      { prop: 'enabled', label: '状态', width: 88, align: 'center', type: 'boolean' },
      { prop: 'sort_order', label: '排序', width: 72, align: 'center' },
      { prop: 'remark', label: '备注', minWidth: 160 }
    ],
    fields: [
      { prop: 'code', label: '编码', required: true, readonlyOnEdit: true },
      { prop: 'name', label: '名称', required: true },
      ...(icons ? [{ prop:'iconKey', label:'图标' }] : []),
      ...fields,
      { prop: 'enabled', label: '启用', type: 'switch', sectionTitle: deviceTypes ? '使用设置' : undefined, hint: deviceTypes ? '启用后可在新增设备时选择此类型。' : undefined },
      { prop: 'sort_order', label: '排序', type: 'number', hint: deviceTypes ? '数字越小，列表中越靠前。' : undefined },
      { prop: 'remark', label: '备注', type: 'textarea' }
    ],
    defaults: { enabled: true, sort_order: 0, ...defaults }
  };
}

export const basicDataResourceConfigs: ResourceConfigMap = {
  deviceTypes: catalog('device-types', '设备类型', [
    { prop: 'supports_access', label: '允许接入登记', type: 'switch', sectionTitle: '接入关系', hint: '可登记设备所接的信息点或上级设备。' },
    { prop: 'supports_downstream', label: '允许下挂设备', type: 'switch', hint: '可作为上级设备，例如 IP 电话下接电脑。' },
    { prop: 'supports_management', label: '允许管理其他设备', type: 'switch', hint: '可管理其他设备，如 AC 管理 AP。' },
    { prop: 'supports_rack', label: '支持机柜上架', type: 'switch', sectionTitle: '资产能力', hint: '可将设备安装到机柜，记录占用的 U 位。' },
    { prop: 'supports_ports', label: '支持端口配置', type: 'switch', hint: '可在设备型号中设置端口数量和布局。' },
    { prop: 'supports_ip', label: '支持管理 IP', type: 'switch', hint: '可在设备台账中记录管理 IP 地址。' }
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
  infoPointTypes: catalog('info-point-types', '信息点用途'),
  roomTypes: catalog('room-types', '房间类型', [
    { prop: 'base_category', label: '基础类别', type: 'select', required: true, options: [
      { value: 'NORMAL', label: '普通房间' },
      { value: 'WIRING', label: '配线间（允许机柜）' }
    ] }
  ], { base_category: 'NORMAL' })
};
