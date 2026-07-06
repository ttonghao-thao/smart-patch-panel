<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue';
import { Delete, MagicStick, Plus, Refresh, Select, UploadFilled } from '@element-plus/icons-vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import http, { listResource } from '../api/http';
import DevicePortImage from '../components/DevicePortImage.vue';

type DeviceType = 'DTU' | 'ELECTRONIC_PATCH_PANEL' | 'SWITCH';

interface DeviceModel {
  id?: number;
  brand_id?: number;
  vendor?: string;
  model_code?: string;
  name?: string;
  device_category?: DeviceType | string;
  panel_image_url?: string;
  originalImageUrl?: string;
  rackFrontImageUrl?: string;
  port_count?: number;
  u_height?: number;
  panel_layout?: string;
  standard_width?: number;
  standard_height?: number;
  system_default?: boolean;
  remark?: string;
}

interface TemplatePort {
  id?: number;
  port_name?: string;
  port_type?: string;
  port_order?: number;
  x?: number;
  y?: number;
  width?: number;
  height?: number;
  center_x?: number;
  center_y?: number;
  indicator_center_x?: number | null;
  indicator_center_y?: number | null;
  indicator_size?: number | null;
  originalWidth?: number;
  originalHeight?: number;
  image_width?: number;
  image_height?: number;
  xRatio?: number;
  yRatio?: number;
  widthRatio?: number;
  heightRatio?: number;
  row_no?: number;
  col_no?: number;
}

const deviceTypes = [
  { label: 'DTU', value: 'DTU', defaultModelCode: 'ws-0', defaultName: '默认DTU', layout: 'DTU_RACK_1U', portCount: 4 },
  { label: '配线架', value: 'ELECTRONIC_PATCH_PANEL', defaultModelCode: 'panel-x', defaultName: '默认配线架', layout: 'ELECTRONIC_PATCH_24', portCount: 24 },
  { label: '交换机', value: 'SWITCH', defaultModelCode: 'switch-s', defaultName: '默认交换机', layout: 'SWITCH_24_4', portCount: 28 }
] as const;

const RACK_FRONT_WIDTH = 1000;
const RACK_FRONT_HEIGHT = 120;

const models = ref<DeviceModel[]>([]);
const selectedModelId = ref<number>();
const selectedModel = ref<DeviceModel>();
const templatePorts = ref<TemplatePort[]>([]);
const selectedTemplatePortKey = ref<string | number>();
const saving = ref(false);
const deleting = ref(false);
const uploading = ref(false);
const detecting = ref(false);

const form = reactive<DeviceModel>({
  device_category: 'SWITCH',
  model_code: '',
  name: '',
  vendor: '',
  panel_image_url: '',
  port_count: 24,
  u_height: 1,
  panel_layout: 'SWITCH_24_4',
  remark: ''
});

const isEditing = computed(() => Boolean(form.id));
const isSystemDefault = computed(() => Boolean(selectedModel.value?.system_default));
const selectedType = computed(() => deviceTypes.find((type) => type.value === form.device_category));
const uploadDisabled = computed(() => !form.device_category || !form.model_code || uploading.value);
const editablePanelImageUrl = computed(() => form.rackFrontImageUrl || form.panel_image_url || '');
const frontImageWidth = computed(() => Math.max(1, Number(form.standard_width || selectedModel.value?.standard_width || templatePorts.value[0]?.originalWidth || templatePorts.value[0]?.image_width || RACK_FRONT_WIDTH)));
const frontImageHeight = computed(() => Math.max(1, Number(form.standard_height || selectedModel.value?.standard_height || templatePorts.value[0]?.originalHeight || templatePorts.value[0]?.image_height || RACK_FRONT_HEIGHT)));

function resetForm(type: DeviceType = 'SWITCH') {
  const meta = deviceTypes.find((item) => item.value === type) || deviceTypes[2];
  Object.assign(form, {
    id: undefined,
    brand_id: undefined,
    vendor: '',
    model_code: '',
    name: '',
    device_category: meta.value,
    panel_image_url: '',
    originalImageUrl: '',
    rackFrontImageUrl: '',
    port_count: meta.portCount,
    u_height: 1,
    panel_layout: meta.layout,
    standard_width: RACK_FRONT_WIDTH,
    standard_height: RACK_FRONT_HEIGHT,
    system_default: false,
    remark: ''
  });
  selectedModel.value = undefined;
  selectedModelId.value = undefined;
  templatePorts.value = [];
}

