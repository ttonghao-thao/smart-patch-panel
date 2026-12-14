import { onScopeDispose, ref, shallowRef } from 'vue';
import { useAuthStore } from '../stores/auth';
import { computed } from 'vue';
import type { LocationQueryValue } from 'vue-router';
import { isAxiosError } from 'axios';

export type OpsRow = Record<string, any>;
export interface OpsColumn {
  key: string;
  label: string;
  width?: number;
  wide?: boolean;
  display?: 'status' | 'time';
}

export const activeTask = (status?: string) => status === 'PENDING' || status === 'RUNNING';

export function queryId(value: LocationQueryValue | LocationQueryValue[] | undefined) {
  const id = Number(value);
  return typeof value === 'string' && /^[1-9]\d*$/.test(value) && Number.isSafeInteger(id) ? id : undefined;
}

export function displayValue(value: unknown) {
  return value === null || value === undefined || value === '' ? '—' : String(value);
}

export function displayTime(value: unknown) {
  if (!value) return '—';
  const text = String(value);
  const date = new Date(text);
  if (Number.isNaN(date.getTime())) return text;
  // PostgreSQL timestamp without time zone is sent in the configured service wall time.
  if (!/(?:Z|[+-]\d\d:?\d\d)$/i.test(text)) return text.replace('T', ' ').slice(0, 19);
  return new Intl.DateTimeFormat('sv-SE', {
    timeZone: 'Asia/Shanghai', dateStyle: 'short', timeStyle: 'medium'
  }).format(date);
}

export function errorText(error: unknown) {
  if (!isAxiosError(error)) return error instanceof Error && error.message ? error.message : '运维请求失败，请重试';

  const body: unknown = error.response?.data;
  if (body && typeof body === 'object') {
    const { message, detail } = body as Record<string, unknown>;
    if (typeof message === 'string' && message.trim()) return message;
    if (typeof detail === 'string' && detail.trim()) return detail;
  }
  if (error.code === 'ECONNABORTED' || error.code === 'ETIMEDOUT') return '等待后台响应超时，请刷新状态，确认操作结果后再重试';
  if (error.code === 'ERR_CANCELED') return '运维请求已取消，请刷新状态后再试';
  switch (error.response?.status) {
    case undefined: return '无法连接运维服务，请检查网络和后台服务状态';
    case 400: return '运维请求参数无效，请核对选择和输入后再试';
    case 401: return '登录已失效，请重新登录后再试';
    case 403: return '当前账号无权执行此运维操作';
    case 404: return '运维目标或接口不存在，请刷新页面后核对目标';
    case 409: return '操作条件已变更或已有任务执行，请刷新状态后再试';
    case 502:
    case 503:
    case 504: return '后台服务未返回运维结果，请检查服务状态，确认操作结果后再重试';
    default: return '后台未提供运维失败详情，请管理员检查服务日志';
  }
}

export function readJson(value: unknown): OpsRow {
  try {
    const result = typeof value === 'string' ? JSON.parse(value) : value;
    return result && typeof result === 'object' && !Array.isArray(result) ? result : {};
  } catch {
    return {};
  }
}

export function useOpsPermissions() {
  const auth = useAuthStore();
  const role = computed(() => String(auth.user?.role || '').toUpperCase());
  return {
    canOperate: computed(() => ['SUPER_ADMIN', 'ADMIN', 'OPERATOR'].includes(role.value)),
    canConfigure: computed(() => ['SUPER_ADMIN', 'ADMIN'].includes(role.value))
  };
}

export function useOpsRequest<T = OpsRow>() {
  const data = shallowRef<T>();
  const error = ref('');
  const loading = ref(false);
  let controller: AbortController | undefined;
  let version = 0;

  function cancel(clear = false) {
    version++;
    controller?.abort();
    loading.value = false;
    if (clear) {
      data.value = undefined;
      error.value = '';
    }
  }
  onScopeDispose(() => cancel());

  async function run(load: (signal: AbortSignal) => Promise<T>, clear = false, quiet = false) {
    cancel(clear);
    const request = ++version;
    controller = new AbortController();
    loading.value = !quiet;
    if (!quiet) error.value = '';
    try {
      const result = await load(controller.signal);
      if (version !== request) return;
      data.value = result;
      error.value = '';
      return result;
    } catch (cause) {
      if (version === request) error.value = errorText(cause);
    } finally {
      if (version === request) loading.value = false;
    }
  }

  return { data, error, loading, cancel, run };
}

export function useOpsPolling() {
  let timer: number | undefined;
  let generation = 0;
  function stop() {
    generation++;
    window.clearTimeout(timer);
  }
  function start(query: () => Promise<'continue' | 'failed' | 'stop'>, interval = 2000) {
    stop();
    const sequence = generation;
    let delay = interval;
    const tick = async () => {
      const result = await query().catch(() => 'failed');
      if (generation !== sequence || result === 'stop') return;
      delay = result === 'failed' ? Math.min(delay * 2, 30_000) : interval;
      timer = window.setTimeout(tick, delay);
    };
    timer = window.setTimeout(tick, delay);
  }
  onScopeDispose(stop);
  return { start, stop };
}
