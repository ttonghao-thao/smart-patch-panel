export interface ApiErrorMessageOptions {
  fallback?: string;
  forbidden?: string;
  unauthorized?: string;
  passwordChangeRequired?: string;
  serverError?: string;
}

export function readApiErrorMessage(
  error: unknown,
  options: ApiErrorMessageOptions | string = {}
) {
  const resolved = typeof options === 'string' ? { fallback: options } : options;
  if ((error as { name?: string }).name === 'CanceledError') {
    return '重复提交已拦截，请等待当前操作完成';
  }

  const response = (error as { response?: { status?: number; data?: unknown } }).response;
  if (response?.status === 401) {
    return resolved.unauthorized || '登录凭证无效或已过期，请重新登录后再提交';
  }
  if (response?.status === 403) {
    return resolved.forbidden || '当前账号没有执行此操作的权限';
  }
  if (response?.status === 428) {
    return resolved.passwordChangeRequired || '当前账号需要先修改初始密码';
  }
  if (response?.status && response.status >= 500) {
    return resolved.serverError || '服务器处理失败，本次操作未完成，请稍后重试或联系管理员';
  }

  const detail = responseDetail(response?.data);
  if (detail) {
    return detail;
  }
  if (!response && error instanceof Error && /network|timeout/i.test(error.message)) {
    return '网络连接失败，请检查服务状态后重试';
  }
  return resolved.fallback || '操作失败，请检查输入内容';
}

function responseDetail(data: unknown) {
  if (typeof data === 'string' && data.trim()) {
    return data;
  }
  if (!data || typeof data !== 'object') {
    return '';
  }
  const record = data as Record<string, unknown>;
  const detail = record.detail || record.message || record.error;
  return typeof detail === 'string' && detail.trim() ? detail : '';
}
