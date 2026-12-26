import type { InjectionKey } from 'vue';

export const categories = {
  ALL: '全部', INFO_POINT: '信息点', ROOM: '房间', DEVICE: '设备', RACK: '机柜', SCAN_RESULT: '扫描记录'
};
export type Category = keyof typeof categories;
export interface Hit {
  type: Exclude<Category,'ALL'>;
  id: number;
  code: string;
  label?: string;
  location?: string;
  floor_id?: number;
  room_id?: number;
  job_id?: number;
  observed_at?: string;
  point_count?: number;
  reason?: string;
}
export interface SearchState {
  keyword: string;
  type: Category;
  page: number;
  scroll: number;
}
export const searchKey: InjectionKey<SearchState> = Symbol('global-search');

export function target(row: Hit) {
  const id = row.id;
  switch (row.type) {
    case 'INFO_POINT': return { path:'/nms/topology', query:{ infoPointId:id } };
    case 'ROOM': return { path:'/building-workbench', query:{ floorId:row.floor_id, roomId:id } };
    case 'RACK': return { path:'/racks', query:{ rackId:id } };
    case 'DEVICE': return { path:'/devices', query:{ deviceId:id } };
    case 'SCAN_RESULT': return { path:'/phase2/snmp-scan', query:{ scanJobId:row.job_id, resultId:id } };
  }
}
