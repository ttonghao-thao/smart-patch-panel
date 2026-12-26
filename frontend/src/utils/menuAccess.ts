import type { InjectionKey } from 'vue';
import type { SelectOption } from '../types/resource';

export const menuOptionsKey: InjectionKey<SelectOption[]> = Symbol('menuOptions');

// Authenticated routes are grouped by the primary navigation entries.
export const assignableMenus = [
  '/screen', '/workbench/dtu-monitor', '/building-workbench', '/cad-imports',
  '/racks', '/devices', '/ports', '/info-points', '/nms/topology', '/service/commands',
  '/phase2/reports', '/system/config', '/system/basic-data', '/system/device-info',
  '/system/firmware-upgrade', '/system/help'
];

interface Account {
  username: string;
  role: string;
  menuPaths?: string;
}

export function menuOwner(path: string) {
  if (path.startsWith('/nms/') || path === '/phase2/snmp-scan') return '/nms/topology';
  if (['/alarms', '/phase2/alerts', '/phase3/work-orders'].includes(path)) return '/service/commands';
  if (path === '/system/manual') return '/system/help';
  if (['/phase2/dtus', '/system/dtus'].includes(path)) return '/workbench/dtu-monitor';
  return ['/system/config', '/system/basic-data', '/cad-imports'].find(root => path.startsWith(root + '/')) || path;
}

export function canView(account: Account | null, path: string) {
  if (!account) return false;
  if (account.role === 'SUPER_ADMIN' && account.username === 'admin') return true;
  if (path === '/users' || !['ADMIN', 'VIEWER'].includes(account.role)) return false;
  if (account.role === 'VIEWER' && /^\/system\/config\/(dtu|control-test|test-commands)(\/|$)/.test(path)) return false;
  const grants = account.menuPaths?.split(',') || [];
  if (path === '/phase2/search') return assignableMenus.every(menu => grants.includes(menu));
  const owner = menuOwner(path);
  return assignableMenus.includes(owner) && grants.includes(owner);
}
