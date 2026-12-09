<script setup lang="ts">
import { computed, nextTick, onMounted, reactive, ref } from 'vue';
import { Delete, MagicStick, Plus, Refresh, Select, UploadFilled } from '@element-plus/icons-vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import http, { listResource } from '../api/http';
import DevicePortImage from '../components/DevicePortImage.vue';
import { deviceRearImageUrl } from '../utils/devicePanelImages';
import { useAuthStore } from '../stores/auth';
import { readApiErrorMessage } from '../utils/apiError';
import { useBasicData } from '../composables/useBasicData';

type DeviceType = string;

interface DeviceModel {
  id?: number;
  brand_id?: number;
  vendor?: string;
  model_code?: string;
  device_category?: DeviceType | string;
  panel_image_url?: string;
  panel_rear_image_url?: string | null;
  originalImageUrl?: string;
  rackFrontImageUrl?: string;
  port_count?: number;
  u_height?: number;
  panel_layout?: string;
  standard_width?: number;
  standard_height?: number;
  system_default?: boolean;
  remark?: string;
  configuration_status?: 'DRAFT' | 'READY';
  version?: number;
  brand_code?: string;
  brand_name?: string;
  device_count?: number;
}

interface DeviceBrand {
  id: number;
  code: string;
  name: string;
}

interface DefaultPanelSample {
  label: string;
  deviceType: DeviceType;
  uHeight: number;
  imageUrl: string;
  width: number;
  height: number;
}

