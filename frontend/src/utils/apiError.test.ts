import { describe, expect, it } from 'vitest';
import { readApiErrorMessage } from './apiError';

describe('API error messages', () => {
  it('uses login guidance only for a real unauthorized response', () => {
    expect(readApiErrorMessage({ response: { status: 401 } })).toContain('登录凭证');
  });

  it('does not misclassify a server failure as an expired login', () => {
    const message = readApiErrorMessage({
      response: { status: 500, data: { error: 'Internal Server Error' } }
    });

    expect(message).toContain('服务器处理失败');
    expect(message).not.toContain('登录');
  });

  it('keeps backend validation and conflict details', () => {
    expect(readApiErrorMessage({
      response: { status: 409, data: { detail: '设备型号已存在' } }
    })).toBe('设备型号已存在');
  });

  it('identifies duplicate submissions consistently', () => {
    expect(readApiErrorMessage({ name: 'CanceledError' })).toContain('重复提交');
  });
});
