<script setup lang="ts">
import { Close, Fold, FullScreen, MoreFilled, Operation, RefreshLeft } from '@element-plus/icons-vue';
import { computed, nextTick, onBeforeUnmount, onMounted, ref, useId, useSlots, watch } from 'vue';
import { useAuthStore } from '../stores/auth';
import { readUiPreference, writeUiPreference } from '../utils/uiPreferences';

type Pane = 'navigation' | 'inspector';

interface LayoutPreference {
  navigationWidth?: number;
  inspectorWidth?: number;
  navigationHidden?: boolean;
  inspectorHidden?: boolean;
}

const props = withDefaults(defineProps<{
  view: string;
  navigationWidth?: number;
  inspectorWidth?: number;
  inspectorAvailable?: boolean;
  inspectorInitiallyHidden?: boolean;
}>(), {
  navigationWidth: 232,
  inspectorWidth: 300,
  inspectorAvailable: true
});

const slots = useSlots();
const auth = useAuthStore();
const id = useId();
const grid = ref<HTMLDivElement>();
const gridWidth = ref(0);
const fullscreen = ref(false);
const preference = ref<LayoutPreference>({});
const preferenceKey = computed(() => `workbench.${auth.user?.id ?? 'guest'}.${props.view}`);
const hasNavigation = Boolean(slots.navigation);
const hasInspector = computed(() => props.inspectorAvailable && Boolean(slots.inspector));
const minWidth = { navigation: 168, inspector: 224 };
let observer: ResizeObserver | undefined;
let activeDrag: { pane: Pane; pointerId: number; startX: number; width: number } | undefined;

watch(preferenceKey, (key) => {
  const stored = readUiPreference(key);
  preference.value = stored && typeof stored === 'object' ? stored : {};
  if (props.inspectorInitiallyHidden) preference.value.inspectorHidden = true;
}, { immediate: true });

const stacked = computed(() => gridWidth.value > 0 && gridWidth.value < 760 && !fullscreen.value);
const showNavigation = computed(() => hasNavigation && !preference.value.navigationHidden && !fullscreen.value);
const showInspector = computed(() => hasInspector.value && !preference.value.inspectorHidden && !fullscreen.value);

function maxWidth(pane: Pane) {
  const width = gridWidth.value || 1200;
  const limit = pane === 'navigation' ? Math.min(352, width * .28) : Math.min(560, width * .42);
  return Math.max(minWidth[pane], Math.floor(limit));
}

function clampWidth(pane: Pane, width: number) {
  return Math.max(minWidth[pane], Math.min(maxWidth(pane), Math.round(width)));
}

function paneWidth(pane: Pane) {
  const saved = preference.value[`${pane}Width`];
  return clampWidth(pane, typeof saved === 'number' && Number.isFinite(saved) ? saved : props[`${pane}Width`]);
}

const tracks = computed(() => ({
  '--workbench-navigation-width': showNavigation.value ? `${paneWidth('navigation')}px` : '0px',
  '--workbench-inspector-width': showInspector.value ? `${paneWidth('inspector')}px` : '0px',
  '--workbench-navigation-divider': showNavigation.value ? '8px' : '0px',
  '--workbench-inspector-divider': showInspector.value ? '8px' : '0px'
}));

function savePreference() {
  writeUiPreference(preferenceKey.value, preference.value);
}

function togglePane(pane: Pane) {
  const key = `${pane}Hidden` as const;
  preference.value[key] = !preference.value[key];
  if (pane === 'inspector') void nextTick(scrollToInspector);
  savePreference();
}

function scrollToInspector() {
  if (stacked.value && showInspector.value) {
    grid.value?.querySelector('.workbench-inspector')?.scrollIntoView({ block: 'start' });
  }
}

function revealInspector(keepFullscreen = false) {
  if (keepFullscreen && fullscreen.value) return;
  fullscreen.value = false;
  if (preference.value.inspectorHidden) {
    preference.value.inspectorHidden = false;
    savePreference();
  }
  void nextTick(scrollToInspector);
}

function collapseInspector() {
  preference.value.inspectorHidden = true;
}

function restoreLayout() {
  fullscreen.value = false;
  preference.value = props.inspectorInitiallyHidden ? { inspectorHidden: true } : {};
  savePreference();
}

function startDrag(event: PointerEvent, pane: Pane) {
  if (!event.isPrimary || event.button !== 0) return;
  const handle = event.currentTarget as HTMLElement;
  activeDrag = { pane, pointerId: event.pointerId, startX: event.clientX, width: paneWidth(pane) };
  handle.focus();
  handle.setPointerCapture(event.pointerId);
}

