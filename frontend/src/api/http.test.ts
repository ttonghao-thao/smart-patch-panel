import { describe, expect, it, vi } from 'vitest';
import type { InternalAxiosRequestConfig } from 'axios';
import http, { applyAuthorizationHeader } from './http';

describe('http authorization header', () => {
  it('sets bearer token through AxiosHeaders for mutation requests', () => {
    const config = { headers: {} } as InternalAxiosRequestConfig;

    applyAuthorizationHeader(config, 'token-123');

    expect(config.headers.get('Authorization')).toBe('Bearer token-123');
  });
});

it('allows independent single-use tickets while blocking duplicate rack writes', async () => {
  vi.stubGlobal('localStorage', { getItem: () => 'test' });
  const adapter = vi.fn(async (config: InternalAxiosRequestConfig) => ({
    config, data: {}, status: 200, statusText: 'OK', headers: {}
  }));
  const send = (url: string) => http.post(url, null, { adapter });
  try {
    await Promise.all(Array.from({ length: 9 }, () => send('/realtime/tickets')));
    expect(adapter).toHaveBeenCalledTimes(9);
    const write = () => send('/racks/43/planned-links');
    const results = await Promise.allSettled([write(), write()]);
    expect(results.map(r => r.status)).toEqual(['fulfilled', 'rejected']);
    expect(results[1]).toMatchObject({ reason: { code: 'ERR_CANCELED' } });
    await write();
    expect(adapter).toHaveBeenCalledTimes(11);
  } finally {
    vi.unstubAllGlobals();
  }
});
