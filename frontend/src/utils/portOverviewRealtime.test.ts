import { describe, expect, it } from 'vitest';
import { extractSseFrames, portOverviewEventUrl } from './portOverviewRealtime';

describe('port overview realtime stream', () => {
  it('parses complete frames and keeps an incomplete remainder', () => {
    const result = extractSseFrames(
      'id: 9\r\nevent: port-overview\r\ndata: {"type":"PORT_EVENT"}\r\n\r\nevent: heartbeat\ndata:'
    );

    expect(result.frames).toEqual([
      { id: '9', event: 'port-overview', data: '{"type":"PORT_EVENT"}' }
    ]);
    expect(result.remainder).toBe('event: heartbeat\ndata:');
  });

  it('builds the stream URL from relative or absolute API bases', () => {
    expect(portOverviewEventUrl('/api/')).toBe('/api/port-overview/events');
    expect(portOverviewEventUrl('https://example.test/api')).toBe('https://example.test/api/port-overview/events');
  });
});
