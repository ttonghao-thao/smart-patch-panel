import { describe, expect, it } from 'vitest';
import controlPageSource from '../pages/ControlInterfaceTestPage.vue?raw';
import { commandStatusBadge } from './controlInterface';

describe('control interface status badge', () => {
  it('maps running/pending to info state', () => {
    expect(commandStatusBadge('running')).toEqual({ type: 'info', label: '执行中' });
    expect(commandStatusBadge('pending')).toEqual({ type: 'info', label: '待发布' });
  });

  it('maps success and failed to terminal states', () => {
    expect(commandStatusBadge('success')).toEqual({ type: 'success', label: '执行成功' });
    expect(commandStatusBadge('failed')).toEqual({ type: 'danger', label: '执行失败' });
  });

  it('maps timeout to warning state', () => {
    expect(commandStatusBadge('timeout')).toEqual({ type: 'warning', label: '等待响应超时' });
  });

  it('is case-insensitive and falls back for unknown status', () => {
    expect(commandStatusBadge('SUCCESS')).toEqual({ type: 'success', label: '执行成功' });
    expect(commandStatusBadge('FAILED')).toEqual({ type: 'danger', label: '执行失败' });
    expect(commandStatusBadge('weird')).toEqual({ type: 'info', label: 'weird' });
    expect(commandStatusBadge(null)).toEqual({ type: 'info', label: '未知' });
  });
});

describe('control interface page status wiring', () => {
  it('polls command status after dispatch with 2s interval and 60s timeout', () => {
    expect(controlPageSource).toContain('POLL_INTERVAL = 2000');
    expect(controlPageSource).toContain('POLL_TIMEOUT = 60000');
    expect(controlPageSource).toContain('startPolling();');
    expect(controlPageSource).toContain('onUnmounted(resetCommandResult)');
    expect(controlPageSource).toContain('/system/control-interface-test/commands/${commandId}');
  });

  it('stops polling on terminal status or timeout', () => {
    expect(controlPageSource).toContain('if (data.terminal)');
    expect(controlPageSource).toContain('pollTimedOut.value = true');
  });

  it('renders every returned topic and JSON payload with the result summary and timeline', () => {
    expect(controlPageSource).toContain('DTU 执行结果');
    expect(controlPageSource).toContain('commandStatus.errorCode');
    expect(controlPageSource).toContain('(response, index) in commandStatus.responses');
    expect(controlPageSource).toContain('<summary>{{ response.topic }}</summary>');
    expect(controlPageSource).toContain('<pre>{{ response.payloadText }}</pre>');
    expect(controlPageSource).toContain('响应时间线');
  });
});
