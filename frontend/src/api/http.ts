import { readUser } from '../stores/userProfile';
import axios, { AxiosHeaders, CanceledError } from 'axios';
import type { InternalAxiosRequestConfig } from 'axios';
import type { PageResponse } from '../types/resource';

type DedupeConfig = InternalAxiosRequestConfig & { dedupeKey?: string };

const pendingMutations = new Set<string>();

const http = axios.create({
  baseURL: import.meta.env.VITE_API_BASE || '/api',
  timeout: 15000
});

http.interceptors.request.use((config) => {
  const token = localStorage.getItem('smart_patch_token');
  if (token) {
    applyAuthorizationHeader(config, token);
  }
  // Socket tickets are one-use. Search is a cancellable read with a private request body.
  const independentRequest = config.method === 'post' && ['/realtime/tickets','/search/global'].includes(config.url || '');
  if (isMutation(config.method) && !independentRequest) {
    if (token && !['/auth/login', '/auth/change-password'].includes(config.url || '')) {
      if (readUser()?.role === 'VIEWER') {
        return Promise.reject(new CanceledError('只读用户不能执行此操作'));
      }
    }
    const key = mutationKey(config);
    if (pendingMutations.has(key)) {
      return Promise.reject(new CanceledError('重复提交已拦截'));
    }
    pendingMutations.add(key);
    (config as DedupeConfig).dedupeKey = key;
  }
  return config;
});

http.interceptors.response.use(
  (response) => {
    releaseMutation(response.config as DedupeConfig);
    return response;
  },
  (error) => {
    releaseMutation(error.config as DedupeConfig | undefined);
    if (error.response?.status === 401) {
      const mutation = isMutation(error.config?.method);
      if (!mutation) {
        localStorage.removeItem('smart_patch_token');
        localStorage.removeItem('smart_patch_user');
      }
      if (!mutation && window.location.pathname !== '/login') {
        window.location.href = '/login';
      }
    }
    if (error.response?.status === 403 && error.config?.url !== '/auth/me') {
      window.dispatchEvent(new Event('access-denied'));
    }
    if (error.response?.status === 428 && window.location.pathname !== '/change-password') {
      window.location.href = '/change-password';
    }
    return Promise.reject(error);
  }
);

function isMutation(method?: string) {
  return ['post', 'put', 'patch', 'delete'].includes((method || '').toLowerCase());
}

function mutationKey(config: InternalAxiosRequestConfig) {
  const method = (config.method || '').toLowerCase();
  const url = `${config.baseURL || ''}${config.url || ''}`;
  const params = stableString(config.params);
  const data = config.data instanceof FormData ? 'form-data' : stableString(config.data);
  return [method, url, params, data].join('|');
}

function releaseMutation(config?: DedupeConfig) {
  if (config?.dedupeKey) {
    pendingMutations.delete(config.dedupeKey);
  }
}

function stableString(value: unknown) {
  if (value === null || value === undefined || value === '') {
    return '';
  }
  if (value instanceof URLSearchParams) {
    return value.toString();
  }
  if (typeof value !== 'object') {
    return String(value);
  }
  try {
    return JSON.stringify(value, Object.keys(value as Record<string, unknown>).sort());
  } catch {
    return String(value);
  }
}

export function listResource<T>(apiPath: string, current = 1, size = 10, keyword?: string) {
  return http
    .get<PageResponse<T>>(apiPath, { params: { current, size, keyword: keyword || undefined } })
    .then((response) => response.data);
}

export function downloadBlob(url: string, filename: string, params?: Record<string, unknown>) {
  return http.get(url, { params, responseType: 'blob' }).then((response) => {
    const objectUrl = URL.createObjectURL(response.data);
    const link = document.createElement('a');
    link.href = objectUrl;
    link.download = filename;
    link.click();
    URL.revokeObjectURL(objectUrl);
  });
}

export function applyAuthorizationHeader(config: InternalAxiosRequestConfig, token: string) {
  const headers = AxiosHeaders.from(config.headers);
  headers.set('Authorization', `Bearer ${token}`);
  config.headers = headers;
}

export default http;
