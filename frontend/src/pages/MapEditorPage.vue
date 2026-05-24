<script setup lang="ts">
import { UploadFilled } from '@element-plus/icons-vue';
import type { UploadRequestOptions } from 'element-plus';
import { ElMessage } from 'element-plus';
import { computed, onMounted, ref, watch } from 'vue';
import http, { listResource } from '../api/http';

interface Floor {
  id: number;
  name: string;
  floorNo: number;
}

interface MapAsset {
  id: number;
  floorId: number;
  fileName: string;
  fileUrl: string;
}

interface InfoPoint {
  id: number;
  floorId: number;
  roomId?: number;
  mapAssetId?: number;
  code: string;
  name: string;
  pointType?: string;
  xPercent?: number;
  yPercent?: number;
  status?: string;
}

const floors = ref<Floor[]>([]);
const maps = ref<MapAsset[]>([]);
const infoPoints = ref<InfoPoint[]>([]);
const selectedFloorId = ref<number>();
const selectedMapId = ref<number>();
const selectedPointId = ref<number>();
const loading = ref(false);
const mapBox = ref<HTMLElement>();

const selectedMap = computed(() => maps.value.find((item) => item.id === selectedMapId.value));
const selectedPoint = computed(() => infoPoints.value.find((item) => item.id === selectedPointId.value));
const floorPoints = computed(() => infoPoints.value.filter((item) => item.floorId === selectedFloorId.value));

async function loadFloors() {
  const data = await listResource<Floor>('/floors', 1, 500);
  floors.value = data.records;
  if (!selectedFloorId.value && floors.value.length) {
    selectedFloorId.value = floors.value[0].id;
  }
}

async function loadMaps() {
  if (!selectedFloorId.value) {
    maps.value = [];
    return;
  }
  const data = await http.get<{ records: MapAsset[] }>('/maps', {
    params: { floorId: selectedFloorId.value, current: 1, size: 100 }
  });
  maps.value = data.data.records;
  if (!selectedMapId.value && maps.value.length) {
    selectedMapId.value = maps.value[0].id;
  }
}

async function loadInfoPoints() {
  const data = await listResource<InfoPoint>('/info-points', 1, 500);
  infoPoints.value = data.records;
  if (!selectedPointId.value && floorPoints.value.length) {
    selectedPointId.value = floorPoints.value[0].id;
  }
}

async function uploadMap(options: UploadRequestOptions) {
  if (!selectedFloorId.value) {
    ElMessage.warning('请先选择楼层');
    return;
  }
  const formData = new FormData();
  formData.append('file', options.file);
  const { data } = await http.post<MapAsset>('/maps/upload', formData, {
    params: { floorId: selectedFloorId.value },
    headers: { 'Content-Type': 'multipart/form-data' }
  });
  maps.value.unshift(data);
  selectedMapId.value = data.id;
  ElMessage.success('底图已上传');
}

async function placePoint(event: MouseEvent) {
  const map = selectedMap.value;
  const point = selectedPoint.value;
  const box = mapBox.value;
  if (!map || !point || !box) {
    return;
  }
  const rect = box.getBoundingClientRect();
  const xPercent = Number((((event.clientX - rect.left) / rect.width) * 100).toFixed(4));
  const yPercent = Number((((event.clientY - rect.top) / rect.height) * 100).toFixed(4));
  const nextPoint = {
    ...point,
    floorId: selectedFloorId.value,
    mapAssetId: map.id,
    xPercent,
    yPercent
  };
  await http.put(`/info-points/${point.id}`, nextPoint);
  Object.assign(point, nextPoint);
  ElMessage.success('坐标已保存');
}

watch(selectedFloorId, async () => {
  selectedMapId.value = undefined;
  selectedPointId.value = undefined;
  await loadMaps();
  await loadInfoPoints();
});

onMounted(async () => {
  loading.value = true;
  try {
    await loadFloors();
    await loadMaps();
    await loadInfoPoints();
  } finally {
    loading.value = false;
  }
});
</script>

<template>
  <section class="page-block map-page" v-loading="loading">
    <div class="page-toolbar">
      <div>
        <h2>地图底图与信息点坐标</h2>
        <p>上传楼层底图，选择信息点后点击图面完成标注</p>
      </div>
      <div class="map-toolbar">
        <el-select v-model="selectedFloorId" placeholder="楼层" class="map-select">
          <el-option v-for="floor in floors" :key="floor.id" :label="`${floor.name} · ${floor.floorNo}F`" :value="floor.id" />
        </el-select>
        <el-select v-model="selectedMapId" placeholder="底图" class="map-select">
          <el-option v-for="map in maps" :key="map.id" :label="map.fileName" :value="map.id" />
        </el-select>
        <el-upload :show-file-list="false" :http-request="uploadMap" accept="image/*">
          <el-button type="primary" :icon="UploadFilled">上传底图</el-button>
        </el-upload>
      </div>
    </div>

    <div class="map-layout">
      <aside class="point-list">
        <h3>信息点</h3>
        <el-radio-group v-model="selectedPointId" class="point-radio-group">
          <el-radio-button v-for="point in floorPoints" :key="point.id" :label="point.id">
            {{ point.code }} · {{ point.name }}
          </el-radio-button>
        </el-radio-group>
      </aside>

      <div ref="mapBox" class="map-canvas" @click="placePoint">
        <img v-if="selectedMap" :src="selectedMap.fileUrl" alt="楼层底图" />
        <div v-else class="map-empty">请选择或上传楼层底图</div>
        <button
          v-for="point in floorPoints.filter((item) => item.xPercent !== undefined && item.yPercent !== undefined)"
          :key="point.id"
          class="point-marker"
          :class="{ active: point.id === selectedPointId }"
          :style="{ left: `${point.xPercent}%`, top: `${point.yPercent}%` }"
          @click.stop="selectedPointId = point.id"
        >
          {{ point.code }}
        </button>
      </div>
    </div>
  </section>
</template>
