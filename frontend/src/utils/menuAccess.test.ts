import { describe, expect, it } from 'vitest';
import { assignableMenus, canView, menuOwner } from './menuAccess';
import layout from '../layout/AdminLayout.vue?raw';

describe('account menus', () => {
  it('offers every business menu once and never offers user management', () => {
    const primary = layout.slice(layout.indexOf('const menuGroups'), layout.indexOf('const basicDataNavigation'));
    const paths = Array.from(primary.matchAll(/path: '([^']+)'/g), match => match[1]);
    expect(paths.slice(2, 5)).toEqual(["/building-workbench", "/cad-imports/campus", "/cad-imports"]);
    expect(assignableMenus).toEqual([...new Set(paths.filter(path => path !== '/users').map(menuOwner))]);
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

it('isolates the primary menus and their child pages for every individual grant', () => {
  const children: Record<string, string[]> = {
    '/workbench/dtu-monitor': ['/phase2/dtus', '/system/dtus'],
    '/cad-imports': ['/cad-imports/help'],
    '/nms/topology': ['/nms/switch-ops', '/nms/mac-monitor', '/nms/link-health', '/nms/traps', '/nms/vct', '/phase2/snmp-scan'],
    '/service/commands': ['/phase2/alerts', '/phase3/work-orders', '/alarms'],
    '/system/config': ['mqtt', 'mail', 'notifications'].map(name => '/system/config/' + name),
    '/system/basic-data': ['device-brands', 'device-types', 'info-point-types', 'room-types', 'port-types'].map(name => '/system/basic-data/' + name),
    '/system/help': ['/system/manual']
  };
  for (const role of ['ADMIN', 'VIEWER']) {
    for (const menuPaths of assignableMenus) {
      const user = { username: 'qa', role, menuPaths };
      for (const menu of assignableMenus) {
        for (const page of [menu, ...children[menu] || []]) {
          expect(canView(user, page), role + ' ' + menuPaths + ' -> ' + page).toBe(menu === menuPaths);
        }
      }
      for (const tool of ['dtu', 'dtu/history/1', 'control-test', 'test-commands']) {
        expect(canView(user, '/system/config/' + tool)).toBe(menuPaths === '/system/config' && role === 'ADMIN');
      }
      expect(canView(user, '/users')).toBe(false);
      expect(canView(user, '/phase2/search')).toBe(false);
    }
  }
});
