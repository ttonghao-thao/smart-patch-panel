<script setup lang="ts">
import { panelModelLabel } from '../utils/panelModel';

defineProps<{ category?: string; medium?: string; locked?: boolean; busy?: boolean }>();
defineEmits<{ categoryChange: [category: string]; mediumChange: [medium: string] }>();
</script>

<template>
  <section class="panel-settings" aria-label="配线架属性">
    <div class="panel-setting">
      <strong>{{ panelModelLabel(category, medium) }}</strong>
      <span v-if="locked">设备或 DTU 已使用此型号，不能修改配线架属性。</span>
    </div>
    <div class="panel-setting">
      <span>支持 RFID</span>
      <el-switch aria-label="支持 RFID" :model-value="category === 'ELECTRONIC_PATCH_PANEL'"
        :disabled="locked || busy" @change="$emit('categoryChange', $event ? 'ELECTRONIC_PATCH_PANEL' : 'PASSIVE_PATCH_PANEL')" />
      <small>{{ category === 'ELECTRONIC_PATCH_PANEL' ? '设备可读取跳线电子标签。' : '设备不读卡，由运维人员确认接线。' }}</small>
    </div>
    <div class="panel-setting">
      <span>传输介质</span>
      <el-radio-group aria-label="传输介质" :model-value="medium" :disabled="locked || busy" @change="$emit('mediumChange', String($event))">
        <el-radio value="COPPER">铜缆</el-radio>
        <el-radio value="FIBER">光纤</el-radio>
      </el-radio-group>
    </div>
    <small>{{ medium === 'FIBER' ? '光纤仅支持型号、样张和手工框选光纤接口，暂不接入设备、规划链路或下发 RFID 映射。' : '铜缆配线架使用 RJ45 等电口。' }}</small>
  </section>
</template>

<style scoped>
.panel-settings { padding: 12px 16px; margin-bottom: 16px; border-radius: 6px; background: var(--el-fill-color-light); }
.panel-setting { display: flex; align-items: center; gap: 2px 16px; flex-wrap: wrap; line-height: 28px; }
.panel-setting > span:first-child { width: 72px; }
.panel-setting strong { color: var(--el-color-primary); }
small, .panel-setting strong + span { font-size: 13px; line-height: 1.5; color: var(--el-text-color-regular); }
</style>
