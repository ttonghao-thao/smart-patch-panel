import type { CrudConfig } from '../../types/resource';

export type ResourceConfigMap = Record<string, CrudConfig>;

export const statusOptions = [
  { label: '启用', value: 'ACTIVE' },
  { label: '空闲', value: 'FREE' },
  { label: '占用', value: 'USED' },
  { label: '停用', value: 'DISABLED' }
];
