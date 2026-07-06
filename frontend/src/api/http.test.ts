import { describe, expect, it } from 'vitest';
import type { InternalAxiosRequestConfig } from 'axios';
import { applyAuthorizationHeader } from './http';

describe('http authorization header', () => {
  it('sets bearer token through AxiosHeaders for mutation requests', () => {
    const config = { headers: {} } as InternalAxiosRequestConfig;

    applyAuthorizationHeader(config, 'token-123');

    expect(config.headers.get('Authorization')).toBe('Bearer token-123');
  });
});