function syncForm(model: DeviceModel) {
  Object.assign(form, {
    id: model.id,
    brand_id: model.brand_id,
    vendor: model.vendor || '',
    model_code: model.model_code || '',
    name: model.name || '',
    device_category: model.device_category || 'SWITCH',
    panel_image_url: model.panel_image_url || '',
    originalImageUrl: model.originalImageUrl || model.panel_image_url || '',
    rackFrontImageUrl: model.rackFrontImageUrl || model.panel_image_url || '',
    port_count: Number(model.port_count || 24),
    u_height: Number(model.u_height || 1),
    panel_layout: model.panel_layout || 'AUTO',
    standard_width: Number(model.standard_width || RACK_FRONT_WIDTH),
    standard_height: Number(model.standard_height || RACK_FRONT_HEIGHT),
    system_default: Boolean(model.system_default),
    remark: model.remark || ''
  });
}

async function loadModels(keepSelection = true) {
  const data = await listResource<DeviceModel>('/phase2/device-models', 1, 500);
  models.value = data.records;
  if (keepSelection && selectedModelId.value && models.value.some((model) => model.id === selectedModelId.value)) {
    await loadEditor();
    return;
  }
  if (models.value.length) {
    selectedModelId.value = models.value[0].id;
    await loadEditor();
  } else {
    resetForm();
  }
}

async function loadEditor() {
  if (!selectedModelId.value) {
    return;
  }
  const { data } = await http.get(`/device-models/${selectedModelId.value}/visual-editor`);
  selectedModel.value = data.model;
  templatePorts.value = data.ports || [];
  selectedTemplatePortKey.value = templatePorts.value[0]?.id || templatePorts.value[0]?.port_order;
  syncForm(data.model);
}

function beginCreate(type?: DeviceType) {
  resetForm(type || (form.device_category as DeviceType) || 'SWITCH');
}

function onTypeChange(value: DeviceType) {
  const meta = deviceTypes.find((item) => item.value === value);
  if (!meta) {
    return;
  }
  form.port_count = meta.portCount;
  form.panel_layout = meta.layout;
}

function validateTemplate() {
  if (!form.device_category) {
    ElMessage.warning('请选择设备类型');
    return false;
  }
  if (!form.model_code?.trim()) {
    ElMessage.warning('请输入型号ID');
    return false;
  }
  if (!form.name?.trim()) {
    ElMessage.warning('请输入设备名称');
    return false;
  }
  if (!form.panel_image_url?.trim()) {
    ElMessage.warning('请上传设备样张');
    return false;
  }
  return true;
}

function resolveRecognitionError(error: unknown) {
  const message = error instanceof Error ? error.message : '';
  if (message.startsWith('panel image fetch failed')) {
    const messageParts = message.split(':');
    const status = messageParts[messageParts.length - 1]?.trim();
    return status
      ? `设备样张无法读取（HTTP ${status}），请确认图片路径可访问后再识别`
      : '设备样张无法读取，请确认图片路径可访问后再识别';
  }
  if (message.startsWith('panel image content type invalid')) {
    return '设备样张地址返回的不是图片，请重新上传设备正面样张后再识别';
  }

  const responseData = (error as { response?: { data?: unknown } })?.response?.data;
  if (typeof responseData === 'string' && responseData.trim()) {
    return responseData;
  }
  if (responseData && typeof responseData === 'object') {
    const data = responseData as Record<string, unknown>;
    const detail = data.message || data.error || data.detail;
    if (typeof detail === 'string' && detail.trim()) {
      return detail;
    }
  }

  return '端口识别失败，请确认样张清晰且为设备正面图';
}

async function saveTemplate() {
  if (!validateTemplate()) {
    return;
  }
  const wasEditing = Boolean(form.id);
  saving.value = true;
  try {
    const payload = {
      vendor: form.vendor,
      brand_id: form.brand_id,
      model_code: form.model_code,
      name: form.name,
      device_category: form.device_category,
      panel_image_url: form.panel_image_url,
      originalImageUrl: form.originalImageUrl || form.panel_image_url,
      rackFrontImageUrl: form.rackFrontImageUrl || form.panel_image_url,
      port_count: form.port_count,
      u_height: form.u_height,
      panel_layout: form.panel_layout,
      standard_width: RACK_FRONT_WIDTH,
      standard_height: RACK_FRONT_HEIGHT,
      remark: form.remark
    };
    const { data } = form.id
      ? await http.put(`/device-models/templates/${form.id}`, payload)
      : await http.post('/device-models/templates', payload);
    selectedModel.value = data.model;
    selectedModelId.value = data.model.id;
    templatePorts.value = data.ports || [];
    syncForm(data.model);
    await loadModels(true);
    ElMessage.success(wasEditing ? '设备模板已更新' : '设备模板已创建');
  } finally {
    saving.value = false;
  }
}

