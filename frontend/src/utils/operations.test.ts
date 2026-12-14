import { AxiosError } from 'axios';
import { describe, expect, it } from 'vitest';
import { errorText } from './operations';

describe('switch operation errors', () => {
  it('uses the safe server reason for a failed device operation', () => {
    const error = Object.assign(new AxiosError('Request failed with status code 502'), {
      response: { status: 502, data: { message: 'SNMP 读取 sysName 未收到响应' } }
    });
    expect(errorText(error)).toBe('SNMP 读取 sysName 未收到响应');
  });

  it('describes a proxy failure without displaying its raw response', () => {
    const error = Object.assign(new AxiosError('Request failed with status code 502'), {
      response: { status: 502, data: '<html>Bad Gateway</html>' }
    });
    expect(errorText(error)).toContain('确认操作结果后再重试');
  });

  it('distinguishes a browser request timeout from a device failure', () => {
    expect(errorText(new AxiosError('timeout of 120000ms exceeded', 'ECONNABORTED'))).toContain('等待后台响应超时');
  });
});