interface TemplatePort {
  id?: number;
  port_name?: string;
  port_type?: string | null;
  port_purpose?: string;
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

const deviceCatalog = useBasicData('device-types');
const portCatalog = useBasicData('port-types');
const specialized = new Set(['DTU', 'ELECTRONIC_PATCH_PANEL', 'SWITCH', 'CABLE_MANAGER']);
const modelDefaults: Record<string, { layout: string; portCount: number }> = {
  DTU: { layout: 'DTU_RACK_1U', portCount: 4 },
  ELECTRONIC_PATCH_PANEL: { layout: 'ELECTRONIC_PATCH_24', portCount: 24 },
  SWITCH: { layout: 'SWITCH_24_4', portCount: 28 },
  CABLE_MANAGER: { layout: 'CABLE_MANAGER', portCount: 0 }
};
const portPurposes = [
  { value: 'BUSINESS', label: '业务' }, { value: 'MANAGEMENT', label: '管理' },
  { value: 'CONSOLE', label: 'Console' }, { value: 'CONTROL', label: '控制' },
  { value: 'POWER', label: '电源' }, { value: 'OTHER', label: '其他' }, { value: 'UNKNOWN', label: '待核对' }
];

function defaultsFor(type: string) {
  return modelDefaults[type] || { layout: 'GENERIC', portCount: 0 };
}

const RACK_FRONT_WIDTH = 1000;
const RACK_FRONT_HEIGHT = 120;

const models = ref<DeviceModel[]>([]);
const brands = ref<DeviceBrand[]>([]);
const defaultPanelSamples = ref<DefaultPanelSample[]>([]);
const auth = useAuthStore();
const selectedModelId = ref<number>();
const selectedModel = ref<DeviceModel>();
const templatePorts = ref<TemplatePort[]>([]);
const removedPortIds = ref<number[]>([]);
const selectedTemplatePortKey = ref<string | number>();
const editingPortKey = ref<string | number>();
const editingPortName = ref('');
const portNameInput = ref<any>();
const portsSaving = ref(false);
const uploading = ref(false);
const rearUploading = ref(false);
const panelSide = ref<'front' | 'rear'>('front');
const detecting = ref(false);
const createDialogVisible = ref(false);
const createSaving = ref(false);

const form = reactive<DeviceModel>({
  device_category: 'SWITCH',
  model_code: '',
  vendor: '',
  panel_image_url: '',
  port_count: 24,
  u_height: 1,
  panel_layout: 'SWITCH_24_4',
  remark: ''
});

const createForm = reactive({
  brand_id: undefined as number | undefined,
  model_code: '',
  device_category: 'SWITCH' as DeviceType,
  port_count: 24,
  u_height: 1,
  panel_layout: 'SWITCH_24_4',
  remark: ''
});

const currentRole = computed(() => String(auth.user?.role || '').toUpperCase());
const canManageModel = computed(() => ['SUPER_ADMIN', 'ADMIN'].includes(currentRole.value));
const canConfigurePanel = computed(() => ['SUPER_ADMIN', 'ADMIN', 'OPERATOR'].includes(currentRole.value));
const canOperate = canConfigurePanel;
const isCableManager = computed(() => form.device_category === 'CABLE_MANAGER');
const selectedType = computed(() => deviceCatalog.entries.value.find((type) => type.code === form.device_category));
const isSpecialized = computed(() => specialized.has(form.device_category || ''));
const canConfigurePorts = computed(() => !isCableManager.value && selectedType.value?.supports_ports !== false);
const createType = computed(() => deviceCatalog.entries.value.find((type) => type.code === createForm.device_category));
const uploadDisabled = computed(() => !canConfigurePanel.value || !form.id || uploading.value);
const rearImageUrl = computed(() => deviceRearImageUrl(form.device_category, form.panel_rear_image_url));
const editablePanelImageUrl = computed(() => form.originalImageUrl || form.panel_image_url || '');
const frontImageWidth = computed(() => Math.max(1, Number(form.standard_width || selectedModel.value?.standard_width || templatePorts.value[0]?.originalWidth || templatePorts.value[0]?.image_width || RACK_FRONT_WIDTH)));
const frontImageHeight = computed(() => Math.max(1, Number(form.standard_height || selectedModel.value?.standard_height || templatePorts.value[0]?.originalHeight || templatePorts.value[0]?.image_height || RACK_FRONT_HEIGHT * Number(form.u_height || 1))));
const matchingDefaultSamples = computed(() => defaultPanelSamples.value.filter((sample) => (
  sample.deviceType === form.device_category && sample.uHeight === Number(form.u_height || 1)
)));

function resetForm(type: DeviceType = 'SWITCH') {
  const meta = defaultsFor(type);
  Object.assign(form, {
    id: undefined,
    brand_id: undefined,
    vendor: '',
    model_code: '',
    device_category: type,
    panel_image_url: '',
    panel_rear_image_url: null,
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
  removedPortIds.value = [];
}

function syncForm(model: DeviceModel) {
  Object.assign(form, {
    id: model.id,
    brand_id: model.brand_id,
    vendor: model.vendor || '',
    model_code: model.model_code || '',
    device_category: model.device_category || 'SWITCH',
    panel_image_url: model.panel_image_url || '',
    panel_rear_image_url: model.panel_rear_image_url,
    originalImageUrl: model.originalImageUrl || model.panel_image_url || '',
    rackFrontImageUrl: model.rackFrontImageUrl || model.panel_image_url || '',
    port_count: Number(model.port_count ?? 24),
    u_height: Number(model.u_height || 1),
    panel_layout: model.panel_layout || 'AUTO',
    standard_width: Number(model.standard_width || RACK_FRONT_WIDTH),
    standard_height: Number(model.standard_height || RACK_FRONT_HEIGHT),
    system_default: Boolean(model.system_default),
    remark: model.remark || '',
    configuration_status: model.configuration_status || 'DRAFT',
    version: Number(model.version || 0),
    brand_code: model.brand_code,
    brand_name: model.brand_name,
    device_count: Number(model.device_count || 0)
  });
}

async function loadModels(keepSelection = true) {
  const { data } = await http.get('/device-model-management/models');
  models.value = data.records || [];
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

async function loadBrands() {
  const data = await listResource<DeviceBrand>('/system/device-brands', 1, 200);
  brands.value = data.records;
}

async function loadDefaultPanelSamples() {
  const { data } = await http.get('/device-models/supported-types');
  defaultPanelSamples.value = data.samples || [];
}

async function loadEditor() {
  const modelId = selectedModelId.value;
  if (!modelId) return;
  const { data } = await http.get(`/device-models/${modelId}/visual-editor`);
  if (modelId !== selectedModelId.value) return;
  selectedModel.value = data.model;
  templatePorts.value = data.ports || [];
  removedPortIds.value = [];
  selectedTemplatePortKey.value = templatePorts.value[0]?.id || templatePorts.value[0]?.port_order;
  syncForm(data.model);
}

function onTypeChange(value: DeviceType) {
  const meta = defaultsFor(value);
  form.port_count = meta.portCount;
  form.panel_layout = meta.layout;
  if (value === 'CABLE_MANAGER' || selectedModel.value?.device_category === 'CABLE_MANAGER') clearPanelPreview();
  onHeightChange();
}

function onHeightChange() {
  form.standard_width = RACK_FRONT_WIDTH;
  form.standard_height = RACK_FRONT_HEIGHT * Number(form.u_height || 1);
  if (form.panel_image_url?.startsWith('/device-panels/') && !matchingDefaultSamples.value.some((sample) => sample.imageUrl === form.panel_image_url)) {
    clearPanelPreview();
  }
}

function clearPanelPreview() {
  removedPortIds.value = Array.from(new Set([
    ...removedPortIds.value,
    ...templatePorts.value.map((port) => Number(port.id)).filter((id) => Number.isFinite(id) && id > 0)
  ]));
  form.panel_image_url = '';
  form.originalImageUrl = '';
  form.rackFrontImageUrl = '';
  templatePorts.value = [];
}

function selectDefaultSample(imageUrl: string) {
  const sample = matchingDefaultSamples.value.find((item) => item.imageUrl === imageUrl);
  if (!sample) return;
  form.panel_image_url = sample.imageUrl;
  form.originalImageUrl = sample.imageUrl;
  form.rackFrontImageUrl = sample.imageUrl;
  form.standard_width = sample.width;
  form.standard_height = sample.height;
  ElMessage.success(`已选择默认样张：${sample.label}`);
}

function openCreateDialog() {
  Object.assign(createForm, {
    brand_id: brands.value[0]?.id,
    model_code: '',
    device_category: 'SWITCH',
    port_count: 24,
    u_height: 1,
    panel_layout: 'SWITCH_24_4',
    remark: ''
  });
  createDialogVisible.value = true;
}

function onCreateTypeChange(value: DeviceType) {
  const meta = defaultsFor(value);
  createForm.port_count = meta.portCount;
  createForm.panel_layout = meta.layout;
}

async function createModel() {
  if (!createForm.brand_id) {
    ElMessage.warning('请选择设备品牌');
    return;
  }
  if (!createForm.model_code.trim()) {
    ElMessage.warning('请输入设备型号');
    return;
  }
  createSaving.value = true;
  try {
    const { data } = await http.post('/device-model-management/models', createForm);
    createDialogVisible.value = false;
    selectedModelId.value = Number(data.id);
    await loadModels(true);
    ElMessage.success(createForm.device_category === 'CABLE_MANAGER' ? '型号基础资料已创建，请选择或上传样张后保存完成' : '型号基础资料已创建，请继续上传样张、识别并保存端口');
  } catch (error) {
    ElMessage.error(resolveOperationError(error, '设备型号创建失败'));
  } finally {
    createSaving.value = false;
  }
}

function validateTemplate() {
  if (!form.id) {
    ElMessage.warning('请从设备型号管理中选择设备型号');
    return false;
  }
  if (!form.brand_id) {
    ElMessage.warning('请选择设备品牌');
    return false;
  }
  if (!form.device_category) {
    ElMessage.warning('请选择设备类型');
    return false;
  }
  if (!form.model_code?.trim()) {
    ElMessage.warning('请输入型号ID');
    return false;
  }
  if ((isSpecialized.value || templatePorts.value.length > 0) && !form.panel_image_url?.trim()) {
    ElMessage.warning('请上传设备样张');
    return false;
  }
  if (canConfigurePorts.value && ((isSpecialized.value && templatePorts.value.length < 1) || templatePorts.value.length > 256)) {
    ElMessage.warning('请确认1到256个有效端口后再保存');
    return false;
  }
  return true;
}

function resolveRecognitionError(error: unknown) {
  const message = error instanceof Error ? error.message : '';
  const errorCode = (error as { code?: string })?.code;
  if (errorCode === 'ECONNABORTED') {
    return '端口识别请求超时，请检查网络后重试；已上传的样张无需重新上传';
  }
  if (errorCode === 'ERR_NETWORK') {
    return '端口识别连接被网络代理或防火墙中断，请检查代理旁路规则后重试';
  }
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

function resolveOperationError(error: unknown, fallback: string) {
  return readApiErrorMessage(error, fallback);
}

async function uploadPanelImage(options: any) {
  if (uploadDisabled.value) {
    ElMessage.warning('请先从设备型号管理中选择设备型号');
    options.onError?.(new Error('missing model code'));
    return;
  }
  uploading.value = true;
  try {
    const formData = new FormData();
    formData.append('file', options.file);
    const { data } = await http.post('/device-models/panel-image', formData, {
      params: { modelId: form.id },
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
    ElMessage.error(resolveOperationError(error, '设备样张上传失败'));
  } finally {
    uploading.value = false;
  }
}

async function uploadRearImage({ file }: { file: File }) {
  const modelId = form.id;
  if (!modelId || modelId !== selectedModelId.value || !canConfigurePanel.value || portsSaving.value || rearUploading.value) return;
  rearUploading.value = true;
  try {
    const body = new FormData();
    body.append('file', file);
    body.append('expectedVersion', String(form.version || 0));
    const { data } = await http.put(`/device-model-management/models/${modelId}/rear-image`, body);
    const model = models.value.find((item) => item.id === modelId);
    if (model) Object.assign(model, data);
    if (form.id === modelId && selectedModelId.value === modelId) {
      form.panel_rear_image_url = data.panel_rear_image_url;
      form.version = data.version;
    }
    ElMessage.success('背面样张已更新');
  } catch (error) {
    ElMessage.error(resolveOperationError(error, '背面样张上传失败'));
  } finally {
    rearUploading.value = false;
  }
}

async function detectCurrentPanelImage() {
  if (!canOperate.value) {
    ElMessage.warning('当前账号没有执行端口识别的权限');
    return;
  }
  if (!form.id) {
    ElMessage.warning('请先选择设备型号');
    return;
  }
  if (!editablePanelImageUrl.value) {
    ElMessage.warning('请先上传或选择设备样张');
    return;
  }
  detecting.value = true;
  try {
    const imageUrl = editablePanelImageUrl.value;
    let data: Record<string, any>;
    if (imageUrl.startsWith('/uploads/device-panels/')) {
      const response = await http.post(`/device-models/${form.id}/ports/detect`, { imageUrl }, {
        params: { save: false },
        timeout: 120000
      });
      data = response.data;
    } else {
      const imageResponse = await fetch(imageUrl, { credentials: 'same-origin', cache: 'no-store' });
      if (!imageResponse.ok) {
        throw new Error(`panel image fetch failed: ${imageResponse.status}`);
      }
      const blob = await imageResponse.blob();
      const contentType = imageResponse.headers.get('content-type') || blob.type || '';
      if (!contentType.toLowerCase().startsWith('image/')) {
        throw new Error(`panel image content type invalid: ${contentType || 'unknown'}`);
      }
      const imageData = await blobToDataUrl(blob);
      const detectResponse = await http.post(`/device-models/${form.id}/ports/detect`, { imageUrl, imageData }, {
        params: { save: false },
        timeout: 120000
      });
      data = detectResponse.data;
    }
    const existingPorts = [...templatePorts.value].sort(
      (left, right) => Number(left.port_order || 0) - Number(right.port_order || 0)
    );
    const detectedPorts = (data.ports || []).map((port: Record<string, any>, index: number) => ({
      // Recognition is a preview. Reuse the stable template-port identity by order;
      // the final atomic save updates coordinates without breaking instance-port links.
      id: existingPorts[index]?.id,
      port_name: String(port.port || `P${index + 1}`),
      port_type: String(port.type || 'RJ45'),
      port_purpose: existingPorts[index]?.port_purpose || 'UNKNOWN',
      port_order: index + 1,
      row_no: Number(port.row || 1),
      col_no: index + 1,
      x: Number(port.x || 0),
      y: Number(port.y || 0),
      width: Number(port.width || 1),
      height: Number(port.height || 1),
      center_x: Number(port.center_x || 0),
      center_y: Number(port.center_y || 0),
      originalWidth: frontImageWidth.value,
      originalHeight: frontImageHeight.value
    }));
    const retainedIds = new Set(detectedPorts.map((port: TemplatePort) => port.id).filter(Boolean).map(Number));
    existingPorts.forEach((port) => {
      if (port.id && !retainedIds.has(Number(port.id)) && !removedPortIds.value.includes(Number(port.id))) {
        removedPortIds.value.push(Number(port.id));
      }
    });
    templatePorts.value = detectedPorts;
    selectedTemplatePortKey.value = templatePorts.value[0]?.port_order;
    ElMessage.success(`已识别 ${data.detected || 0} 个端口，请调整坐标后点击保存`);
  } catch (error) {
    ElMessage.error(resolveRecognitionError(error));
  } finally {
    detecting.value = false;
  }
}

function blobToDataUrl(blob: Blob) {
  return new Promise<string>((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => typeof reader.result === 'string'
      ? resolve(reader.result)
      : reject(new Error('panel image data conversion failed'));
    reader.onerror = () => reject(reader.error || new Error('panel image data conversion failed'));
    reader.readAsDataURL(blob);
  });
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

function portKey(port: TemplatePort) {
  return port.id ?? port.port_order ?? port.port_name ?? '';
}

function beginPortNameEdit(port: TemplatePort) {
  if (!canOperate.value) {
    ElMessage.warning('当前账号没有编辑端口名称的权限');
    return;
  }
  selectTemplatePort(port);
  editingPortKey.value = portKey(port);
  editingPortName.value = String(port.port_name || '').trim();
  void nextTick(() => {
    portNameInput.value?.focus?.();
    portNameInput.value?.select?.();
  });
}

function commitPortNameEdit(port: TemplatePort) {
  if (String(editingPortKey.value) !== String(portKey(port))) return;
  const name = editingPortName.value.trim();
  if (!name) {
    ElMessage.warning('端口名称不能为空');
    void nextTick(() => portNameInput.value?.focus?.());
    return;
  }
  port.port_name = name;
  editingPortKey.value = undefined;
  editingPortName.value = '';
}

function cancelPortNameEdit() {
  editingPortKey.value = undefined;
  editingPortName.value = '';
}

function isEditingPort(port: TemplatePort) {
  return editingPortKey.value !== undefined && String(editingPortKey.value) === String(portKey(port));
}

function selectedTemplatePort() {
  return templatePorts.value.find((port) => (port.id || port.port_order) === selectedTemplatePortKey.value);
}

function removeTemplatePort(port: TemplatePort, rowIndex: number) {
  if (!canOperate.value) {
    return;
  }
  if (rowIndex < 0 || rowIndex >= templatePorts.value.length || templatePorts.value[rowIndex] !== port) return;
  const key = port.id || port.port_order;
  templatePorts.value.splice(rowIndex, 1);
  if (port.id && !removedPortIds.value.includes(Number(port.id))) {
    removedPortIds.value.push(Number(port.id));
  }
  if (selectedTemplatePortKey.value === key) {
    selectedTemplatePortKey.value = templatePorts.value[0]?.id || templatePorts.value[0]?.port_order;
  }
}

function addTemplatePort() {
  if (!canOperate.value) return;
  const portOrder = Math.max(0, ...templatePorts.value.map((port) => Number(port.port_order || 0))) + 1;
  const width = Number((frontImageWidth.value * 0.024).toFixed(2));
  const height = Number((frontImageHeight.value * 0.18).toFixed(2));
  templatePorts.value.push({
    port_name: `P${portOrder}`,
    port_type: 'RJ45',
    port_purpose: 'UNKNOWN',
    port_order: portOrder,
    row_no: 1,
    col_no: portOrder,
    x: 0,
    y: 0,
    width,
    height,
    center_x: width / 2,
    center_y: height / 2,
    originalWidth: frontImageWidth.value,
    originalHeight: frontImageHeight.value,
    xRatio: 0,
    yRatio: 0,
    widthRatio: ratio(width, frontImageWidth.value),
    heightRatio: ratio(height, frontImageHeight.value)
  });
  selectedTemplatePortKey.value = portOrder;
}

function moveSelectedPort(point: { x: number; y: number }) {
  if (isCableManager.value) return;
  if (!canOperate.value) {
    return;
  }
  const port = selectedTemplatePort();
  if (!port) {
    ElMessage.warning('请先在图上或表格中选择一个端口');
    return;
  }
  movePort(point, port);
}

async function savePorts() {
  if (!canOperate.value) {
    ElMessage.warning('当前账号没有保存端口配置的权限');
    return;
  }
  if (!form.id) {
    ElMessage.warning('请先选择设备型号');
    return;
  }
  if (!validateTemplate()) {
    return;
  }
  portsSaving.value = true;
  try {
    const endpoint = canManageModel.value
      ? `/device-model-management/models/${form.id}/configuration`
      : `/device-model-management/models/${form.id}/panel-configuration`;
    await http.put(endpoint, {
      expectedVersion: Number(form.version || 0),
      brand_id: form.brand_id,
      model_code: form.model_code,
      device_category: form.device_category,
      panel_image_url: form.panel_image_url,
      // The value entered when creating a draft is only a preset. The confirmed
      // port list is authoritative when the model is completed.
      port_count: templatePorts.value.length,
      u_height: form.u_height,
      panel_layout: form.panel_layout,
      standard_width: frontImageWidth.value,
      standard_height: frontImageHeight.value,
      remark: form.remark,
      removed_port_ids: removedPortIds.value.filter((id) => !templatePorts.value.some((port) => Number(port.id) === id)),
      ports: templatePorts.value.map(portForSave)
    });
    cancelPortNameEdit();
    await loadModels(true);
    ElMessage.success(isCableManager.value ? '理线架型号与样张已保存并完成' : '设备型号与端口配置已保存并完成');
  } catch (error) {
    ElMessage.error(resolveOperationError(error, '设备型号与端口配置保存失败'));
  } finally {
    portsSaving.value = false;
  }
}

async function deleteCurrentModel() {
  if (!form.id || !canOperate.value) return;
  try {
    await ElMessageBox.confirm(`确认删除设备型号“${form.model_code}”吗？`, '删除设备型号', {
      type: 'warning',
      confirmButtonText: '删除',
      cancelButtonText: '取消'
    });
    await http.delete(`/device-model-management/models/${form.id}`);
    selectedModelId.value = undefined;
    await loadModels(false);
    ElMessage.success('设备型号已删除');
  } catch (error: any) {
    if (error === 'cancel' || error === 'close') return;
    ElMessage.error(resolveOperationError(error, '设备型号删除失败'));
  }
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
    port_type: port.port_type ?? null,
    port_purpose: port.port_purpose,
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

onMounted(async () => {
  await Promise.all([loadBrands(), loadDefaultPanelSamples()]);
  await loadModels(false);
});
</script>

<template>
  <section class="page-block device-template-workbench">
    <div class="page-toolbar">
      <div>
        <h2>设备型号列表</h2>
        <p>维护设备型号、正背面样张和正面端口</p>
      </div>
      <div class="toolbar-actions">
        <el-button :icon="Refresh" @click="loadModels()">刷新</el-button>
        <el-button v-if="canManageModel" type="primary" :icon="Plus" @click="openCreateDialog">新增型号</el-button>
      </div>
    </div>

    <div class="device-template-grid">
      <aside class="device-template-list">
        <el-table :data="models" border height="360" highlight-current-row :current-row-key="selectedModelId" row-key="id" @row-click="(row: DeviceModel) => { selectedModelId = row.id; loadEditor(); }">
          <el-table-column prop="model_code" label="设备型号" min-width="140" />
          <el-table-column prop="brand_name" label="品牌" min-width="110" />
          <el-table-column label="类型" width="92">
            <template #default="{ row }">
              {{ deviceCatalog.label(row.device_category) }}
            </template>
          </el-table-column>
          <el-table-column label="端口数量" width="96">
            <template #default="{ row }">
              {{ row.port_count || 0 }}
            </template>
          </el-table-column>
          <el-table-column label="设备高度" width="96">
            <template #default="{ row }">{{ Number(row.u_height || 1) }}U</template>
          </el-table-column>
          <el-table-column label="状态" width="88">
            <template #default="{ row }">
              <el-tag v-if="row.configuration_status === 'READY'" size="small" type="success">已完成</el-tag>
              <el-tag v-else size="small" type="warning">待配置</el-tag>
            </template>
          </el-table-column>
        </el-table>
      </aside>

      <main class="device-template-detail">
        <el-form label-width="96px" class="device-template-form">
          <el-row :gutter="16">
            <el-col :span="8">
              <el-form-item label="设备型号" required>
                <el-input v-model="form.model_code" maxlength="128" :disabled="!canManageModel" />
              </el-form-item>
            </el-col>
            <el-col :span="8">
              <el-form-item label="设备类型" required>
                <el-select v-model="form.device_category" :disabled="!canManageModel" @change="onTypeChange">
                  <el-option v-for="type in deviceCatalog.options(form.device_category)" :key="type.code" :label="type.name" :value="type.code" :disabled="!type.enabled" />
                </el-select>
              </el-form-item>
            </el-col>
            <el-col :span="8">
              <el-form-item label="设备品牌" required>
                <el-select v-model="form.brand_id" filterable :disabled="!canManageModel" placeholder="请选择品牌">
                  <el-option v-for="brand in brands" :key="brand.id" :label="`${brand.code} / ${brand.name}`" :value="brand.id" />
                </el-select>
              </el-form-item>
            </el-col>
            <el-col v-if="canConfigurePorts" :span="8">
              <el-form-item label="端口数量">
                <el-input-number v-model="form.port_count" :min="1" :max="256" disabled />
              </el-form-item>
            </el-col>
            <el-col :span="8">
              <el-form-item label="设备高度">
                <el-input-number v-model="form.u_height" :min="1" :max="isSpecialized ? 2 : 42" :disabled="!canManageModel" @change="onHeightChange" />
              </el-form-item>
            </el-col>
            <el-col :span="8">
              <el-form-item label="配置状态">
                <el-tag :type="form.configuration_status === 'READY' ? 'success' : 'warning'">
                  {{ form.configuration_status === 'READY' ? '已完成' : '待配置' }}
                </el-tag>
              </el-form-item>
            </el-col>
            <el-col v-show="panelSide === 'front'" :span="16">
              <el-form-item label="正面样张" required>
                <div class="template-upload-line">
                  <el-input v-model="form.panel_image_url" placeholder="上传后自动生成路径" readonly />
                  <el-select
                    :model-value="matchingDefaultSamples.some((sample) => sample.imageUrl === form.panel_image_url) ? form.panel_image_url : ''"
                    placeholder="选择默认样张"
                    :disabled="!canConfigurePanel || !form.id || matchingDefaultSamples.length === 0"
                    @change="selectDefaultSample"
                  >
                    <el-option v-for="sample in matchingDefaultSamples" :key="sample.imageUrl" :label="sample.label" :value="sample.imageUrl" />
                  </el-select>
                  <el-upload :show-file-list="false" :http-request="uploadPanelImage" accept="image/*" :disabled="uploadDisabled">
                    <el-button :icon="UploadFilled" :loading="uploading" :disabled="uploadDisabled">上传样张</el-button>
                  </el-upload>
                </div>
              </el-form-item>
            </el-col>
          </el-row>
        </el-form>

        <div class="toolbar-actions template-actions">
          <span v-if="selectedType" class="muted-text">
            当前类型：{{ selectedType.name }}；{{ isCableManager ? '理线架仅占U位，保存样张即可完成型号，无需端口识别' : '只有完成端口确认的型号才可分配给设备' }}
          </span>
          <el-button v-if="canManageModel && !form.system_default" type="danger" plain :icon="Delete" :disabled="!form.id" @click="deleteCurrentModel">删除型号</el-button>
        </div>
      </main>
    </div>
  </section>

  <section class="page-block">
    <div class="page-toolbar">
      <el-radio-group v-model="panelSide" aria-label="设备面板">
        <el-radio-button value="front">正面</el-radio-button>
        <el-radio-button value="rear">背面</el-radio-button>
      </el-radio-group>
      <el-upload
        v-if="panelSide === 'rear' && canConfigurePanel"
        :show-file-list="false"
        :http-request="uploadRearImage"
        accept=".png,.jpg,.jpeg"
        :disabled="!form.id || portsSaving || rearUploading"
      >
        <el-button :icon="UploadFilled" :loading="rearUploading" :disabled="!form.id || portsSaving || rearUploading">
          上传背面样张
        </el-button>
      </el-upload>
    </div>
    <div v-if="panelSide === 'rear'" class="rear-panel-preview">
      <img v-if="form.id && rearImageUrl" :src="rearImageUrl" alt="设备背面样张" />
      <el-empty v-else description="请选择设备型号" />
    </div>
    <div v-show="panelSide === 'front'" class="page-toolbar">
      <div>
        <h2 v-if="isCableManager">理线架样张</h2>
        <h2 v-else>端口识别</h2>
        <p v-if="isCableManager">理线架不配置端口，仅按型号高度占用机柜U位；2U型号需上传对应样张。</p>
        <p v-else>识别设备样张中的端口坐标和名称，可双击图片端口或表格端口名称编辑，确认后统一保存</p>
      </div>
      <div class="toolbar-actions">
        <el-button v-if="canOperate && canConfigurePorts && isSpecialized" :icon="MagicStick" :loading="detecting" :disabled="!form.id || !editablePanelImageUrl" @click="detectCurrentPanelImage">识别端口</el-button>
        <el-button v-if="canOperate && canConfigurePorts" :icon="Plus" :disabled="!form.id" @click="addTemplatePort">新增端口</el-button>
        <el-button v-if="canOperate" type="primary" :icon="Select" :loading="portsSaving" :disabled="!form.id || portsSaving || rearUploading" @click="savePorts">保存并完成型号</el-button>
      </div>
    </div>

    <div v-show="panelSide === 'front'" class="template-editor-layout template-editor-layout--stacked">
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
        @port-dblclick="(port) => beginPortNameEdit(port as TemplatePort)"
        @image-click="moveSelectedPort"
      />
      <div v-if="canConfigurePorts" class="port-coordinate-table-card">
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
            <el-table-column prop="port_name" label="端口" min-width="120">
              <template #default="{ row }">
                <el-input
                  v-if="isEditingPort(row)"
                  ref="portNameInput"
                  v-model="editingPortName"
                  size="small"
                  maxlength="32"
                  @click.stop
                  @blur="commitPortNameEdit(row)"
                  @keyup.enter="commitPortNameEdit(row)"
                  @keyup.esc="cancelPortNameEdit"
                />
                <button
                  v-else
                  type="button"
                  class="port-name-cell"
                  :class="{ 'is-editable': canOperate }"
                  :title="canOperate ? '双击编辑端口名称' : ''"
                  @dblclick.stop="beginPortNameEdit(row)"
                >
                  {{ row.port_name || '-' }}
                </button>
              </template>
            </el-table-column>
            <el-table-column label="端口类型" min-width="130">
              <template #default="{ row }">
                <el-select v-model="row.port_type" filterable placeholder="未确认" :disabled="!canOperate || portCatalog.error.value">
                  <el-option v-for="option in portCatalog.options(row.port_type)" :key="option.code" :label="option.name" :value="option.code" :disabled="!option.enabled" />
                </el-select>
              </template>
            </el-table-column>
            <el-table-column label="用途" min-width="130">
              <template #default="{ row }">
                <el-select v-model="row.port_purpose" placeholder="待核对" :disabled="!canOperate">
                  <el-option v-for="option in portPurposes" :key="option.value" v-bind="option" />
                </el-select>
              </template>
            </el-table-column>
            <el-table-column label="X" min-width="140">
              <template #default="{ row }"><el-input-number v-model="row.x" :min="0" :max="frontImageWidth" :precision="2" :disabled="!canOperate" /></template>
            </el-table-column>
            <el-table-column label="Y" min-width="140">
              <template #default="{ row }"><el-input-number v-model="row.y" :min="0" :max="frontImageHeight" :precision="2" :disabled="!canOperate" /></template>
            </el-table-column>
            <el-table-column label="宽" min-width="140">
              <template #default="{ row }"><el-input-number v-model="row.width" :min="1" :max="frontImageWidth" :precision="2" :disabled="!canOperate" /></template>
            </el-table-column>
            <el-table-column label="高" min-width="140">
              <template #default="{ row }"><el-input-number v-model="row.height" :min="1" :max="frontImageHeight" :precision="2" :disabled="!canOperate" /></template>
            </el-table-column>
            <el-table-column label="灯 X" min-width="140">
              <template #default="{ row }"><el-input-number v-model="row.indicator_center_x" :min="0" :max="frontImageWidth" :precision="2" :disabled="!canOperate" /></template>
            </el-table-column>
            <el-table-column label="灯 Y" min-width="140">
              <template #default="{ row }"><el-input-number v-model="row.indicator_center_y" :min="0" :max="frontImageHeight" :precision="2" :disabled="!canOperate" /></template>
            </el-table-column>
            <el-table-column label="操作" width="96" fixed="right">
              <template #default="{ row, $index }">
                <el-button v-if="canOperate" size="small" type="danger" plain :icon="Delete" @click.stop="removeTemplatePort(row, $index)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>
        </div>
      </div>
    </div>
  </section>

  <el-dialog v-model="createDialogVisible" title="新增设备型号" width="560px" destroy-on-close>
    <el-form label-width="96px">
      <el-form-item label="设备类型" required>
        <el-select v-model="createForm.device_category" @change="onCreateTypeChange">
          <el-option v-for="type in deviceCatalog.options()" :key="type.code" :label="type.name" :value="type.code" />
        </el-select>
      </el-form-item>
      <el-form-item label="设备品牌" required>
        <el-select v-model="createForm.brand_id" filterable placeholder="请选择设备品牌">
          <el-option v-for="brand in brands" :key="brand.id" :label="`${brand.code} / ${brand.name}`" :value="brand.id" />
        </el-select>
      </el-form-item>
      <el-form-item label="设备型号" required>
        <el-input v-model="createForm.model_code" maxlength="128" placeholder="请输入型号编码" />
      </el-form-item>
      <el-form-item v-if="createType?.supports_ports" label="端口数量预设" required>
        <div>
          <el-input-number v-model="createForm.port_count" :min="specialized.has(createForm.device_category) ? 1 : 0" :max="256" />
          <div class="field-tip">仅用于创建待配置草稿，不限制识别数量；最终数量以“保存并完成型号”时确认的端口列表为准。</div>
        </div>
      </el-form-item>
      <el-form-item label="设备高度" required>
        <el-input-number v-model="createForm.u_height" :min="1" :max="specialized.has(createForm.device_category) ? 2 : 42" />
      </el-form-item>
      <el-form-item label="备注">
        <el-input v-model="createForm.remark" type="textarea" maxlength="500" show-word-limit />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="createDialogVisible = false">取消</el-button>
      <el-button type="primary" :loading="createSaving" @click="createModel">创建并配置端口</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.rear-panel-preview {
  padding: 16px;
  border-radius: var(--el-border-radius-base);
  background: var(--spp-canvas);
}

.rear-panel-preview img {
  display: block;
  max-width: 100%;
  max-height: 280px;
  margin-inline: auto;
  object-fit: contain;
}

.field-tip {
  margin-top: 5px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
  line-height: 1.55;
}

.port-name-cell {
  width: 100%;
  padding: 6px 8px;
  border: 1px solid transparent;
  border-radius: 4px;
  background: transparent;
  color: inherit;
  font: inherit;
  text-align: left;
}

.port-name-cell.is-editable {
  cursor: text;
}

.port-name-cell.is-editable:hover {
  border-color: var(--el-color-primary-light-5);
  background: var(--el-color-primary-light-9);
}
</style>