async function deleteTemplate() {
  if (!form.id || isSystemDefault.value) {
    return;
  }
  await ElMessageBox.confirm(`确认删除设备模板“${form.name}”？`, '删除确认', { type: 'warning' });
  deleting.value = true;
  try {
    await http.delete(`/device-models/templates/${form.id}`);
    ElMessage.success('设备模板已删除');
    selectedModelId.value = undefined;
    await loadModels(false);
  } finally {
    deleting.value = false;
  }
}

async function uploadPanelImage(options: any) {
  if (uploadDisabled.value) {
    ElMessage.warning('请先选择设备类型并填写型号ID');
    options.onError?.(new Error('missing model code'));
    return;
  }
  uploading.value = true;
  try {
    const formData = new FormData();
    formData.append('file', options.file);
    const { data } = await http.post('/device-models/panel-image', formData, {
      params: { deviceType: form.device_category, modelCode: form.model_code },
      headers: { 'Content-Type': 'multipart/form-data' }
    });
    form.panel_image_url = data.url;
    form.originalImageUrl = data.originalImageUrl || data.url;
    form.rackFrontImageUrl = data.rackFrontImageUrl || data.url;
    form.standard_width = Number(data.width || RACK_FRONT_WIDTH);
    form.standard_height = Number(data.height || RACK_FRONT_HEIGHT);
    options.onSuccess?.(data);
    ElMessage.success(`样张已上传，前面板尺寸 ${form.standard_width}×${form.standard_height}`);
  } catch (error) {
    options.onError?.(error);
    throw error;
  } finally {
    uploading.value = false;
  }
}

async function detectCurrentPanelImage() {
  if (!form.id) {
    ElMessage.warning('请先保存设备模板');
    return;
  }
  if (!editablePanelImageUrl.value) {
    ElMessage.warning('请先上传或选择设备样张');
    return;
  }
  detecting.value = true;
  try {
    const response = await fetch(editablePanelImageUrl.value, { credentials: 'same-origin', cache: 'no-store' });
    if (!response.ok) {
      throw new Error(`panel image fetch failed: ${response.status}`);
    }
    const blob = await response.blob();
    const contentType = response.headers.get('content-type') || blob.type || '';
    if (!contentType.toLowerCase().startsWith('image/')) {
      throw new Error(`panel image content type invalid: ${contentType || 'unknown'}`);
    }
    const fileName = `${form.model_code || 'panel'}.png`;
    const formData = new FormData();
    formData.append('file', new File([blob], fileName, { type: blob.type || 'image/png' }));
    const { data } = await http.post(`/device-models/${form.id}/ports/detect`, formData, {
      params: { save: true },
      headers: { 'Content-Type': 'multipart/form-data' }
    });
    await loadEditor();
    ElMessage.success(`端口识别完成，已保存 ${data.detected || 0} 个端口`);
  } catch (error) {
    ElMessage.error(resolveRecognitionError(error));
  } finally {
    detecting.value = false;
  }
}

function movePort(point: { x: number; y: number }, port: TemplatePort) {
  const imageWidth = frontImageWidth.value;
  const imageHeight = frontImageHeight.value;
  const width = Number(port.width || finiteRatio(port.widthRatio, 0.024) * imageWidth);
  const height = Number(port.height || finiteRatio(port.heightRatio, 0.18) * imageHeight);
  const previousCenterX = Number(port.center_x ?? Number(port.x ?? point.x - width / 2) + width / 2);
  const previousCenterY = Number(port.center_y ?? Number(port.y ?? point.y - height / 2) + height / 2);
  const nextCenterX = Number(point.x.toFixed(2));
  const nextCenterY = Number(point.y.toFixed(2));
  const dx = nextCenterX - previousCenterX;
  const dy = nextCenterY - previousCenterY;
  port.center_x = nextCenterX;
  port.center_y = nextCenterY;
  port.width = Number(width.toFixed(2));
  port.height = Number(height.toFixed(2));
  port.x = Number((nextCenterX - width / 2).toFixed(2));
  port.y = Number((nextCenterY - height / 2).toFixed(2));
  port.xRatio = ratio(port.x, imageWidth);
  port.yRatio = ratio(port.y, imageHeight);
  port.widthRatio = ratio(width, imageWidth);
  port.heightRatio = ratio(height, imageHeight);
  port.originalWidth = imageWidth;
  port.originalHeight = imageHeight;
  if (port.indicator_center_x !== null && port.indicator_center_x !== undefined) {
    port.indicator_center_x = Number(Math.min(imageWidth, Math.max(0, Number(port.indicator_center_x) + dx)).toFixed(2));
  }
  if (port.indicator_center_y !== null && port.indicator_center_y !== undefined) {
    port.indicator_center_y = Number(Math.min(imageHeight, Math.max(0, Number(port.indicator_center_y) + dy)).toFixed(2));
  }
}

