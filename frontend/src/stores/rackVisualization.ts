import { defineStore } from 'pinia';
import { reconcileRack, mergeRackStatuses, type RackEvent, type DtuHeartbeat } from '../utils/rackUpdates';
import http from '../api/http';
import { openAuthenticatedWebSocket } from '../utils/realtime';
import type {
  PortLink,
  PortStatus,
  RackPort,
  RackViewMode,
  RackVisualizationSnapshot
} from '../types/rackVisualization';

export const useRackVisualizationStore = defineStore('rack-visualization', {
  state: () => ({
    heartbeats: {} as Record<number, DtuHeartbeat>,
    snapshot: null as RackVisualizationSnapshot | null,
    selectedDeviceId: undefined as number | undefined,
    selectedPortId: undefined as number | undefined,
    mode: '2d' as RackViewMode,
    showCables: true,
    loading: false,
    socket: undefined as WebSocket | undefined,
    reconnectTimer: undefined as number | undefined,
    loadVersion: 0, stale: false,
    disconnected: false,
    lastRefresh: 0,
    updateTimer: undefined as number | undefined,
    updating: false,
    queued: false,
    structural: false,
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
      this.loading = !this.snapshot;
      try {
        const { data } = await http.get<RackVisualizationSnapshot>(`/racks/${rackId}/visualization`);
        if (version !== this.loadVersion) return;
        this.snapshot = reconcileRack(this.snapshot, data);
        this.stale = false;
        this.lastRefresh = Date.now();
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
          this.disconnected = true;
          this.reconnectTimer = window.setTimeout(() => void this.connect(rackId, true), 2000);
        }
        return;
      }
      if (version !== this.connectionVersion) {
        socket.close();
        return;
      }
      this.socket = socket;
      socket.onopen = () => {
        if (version !== this.connectionVersion) return;
        this.disconnected = false;
        if (reconnect) void this.load(rackId);
      };
      socket.onmessage = (message) => {
        if (version !== this.connectionVersion) return;
        const event = JSON.parse(message.data) as RackEvent;
        this.applyEvent(event);
      };
      socket.onclose = () => {
        if (this.socket !== socket) {
          return;
        }
        this.disconnected = true;
        this.reconnectTimer = window.setTimeout(() => void this.connect(rackId, true), 2000);
      };
    },
    disconnect() {
      this.connectionVersion += 1;
      window.clearTimeout(this.updateTimer);
      this.updateTimer = undefined;
      this.queued = this.structural = this.updating = false;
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
      if (event.type === 'DTU_HEARTBEAT') {
        const heartbeat = event.data as DtuHeartbeat;
        this.heartbeats[heartbeat.dtuId] = heartbeat;
      } else if (event.type === 'PORT_STATUS_CHANGED') {
        mergeRackStatuses(this.snapshot, [event.data as PortStatus]);
      } else if (['RACK_STATUS_SNAPSHOT', 'LINK_CHANGED', 'LINK_VERIFICATION_CHANGED',
        'SWITCH_DIAGNOSTICS_CHANGED', 'RFID_STATUS_CHANGED'].includes(event.type)) {
        this.queueUpdate(event.rackId, ['RACK_STATUS_SNAPSHOT', 'LINK_CHANGED'].includes(event.type));
      }
    },
    queueUpdate(rackId: number, structural = false) {
      this.structural ||= structural;
      this.queued = true;
      if (this.updateTimer || this.updating) return;
      const connection = this.connectionVersion;
      this.updateTimer = window.setTimeout(async () => {
        this.updateTimer = undefined;
        if (connection !== this.connectionVersion || this.snapshot?.rack.id !== rackId) return;
        this.updating = true;
        const full = this.structural || this.stale;
        this.queued = this.structural = false;
        const version = this.loadVersion;
        try {
          if (full) await this.load(rackId);
          else {
            const [statuses, links] = await Promise.all([
              http.get<PortStatus[]>(`/racks/${rackId}/port-statuses`),
              http.get<PortLink[]>(`/racks/${rackId}/planned-links`)
            ]);
            if (version !== this.loadVersion || connection !== this.connectionVersion || this.snapshot?.rack.id !== rackId) return;
            mergeRackStatuses(this.snapshot, statuses.data);
            reconcileRack(this.snapshot.plannedLinks, links.data);
            this.lastRefresh = Date.now();
          }
        } catch {
          if (version === this.loadVersion && connection === this.connectionVersion) this.stale = true;
        } finally {
          if (connection === this.connectionVersion) {
            this.updating = false;
            if (this.queued) this.queueUpdate(rackId);
          }
        }
      }, 180);
    }
  }
});
