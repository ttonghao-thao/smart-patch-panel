import { ElMessage } from 'element-plus';
import { computed, onMounted, ref } from 'vue';
import http from '../api/http';

type Catalog = 'device-types' | 'port-types' | 'info-point-types' | 'room-types';

interface CatalogEntry {
  id: number;
  code: string;
  name: string;
  builtin: boolean;
  enabled: boolean;
  iconKey?: string | null;
  supports_access?: boolean;
  supports_downstream?: boolean;
  supports_management?: boolean;
  color?: string;
  base_category?: 'NORMAL' | 'WIRING';
  supports_rack?: boolean;
  supports_ports?: boolean;
  supports_ip?: boolean;
  interface_category?: string;
  media?: string;
}

const titles: Record<Catalog, string> = {
  'device-types': '设备类型',
  'port-types': '端口类型',
  'info-point-types': '信息点用途',
  'room-types': '房间类型'
};

function createCatalog(catalog: Catalog) {
  const entries = ref<CatalogEntry[]>([]);
  const error = ref(false);
  const loading = ref(true);

  const byCode = computed(() => new Map(entries.value.map(entry => [entry.code,entry])))
  let pending: Promise<void> | undefined
  function reload() {
    return pending ??= load().finally(() => { pending = undefined })
  }
  async function load() {
    loading.value = true;
    try {
      const {data} = await http.get<CatalogEntry[]>('/system/' + catalog + '/options')
      if (!Array.isArray(data)) throw new Error('无效的分类列表')
      entries.value = data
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
    return byCode.value.get(code)?.name ?? code;
  }

  function options(current?: string | null) {
    const list = entries.value.filter((entry) => entry.enabled || entry.code === current);
    if (!current || list.some((entry) => entry.code === current)) return list;
    return [...list, { id: 0, code: current, name: label(current), builtin: false, enabled: false }];
  }

  function lookup(code?: string | null) {
    return byCode.value.get(code ?? '') ?? {code:code ?? '', iconKey:null, color:undefined}
  }
  return { entries, error, loading, reload, label, options, lookup, byCode };
}

const cache = new Map<Catalog,ReturnType<typeof createCatalog>>()
export function useBasicData(catalog: Catalog) {
  if (!cache.has(catalog)) cache.set(catalog,createCatalog(catalog))
  const state = cache.get(catalog)!
  onMounted(() => {
    if (state.loading.value || state.error.value) void state.reload()
  })
  return state
}

export async function refreshCatalog(path: string) {
  const state = cache.get(path.replace('/system/','') as Catalog)
  if (!state) return
  if (state.loading.value) await state.reload()
  await state.reload()
}
