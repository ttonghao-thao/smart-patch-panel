import { describe, expect, it } from 'vitest';
import { center, distance, newCable, pathD, touches } from './campus';
import { canView } from './menuAccess';

describe('园区总图', () => {
  it('按端点筛选，12 芯初始状态独立且未知', () => {
    const cable = newCable();
    cable.query.a = 1;
    cable.query.z = 3;
    cable.segments = [1, 2, 3];
    expect(touches(cable, 2)).toBe(false);
    expect(touches(cable, 3)).toBe(true);
    expect(cable.cores).toHaveLength(12);
    cable.cores[0].status = 'USED';
    expect(cable.cores[1].status).toBe('UNKNOWN');
  });

  it('整根路径连续绘制并保持拐点', () => {
    expect(pathD([[0, 0], [3, 0], [3, 4]])).toBe('M0,0 3,0 3,4');
    expect(distance([[0, 0], [3, 0], [3, 4]])).toBe(7);
    expect(center([[-1, 2], [3, 4]])).toEqual([1, 3]);
  });

  it('继承 CAD 菜单授权', () => {
    const user = { username: 'viewer', role: 'VIEWER', menuPaths: '/cad-imports' };
    expect(canView(user, '/cad-imports/campus')).toBe(true);
    expect(canView({ ...user, menuPaths: '/building-workbench' }, '/cad-imports/campus')).toBe(false);
  });
});
