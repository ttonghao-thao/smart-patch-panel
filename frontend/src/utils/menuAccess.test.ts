import { describe, expect, it } from 'vitest';
import { assignableMenus, canView } from './menuAccess';
import layout from '../layout/AdminLayout.vue?raw';

describe('account menus', () => {
  it('offers every business menu once and never offers user management', () => {
    const primary = layout.slice(layout.indexOf('const menuGroups'), layout.indexOf('const basicDataNavigation'));
    const paths = Array.from(primary.matchAll(/path: '([^']+)'/g), match => match[1]);
    expect(assignableMenus).toEqual(paths.filter(path => path !== '/users'));
    expect(canView({ username: 'admin', role: 'SUPER_ADMIN' }, '/users')).toBe(true);
    expect(canView({ username: 'other', role: 'SUPER_ADMIN' }, '/users')).toBe(false);
  });

  it('requires explicit grants including for nested routes and global search', () => {
    const user = { username: 'qa', role: 'VIEWER', menuPaths: '/service/commands,/system/help' };
    expect(canView(user, '/phase3/work-orders')).toBe(true);
    expect(canView(user, '/system/manual')).toBe(true);
    expect(canView(user, '/system/config/mail')).toBe(false);
    expect(canView(user, '/phase2/search')).toBe(false);
    expect(canView({ ...user, menuPaths: assignableMenus.join(',') }, '/phase2/search')).toBe(true);
    expect(canView({ ...user, menuPaths: '/users' }, '/users')).toBe(false);
  });
});
