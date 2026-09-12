import { describe, expect, it } from 'vitest';
import { authenticatedWebSocketUrl } from './realtime';

describe('authenticatedWebSocketUrl', () => {
  it('preserves resource query parameters and adds the one-time ticket', () => {
    const location = new URL('https://console.example.test/racks/1');

    expect(authenticatedWebSocketUrl('/ws/racks?rackId=42', 'ticket-123', location)).toBe(
      'wss://console.example.test/ws/racks?rackId=42&ticket=ticket-123'
    );
  });

  it('uses ws for an http deployment', () => {
    const location = new URL('http://localhost:8088/');

    expect(authenticatedWebSocketUrl('/ws/alerts', 'ticket-456', location)).toBe(
      'ws://localhost:8088/ws/alerts?ticket=ticket-456'
    );
  });
});
