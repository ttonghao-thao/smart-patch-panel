import type { ResourceConfigMap } from './shared';
import { statusOptions } from './shared';

export const baseResourceConfigs: ResourceConfigMap = {
  systemDeviceBrands: {
      title: '设备品牌',
      apiPath: '/system/device-brands',
      description: '维护交换机设备商；品牌编号和品牌名称均不可重复',
      columns: [
        { prop: 'code', label: '品牌编号' },
        { prop: 'name', label: '品牌名称' },
        { prop: 'remark', label: '备注' }
      ],
      fields: [
        { prop: 'code', label: '品牌编号', required: true, placeholder: '例如 HUAWEI' },
        { prop: 'name', label: '品牌名称', required: true, placeholder: '例如 华为' },
        { prop: 'remark', label: '备注', type: 'textarea' }
      ],
      writeRoles: ['SUPER_ADMIN', 'ADMIN']
    },
  systemDevices: {
      title: '设备型号管理',
      apiPath: '/phase2/device-models',
      description: '维护交换机、配线架及 DTU 的型号、类型、端口数量、样张和 U 高度；设备实例统一使用设备ID',
      columns: [
        { prop: 'model_code', label: '设备型号' },
        { prop: 'device_category', label: '设备类型', options: [
          { label: '交换机', value: 'SWITCH' },
          { label: '配线架', value: 'ELECTRONIC_PATCH_PANEL' },
          { label: 'DTU设备', value: 'DTU' }
        ] },
        { prop: 'brand_id', label: '设备品牌', lookupApiPath: '/system/device-brands', lookupLabelFields: ['code', 'name'] },
        { prop: 'port_count', label: '端口数量' },
        { prop: 'u_height', label: '设备高度（U）' }
      ],
      fields: [
        { prop: 'model_code', label: '设备型号', required: true },
        { prop: 'device_category', label: '设备类型', type: 'select', required: true, options: [
          { label: '交换机', value: 'SWITCH' },
          { label: '配线架', value: 'ELECTRONIC_PATCH_PANEL' },
          { label: 'DTU设备', value: 'DTU' }
        ] },
        {
          prop: 'brand_id',
          label: '设备品牌',
          type: 'select',
          required: true,
          optionsApiPath: '/system/device-brands',
          optionLabelFields: ['code', 'name']
        },
        { prop: 'port_count', label: '端口数量', type: 'number', required: true, min: 0 },
        { prop: 'u_height', label: '设备高度（U）', type: 'number', required: true, min: 1 }
      ],
      defaults: { device_category: 'SWITCH', port_count: 0, u_height: 1 },
      writeRoles: ['SUPER_ADMIN', 'ADMIN']
    },
  users: {
      title: '用户管理',
      apiPath: '/users',
      columns: [
        { prop: 'id', label: 'ID', width: 80 },
        { prop: 'username', label: '用户名' },
        { prop: 'name', label: '姓名' },
        { prop: 'email', label: '邮箱' },
        { prop: 'phone', label: '电话' },
        { prop: 'role', label: '角色', options: [
          { label: '超级管理员', value: 'SUPER_ADMIN' },
          { label: '普通管理员', value: 'ADMIN' }
        ] },
        { prop: 'active', label: '状态', type: 'boolean', width: 100 }
      ],
      fields: [
        { prop: 'username', label: '用户名', required: true },
        { prop: 'password', label: '密码', type: 'password', placeholder: '新增默认 123456，编辑留空不修改' },
        { prop: 'name', label: '姓名', required: true },
        { prop: 'email', label: '邮箱' },
        { prop: 'phone', label: '电话' },
        { prop: 'role', label: '角色', type: 'select', required: true, readonly: true, options: [
          { label: '超级管理员', value: 'SUPER_ADMIN' },
          { label: '普通管理员', value: 'ADMIN' }
        ] },
        { prop: 'active', label: '启用', type: 'switch' }
      ],
      defaults: { role: 'ADMIN', active: true },
      description: '超级管理员 admin 设置和维护普通管理员；新建或重置密码后，账号首次登录必须修改初始密码',
      writeRoles: ['SUPER_ADMIN']
    },
  buildings: {
      title: '楼栋管理',
      apiPath: '/buildings',
      columns: [
        { prop: 'id', label: 'ID', width: 80 },
        { prop: 'code', label: '楼栋编码' },
        { prop: 'name', label: '楼栋名称' },
        { prop: 'floorCount', label: '楼层数量' },
        { prop: 'address', label: '地址' },
        { prop: 'remark', label: '备注' }
      ],
      fields: [
        { prop: 'code', label: '楼栋编码', placeholder: '留空由系统自动生成' },
        { prop: 'name', label: '楼栋名称', required: true },
        { prop: 'floorCount', label: '楼层数量', type: 'number', required: true, min: 1 },
        { prop: 'address', label: '地址' },
        { prop: 'remark', label: '备注', type: 'textarea' }
      ],
      defaults: { floorCount: 1 }
    },
  floors: {
      title: '楼层管理',
      apiPath: '/floors',
      columns: [
        { prop: 'id', label: 'ID', width: 80 },
        { prop: 'buildingId', label: '楼栋编码', lookupApiPath: '/buildings', lookupLabelFields: ['code', 'name'] },
        { prop: 'name', label: '楼层名称' },
        { prop: 'floorNo', label: '楼层号' },
        { prop: 'remark', label: '备注' }
      ],
      fields: [
        {
          prop: 'buildingId',
          label: '所属楼栋',
          type: 'select',
          required: true,
          optionsApiPath: '/buildings',
          optionLabelFields: ['code', 'name']
        },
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
        { prop: 'floorId', label: '楼栋编码 / 楼层', lookupApiPath: '/floors/options', lookupLabelFields: ['buildingCode', 'name', 'floorNo'] },
        { prop: 'code', label: '房间编码' },
        { prop: 'name', label: '房间名称' },
        { prop: 'normalRoom', label: '普通房间', type: 'boolean' },
        { prop: 'wiringRoom', label: '配线间', type: 'boolean' }
      ],
      fields: [
        {
          prop: 'floorId',
          label: '所属楼层',
          type: 'select',
          optionsApiPath: '/floors/options',
          optionLabelFields: ['buildingCode', 'name', 'floorNo']
        },
        { prop: 'code', label: '房间编码', placeholder: '留空由系统自动生成' },
        { prop: 'name', label: '房间名称', required: true },
        { prop: 'normalRoom', label: '普通房间', type: 'switch' },
        { prop: 'wiringRoom', label: '配线间', type: 'switch' },
        { prop: 'remark', label: '备注', type: 'textarea' }
      ],
      defaults: { normalRoom: true, wiringRoom: false }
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
        { prop: 'rackSide', label: '左右列' },
        { prop: 'displayOrder', label: '排序' },
        { prop: 'status', label: '状态' }
      ],
      fields: [
        {
          prop: 'roomId',
          label: '所属房间',
          type: 'select',
          optionsApiPath: '/rooms',
          optionLabelFields: ['code', 'name']
        },
        { prop: 'code', label: '机柜编码', required: true },
        { prop: 'name', label: '机柜名称', required: true },
        { prop: 'capacityU', label: '容量 U', type: 'number', required: true, min: 1 },
        { prop: 'rackSide', label: '左右列', type: 'select', options: [
          { label: '左列', value: 'LEFT' },
          { label: '中间', value: 'CENTER' },
          { label: '右列', value: 'RIGHT' }
        ] },
        { prop: 'displayOrder', label: '排序', type: 'number', min: 0 },
        { prop: 'status', label: '状态', type: 'select', options: statusOptions },
        { prop: 'remark', label: '备注', type: 'textarea' }
      ],
      defaults: { capacityU: 42, rackSide: 'CENTER', displayOrder: 0, status: 'ACTIVE' }
    },
  devices: {
      title: '设备管理',
      apiPath: '/devices',
      columns: [
        { prop: 'id', label: 'ID', width: 80 },
        { prop: 'rackId', label: '机柜 ID' },
        { prop: 'deviceId', label: '设备ID' },
        { prop: 'deviceType', label: '类型' },
        { prop: 'modelId', label: '设备型号 ID' },
        { prop: 'ipAddress', label: 'IP' },
        { prop: 'startU', label: '起始 U' },
        { prop: 'uHeight', label: '高度 U' },
        { prop: 'status', label: '状态' }
      ],
      fields: [
        {
          prop: 'rackId',
          label: '所属机柜',
          type: 'select',
          optionsApiPath: '/racks',
          optionLabelFields: ['code', 'name']
        },
        { prop: 'deviceId', label: '设备ID', required: true },
        { prop: 'deviceType', label: '设备类型' },
        { prop: 'vendor', label: '厂商' },
        { prop: 'model', label: '型号' },
        {
          prop: 'modelId',
          label: '设备模板',
          type: 'select',
          optionsApiPath: '/phase2/device-models',
          optionLabelFields: ['model_code', 'device_category']
        },
        { prop: 'serialNo', label: '序列号' },
        { prop: 'ipAddress', label: 'IP 地址' },
        { prop: 'snmpVersion', label: 'SNMP 版本' },
        { prop: 'snmpCommunity', label: 'SNMP 团体字' },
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
        { prop: 'portId', label: '端口ID' },
        { prop: 'portName', label: '端口名称' },
        { prop: 'portType', label: '端口类型' },
        { prop: 'speed', label: '速率' },
        { prop: 'status', label: '状态' }
      ],
      fields: [
        {
          prop: 'deviceId',
          label: '所属设备',
          type: 'select',
          optionsApiPath: '/devices',
          optionLabelFields: ['deviceId', 'ipAddress']
        },
        { prop: 'portId', label: '端口ID', type: 'number', required: true, min: 1 },
        { prop: 'portName', label: '端口名称', required: true },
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
        { prop: 'floorId', label: '楼栋编码 / 楼层', lookupApiPath: '/floors/options', lookupLabelFields: ['buildingCode', 'name', 'floorNo'] },
        { prop: 'roomId', label: '房间 ID' },
        { prop: 'code', label: '信息点ID' },
        { prop: 'hostName', label: '主机名称' },
        { prop: 'xPercent', label: 'X%' },
        { prop: 'yPercent', label: 'Y%' },
        { prop: 'status', label: '状态' }
      ],
      fields: [
        {
          prop: 'floorId',
          label: '所属楼层',
          type: 'select',
          optionsApiPath: '/floors/options',
          optionLabelFields: ['buildingCode', 'name', 'floorNo']
        },
        {
          prop: 'roomId',
          label: '所属房间',
          type: 'select',
          optionsApiPath: '/rooms',
          optionLabelFields: ['code', 'name']
        },
        { prop: 'mapAssetId', label: '地图 ID', type: 'number', min: 1 },
        { prop: 'code', label: '信息点ID', required: true },
        { prop: 'hostName', label: '主机名称' },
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