function setPanelImageSize(size: { width: number; height: number }) {
  const width = Math.max(1, Number(size.width || frontImageWidth.value));
  const height = Math.max(1, Number(size.height || frontImageHeight.value));
  if (width === frontImageWidth.value && height === frontImageHeight.value) {
    return;
  }
  const previousWidth = frontImageWidth.value;
  const previousHeight = frontImageHeight.value;
  form.standard_width = width;
  form.standard_height = height;
  templatePorts.value = templatePorts.value.map((port) => normalizePortToImageSize(port, width, height, previousWidth, previousHeight));
}

function normalizePortToImageSize(port: TemplatePort, width: number, height: number, previousWidth: number, previousHeight: number) {
  const originalWidth = Math.max(1, Number(port.originalWidth || port.image_width || previousWidth));
  const originalHeight = Math.max(1, Number(port.originalHeight || port.image_height || previousHeight));
  const xRatio = finiteRatio(port.xRatio, Number(port.x ?? 0) / originalWidth);
  const yRatio = finiteRatio(port.yRatio, Number(port.y ?? 0) / originalHeight);
  const widthRatio = finiteRatio(port.widthRatio, Number(port.width ?? originalWidth * 0.024) / originalWidth);
  const heightRatio = finiteRatio(port.heightRatio, Number(port.height ?? originalHeight * 0.18) / originalHeight);
  const x = Number((xRatio * width).toFixed(2));
  const y = Number((yRatio * height).toFixed(2));
  const portWidth = Number((widthRatio * width).toFixed(2));
  const portHeight = Number((heightRatio * height).toFixed(2));
  const nextPort = {
    ...port,
    x,
    y,
    width: portWidth,
    height: portHeight,
    center_x: Number((x + portWidth / 2).toFixed(2)),
    center_y: Number((y + portHeight / 2).toFixed(2)),
    xRatio,
    yRatio,
    widthRatio,
    heightRatio,
    originalWidth: width,
    originalHeight: height
  };
  if (port.indicator_center_x !== null && port.indicator_center_x !== undefined) {
    const indicatorRatio = finiteRatio(undefined, Number(port.indicator_center_x) / originalWidth);
    nextPort.indicator_center_x = Number((indicatorRatio * width).toFixed(2));
  }
  if (port.indicator_center_y !== null && port.indicator_center_y !== undefined) {
    const indicatorRatio = finiteRatio(undefined, Number(port.indicator_center_y) / originalHeight);
    nextPort.indicator_center_y = Number((indicatorRatio * height).toFixed(2));
  }
  return nextPort;
}

function finiteRatio(value: unknown, fallback: number) {
  const number = Number(value);
  const resolved = Number.isFinite(number) ? number : fallback;
  return Number(Math.max(0, Math.min(1, resolved)).toFixed(8));
}

function selectTemplatePort(port: TemplatePort) {
  selectedTemplatePortKey.value = port.id || port.port_order;
}

function selectedTemplatePort() {
  return templatePorts.value.find((port) => (port.id || port.port_order) === selectedTemplatePortKey.value);
}

function removeTemplatePort(port: TemplatePort) {
  const key = port.id || port.port_order;
  templatePorts.value = templatePorts.value.filter((item) => (item.id || item.port_order) !== key);
  if (selectedTemplatePortKey.value === key) {
    selectedTemplatePortKey.value = templatePorts.value[0]?.id || templatePorts.value[0]?.port_order;
  }
}

function moveSelectedPort(point: { x: number; y: number }) {
  const port = selectedTemplatePort();
  if (!port) {
    ElMessage.warning('请先在图上或表格中选择一个端口');
    return;
  }
  movePort(point, port);
}

