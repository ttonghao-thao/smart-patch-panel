<script setup lang="ts">
import MenuLink from '../MenuLink.vue';
import { watch } from 'vue';
import http from '../../api/http';
import { useOpsRequest } from '../../utils/operations';
import OpsError from './OpsError.vue';

const props = defineProps<{ devicePortId?: number; switchId?: number }>();
const request = useOpsRequest();
function load() {
  if (!props.devicePortId) return request.cancel(true);
  void request.run(signal => http.get('/switches/device-ports/' + props.devicePortId + '/context',
    { signal, params: { switchId: props.switchId } }).then(response => response.data), true);
}
watch(() => [props.devicePortId, props.switchId], load, { immediate: true });
</script>
<template>
  <OpsError :error="request.error.value" @retry="load" />
  <p v-if="!devicePortId" class="ops-muted">没有可确认的配置端口关联。</p>
  <div v-else-if="request.data.value" class="ops-evidence">
    <MenuLink v-if="request.data.value.rack_id" :to="{ path: '/racks', query: {
      rackId: request.data.value.rack_id, deviceId: request.data.value.device_id, portId: devicePortId
    } }">在机柜中查看 {{ request.data.value.rack_name }}</MenuLink>
    <template v-if="request.data.value.links.length">
      <span v-for="link in request.data.value.links" :key="link.id">
        <MenuLink keep-text v-if="link.info_point_id" :to="{ path: '/info-points', query: {
          infoPointId: link.info_point_id, roomId: link.room_id || undefined
        } }">{{ link.info_point_code }}</MenuLink>
        <span v-if="link.link_label"> · {{ link.link_label }}</span>
      </span>
    </template>
    <span v-else class="ops-muted">无有效规划链路</span>
  </div>
</template>
