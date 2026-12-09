import { onScopeDispose, ref, shallowRef } from 'vue';
import { useAuthStore } from '../stores/auth';
import { computed } from 'vue';
import type { LocationQueryValue } from 'vue-router';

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
  const value = error as { response?: { data?: { message?: string; detail?: string } }; message?: string };
  return value?.response?.data?.message || value?.response?.data?.detail || value?.message || '请求失败';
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
