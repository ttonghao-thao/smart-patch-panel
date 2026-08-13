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

  it('keeps patch-panel models at DTU-group scope and shows MQTT position', () => {
    expect(source).toContain('/devices/dtu-groups/${targetGroup.value.dtu.id}/panel-model');
    expect(source).toContain('统一配线架型号');
    expect(source).toContain('chainPosition');
    expect(source).toContain('modbusAddress');
    expect(source).toContain('后续 MQTT 同步配线架的默认型号');
    expect(source).toContain('请先在所属 DTU 行设置统一配线架型号');
  });
});
