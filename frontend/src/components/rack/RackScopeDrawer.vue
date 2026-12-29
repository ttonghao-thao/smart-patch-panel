<script setup lang="ts">
import { computed, ref, watch } from 'vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import http from '../../api/http';
import { readApiErrorMessage } from '../../utils/apiError';
import { sourceLabel, type Domains, type DomainRack } from '../../types/rackDomains';

const props = defineProps<{ domains: Domains; canOperate: boolean }>();
const emit = defineEmits<{ refresh: []; locate: [id: number] }>();
const visible = ref(false);
const controller = ref<number>();
const search = ref('');
const selected = ref<number[]>([]);
const saving = ref(false);
const membersOnly = ref(false);
const host = computed(() => props.domains.controllers.find(c => c.id === controller.value));
const members = computed(() => new Map(props.domains.members.filter(m => m.dtu_id === controller.value).map(m => [m.rack_id,m])));
const rows = computed(() => props.domains.racks.filter(r => r.path.includes(search.value)
  && (members.value.has(r.rack_id) || (!membersOnly.value && host.value?.building_id === r.building_id))));
watch(controller, () => selected.value = []);
defineExpose({ open(id?: number) { controller.value = id; selected.value = []; visible.value = true; } });
async function change(action: string, rack?: DomainRack) {
  const id = action === 'CLEAR' ? rack?.explicit_default : controller.value;
  if (!id || saving.value) return;
  const rackIds = rack ? [rack.rack_id] : selected.value;
  saving.value = true;
  try {
    if (action === 'REMOVE' && rack) {
      const remains = members.value.get(rack.rack_id)?.sources !== 'MANUAL';
      await ElMessageBox.confirm(remains ? '自动来源仍有效，逻辑范围保持不变。仅解除人工关联。'
        : `移除 ${rack.path} 的人工关联后，将重新计算 ${rack.switch_count} 台交换机、${rack.direct_count} 条直连信息点的管理范围。实际设备、链路与 RFID 映射保持不变。`, '解除人工关联');
    }
    await http.put(`/dtu-management-domains/${id}/racks`, { action, rackIds });
    emit('refresh');
    selected.value = [];
    ElMessage.success('管理范围已更新');
  } catch (error) {
    if (error !== 'cancel' && error !== 'close') ElMessage.error(readApiErrorMessage(error,'管理范围更新失败'));
  } finally { saving.value = false; }
}
</script>
<template>
  <el-drawer v-model="visible" title="DTU 管理范围" size="min(960px, 96vw)" append-to-body>
    <div class="ui-action-row">
      <el-select v-model="controller" filterable placeholder="选择 DTU" style="width:230px">
        <el-option v-for="c in domains.controllers" :key="c.id" :label="c.code+' · '+c.customer_id" :value="c.id" />
      </el-select>
      <el-input v-model="search" clearable placeholder="搜索楼栋、楼层、房间或机柜" style="width:240px" />
      <el-checkbox v-model="membersOnly">仅已关联</el-checkbox>
      <el-button v-if="canOperate" type="primary" :disabled="!selected.length" :loading="saving" @click="change('ADD')">批量添加 ({{ selected.length }})</el-button>
    </div>
    <p v-if="host">{{ host.path || 'DTU 未上架' }} · {{ host.online_status }}　逻辑关联仅用于运维筛选，交换机由 SPP 独立采集。</p>
    <el-table v-if="host" :data="rows" height="75%" v-loading="saving">
      <el-table-column label="机柜" min-width="180"><template #default="{row}">
        <el-checkbox v-if="canOperate && !members.get(row.rack_id)?.sources.includes('MANUAL')" :model-value="selected.includes(row.rack_id)"
          @change="selected = $event ? [...selected,row.rack_id] : selected.filter(i => i!==row.rack_id)" />
        <el-button link @click="emit('locate',row.rack_id); visible=false">{{ row.path }}</el-button>
      </template></el-table-column>
      <el-table-column label="来源 / 实控面板" min-width="130"><template #default="{row}">{{ sourceLabel(members.get(row.rack_id)) }} · {{ members.get(row.rack_id)?.panel_count || 0 }}</template></el-table-column>
      <el-table-column label="本域交换机" align="center" width="100"><template #default="{row}">{{ row.default_dtu_id === controller ? row.switch_count : 0 }}</template></el-table-column>
      <el-table-column label="默认域 / 候选" min-width="120"><template #default="{row}">{{ row.domain_label }}<br>{{ row.domains }}</template></el-table-column>
      <el-table-column v-if="canOperate" label="操作" align="center" width="200"><template #default="{row}">
        <el-button v-if="members.get(row.rack_id)?.sources.includes('MANUAL')" link type="danger" @click="change('REMOVE',row)">解除人工关联</el-button>
        <el-button v-else link type="primary" @click="change('ADD',row)">添加关联</el-button>
        <el-button v-if="members.has(row.rack_id) && row.explicit_default !== controller" link type="primary" @click="change('DEFAULT',row)">设默认</el-button>
        <el-button v-if="row.explicit_default" link @click="change('CLEAR',row)">清除默认</el-button>
      </template></el-table-column>
    </el-table>
  </el-drawer>
</template>
