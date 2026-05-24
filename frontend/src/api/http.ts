import axios from 'axios';
import type { PageResponse } from '../types/resource';

const http = axios.create({
  baseURL: import.meta.env.VITE_API_BASE || '/api',
  timeout: 15000
});

http.interceptors.request.use((config) => {
  const token = localStorage.getItem('smart_patch_token');
  if (token) {
    config.headers.Authorization = `Bearer ${token}`;
  }
  return config;
});

http.interceptors.response.use(
  (response) => response,
  (error) => {
    if (error.response?.status === 401) {
      localStorage.removeItem('smart_patch_token');
      localStorage.removeItem('smart_patch_user');
      if (window.location.pathname !== '/login') {
        window.location.href = '/login';
      }
    }
    return Promise.reject(error);
  }
);

export function listResource<T>(apiPath: string, current = 1, size = 10) {
  return http
    .get<PageResponse<T>>(apiPath, { params: { current, size } })
    .then((response) => response.data);
}

export default http;