async function savePorts() {
  if (!form.id) {
    ElMessage.warning('请先保存设备模板');
    return;
  }
  const { data } = await http.put(`/device-models/${form.id}/ports`, { ports: templatePorts.value.map(portForSave) });
  selectedModel.value = data.model;
  templatePorts.value = data.ports || [];
  syncForm(data.model);
  ElMessage.success('端口坐标已保存');
}

function portForSave(port: TemplatePort) {
  const originalWidth = Number(port.originalWidth || port.image_width || frontImageWidth.value);
  const originalHeight = Number(port.originalHeight || port.image_height || frontImageHeight.value);
  const x = Number(port.x ?? 0);
  const y = Number(port.y ?? 0);
  const width = Number(port.width ?? 0);
  const height = Number(port.height ?? 0);
  return {
    id: port.id,
    port_name: port.port_name,
    port_type: port.port_type || 'RJ45',
    port_order: port.port_order,
    row_no: port.row_no,
    col_no: port.col_no,
    x,
    y,
    width,
    height,
    center_x: Number((x + width / 2).toFixed(2)),
    center_y: Number((y + height / 2).toFixed(2)),
    indicator_center_x: port.indicator_center_x,
    indicator_center_y: port.indicator_center_y,
    indicator_size: port.indicator_size,
    originalImageUrl: form.originalImageUrl || form.panel_image_url,
    rackFrontImageUrl: form.rackFrontImageUrl || form.panel_image_url,
    originalWidth,
    originalHeight,
    xRatio: ratio(x, originalWidth),
    yRatio: ratio(y, originalHeight),
    widthRatio: ratio(width, originalWidth),
    heightRatio: ratio(height, originalHeight)
  };
}

function ratio(value: number, fullSize: number) {
  if (!Number.isFinite(value) || !Number.isFinite(fullSize) || fullSize <= 0) {
    return 0;
  }
  return Number(Math.max(0, Math.min(1, value / fullSize)).toFixed(8));
}

onMounted(() => loadModels(false));
</script>

