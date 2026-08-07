import type { TagProps } from 'element-plus';

export interface CommandStatusBadge {
  type: TagProps['type'];
  label: string;
}

const STATUS_BADGES: Record<string, CommandStatusBadge> = {
  pending: { type: 'info', label: '待发布' },
  running: { type: 'info', label: '执行中' },
  success: { type: 'success', label: '执行成功' },
  failed: { type: 'danger', label: '执行失败' },
  timeout: { type: 'warning', label: '等待响应超时' }
};

export function commandStatusBadge(status: string | null | undefined): CommandStatusBadge {
  const key = (status || '').toLowerCase();
  return STATUS_BADGES[key] || { type: 'info', label: status || '未知' };
}
