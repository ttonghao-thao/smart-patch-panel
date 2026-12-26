<script setup lang="ts">
import { computed, inject, nextTick, onUnmounted, ref, watch } from 'vue';
import { useRouter } from 'vue-router';
import http from '../api/http';
import { categories, searchKey, target, type Hit } from '../utils/globalSearch';

const props = defineProps<{ preview?:string }>();
const emit = defineEmits<{ close:[]; more:[] }>();
const state = inject(searchKey)!;
const router = useRouter();
const compact = computed(()=>props.preview !== undefined);
const keyword = computed(()=>(props.preview ?? state.keyword).trim());
const rows = ref<Hit[]>([]);
const loading = ref(false), failed = ref(false), more = ref(false), active = ref(-1);
const list = ref<HTMLElement>();
const retry = ref(0);
const groups = computed(()=>Array.from(new Set(rows.value.map(row=>row.type))));
const visible = computed(()=>compact.value ? groups.value.flatMap(type=>rows.value.filter(r=>r.type===type)) : rows.value);
let request: AbortController | undefined;
let timer: number;
function cancel() {
  clearTimeout(timer);
  request?.abort();
}
onUnmounted(cancel);
watch([keyword,()=>state.type,()=>state.page,retry], ()=>{
  cancel();
  active.value=-1;
  failed.value=more.value=false;
  rows.value=[];
  loading.value=!!keyword.value;
  if (!keyword.value) return;
  const current = request = new AbortController();
  const scroll = compact.value ? 0 : state.scroll;
  timer=window.setTimeout(async()=>{
    try {
      const {data} = await http.post<{records:Hit[];hasMore:boolean}>('/search/global',{
        keyword:keyword.value, type:compact.value?'':state.type, page:compact.value?1:state.page, size:30
      },{signal:current.signal});
      if(current.signal.aborted) return;
      rows.value=data.records;
      more.value=data.hasMore;
      await nextTick();
      if(list.value) list.value.scrollTop=scroll;
    } catch {
      if(!current.signal.aborted) failed.value=true;
    } finally {
      if(!current.signal.aborted) loading.value=false;
    }
  },compact.value?250:0);
},{immediate:true});

async function open(row:Hit, action?:'ledger'|'map') {
  const destination = action==='ledger'
    ? {path:'/info-points', query:row.type==='ROOM'?{roomId:row.id}:{infoPointId:row.id}}
    : action==='map' ? {path:'/building-workbench',query:{pointId:row.id,floorId:row.floor_id}} : target(row);
  if(!compact.value) state.scroll=list.value?.scrollTop || 0;
  const failure = await router.push({...destination,query:{...destination.query,locate:String(Date.now())}});
  if(!failure) emit('close');
}
function key(event:KeyboardEvent) {
  const count=visible.value.length;
  if (!count || event.isComposing) return;
  if (event.key==='Enter') {
    event.preventDefault();
    if(active.value>=0 || (count===1 && !more.value)) void open(visible.value[Math.max(active.value,0)]);
    else emit('more');
  } else if (event.key==='ArrowDown'||event.key==='ArrowUp') {
    event.preventDefault();
    const step=event.key==='ArrowDown'?1:-1;
    active.value=active.value<0 ? (step>0?0:count-1) : (active.value+step+count)%count;
    list.value?.querySelectorAll('.hit')[active.value]?.scrollIntoView({block:'nearest'});
  }
}
defineExpose({key});
</script>
<template>
  <section class="matches" :class="{compact}">
    <div v-if="!compact" class="categories">
      <el-button v-for="(name,type) in categories" :key="type" size="small" :type="state.type===type?'primary':'default'"
        @click="state.type=type; state.page=1;state.scroll=0">{{ name }}</el-button>
    </div>
    <div ref="list" class="list" :aria-busy="loading">
      <p v-if="!keyword">在顶部输入信息点编号、电话、房间或设备</p>
      <p v-else-if="loading" role="status">正在搜索…</p>
      <p v-else-if="failed" role="alert">搜索失败 <button @click="retry++">重试</button></p>
      <p v-else-if="!rows.length">未找到匹配的资源</p>
      <template v-for="(row,i) in visible" :key="row.type+row.id">
        <h4 v-if="compact && row.type!==visible[i-1]?.type">{{ categories[row.type] }}</h4>
        <div class="hit" :class="{chosen:active===i}">
          <button class="primary" @click="open(row)">
            <span>
              <small v-if="!compact">{{ categories[row.type] }}　</small>
              <b>{{ row.code }}</b>　{{ row.label }} <small v-if="row.type==='ROOM'">{{ row.point_count }} 个信息点</small>
              <small class="place">{{ row.location || '位置未登记' }} {{ row.reason && ' · '+row.reason }}
                {{ row.observed_at && new Date(row.observed_at).toLocaleString() }}</small>
            </span>
            <span>{{ ({INFO_POINT:'网络拓扑',ROOM:'楼栋管理',RACK:'机柜管理',DEVICE:'设备管理',SCAN_RESULT:'扫描任务'})[row.type] }} →</span>
          </button>
          <button v-if="row.type==='ROOM'||row.type==='INFO_POINT'" @click="open(row,'ledger')">{{ row.type==='ROOM'?'房内点位':'管理' }}</button>
          <button v-if="!compact && row.type==='INFO_POINT' && row.floor_id" @click="open(row,'map')">楼层定位</button>
        </div>
      </template>
    </div>
    <footer v-if="compact && rows.length">
      <small>↑ ↓ 选择　Enter 打开　Esc 收起</small><button @click="emit('more')">查看全部结果 →</button>
    </footer>
    <footer v-if="!compact">
      <button :disabled="state.page===1" @click="state.page--;state.scroll=0">上一页</button>
      第 {{ state.page }} 页
      <button :disabled="!more" @click="state.page++;state.scroll=0">下一页</button>
    </footer>
  </section>
</template>
<style scoped>
.matches{background:white;color:var(--spp-text);border-radius:8px;border:1px solid var(--spp-border);font-size:13px;white-space:normal}
.compact{position:absolute;right:0;top:40px;width:min(540px,calc(100vw - 24px));box-shadow:0 12px 36px #152b5228}
.list{max-height:calc(100dvh - 230px);overflow:auto;padding:6px}
.compact .list{max-height:min(530px,calc(100dvh - 125px))}
.hit,.primary,footer{display:flex;align-items:center;justify-content:space-between;gap:6px}
.hit{border-radius:5px}
.hit:hover,.chosen,.hit:focus-within{background:var(--spp-accent-soft)}
.hit button,footer button,p button{border:0;background:none;cursor:pointer;color:var(--spp-accent);font:inherit;padding:9px;white-space:nowrap}
button:disabled{opacity:.45;cursor:default}
.primary{flex:1;min-width:0;text-align:left}
.primary span:first-child{color:var(--spp-text);white-space:normal;overflow-wrap:anywhere}
.place{display:block;margin-top:3px}
small,h4,p{font-size:12px;color:var(--spp-text-muted)}
h4,p{margin:8px}
footer{border-top:1px solid var(--spp-border);padding:2px 10px}
.categories{padding:12px;overflow:auto;white-space:nowrap}
@media(max-width:760px){.compact{position:fixed;right:12px;top:48px}}
</style>
