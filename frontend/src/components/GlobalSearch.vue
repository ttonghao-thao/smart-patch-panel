<script setup lang="ts">
import { inject, nextTick, onMounted, onUnmounted, ref, watch } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import { Search } from '@element-plus/icons-vue';
import { searchKey } from '../utils/globalSearch';
import SearchResults from './SearchResults.vue';

const state=inject(searchKey)!;
const route=useRoute(), router=useRouter();
const root=ref<HTMLElement>(), input=ref<HTMLInputElement>(), results=ref<InstanceType<typeof SearchResults>>();
const opened=ref(false), draft=ref('');
let previous:HTMLElement|null=null;
function close(){
  opened.value=false;
  input.value?.blur();
  previous?.focus({preventScroll:true});
  previous=null;
}
async function show(){
  if(!opened.value && document.activeElement instanceof HTMLElement && !root.value?.contains(document.activeElement)) previous=document.activeElement;
  opened.value=true;
  await nextTick();
  input.value?.focus();
}
function shortcut(e:KeyboardEvent){
  if (document.querySelector('.el-overlay:not([style*="display: none"]) [aria-modal="true"]')?.getClientRects().length) return;
  if((e.metaKey||e.ctrlKey) && e.key.toLowerCase()==='k'){
    e.preventDefault();
    void show().then(()=>input.value?.select());
  }
}
function outside(e:Event){
  if(opened.value && !root.value?.contains(e.target as Node)) close();
}
async function more(){
  const word=draft.value.trim();
  if(!word) return;
  if(route.path!=='/phase2/search' && await router.push('/phase2/search')) return;
  Object.assign(state,{keyword:word,page:1,type:'ALL',scroll:0});
  draft.value=word;
  close();
}
watch(()=>route.fullPath,()=>{
  opened.value=false;
  previous=null;
  if(route.path==='/phase2/search' && typeof route.query.keyword==='string') state.keyword=route.query.keyword.slice(0,128);
  draft.value=route.path==='/phase2/search'?state.keyword:'';
},{immediate:true});
onMounted(()=>{
  document.addEventListener('keydown',shortcut);
  document.addEventListener('pointerdown',outside);
});
onUnmounted(()=>{
  document.removeEventListener('keydown',shortcut);
  document.removeEventListener('pointerdown',outside);
});
</script>
<template>
  <div ref="root" class="global-search" :class="{opened}" @keydown.esc.stop.prevent="close">
    <button aria-label="打开全局搜索" @click="show"><el-icon><Search /></el-icon></button>
    <input ref="input" :aria-expanded="opened" role="combobox" aria-controls="global-preview" aria-haspopup="dialog" v-model="draft" type="search" aria-label="全局搜索" autocomplete="off" maxlength="128"
      placeholder="全局搜索 · 信息点、电话、房间、设备" @focus="show" @click="show" @keydown="results?.key($event)">
    <SearchResults id="global-preview" role="dialog" aria-label="搜索建议" v-if="opened" ref="results" :preview="draft" @more="more" @close="close"/>
  </div>
</template>
<style scoped>
.global-search{position:relative;display:flex;align-items:center;height:32px;width:clamp(300px,28vw,430px);border:1px solid var(--spp-border);border-radius:6px;background:white;margin-left:auto}
.opened{z-index:1900;border-color:var(--spp-accent);box-shadow:0 0 0 3px #245dca14}
button,input{border:0;background:none;color:var(--spp-text-secondary);font:inherit}
button{cursor:pointer;display:grid;place-items:center;width:32px;flex:none}
input{outline:none;min-width:0;flex:1;padding-right:8px;font-size:13px}
@media(max-width:960px){
  .global-search:not(.opened){width:32px}
  .global-search:not(.opened) input{display:none}
  .opened{position:fixed;top:8px;right:12px;width:min(430px,calc(100vw - 24px))}
}
</style>