<template>
  <section class="page-block device-template-workbench">
    <div class="page-toolbar">
      <div>
        <h2>设备模板</h2>
        <p>维护 DTU、交换机、电子配线架的前面板样张和端口坐标，坐标基于当前前面板图保存</p>
      </div>
      <div class="toolbar-actions">
        <el-button :icon="Refresh" @click="loadModels()">刷新</el-button>
        <el-button type="primary" :icon="Plus" @click="beginCreate()">新建设备模板</el-button>
      </div>
    </div>

    <div class="device-template-grid">
      <aside class="device-template-list">
        <el-table :data="models" border height="520" highlight-current-row :current-row-key="selectedModelId" row-key="id" @row-click="(row: DeviceModel) => { selectedModelId = row.id; loadEditor(); }">
          <el-table-column prop="model_code" label="型号ID" width="120" />
          <el-table-column prop="name" label="设备名称" min-width="150" />
          <el-table-column label="类型" width="92">
            <template #default="{ row }">
              {{ deviceTypes.find((type) => type.value === row.device_category)?.label || row.device_category }}
            </template>
          </el-table-column>
          <el-table-column label="默认" width="72">
            <template #default="{ row }">
              <el-tag v-if="row.system_default" size="small" type="info">默认</el-tag>
            </template>
          </el-table-column>
        </el-table>
      </aside>

      <main class="device-template-detail">
        <el-form label-width="96px" class="device-template-form">
          <el-row :gutter="16">
            <el-col :span="8">
              <el-form-item label="设备类型" required>
                <el-select v-model="form.device_category" @change="onTypeChange">
                  <el-option v-for="type in deviceTypes" :key="type.value" :label="type.label" :value="type.value" />
                </el-select>
              </el-form-item>
            </el-col>
            <el-col :span="8">
              <el-form-item label="型号ID" required>
                <el-input v-model="form.model_code" placeholder="例如 switch-s" :disabled="isSystemDefault" />
              </el-form-item>
            </el-col>
            <el-col :span="8">
              <el-form-item label="厂商">
                <el-input v-model="form.vendor" placeholder="例如 系统默认 / Ruijie" />
              </el-form-item>
            </el-col>
            <el-col :span="8">
              <el-form-item label="设备名称" required>
                <el-input v-model="form.name" placeholder="例如 默认交换机" />
              </el-form-item>
            </el-col>
            <el-col :span="8">
              <el-form-item label="端口数量">
                <el-input-number v-model="form.port_count" :min="0" :max="256" />
              </el-form-item>
            </el-col>
            <el-col :span="8">
              <el-form-item label="U 高度">
                <el-input-number v-model="form.u_height" :min="1" :max="12" />
              </el-form-item>
            </el-col>
            <el-col :span="16">
              <el-form-item label="设备样张" required>
                <div class="template-upload-line">
                  <el-input v-model="form.panel_image_url" placeholder="上传后自动生成路径" readonly />
                  <el-upload :show-file-list="false" :http-request="uploadPanelImage" accept="image/*" :disabled="uploadDisabled">
                    <el-button :icon="UploadFilled" :loading="uploading" :disabled="uploadDisabled">上传样张</el-button>
                  </el-upload>
                </div>
              </el-form-item>
            </el-col>
            <el-col :span="24">
              <el-form-item label="备注">
                <el-input v-model="form.remark" type="textarea" :rows="2" />
              </el-form-item>
            </el-col>
          </el-row>
        </el-form>

        <div class="toolbar-actions template-actions">
          <el-tag v-if="isSystemDefault" type="info">系统默认模板不可删除</el-tag>
          <span v-else-if="selectedType" class="muted-text">新增样张将按 {{ selectedType.label }} + 型号ID 命名</span>
          <el-button type="primary" :icon="Select" :loading="saving" @click="saveTemplate">保存模板</el-button>
          <el-button type="danger" :icon="Delete" :loading="deleting" :disabled="!form.id || isSystemDefault" @click="deleteTemplate">删除模板</el-button>
        </div>
      </main>
    </div>
  </section>

  <section class="page-block">
    <div class="page-toolbar">
      <div>
        <h2>前面板端口坐标</h2>
      </div>
      <div class="toolbar-actions">
        <el-button :icon="MagicStick" :loading="detecting" :disabled="!form.id || !editablePanelImageUrl" @click="detectCurrentPanelImage">端口识别</el-button>
        <el-button type="primary" :icon="Select" :disabled="!form.id" @click="savePorts">保存坐标</el-button>
      </div>
    </div>

    <div class="template-editor-layout template-editor-layout--stacked">
      <DevicePortImage
        class="template-panel-editor"
        :image-url="editablePanelImageUrl"
        :image-width="frontImageWidth"
        :image-height="frontImageHeight"
        :ports="templatePorts"
        :selected-port-id="selectedTemplatePortKey"
        show-labels
        @image-load="setPanelImageSize"
        @port-click="(port) => selectTemplatePort(port as TemplatePort)"
        @image-click="moveSelectedPort"
      />
      <div class="port-coordinate-table-card">
        <div class="port-coordinate-table-scroll">
          <el-table
            class="port-coordinate-table"
            :data="templatePorts"
            border
            max-height="calc(100vh - 360px)"
            empty-text="暂无端口坐标"
            highlight-current-row
            @row-click="selectTemplatePort"
          >
            <el-table-column prop="port_name" label="端口" min-width="100" />
            <el-table-column label="X" min-width="140">
              <template #default="{ row }"><el-input-number v-model="row.x" :min="0" :max="frontImageWidth" :precision="2" /></template>
            </el-table-column>
            <el-table-column label="Y" min-width="140">
              <template #default="{ row }"><el-input-number v-model="row.y" :min="0" :max="frontImageHeight" :precision="2" /></template>
            </el-table-column>
            <el-table-column label="宽" min-width="140">
              <template #default="{ row }"><el-input-number v-model="row.width" :min="1" :max="frontImageWidth" :precision="2" /></template>
            </el-table-column>
            <el-table-column label="高" min-width="140">
              <template #default="{ row }"><el-input-number v-model="row.height" :min="1" :max="frontImageHeight" :precision="2" /></template>
            </el-table-column>
            <el-table-column label="灯 X" min-width="140">
              <template #default="{ row }"><el-input-number v-model="row.indicator_center_x" :min="0" :max="frontImageWidth" :precision="2" /></template>
            </el-table-column>
            <el-table-column label="灯 Y" min-width="140">
              <template #default="{ row }"><el-input-number v-model="row.indicator_center_y" :min="0" :max="frontImageHeight" :precision="2" /></template>
            </el-table-column>
            <el-table-column label="操作" width="96" fixed="right">
              <template #default="{ row }">
                <el-button size="small" type="danger" plain :icon="Delete" @click.stop="removeTemplatePort(row)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>
        </div>
      </div>
    </div>
  </section>
</template>
