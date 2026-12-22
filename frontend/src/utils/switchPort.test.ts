import { describe, expect, it } from 'vitest';
import { linkView, overviewLink, wiringLabel } from './switchPort';

describe('交换机端口显示', () => {
  it('链路未建立不自动判为故障，禁用和矛盾状态分别说明', () => {
    expect(linkView('UP', 'DOWN')).toMatchObject({ link: '链路未建立', management: '已启用', tone: 'info' });
    expect(linkView('DOWN', 'DOWN').management).toBe('已禁用');
    expect(linkView('DOWN', 'UP').tone).toBe('warning');
  });
  it('保留特殊运行状态和未知情况', () => {
    expect(linkView('UP', 'lowerLayerDown').link).toBe('下层链路中断');
    expect(linkView('UP', 'NOT_PRESENT').link).toBe('组件缺失');
    expect(linkView('TESTING', 'DORMANT').link).toBe('等待激活');
    expect(linkView().link).toBe('链路未知');
  });
  it('过期观测不显示为当前连通', () => {
    expect(overviewLink({ adminStatus: 'UP', operStatus: 'UP', telemetryKnown: false }).link).toBe('当前链路未知');
  });
  it('只将已规划配线架的核验成功标为 RFID 匹配', () => {
    const port = { state: 'CORRECT', plannedPeerDeviceType: 'ELECTRONIC_PATCH_PANEL', plannedPeerPortId: 6 };
    expect(wiringLabel(port)).toBe('RFID 匹配');
    expect(wiringLabel({ state: 'DIRECT' })).toBe('直连信息点');
    expect(wiringLabel({ state: 'UNKNOWN' })).toBe('未知');
  });
});
