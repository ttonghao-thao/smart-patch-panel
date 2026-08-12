export interface SseFrame {
  event: string;
  data: string;
  id?: string;
}

export interface PortOverviewRealtimeEvent {
  type: string;
  deviceIds: number[];
  portIds: number[];
  plannedLinkId?: number | null;
  sourceTimestamp?: number | null;
  occurredAt: string;
}

export function portOverviewEventUrl(apiBase = import.meta.env.VITE_API_BASE || '/api') {
  return `${String(apiBase).replace(/\/$/, '')}/port-overview/events`;
}

export function extractSseFrames(source: string): { frames: SseFrame[]; remainder: string } {
  const normalized = source.replace(/\r\n/g, '\n');
  const blocks = normalized.split('\n\n');
  const remainder = blocks.pop() || '';
  const frames = blocks.map(parseSseFrame).filter((frame): frame is SseFrame => Boolean(frame));
  return { frames, remainder };
}

function parseSseFrame(block: string): SseFrame | undefined {
  let event = 'message';
  let id: string | undefined;
  const data: string[] = [];
  for (const line of block.split('\n')) {
    if (!line || line.startsWith(':')) continue;
    const separator = line.indexOf(':');
    const field = separator < 0 ? line : line.slice(0, separator);
    const value = separator < 0 ? '' : line.slice(separator + 1).replace(/^ /, '');
    if (field === 'event') event = value || 'message';
    else if (field === 'id') id = value;
    else if (field === 'data') data.push(value);
  }
  return data.length ? { event, data: data.join('\n'), id } : undefined;
}
