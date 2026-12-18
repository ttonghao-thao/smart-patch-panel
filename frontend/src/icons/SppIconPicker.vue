<script setup lang="ts">
import { computed, ref } from 'vue'
import SppIcon from './SppIcon.vue'
import { icons, resolveIcon, searchIcons, type Context } from './registry'

const props = defineProps<{ context: Context; code?: string; color?: string; disabled?: boolean }>()
const model = defineModel<string | null>()
const open = ref(false)
const query = ref('')
const category = ref('')
const draft = ref('')
const categories = [...new Set(icons.map(icon => icon.category))]
const matches = computed(() => searchIcons(category.value, query.value))
function start() {
  category.value = query.value = ''
  draft.value = resolveIcon(props.context, {code:props.code, iconKey:model.value}).key
  open.value = true
}
</script>
<template>
  <div class="preview">
    <SppIcon :context="context" :code="code" :color="color" :icon-key="model" :size="28" />
    <el-button :disabled="disabled" @click="start">选择图标</el-button>
    <el-button link :disabled="disabled" @click="model=null">恢复默认</el-button>
  </div>
  <el-dialog v-model="open" title="选择图标" append-to-body width="min(760px,96vw)" top="6vh">
    <el-input v-model="query" placeholder="搜索名称、英文、别名或 mdi: 编码" clearable />
    <div class="filters">
      <button v-for="c in ['',...categories]" :key="c" type="button" :aria-pressed="category===c" @click="category=c">{{ c || '全部' }}</button>
    </div>
    <div class="grid">
      <button v-for="i in matches" :key="i.key" type="button" :aria-pressed="draft===i.key" :title="i.key" @click="draft=i.key">
        <SppIcon :icon-key="i.key" :size="26" :color="color" />{{ i.label }}
      </button>
    </div>
    <el-empty v-if="!matches.length" description="未找到匹配图标" />
    <template #footer>
      <div class="preview">
        <SppIcon :icon-key="draft" :size="30" :color="color" />{{ resolveIcon(context,{iconKey:draft}).label }}
        <el-button style="margin-left:auto" @click="open=false">取消</el-button>
        <el-button type="primary" :disabled="disabled" @click="model=draft;open=false">确认</el-button>
      </div>
    </template>
  </el-dialog>
</template>
<style scoped>
.preview,.filters { display:flex; align-items:center; flex-wrap:wrap; gap:8px }
.filters { margin:12px 0 }
.grid { display:grid; grid-template-columns:repeat(auto-fit,minmax(min(94px,100%),1fr)); gap:6px; max-height:46vh; overflow:auto }
.filters button,.grid button { display:grid; place-items:center; gap:5px; background:var(--el-bg-color); color:var(--el-text-color-primary); border:1px solid var(--el-border-color); border-radius:6px; min-height:36px; padding:8px; cursor:pointer }
button[aria-pressed=true],.grid button:hover,.filters button:hover { color:var(--el-color-primary); border-color:currentColor; background:var(--el-color-primary-light-9) }
</style>
