import type { CrudConfig } from '../types/resource';

const statusOptions = [
  { label: '启用', value: 'ACTIVE' },
  { label: '空闲', value: 'FREE' },
  { label: '占用', value: 'USED' },
  { label: '停用', value: 'DISABLED' }
];

export const resourceConfigs: Record<string, CrudConfig> = {
  users: {
    title: '用户管理',
    apiPath: '/users',
    columns: [
      { prop: 'id', label: 'ID', width: 80 },
      { prop: 'username', label: '用户名' },
      { prop: 'name', label: '姓名' },
      { prop: 'role', label: '角色' },
      { prop: 'active', label: '状态', type: 'boolean', width: 100 }
    ],
    fields: [
      { prop: 'username', label: '用户名', required: true },
      { prop: 'password', label: '密码', type: 'password', placeholder: '新增默认 123456，编辑留空不修改' },
      { prop: 'name', label: '姓名', required: true },
      { prop: 'role', label: '角色', type: 'select', required: true, options: [{ label: '管理员', value: 'ADMIN' }] },
      { prop: 'active', label: '启用', type: 'switch' }
    ],
    defaults: { role: 'ADMIN', active: true }
  },
  buildings: {
    title: '楼栋管理',
    apiPath: '/buildings',
    columns: [
      { prop: 'id', label: 'ID', width: 80 },
      { prop: 'code', label: '楼栋编码' },
      { prop: 'name', label: '楼栋名称' },
      { prop: 'address', label: '地址' },
      { prop: 'remark', label: '备注' }
    ],
    fields: [
      { prop: 'code', label: '楼栋编码', required: true },
      { prop: 'name', label: '楼栋名称', required: true },
      { prop: 'address', label: '地址' },
      { prop: 'remark', label: '备注', type: 'textarea' }
    ]
  },
  floors: {
    title: '楼层管理',
    apiPath: '/floors',
    columns: [
      { prop: 'id', label: 'ID', width: 80 },
      { prop: 'buildingId', label: '楼栋 ID' },
      { prop: 'name', label: '楼层名称' },
      { prop: 'floorNo', label: '楼层号' },
      { prop: 'remark', label: '备注' }
    ],
    fields: [
      { prop: 'buildingId', label: '楼栋 ID', type: 'number', min: 1 },
      { prop: 'name', label: '楼层名称', required: true },
      { prop: 'floorNo', label: '楼层号', type: 'number', required: true },
      { prop: 'remark', label: '备注', type: 'textarea' }
    ]
  },
  rooms: {
    title: '房间管理',
    apiPath: '/rooms',
    columns: [
      { prop: 'id', label: 'ID', width: 80 },
      { prop: 'floorId', label: '楼层 ID' },
      { prop: 'code', label: '房间编码' },
      { prop: 'name', label: '房间名称' },
      { prop: 'roomType', label: '房间类型' }
    ],
    fields: [
      { prop: 'floorId', label: '楼层 ID', type: 'number', min: 1 },
      { prop: 'code', label: '房间编码', required: true },
      { prop: 'name', label: '房间名称', required: true },
      { prop: 'roomType', label: '房间类型' },
      { prop: 'remark', label: '备注', type: 'textarea' }
    ]
  },
  racks: {
    title: '机柜管理',
    apiPath: '/racks',
    columns: [
      { prop: 'id', label: 'ID', width: 80 },
      { prop: 'roomId', label: '房间 ID' },
      { prop: 'code', label: '机柜编码' },
      { prop: 'name', label: '机柜名称' },
      { prop: 'capacityU', label: '容量 U' },
      { prop: 'status', label: '状态' }
    ],
    fields: [
      { prop: 'roomId', label: '房间 ID', type: 'number', min: 1 },
      { prop: 'code', label: '机柜编码', required: true },
      { prop: 'name', label: '机柜名称', required: true },
      { prop: 'capacityU', label: '容量 U', type: 'number', required: true, min: 1 },
      { prop: 'status', label: '状态', type: 'select', options: statusOptions },
      { prop: 'remark', label: '备注', type: 'textarea' }
    ],
    defaults: { capacityU: 42, status: 'ACTIVE' }
  },
  devices: {
    title: '设备管理',
    apiPath: '/devices',
    columns: [
      { prop: 'id', label: 'ID', width: 80 },
      { prop: 'rackId', label: '机柜 ID' },
      { prop: 'name', label: '设备名称' },
      { prop: 'deviceType', label: '类型' },
      { prop: 'ipAddress', label: 'IP' },
      { prop: 'startU', label: '起始 U' },
      { prop: 'uHeight', label: '高度 U' },
      { prop: 'status', label: '状态' }
    ],
    fields: [
      { prop: 'rackId', label: '机柜 ID', type: 'number', min: 1 },
      { prop: 'name', label: '设备名称', required: true },
      { prop: 'deviceType', label: '设备类型' },
      { prop: 'vendor', label: '厂商' },
      { prop: 'model', label: '型号' },
      { prop: 'ipAddress', label: 'IP 地址' },
      { prop: 'startU', label: '起始 U', type: 'number', min: 1 },
      { prop: 'uHeight', label: '高度 U', type: 'number', min: 1 },
      { prop: 'status', label: '状态', type: 'select', options: statusOptions },
      { prop: 'remark', label: '备注', type: 'textarea' }
    ],
    defaults: { startU: 1, uHeight: 1, status: 'ACTIVE' }
  },
  ports: {
    title: '端口管理',
    apiPath: '/ports',
    columns: [
      { prop: 'id', label: 'ID', width: 80 },
      { prop: 'deviceId', label: '设备 ID' },
      { prop: 'name', label: '端口名称' },
      { prop: 'portType', label: '端口类型' },
      { prop: 'speed', label: '速率' },
      { prop: 'status', label: '状态' }
    ],
    fields: [
      { prop: 'deviceId', label: '设备 ID', type: 'number', min: 1 },
      { prop: 'name', label: '端口名称', required: true },
      { prop: 'portType', label: '端口类型' },
      { prop: 'speed', label: '速率' },
      { prop: 'status', label: '状态', type: 'select', options: statusOptions },
      { prop: 'remark', label: '备注', type: 'textarea' }
    ],
    defaults: { status: 'FREE' }
  },
  infoPoints: {
    title: '信息点管理',
    apiPath: '/info-points',
    columns: [
      { prop: 'id', label: 'ID', width: 80 },
      { prop: 'floorId', label: '楼层 ID' },
      { prop: 'roomId', label: '房间 ID' },
      { prop: 'code', label: '信息点编码' },
      { prop: 'name', label: '信息点名称' },
      { prop: 'xPercent', label: 'X%' },
      { prop: 'yPercent', label: 'Y%' },
      { prop: 'status', label: '状态' }
    ],
    fields: [
      { prop: 'floorId', label: '楼层 ID', type: 'number', min: 1 },
      { prop: 'roomId', label: '房间 ID', type: 'number', min: 1 },
      { prop: 'mapAssetId', label: '地图 ID', type: 'number', min: 1 },
      { prop: 'code', label: '信息点编码', required: true },
      { prop: 'name', label: '信息点名称', required: true },
      { prop: 'pointType', label: '信息点类型' },
      { prop: 'xPercent', label: 'X 坐标百分比', type: 'number', min: 0 },
      { prop: 'yPercent', label: 'Y 坐标百分比', type: 'number', min: 0 },
      { prop: 'status', label: '状态', type: 'select', options: statusOptions },
      { prop: 'remark', label: '备注', type: 'textarea' }
    ],
    defaults: { status: 'ACTIVE' }
  },
  links: {
    title: '链路管理',
    apiPath: '/links',
    columns: [
      { prop: 'id', label: 'ID', width: 80 },
      { prop: 'cableCode', label: '线缆编号' },
      { prop: 'sourceType', label: '起点类型' },
      { prop: 'sourceId', label: '起点 ID' },
      { prop: 'targetType', label: '终点类型' },
      { prop: 'targetId', label: '终点 ID' },
      { prop: 'status', label: '状态' }
    ],
    fields: [
      { prop: 'cableCode', label: '线缆编号', required: true },
      {
        prop: 'sourceType',
        label: '起点类型',
        type: 'select',
        required: true,
        options: [
          { label: '信息点', value: 'INFO_POINT' },
          { label: '端口', value: 'PORT' }
        ]
      },
      { prop: 'sourceId', label: '起点 ID', type: 'number', required: true, min: 1 },
      { prop: 'sourceLabel', label: '起点名称' },
      {
        prop: 'targetType',
        label: '终点类型',
        type: 'select',
        required: true,
        options: [
          { label: '信息点', value: 'INFO_POINT' },
          { label: '端口', value: 'PORT' }
        ]
      },
      { prop: 'targetId', label: '终点 ID', type: 'number', required: true, min: 1 },
      { prop: 'targetLabel', label: '终点名称' },
      { prop: 'status', label: '状态', type: 'select', options: statusOptions },
      { prop: 'remark', label: '备注', type: 'textarea' }
    ],
    defaults: { sourceType: 'INFO_POINT', targetType: 'PORT', status: 'ACTIVE' }
  }
};
