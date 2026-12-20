import { defineStore } from 'pinia';
import http from '../api/http';
import { openAuthenticatedWebSocket } from '../utils/realtime';
import type {
  PortStatus,
  RackPort,
  RackViewMode,
  RackVisualizationSnapshot
} from '../types/rackVisualization';

interface RackEvent {
  type: string;
  rackId: number;
  data: unknown;
}

export const useRackVisualizationStore = defineStore('rack-visualization', {
  state: () => ({
    snapshot: null as RackVisualizationSnapshot | null,
    selectedDeviceId: undefined as number | undefined,
    selectedPortId: undefined as number | undefined,
    mode: '2d' as RackViewMode,
    showCables: true,
    loading: false,
    socket: undefined as WebSocket | undefined,
    reconnectTimer: undefined as number | undefined,
    loadVersion: 0, stale: false,
    connectionVersion: 0
  }),
  getters: {
    selectedPort(state): RackPort | undefined {
      return state.snapshot?.deviceDetails
        .flatMap((detail) => detail.ports)
        .find((port) => port.id === state.selectedPortId);
    },
    selectedDevice(state) {
      return state.snapshot?.devices.find((device) => device.id === state.selectedDeviceId);
    }
  },
  actions: {
    async load(rackId: number) {
      const version = ++this.loadVersion;
      if (this.snapshot?.rack.id !== rackId) this.snapshot = null;
      this.loading = true;
      try {
        const { data } = await http.get<RackVisualizationSnapshot>(`/racks/${rackId}/visualization`);
        if (version !== this.loadVersion) return;
        this.snapshot = data;
        this.stale = false;
      } catch {
        if (version === this.loadVersion) this.stale = true;
      } finally {
        if (version === this.loadVersion) this.loading = false;
      }
    },
    selectDevice(deviceId?: number) {
      this.selectedDeviceId = deviceId;
    },
    selectPort(portId?: number) {
      this.selectedPortId = portId;
      if (portId && this.snapshot) {
        const detail = this.snapshot.deviceDetails.find((item) => item.ports.some((port) => port.id === portId));
        this.selectedDeviceId = detail?.device.id;
      }
    },
    async connect(rackId: number, reconnect = false) {
      this.disconnect();
      const version = this.connectionVersion;
      let socket: WebSocket;
      try {
        socket = await openAuthenticatedWebSocket(`/ws/racks?rackId=${rackId}`);
      } catch {
        if (version === this.connectionVersion) {
          this.reconnectTimer = window.setTimeout(() => void this.connect(rackId, true), 2000);
        }
        return;
      }
      if (version !== this.connectionVersion) {
        socket.close();
        return;
      }
      this.socket = socket;
      if (reconnect) socket.onopen = () => {
        if (version === this.connectionVersion) void this.load(rackId);
      };
      socket.onmessage = (message) => {
        const event = JSON.parse(message.data) as RackEvent;
        this.applyEvent(event);
      };
      socket.onclose = () => {
        if (this.socket !== socket) {
          return;
        }
        this.reconnectTimer = window.setTimeout(() => void this.connect(rackId, true), 2000);
      };
    },
    disconnect() {
      this.connectionVersion += 1;
      if (this.reconnectTimer) {
        window.clearTimeout(this.reconnectTimer);
      }
      this.reconnectTimer = undefined;
      const socket = this.socket;
      this.socket = undefined;
      socket?.close();
    },
    applyEvent(event: RackEvent) {
      if (!this.snapshot || event.rackId !== this.snapshot.rack.id) {
        return;
      }
      if (event.type === 'PORT_STATUS_CHANGED') {
        this.mergeStatuses([event.data as PortStatus]);
      } else if (event.type === 'RACK_STATUS_SNAPSHOT') {
        void this.load(event.rackId);
      } else if (event.type === 'LINK_CHANGED' || event.type === 'LINK_VERIFICATION_CHANGED' || event.type === 'SWITCH_DIAGNOSTICS_CHANGED') {
        void this.load(event.rackId);
      }
    },
    mergeStatuses(statuses: PortStatus[]) {
      if (!this.snapshot) {
        return;
      }
      const byId = new Map(statuses.map((status) => [status.portId, status]));
      this.snapshot.portStatuses = this.snapshot.portStatuses
        .filter((status) => !byId.has(status.portId))
        .concat(statuses);
      this.snapshot.deviceDetails.forEach((detail) => {
        detail.ports.forEach((port) => {
          const status = byId.get(port.id);
          if (status) {
            port.link_state = status.state;
            port.planned_peer_id = status.plannedPeerId;
            port.verification_state = status.state;
          }
        });
      });
    }
  }
});