function moveDrag(event: PointerEvent) {
  if (!activeDrag || event.pointerId !== activeDrag.pointerId) return;
  const { pane, startX, width } = activeDrag;
  const delta = (event.clientX - startX) * (pane === 'navigation' ? 1 : -1);
  preference.value[`${pane}Width`] = clampWidth(pane, width + delta);
}

function endDrag(event: PointerEvent) {
  if (activeDrag?.pointerId !== event.pointerId) return;
  activeDrag = undefined;
  savePreference();
}

function resizeFromKeyboard(event: KeyboardEvent, pane: Pane) {
  if (event.key !== 'ArrowLeft' && event.key !== 'ArrowRight') return;
  event.preventDefault();
  const direction = (event.key === 'ArrowRight' ? 1 : -1) * (pane === 'navigation' ? 1 : -1);
  preference.value[`${pane}Width`] = clampWidth(pane, paneWidth(pane) + direction * (event.shiftKey ? 24 : 8));
  savePreference();
}

function exitOnEscape(event: KeyboardEvent) {
  if (!fullscreen.value || event.defaultPrevented) return;
  event.stopPropagation();
  fullscreen.value = false;
}

onMounted(() => {
  if (!grid.value) return;
  gridWidth.value = grid.value.clientWidth;
  observer = new ResizeObserver(([entry]) => { gridWidth.value = entry.contentRect.width; });
  observer.observe(grid.value);
});

onBeforeUnmount(() => observer?.disconnect());

defineExpose({ revealInspector, collapseInspector });
</script>

<template>
  <div class="workbench-layout" :class="{ 'is-fullscreen': fullscreen }" @keydown.esc="exitOnEscape">
    <div class="workbench-toolbar ui-surface" :class="{ 'is-compact': $slots.more }">
      <div v-if="$slots.tools" class="workbench-toolbar-content"><slot name="tools" /></div>
      <div class="workbench-layout-actions ui-action-row" role="group" aria-label="工作台布局">
        <el-button
          v-if="hasNavigation && !fullscreen"
          text
          size="small"
          :icon="Fold"
          :type="showNavigation ? 'primary' : 'default'"
          :aria-pressed="showNavigation"
          :aria-label="showNavigation ? '隐藏资源导航' : '显示资源导航'"
          :aria-controls="`${id}-navigation`"
          @click="togglePane('navigation')"
        >导航</el-button>
        <el-button
          v-if="hasInspector && !fullscreen"
          text
          size="small"
          :icon="Operation"
          :type="showInspector ? 'primary' : 'default'"
          :aria-pressed="showInspector"
          :aria-label="showInspector ? '隐藏详情' : '显示详情'"
          :aria-controls="`${id}-inspector`"
          @click="togglePane('inspector')"
        >详情</el-button>
        <el-button
          text
          size="small"
          :icon="fullscreen ? Close : FullScreen"
          :aria-pressed="fullscreen"
          @click="fullscreen = !fullscreen"
        >{{ fullscreen ? '退出全屏' : $slots.more ? '全屏' : '画布全屏' }}</el-button>
        <el-dropdown v-if="$slots.more && !fullscreen" trigger="click">
          <el-button text size="small" :icon="MoreFilled">更多</el-button>
          <template #dropdown>
            <el-dropdown-menu>
              <slot name="more" />
              <el-dropdown-item divided :icon="RefreshLeft" @click="restoreLayout">恢复布局</el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
        <el-button
          v-else-if="!fullscreen"
          text
          size="small"
          :icon="RefreshLeft"
          aria-label="恢复布局"
          title="恢复布局"
          @click="restoreLayout"
        />
      </div>
    </div>

    <div ref="grid" class="workbench-grid" :class="{ 'is-stacked': stacked }" :style="tracks">
      <aside v-if="hasNavigation" v-show="showNavigation" :id="`${id}-navigation`" class="workbench-navigation workbench-pane ui-surface" aria-label="资源导航">
        <slot name="navigation" />
      </aside>
      <div
        v-if="showNavigation && !stacked"
        class="workbench-divider navigation-divider"
        role="separator"
        tabindex="0"
        aria-label="调整资源导航宽度"
        aria-orientation="vertical"
        :aria-controls="`${id}-navigation`"
        :aria-valuemin="minWidth.navigation"
        :aria-valuemax="maxWidth('navigation')"
        :aria-valuenow="paneWidth('navigation')"
        @pointerdown="startDrag($event, 'navigation')"
        @pointermove="moveDrag"
        @lostpointercapture="endDrag"
        @keydown="resizeFromKeyboard($event, 'navigation')"
      />
      <div class="workbench-canvas workbench-pane ui-surface" aria-label="主工作区">
        <slot />
      </div>
      <div
        v-if="showInspector && !stacked"
        class="workbench-divider inspector-divider"
        role="separator"
        tabindex="0"
        aria-label="调整详情宽度"
        aria-orientation="vertical"
        :aria-controls="`${id}-inspector`"
        :aria-valuemin="minWidth.inspector"
        :aria-valuemax="maxWidth('inspector')"
        :aria-valuenow="paneWidth('inspector')"
        @pointerdown="startDrag($event, 'inspector')"
        @pointermove="moveDrag"
        @lostpointercapture="endDrag"
        @keydown="resizeFromKeyboard($event, 'inspector')"
      />
      <aside v-if="$slots.inspector" v-show="showInspector" :id="`${id}-inspector`" class="workbench-inspector workbench-pane ui-surface" aria-label="对象详情">
        <slot name="inspector" />
      </aside>
    </div>
  </div>
