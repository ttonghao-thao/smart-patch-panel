import { describe, expect, it } from 'vitest';
import source from '../pages/DeviceManagePage.vue?raw';

describe('device management relationship views', () => {
  it('loads the server-side relationship overview instead of flattening client resources', () => {
    expect(source).toContain("http.get('/devices/management-overview'");
    expect(source).toContain('dtuGroups.value = overview.data.dtuGroups || []');
    expect(source).toContain("viewMode = ref<'RELATION' | 'RACK'>('RELATION')");
    expect(source).toContain('设备关系');
    expect(source).toContain('机柜位置');
    expect(source).toContain("snmpCommunity: asset.snmpCommunity || ''");
  });

  it('warns about missing per-switch credentials without blocking asset entry', () => {
    expect(source).toContain('v-if="missingSnmpFields.length"');
    expect(source).toContain('if (!form.value.snmpCommunity.trim())');
    expect(source).toContain('补齐前该交换机无法进行 SNMP 主动采集');
    expect(source).toContain('snmpCommunity: form.value.snmpCommunity.trim() || null');
  });

  it('keeps patch-panel models at DTU-group scope and shows MQTT position', () => {
    expect(source).toContain('/devices/dtu-groups/${targetGroup.value.dtu.id}/panel-model');
    expect(source).toContain('统一配线架型号');
    expect(source).toContain('chainPosition');
    expect(source).toContain('modbusAddress');
    expect(source).toContain('后续 MQTT 同步配线架的默认型号');
    expect(source).toContain('请先在所属 DTU 行设置统一配线架型号');
  });

  it('keeps management table cells and operation actions on one line', () => {
    expect(source).toContain('class="asset-link" @click="detailAssetId = row.id">{{ row.deviceId }}');
    expect(source).toContain('class="asset-tenant"> · {{ row.customerId');
    expect(source).toContain('label="配线架"');
    expect(source).toContain('label="配置"');
    expect(source).not.toContain('label="RS485 / 配线架"');
    expect(source).not.toContain('型号已统一');
    expect(source).not.toContain('row.locationLabel }}<small');
    expect(source).toContain('table-layout="fixed"');
    expect(source).toContain('show-overflow-tooltip');
    expect(source.match(/label="操作" align="center" :?width="(?:canOpenRack \? \d+ : )?\d+" fixed="right"/g)).toHaveLength(3);
    expect(source).toMatch(/\.operation-cell\s*\{[^}]*white-space: nowrap/);
    expect(source).toMatch(/\.operation-cell \.el-button\s*\{\s*flex: 0 0 auto/);
  });
});
