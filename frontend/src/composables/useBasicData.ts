import { ElMessage } from 'element-plus';
import { onMounted, ref } from 'vue';
import http from '../api/http';

type Catalog = 'device-types' | 'port-types' | 'info-point-types' | 'room-types';

interface CatalogEntry {
  id: number;
  code: string;
  name: string;
  builtin: boolean;
  enabled: boolean;
  color?: string;
  base_category?: 'NORMAL' | 'WIRING';
  supports_rack?: boolean;
  supports_ports?: boolean;
  supports_ip?: boolean;
}

const titles: Record<Catalog, string> = {
  'device-types': '设备类型',
  'port-types': '端口类型',
  'info-point-types': '信息点类型',
  'room-types': '房间类型'
};

export function useBasicData(catalog: Catalog) {
  const entries = ref<CatalogEntry[]>([]);
  const error = ref(false);
  const loading = ref(true);

  async function reload() {
    loading.value = true;
    try {
      entries.value = (await http.get<CatalogEntry[]>('/system/' + catalog + '/options')).data;
      error.value = false;
    } catch {
      error.value = true;
      ElMessage.error(titles[catalog] + '加载失败，请刷新后重试');
    } finally {
      loading.value = false;
    }
  }

  function label(code: string | null | undefined) {
    if (!code) return '未分类';
    return entries.value.find((entry) => entry.code === code)?.name ?? code;
  }

  function options(current?: string | null) {
    const list = entries.value.filter((entry) => entry.enabled || entry.code === current);
    if (!current || list.some((entry) => entry.code === current)) return list;
    return [...list, { id: 0, code: current, name: label(current), builtin: false, enabled: false }];
  }

  onMounted(reload);
  return { entries, error, loading, reload, label, options };
}