</template>

<style scoped>
.workbench-layout {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: var(--spp-gap);
  min-width: 0;
  min-height: 0;
}

.workbench-layout.is-fullscreen {
  position: fixed;
  z-index: 1000;
  inset: 0;
  padding: var(--spp-page-gutter);
  background: var(--spp-background);
}

.workbench-toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 4px var(--spp-gap);
  padding: 5px 8px;
}

.workbench-toolbar.is-compact {
  flex: none;
  flex-wrap: nowrap;
  padding: 7px 10px;
  gap: 8px;
}

.is-compact .workbench-toolbar-content {
  display: flex;
  align-items: center;
  gap: 10px;
  overflow-x: auto;
  white-space: nowrap;
  scrollbar-width: thin;
}

.is-compact .workbench-toolbar-content :deep(> *) { flex: none; }
.is-compact .workbench-toolbar-content :deep(.el-radio-group) { flex-wrap: nowrap; }
.is-compact .workbench-toolbar-content :deep(.el-radio-button__inner) { padding: 7px 10px; }
.is-compact .workbench-toolbar-content :deep(.el-select__wrapper) { min-height: 28px; }
.is-compact .workbench-layout-actions { flex: none; flex-wrap: nowrap; }

.workbench-toolbar-content {
  flex: 1 1 auto;
  min-width: 0;
}

.workbench-layout-actions {
  gap: 2px;
  margin-inline-start: auto;
}

.workbench-layout-actions :deep(.el-button) {
  padding-inline: 6px;
}

.workbench-grid {
  display: grid;
  flex: 1;
  grid-template-columns:
    var(--workbench-navigation-width) var(--workbench-navigation-divider)
    minmax(0, 1fr)
    var(--workbench-inspector-divider) var(--workbench-inspector-width);
  grid-template-rows: minmax(0, 1fr);
  min-width: 0;
  min-height: 264px;
}

.workbench-pane {
  grid-row: 1;
  min-width: 0;
  min-height: 0;
  overflow: auto;
}

.workbench-navigation { grid-column: 1; }
.navigation-divider { grid-column: 2; }
.workbench-canvas { grid-column: 3; }
.inspector-divider { grid-column: 4; }
.workbench-inspector { grid-column: 5; }

.workbench-divider {
  display: grid;
  grid-row: 1;
  justify-items: center;
  align-items: center;
  min-height: 0;
  cursor: col-resize;
  touch-action: none;
  user-select: none;
}

.workbench-divider::before {
  width: 2px;
  height: 30px;
  border-radius: 2px;
  background: var(--spp-border);
  content: '';
}

.workbench-divider:hover::before,
.workbench-divider:focus-visible::before {
  background: var(--spp-accent);
}

.workbench-grid.is-stacked {
  flex: none;
  grid-template: none / minmax(0, 1fr);
  gap: var(--spp-gap);
}

.is-stacked > .workbench-inspector { overflow-anchor: none; }

.is-stacked > .workbench-pane {
  grid-area: auto;
}

.is-stacked > .workbench-navigation {
  max-height: 280px;
}

.is-stacked > .workbench-canvas {
  min-height: 320px;
  max-height: 620px;
}
</style>
