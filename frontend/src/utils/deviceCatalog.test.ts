import { resourceConfigs } from '../pages/resourceConfigs';
import { describe, expect, it } from 'vitest';
import crudPageSource from '../components/CrudPage.vue?raw';
import adminLayoutSource from '../layout/AdminLayout.vue?raw';
import changePasswordSource from '../pages/ChangePasswordPage.vue?raw';
import controlInterfaceTestSource from '../pages/ControlInterfaceTestPage.vue?raw';
import devicePortSource from '../pages/DeviceTemplatePage.vue?raw';
import devicePortImageSource from '../components/DevicePortImage.vue?raw';
import helpDocumentSource from '../pages/HelpDocumentPage.vue?raw';
import operationManualSource from '../../public/docs/system-operation-manual.md?raw';
import loginSource from '../pages/LoginPage.vue?raw';
import systemConfigSource from '../pages/SystemConfigPage.vue?raw';
import baseConfigSource from '../pages/resourceConfigs/base.ts?raw';
import phase2ConfigSource from '../pages/resourceConfigs/phase2.ts?raw';
import routerSource from '../router/index.ts?raw';
import apiErrorSource from './apiError.ts?raw';

import dtuConfigSource from '../pages/DtuConfigPage.vue?raw';

describe('current system management requirements', () => {
  it('configures cable manager samples without offering port recognition or port creation', () => {
    expect(devicePortSource).toContain("CABLE_MANAGER: { layout: 'CABLE_MANAGER', portCount: 0 }");
    expect(devicePortSource).toContain('v-if="canOperate && canConfigurePorts && !isFiber && selectedModel?.panel_medium !== \'FIBER\' && (isSpecialized || isPassivePanel)" :icon="MagicStick"');
    expect(devicePortSource).toContain('v-if="canOperate && canConfigurePorts" :icon="Plus"');
    expect(devicePortSource).toContain('v-if="canConfigurePorts && canOperate" class="port-coordinate-table-card"');
    expect(devicePortSource).toContain('理线架仅占U位');
  });

  it('merges model and port configuration under the single system model entry', () => {
    const primaryMenu = adminLayoutSource.slice(
      adminLayoutSource.indexOf('const menuGroups'),
      adminLayoutSource.indexOf('const moduleNavigations')
    );
    const systemMenu = primaryMenu.slice(primaryMenu.indexOf("title: '系统'"));
    expect(systemMenu).toContain("path: '/system/basic-data', label: '基础资料'");
    expect(systemMenu).toContain("path: '/system/device-info', label: '设备型号管理'");
    expect(systemMenu).not.toContain("label: '设备端口管理'");
    expect(systemMenu).toContain("path: '/system/config', label: '系统配置'");
    expect(systemMenu).not.toContain("path: '/system/control-interface-test'");
    expect(adminLayoutSource).toContain("path: '/system/config/control-test', label: '控制接口测试'");
    expect(systemMenu).toContain("path: '/system/firmware-upgrade', label: '固件升级'");
    expect(systemMenu).toContain("path: '/users', label: '用户管理'");
    expect(systemMenu).not.toContain("path: '/phase2/notification-configs'");
    expect(adminLayoutSource).toContain("path: '/system/config/mail', label: '邮件配置'");
    expect(systemMenu).toContain("path: '/system/help', label: '帮助文档'");
    expect(systemMenu).toContain("activePaths: ['/system/manual']");
    expect(systemMenu).not.toContain("label: 'DTU 管理'");
    expect(systemMenu).not.toContain("label: '通知事件'");
    expect(primaryMenu).not.toContain('device-templates');
    expect(routerSource).toContain("path: 'system/device-info', component: DeviceTemplatePage");
    expect(routerSource).toContain("path: 'system/device-ports', redirect: '/system/device-info'");
    expect(routerSource).toContain("path: 'system/control-interface-test'");
    expect(routerSource).toContain("meta: { title: '控制接口测试', roles: testRoles }");
    expect(routerSource).toContain("path: 'phase2/commands'");
    expect(routerSource).toContain("meta: { title: '测试指令记录', roles: testRoles }");
    expect(adminLayoutSource).toContain("{ path: '/system/config/test-commands', label: '测试指令记录', roles: ['SUPER_ADMIN', 'ADMIN'] }");
    expect(routerSource).toContain('allowedRoles.includes(currentRole)');
    expect(routerSource).toContain("path: 'phase2/device-templates', redirect: '/system/device-info'");
    expect(routerSource).toContain("path: 'phase2/device-models', redirect: '/system/device-info'");
  });

  it('tests all v3 section 4 commands except OTA with real DTU topology and protected dispatch', () => {
    expect(controlInterfaceTestSource).toContain("http.get('/system/control-interface-test/options')");
    expect(controlInterfaceTestSource).toContain('/system/control-interface-test/dtus/${dtuId}/topology');
    expect(controlInterfaceTestSource).toContain("http.post<DispatchResult>('/system/control-interface-test/commands'");
    expect(controlInterfaceTestSource).toContain("['SUPER_ADMIN', 'ADMIN']");
    expect(controlInterfaceTestSource).toContain("form.command === 'SYNC_ALL_MAPPING'");
    expect(controlInterfaceTestSource).toContain("'REBOOT', 'SET_PORT_LED', 'SYNC_PORT_MAPPING', 'SYNC_ALL_MAPPING'");
    expect(controlInterfaceTestSource).toContain('下发成功不代表 DTU 已执行成功');
    expect(controlInterfaceTestSource).toContain('OTA_UPGRADE 请在“固件升级”菜单操作');
    expect(controlInterfaceTestSource).not.toContain("value: 'OTA_UPGRADE'");
  });

  it('defines model management without a device-name property', () => {
    const modelConfigSource = baseConfigSource.slice(
      baseConfigSource.indexOf('systemDevices:'),
      baseConfigSource.indexOf('users:')
    );
    expect(modelConfigSource).toContain("apiPath: '/phase2/device-models'");
    expect(modelConfigSource).toContain("title: '设备型号管理'");
    expect(modelConfigSource).toContain("prop: 'model_code', label: '设备型号'");
    expect(modelConfigSource).not.toContain("prop: 'name', label: '设备名称'");
    expect(modelConfigSource).toContain("{ label: '配线架', value: 'ELECTRONIC_PATCH_PANEL' }");
    expect(modelConfigSource).toContain("prop: 'brand_id', label: '设备品牌'");
    expect(modelConfigSource).toContain("prop: 'u_height', label: '设备高度（U）'");
  });

  it('supports one model workbench with protected port recognition and atomic completion', () => {
    expect(devicePortSource).toContain('<h2>设备型号列表</h2>');
    expect(devicePortSource).toContain("canOperate ? (isFiber ? '光纤端口配置' : '端口识别') : '正面样张'");
    expect(devicePortSource).toContain("http.get('/device-model-management/models')");
    expect(devicePortSource).toContain("http.post('/device-model-management/models', createForm)");
    expect(devicePortSource).toContain('/device-model-management/models/${form.id}/configuration');
    expect(devicePortSource).toContain('expectedVersion: Number(form.version || 0)');
    expect(devicePortSource).toContain('port_count: templatePorts.value.length');
    expect(devicePortSource).toContain('{{ row.port_count || 0 }}');
    expect(devicePortSource).not.toContain('{{ row.actual_port_count || 0 }}/{{ row.port_count || 0 }}');
    expect(devicePortSource).not.toContain('Number(form.port_count || 0) !== templatePorts.value.length');
    expect(devicePortSource).toContain('label="端口数量预设"');
    expect(devicePortSource).toContain('不限制识别数量');
    expect(devicePortSource).toContain('最终数量以“保存并完成型号”时确认的端口列表为准');
    expect(devicePortSource).toContain('保存并完成型号');
    expect(devicePortSource).toContain("['SUPER_ADMIN', 'ADMIN']");
    expect(devicePortSource).toContain('const canConfigurePanel = computed(() => canManageModel.value && editingModel.value);');
    expect(devicePortSource).toContain("http.get('/device-models/supported-types')");
    expect(devicePortSource).toContain('sample.deviceType === form.device_category');
    expect(devicePortSource).toContain('sample.uHeight === Number(form.u_height || 1)');
    expect(devicePortSource).toContain('removed_port_ids:');
    expect(devicePortSource).toContain('templatePorts.value.splice(rowIndex, 1)');
    expect(devicePortSource).toContain('label="设备高度"');
    expect(devicePortSource).toContain('v-for="height in sampleFormat.uHeights"');
    expect(devicePortSource).not.toContain('设备名称');
    expect(devicePortSource).toContain('上传样张');
    expect(devicePortSource).toContain('params: { save: false }');
    expect(devicePortSource).toContain("imageUrl.startsWith('/uploads/device-panels/')");
    expect(devicePortSource).toContain('http.post(`/device-models/${form.id}/ports/detect`, { imageUrl }');
    expect(devicePortSource).toContain('const imageData = await blobToDataUrl(blob)');
    expect(devicePortSource).toContain('{ imageUrl, imageData }');
    expect(devicePortSource).not.toContain("formData.append('file', new File([blob]");
    expect(devicePortSource).toContain('timeout: 120000');
    expect(devicePortSource).toContain('@port-draw="finishPortDraw"');
    expect(devicePortSource).toContain('@click.stop="removeTemplatePort(row, $index)"');
    expect(devicePortSource).toContain('@click="savePorts"');
    expect(devicePortSource).toContain('@click="addTemplatePort"');
    expect(devicePortSource).toContain('v-model="row.port_type"');
    expect(devicePortImageSource).toContain("portDblclick:");
    expect(devicePortSource).toContain('@port-dblclick=');
    expect(devicePortSource).toContain('@dblclick.stop="beginPortNameEdit(row)"');
    expect(devicePortSource).toContain('v-model="editingPortName"');
    expect(devicePortSource).toContain('port_name: port.port_name');
    expect(devicePortSource).toContain('v-if="canOperate"');
  });

  it('shows the complete MQTT protocol document from the system help menu', () => {
    expect(routerSource).toContain("path: 'system/help'");
    expect(routerSource).toContain("title: '接口规范', documentKind: '接口规范', documentSource: '/docs/mqtt-protocol.md'");
    expect(routerSource).toContain("path: 'system/manual'");
    expect(routerSource).toContain("title: '系统操作手册', documentKind: '系统操作手册', documentSource: '/docs/system-operation-manual.md'");
    expect(routerSource).toContain("path: 'phase2/help-documents', redirect: '/system/help'");
    expect(helpDocumentSource).toContain("route.meta.documentSource || '/docs/mqtt-protocol.md'");
    expect(helpDocumentSource).not.toContain('MODBUS-RTU、MQTT Topic、Payload、字段和错误码定义');
    expect(operationManualSource).toContain('# 智能配线架系统操作手册');
    expect(operationManualSource).toContain('## 2. 首次部署与基础初始化');
    expect(operationManualSource).toContain('### 2.1 系统通信配置');
    expect(operationManualSource).toContain('### 2.2 品牌与设备型号');
    expect(operationManualSource).toContain('### 2.3 空间与机柜资料');
    expect(operationManualSource.indexOf('### 2.2 品牌与设备型号')).toBeLessThan(
      operationManualSource.indexOf('### 2.3 空间与机柜资料')
    );
    expect(operationManualSource).toContain('执行角色：`SUPER_ADMIN`、`ADMIN`');
    expect(operationManualSource).toContain('完成标准：运行配置已启用、联通测试正常');
    expect(operationManualSource).toContain('## 7. SPP运维');
    expect(operationManualSource).toContain('## 12. 结果确认边界');
  });

  it('keeps the MQTT client ID readonly and bound to the environment value', () => {
    expect(systemConfigSource).not.toContain('smart-patch-panel 作为 MQTT 客户端');
    expect(phase2ConfigSource).toContain("apiPath: '/system/mqtt-configs'");
    expect(phase2ConfigSource).toContain("defaultsApiPath: '/system/mqtt-configs/defaults'");
    expect(phase2ConfigSource).toContain("prop: 'client_id', label: '客户端 ID', required: true, readonly: true");
    expect(crudPageSource).toContain('props.config.defaultsApiPath');
    expect(systemConfigSource).not.toContain('APP_MQTT_* 环境变量在后端启动时同步');
    expect(systemConfigSource).not.toContain('MQTT Gateway 始终加载，同时只能启用一条运行配置');
    expect(phase2ConfigSource).toContain('同时只能启用一条运行配置，启用新配置会自动停用原配置');
  });

  it('shows editable MQTT credentials, connectivity status and test action without tenant type', () => {
    expect(phase2ConfigSource).toContain("{ prop: 'username', label: '用户'");
    expect(phase2ConfigSource).not.toContain("{ prop: 'password_configured', label: '密码'");
    expect(phase2ConfigSource).toContain("{ prop: 'password', label: '密码', type: 'password'");
    expect(phase2ConfigSource).toContain("editMaskFrom: 'password_configured'");
    expect(crudPageSource).toContain("const editPasswordMask = '********'");
    expect(crudPageSource).toContain("payload[prop] = ''");
    expect(crudPageSource).toContain('@focus="beginPasswordEdit(field)"');
    expect(phase2ConfigSource).toContain("{ prop: 'mqtt_status', label: '连接 / 探测'");
    expect(phase2ConfigSource).toContain("{ prop: 'last_test_message', label: '连接说明'");
    expect(systemConfigSource).toContain("row.enabled ? '恢复连接与订阅' : '仅探测连通性'");
    expect(phase2ConfigSource).not.toContain("label: '租户类型'");
    expect(phase2ConfigSource).toContain("prop: 'customer_id', label: '租户ID', placeholder: '选填；留空表示不绑定租户");
    expect(phase2ConfigSource).not.toContain("prop: 'customer_id', label: '租户ID', required: true");
    expect(systemConfigSource).toContain("`/system/mqtt-configs/${id}/test`");
    expect(systemConfigSource).toContain('@click="testConnection(row, reload)"');
    expect(systemConfigSource).not.toContain('<strong>MQTT 客户端配置</strong>');
    expect(dtuConfigSource).toContain('确认 DTU 参数下发');
    // Protocol v3 has no APPLY_DTU_CONFIG: DTUs are configured through the tenant broadcast only.
    expect(dtuConfigSource).not.toContain('value="SELECTED">指定 DTU');
    expect(dtuConfigSource).toContain('全部 DTU（按租户广播）');
    expect(dtuConfigSource).not.toContain('v-model="selected" multiple');
    expect(systemConfigSource).not.toContain('<span>控制</span>');
    expect(systemConfigSource).not.toContain('7.15 DTU 批量配置广播（下行/上行）');
    expect(dtuConfigSource).toContain('v-model="customer"');
    expect(dtuConfigSource).toContain("'/mqtt/broadcast/config/options'");
    expect(dtuConfigSource).toContain("'Idempotency-Key'");
    expect(phase2ConfigSource).toContain('operationItemsEqual: true');
    expect(crudPageSource).toContain('<slot name="row-actions"');
    expect(crudPageSource).toContain('crud-operation-actions--equal');
  });

  it('limits user writes to super admin and enforces first-login password change', () => {
    expect(baseConfigSource).toContain("writeRoles: ['SUPER_ADMIN']");
    expect(baseConfigSource).toContain('超级管理员 admin 设置和维护普通管理员');
    expect(loginSource).toContain('<p>智能布线管理系统</p>');
    expect(loginSource).not.toContain('综合布线资源管理后台');
    expect(loginSource).not.toContain('初始密码由部署环境配置，首次登录后需要修改');
    expect(loginSource).toContain("auth.user?.passwordChangeRequired ? '/change-password' : '/screen'");
    expect(routerSource).toContain("auth.user?.passwordChangeRequired");
    expect(changePasswordSource).toContain("http.post('/auth/change-password'");
  });

  it('hides mutation buttons without role permission and reports rejected operations', () => {
    expect(crudPageSource).toContain('const canWrite = computed');
    expect(crudPageSource).toContain('v-if="canWrite"');
    expect(crudPageSource).toContain('readApiErrorMessage(error');
    expect(apiErrorSource).toContain("return resolved.forbidden || '当前账号没有执行此操作的权限'");
  });

  it('reserves fixed space for short fields and shares extra width between text columns', () => {
    expect(crudPageSource).toContain(':fit="true"');
    expect(crudPageSource).toContain(':width="column.width"');
    expect(crudPageSource).toContain(':min-width="column.minWidth"');
    for (const key of ['systemDeviceBrands', 'deviceTypes', 'portTypes', 'infoPointTypes', 'roomTypes',
      'users', 'mqttConfigs', 'commands', 'commandLogs', 'notificationConfigs', 'notificationEvents', 'workOrders', 'workOrderLogs']) {
      const { columns } = resourceConfigs[key];
      expect(columns.some(column => column.minWidth), key).toBe(true);
      for (const column of columns) {
        expect([column.width, column.minWidth].filter(Boolean), key + '.' + column.prop).toHaveLength(1);
      }
    }
  });
});
