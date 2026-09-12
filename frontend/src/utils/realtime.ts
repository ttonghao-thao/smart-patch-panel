import http from '../api/http';

interface RealtimeTicket {
  ticket: string;
  expiresInSeconds: number;
}

interface RealtimeLocation {
  href: string;
  protocol: string;
}

export function authenticatedWebSocketUrl(path: string, ticket: string, location: RealtimeLocation = window.location) {
  const url = new URL(path, location.href);
  url.protocol = location.protocol === 'https:' ? 'wss:' : 'ws:';
  url.searchParams.set('ticket', ticket);
  return url.toString();
}

export async function openAuthenticatedWebSocket(path: string) {
  const { data } = await http.post<RealtimeTicket>('/realtime/tickets');
  return new WebSocket(authenticatedWebSocketUrl(path, data.ticket));
}
