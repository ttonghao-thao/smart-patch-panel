<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue';
import FloorPlan from './FloorPlan.vue';
import type { DigitalTwinFloor, DigitalTwinRack } from '../types/operationsScreen';
import type { ScreenPlan } from '../utils/screenPlans';

const props = defineProps<{
  layers: Record<'房间' | '机柜' | '信息点' | '告警', boolean>;
  floor: DigitalTwinFloor;
  plan?: ScreenPlan;
  selectedRackId?: number;
  focusRequest: number;
}>();
const emit = defineEmits<{ rackSelect: [rack: DigitalTwinRack]; rackOpen: [rack: DigitalTwinRack]; retry: [] }>();
const zoom = ref(1);
const viewport = ref<HTMLElement>();
const roomIds = computed(() => new Set(props.floor.rooms.map(room => room.id)));
const rooms = computed(() => props.plan?.features.filter(feature =>
  feature.featureType === 'ROOM' && feature.targetId && roomIds.value.has(feature.targetId)) || []);
const markers = computed(() => props.plan?.details?.markers.filter(marker =>
  marker.targetId && roomIds.value.has(marker.targetId)) || []);
const racks = computed(() => props.floor.racks.flatMap(rack => {
  const position = props.plan?.locations.get(rack.id);
  return position ? [{ rack, position }] : [];
}));
const missing = computed(() => props.floor.racks.length - racks.value.length);
watch(() => props.floor.id, () => { zoom.value = 1; });
watch([() => props.focusRequest, () => props.selectedRackId, () => props.plan?.url, () => props.plan?.locations], async () => {
  if (!props.selectedRackId) return;
  await nextTick();
  viewport.value?.querySelector('.rack-pin.selected')?.scrollIntoView({ block: 'center', inline: 'center' });
}, { immediate: true });
</script>

<template>
  <section class="floor-view" aria-label="只读楼层平面图">
    <template v-if="plan?.url">
      <div class="plan-tools">
        <label v-for="(_, key) in layers" :key="key"><input v-model="layers[key]" type="checkbox">{{ key }}</label>
        <button type="button" aria-label="缩小图纸" :disabled="zoom <= 1" @click="zoom /= 1.5">−</button>
        <button type="button" @click="zoom = 1">适应</button>
        <button type="button" aria-label="放大图纸" :disabled="zoom >= 5" @click="zoom *= 1.5">＋</button>
      </div>
      <div ref="viewport" class="plan-scroll">
        <div class="plan-stage" :style="{ width: 'min(' + 94 * zoom + 'cqw, ' + 94 * zoom * (plan.ratio || 1) + 'cqh)' }">
          <FloorPlan :src="plan.url" :alt="plan.asset?.fileName || floor.name" :features="layers.房间 ? rooms : []"
            :markers="layers.房间 ? markers : []" :points="layers.信息点 ? plan.details?.points || [] : []">
            <template v-for="{ rack, position } in racks" :key="rack.id">
              <button v-if="layers.机柜 || (layers.告警 && rack.alert_count)" type="button"
                class="rack-pin" :class="{ selected: rack.id === selectedRackId, alarm: layers.告警 && rack.alert_count }"
                :title="rack.name" :aria-label="rack.name"
                :style="{ left: position[0] + '%', top: position[1] + '%' }"
                @click="emit('rackSelect', rack)" @dblclick="emit('rackOpen', rack)">
                {{ layers.机柜 ? '柜' : '!' }}<b v-if="layers.告警 && rack.alert_count">{{ rack.alert_count }}</b>
              </button>
            </template>
          </FloorPlan>
        </div>
      </div>
      <footer>
        <span v-if="plan.geometryError || plan.details?.error">部分图层加载失败 · 请刷新</span>
        <span v-if="plan.geometryLoading">正在加载房间与机柜位置</span>
        <span v-else-if="selectedRackId && !plan.locations.has(selectedRackId)">所选机柜无可靠坐标，仅列表展示</span>
        <span v-else-if="missing">{{ missing }} 台机柜无可靠坐标，仅列表展示</span>
        <span v-else>{{ floor.name }} · {{ plan.asset?.fileName }}</span>
      </footer>
    </template>
    <div v-else class="plan-message" role="status">
      {{ floor.name }} · {{ plan?.status || '等待加载' }}
      <button v-if="plan?.status === '加载失败'" type="button" @click="emit('retry')">重试</button>
    </div>
  </section>
</template>

<style scoped>
.floor-view {
  grid-area: 2 / 2;
  display: flex;
  flex-direction: column;
  min-height: 0;
  min-width: 0;
  border: 1px solid var(--ops-border);
  border-radius: var(--spp-radius);
  background: var(--ops-canvas);
}
.plan-message { margin: auto; }
.plan-tools, footer { display: flex; flex-wrap: wrap; align-items: center; gap: 6px; padding: 6px 9px; font-size: 12px; }
.plan-tools label { display: flex; align-items: center; cursor: pointer; }
.plan-tools input { accent-color: var(--ops-accent); }
.plan-tools button:first-of-type { margin-left: auto; }
button {
  color: var(--ops-text);
  background: var(--ops-panel);
  border: 1px solid var(--ops-border);
  border-radius: 5px;
  padding: 3px 7px;
  cursor: pointer;
}
button:disabled { opacity: .5; }
.plan-scroll {
  container-type: size;
  min-height: 0;
  flex: 1;
  overflow: auto;
  display: flex;
  padding: 12px;
  overscroll-behavior: contain;
}
.plan-stage { flex: none; position: relative; margin: auto; background: white; box-shadow: 0 3px 14px #11284630; }
.plan-stage :deep(.floor-marker), .rack-pin {
  width: 21px;
  height: 21px;
  padding: 0;
  font-size: 11px;
  border: 1.5px solid white;
  box-shadow: 0 0 0 1px #1328428c;
}
.plan-stage :deep(.marker-info) { background: #0872bc; border-radius: 50%; width: 15px; height: 15px; }
.plan-stage :deep(.marker-info svg) { border-radius:50%; }
.rack-pin { position: absolute; transform: translate(-50%,-50%); background: #5141ad; color: white; }
.rack-pin.alarm { background: #be163c; }
.rack-pin.selected { outline: 3px solid #ffb800; outline-offset: 2px; z-index: 1; }
.rack-pin b { position: absolute; left: 80%; bottom: 75%; padding: 0 4px; border-radius: 10px; background: #be163c; color: white; }
footer { color: var(--ops-muted); overflow-wrap: anywhere; }
</style>
