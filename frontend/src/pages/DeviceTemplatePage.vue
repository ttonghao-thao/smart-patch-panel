<script setup lang="ts">
import PanelModelFields from '../components/PanelModelFields.vue';
import { isPanelModel, panelModelLabel } from '../utils/panelModel';
import { portPurposes } from '../utils/portOverview';
import { computed, nextTick, onMounted, reactive, ref, watch } from 'vue';
import { Crop, Delete, MagicStick, Plus, Refresh, Select, UploadFilled, ZoomIn, ZoomOut } from '@element-plus/icons-vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import http, { listResource } from '../api/http';
import DevicePortImage, { type DeviceImageBox } from '../components/DevicePortImage.vue';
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
  device_category?: DeviceType;
  panel_medium?: string;
  panel_referenced?: boolean;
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
  needsPosition?: boolean;
}

type ImageSize = { width: number; height: number };
type DetectedPort = DeviceImageBox & { port: string; type: string; row: number };
interface PortDetection {
  ports: DetectedPort[];
  imageWidth?: number;
  imageHeight?: number;
  calibrated?: boolean;
}

const deviceCatalog = useBasicData('device-types');
const portCatalog = useBasicData('port-types');
const specialized = new Set(['DTU', 'ELECTRONIC_PATCH_PANEL', 'SWITCH', 'CABLE_MANAGER']);
const modelDefaults: Record<string, { layout: string; portCount: number }> = {
  DTU: { layout: 'DTU_RACK_1U', portCount: 4 },
  PASSIVE_PATCH_PANEL: { layout: 'GENERIC', portCount: 24 },
  ELECTRONIC_PATCH_PANEL: { layout: 'ELECTRONIC_PATCH_24', portCount: 24 },
  SWITCH: { layout: 'SWITCH_24_4', portCount: 28 },
  CABLE_MANAGER: { layout: 'CABLE_MANAGER', portCount: 0 }
};
function defaultsFor(type: string) {
  return modelDefaults[type] || { layout: 'GENERIC', portCount: 0 };
}

const RACK_FRONT_WIDTH = 1000;
const RACK_FRONT_HEIGHT = 120;
const MAX_PORTS = 256;

const models = ref<DeviceModel[]>([]);
const brands = ref<DeviceBrand[]>([]);
const defaultPanelSamples = ref<DefaultPanelSample[]>([]);
const sampleFormat = reactive({ width: 3200, heightPerU: 300, uHeights: [1, 2, 4] });
const auth = useAuthStore();
const selectedModelId = ref<number>();
const selectedModel = ref<DeviceModel>();
const templatePorts = ref<TemplatePort[]>([]);
const removedPortIds = ref<number[]>([]);
const selectedTemplatePortKey = ref<string>();
const editingPortKey = ref<string>();
const editingPortName = ref('');
const portNameInput = ref<any>();
const portsSaving = ref(false);
const uploading = ref(false);
const rearUploading = ref(false);
const panelSide = ref<'front' | 'rear'>('front');
const detecting = ref(false);
const editorLoading = ref(false);
const drawingMode = ref<'add' | 'redraw'>();
const zoomed = ref(false);
const loadedPanel = ref<(ImageSize & { url: string })>();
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
  panel_medium: undefined as string | undefined,
  get supports_rfid() {
    return isPanelModel(this.device_category) ? this.device_category === 'ELECTRONIC_PATCH_PANEL' : undefined;
  },
  port_count: 24,
  u_height: 1,
  panel_layout: 'SWITCH_24_4',
  remark: ''
});

const currentRole = computed(() => String(auth.user?.role || '').toUpperCase());
const canManageModel = computed(() => ['SUPER_ADMIN', 'ADMIN'].includes(currentRole.value));
const editingModel = ref(false);
const canConfigurePanel = computed(() => canManageModel.value && editingModel.value);
const canOperate = canConfigurePanel;
const panelBusy = computed(() => uploading.value || rearUploading.value || detecting.value || portsSaving.value || editorLoading.value);
const portEditDisabled = computed(() => !canOperate.value || panelBusy.value);
const isCableManager = computed(() => form.device_category === 'CABLE_MANAGER');
const selectedType = computed(() => deviceCatalog.entries.value.find((type) => type.code === form.device_category));
const isPassivePanel = computed(() => form.device_category === 'PASSIVE_PATCH_PANEL');
const isFiber = computed(() => form.panel_medium === 'FIBER');
const panelLocked = computed(() => Boolean(form.device_count || form.panel_referenced));
function typeOptions(current?: string) {
  return deviceCatalog.options(current).filter(type => type.code !== 'PASSIVE_PATCH_PANEL')
    .map(type => type.code === 'ELECTRONIC_PATCH_PANEL' ? { ...type, name: '配线架' } : type);
}
function modelLabel(model: DeviceModel) {
  return panelModelLabel(model.device_category, model.panel_medium) || deviceCatalog.label(model.device_category);
}
function compatiblePort(code?: string | null) {
  if (!form.panel_medium) return true;
  const entry = portCatalog.byCode.value.get(code || '');
  return entry?.interface_category === form.panel_medium && entry.media?.split(',').includes(form.panel_medium);
}
function changeMedium(medium: string) {
  form.panel_medium = medium;
  form.panel_layout = isFiber.value ? 'GENERIC' : defaultsFor(form.device_category || '').layout;
  if (isFiber.value && form.panel_image_url?.startsWith('/device-panels/')) clearPanelPreview();
  stopDrawing();
}
function changeDraftCategory(category: string) {
  createForm.device_category = category;
  createForm.panel_layout = defaultsFor(category).layout;
  if (specialized.has(category) && !sampleFormat.uHeights.includes(createForm.u_height)) createForm.u_height = 1;
}
const isSpecialized = computed(() => specialized.has(form.device_category || ''));
const canConfigurePorts = computed(() => !isCableManager.value && selectedType.value?.supports_ports !== false);
const createType = computed(() => deviceCatalog.entries.value.find((type) => type.code === createForm.device_category));
const uploadDisabled = computed(() => !canConfigurePanel.value || !form.id || panelBusy.value);
const rearImageUrl = computed(() => deviceRearImageUrl(isFiber.value ? undefined : form.device_category, form.panel_rear_image_url || ((!form.system_default || isFiber.value) && (form.rackFrontImageUrl || form.panel_image_url)) || undefined, form.u_height));
const editablePanelImageUrl = computed(() => form.originalImageUrl || form.panel_image_url || '');
const panelReady = computed(() => Boolean(loadedPanel.value && loadedPanel.value.url === editablePanelImageUrl.value));
const frontImageWidth = computed(() => panelReady.value ? loadedPanel.value!.width : Number(form.standard_width || RACK_FRONT_WIDTH));
const frontImageHeight = computed(() => panelReady.value ? loadedPanel.value!.height : Number(form.standard_height || RACK_FRONT_HEIGHT));
const panelAspect = computed(() => sampleFormat.width / (sampleFormat.heightPerU * (form.u_height || 1)));
const pendingPosition = computed(() => templatePorts.value.filter((port) => port.needsPosition));
const overlayPorts = computed(() => templatePorts.value.filter((port) => portBox(port)).map((port) => ({ ...port, key: portKey(port) })));
const selectedTemplatePort = computed(() => templatePorts.value.find((port) => portKey(port) === selectedTemplatePortKey.value));
const matchingDefaultSamples = computed(() => defaultPanelSamples.value.filter((sample) => (
  sample.deviceType === form.device_category && sample.uHeight === Number(form.u_height || 1)
)));
watch([editablePanelImageUrl, panelSide, selectedModelId], () => stopDrawing());

function resetForm(type: DeviceType = 'SWITCH') {
  const meta = defaultsFor(type);
  Object.assign(form, {
    id: undefined,
    brand_id: undefined,
    vendor: '',
    model_code: '',
    device_category: type,
    panel_medium: undefined,
    panel_referenced: false,
    device_count: 0,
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
  selectedTemplatePortKey.value = undefined;
}

function syncForm(model: DeviceModel) {
  Object.assign(form, {
    id: model.id,
    brand_id: model.brand_id,
    vendor: model.vendor || '',
    model_code: model.model_code || '',
    device_category: model.device_category || 'SWITCH',
    panel_medium: isPanelModel(model.device_category) ? model.panel_medium || 'COPPER' : undefined,
    panel_referenced: model.panel_referenced,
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
  sampleFormat.width = data.sampleWidth || sampleFormat.width;
  sampleFormat.heightPerU = data.sampleHeightPerU || sampleFormat.heightPerU;
  sampleFormat.uHeights = data.standardUHeights || sampleFormat.uHeights;
}

async function loadEditor() {
  const modelId = selectedModelId.value;
  if (!modelId) return;
  editorLoading.value = true;
  try {
    const { data } = await http.get(`/device-models/${modelId}/visual-editor`);
    if (modelId !== selectedModelId.value) return;
    stopDrawing();
    cancelPortNameEdit();
    syncForm(data.model);
    selectedModel.value = data.model;
    templatePorts.value = (data.ports || []).map((port: TemplatePort) => ({ ...port, needsPosition: isLegacyPlaceholder(port) }));
    if (panelReady.value) resizePortDrafts(loadedPanel.value!);
    removedPortIds.value = [];
    selectedTemplatePortKey.value = undefined;
  } catch (error) {
    selectedModelId.value = form.id;
    ElMessage.error(resolveOperationError(error, '设备型号加载失败'));
  } finally {
    editorLoading.value = false;
  }
}

function selectModel(model: DeviceModel) {
  if (!panelBusy.value && model.id !== selectedModelId.value) editingModel.value = false;
  if (panelBusy.value || model.id === selectedModelId.value) return;
  selectedModelId.value = model.id;
  void loadEditor();
}

function onTypeChange(value: DeviceType) {
  form.device_category = value;
  form.panel_medium = isPanelModel(value) ? form.panel_medium || 'COPPER' : undefined;
  const meta = defaultsFor(value);
  form.port_count = meta.portCount;
  form.panel_layout = isFiber.value ? 'GENERIC' : meta.layout;
  if (specialized.has(value) && !sampleFormat.uHeights.includes(Number(form.u_height))) form.u_height = 1;
  if (value === 'CABLE_MANAGER') {
    removedPortIds.value = Array.from(new Set([...removedPortIds.value, ...templatePorts.value.flatMap((port) => port.id ? [port.id] : [])]));
    templatePorts.value = [];
    selectedTemplatePortKey.value = undefined;
  }
  if (value === 'CABLE_MANAGER' || selectedModel.value?.device_category === 'CABLE_MANAGER' || form.panel_image_url?.startsWith('/device-panels/')) {
    if (!matchingDefaultSamples.value.some((sample) => sample.imageUrl === form.panel_image_url)) clearPanelPreview();
  }
}

function onHeightChange() {
  clearPanelPreview();
}

function clearPanelPreview() {
  form.panel_image_url = '';
  form.originalImageUrl = '';
  form.rackFrontImageUrl = '';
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
    panel_medium: undefined,
    port_count: 24,
    u_height: 1,
    panel_layout: 'SWITCH_24_4',
    remark: ''
  });
  createDialogVisible.value = true;
}

function onCreateTypeChange(value: DeviceType) {
  changeDraftCategory(value);
  createForm.panel_medium = isPanelModel(value) ? createForm.panel_medium || 'COPPER' : undefined;
  createForm.port_count = defaultsFor(value).portCount;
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
    editingModel.value = true;
    selectedModelId.value = Number(data.id);
    await loadModels(true);
    ElMessage.success(createForm.panel_medium === 'FIBER' ? '请上传光纤配线架样张并手工框选端口' : createForm.device_category === 'CABLE_MANAGER' ? '型号基础资料已创建，请选择或上传样张后保存完成' : '型号基础资料已创建，请继续上传样张、识别并保存端口');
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
  if ((isSpecialized.value || isPassivePanel.value || templatePorts.value.length > 0) && !form.panel_image_url?.trim()) {
    ElMessage.warning('请上传设备样张');
    return false;
  }
  if (form.panel_image_url && !panelReady.value) {
    ElMessage.warning('请先确认设备正面样张已加载');
    return false;
  }
  if (canConfigurePorts.value && (((isSpecialized.value || isPassivePanel.value) && templatePorts.value.length < 1) || templatePorts.value.length > MAX_PORTS)) {
    ElMessage.warning('请确认1到256个有效端口后再保存');
    return false;
  }
  const mismatch = templatePorts.value.find(port => !compatiblePort(port.port_type)
    && (isFiber.value || !port.id || selectedModel.value?.panel_medium !== 'COPPER'));
  if (mismatch) {
    selectTemplatePort(mismatch);
    ElMessage.warning(`请为端口 ${mismatch.port_name} 选择${isFiber.value ? '光纤' : '铜缆'}接口`);
    return false;
  }
  const invalidPort = templatePorts.value.find((port) => !portBox(port));
  if (invalidPort) {
    selectTemplatePort(invalidPort);
    ElMessage.warning(`请在样张上定位端口 ${invalidPort.port_name || ''}，并确认热区在图内`);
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
      params: { modelId: form.id, ...(canManageModel.value ? { uHeight: form.u_height } : {}) },
      headers: { 'Content-Type': 'multipart/form-data' }
    });
    form.panel_image_url = data.url;
    form.originalImageUrl = data.originalImageUrl || data.url;
    form.rackFrontImageUrl = data.rackFrontImageUrl || data.url;
    form.standard_width = Number(data.width || RACK_FRONT_WIDTH);
    form.standard_height = Number(data.height || RACK_FRONT_HEIGHT);
    options.onSuccess?.(data);
    ElMessage.success(`正面样张已优化为 ${data.width}×${data.height} 像素`);
  } catch (error) {
    options.onError?.(error);
    ElMessage.error(resolveOperationError(error, '设备样张上传失败'));
  } finally {
    uploading.value = false;
  }
}

async function uploadRearImage({ file }: { file: File }) {
  const modelId = form.id;
  if (!modelId || modelId !== selectedModelId.value || !canConfigurePanel.value || panelBusy.value || form.u_height !== selectedModel.value?.u_height) return;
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

const pendingCopperPorts = computed(() => templatePorts.value.filter(port =>
  /^P?\d+$/i.test(port.port_name || '') && port.port_type === 'RJ45' && (!port.port_purpose || port.port_purpose === 'UNKNOWN')));

async function confirmCopperPorts() {
  const ports = pendingCopperPorts.value;
  try {
    await ElMessageBox.confirm(`已核对 ${ports.length} 个待确认的 RJ45 端口均为业务口？保存型号后将影响沿用该型号用途的设备。`,
      '确认端口用途', { confirmButtonText: '设为业务口', cancelButtonText: '取消' });
  } catch { return; }
  if (isPassivePanel.value && !portEditDisabled.value) ports.forEach(port => { port.port_purpose = 'BUSINESS'; });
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
  if (!panelReady.value || panelBusy.value) {
    ElMessage.warning('请等待正面样张加载完成');
    return;
  }
  stopDrawing();
  detecting.value = true;
  try {
    const imageUrl = editablePanelImageUrl.value;
    let data: PortDetection;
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
    if ((data.imageWidth && data.imageWidth !== frontImageWidth.value)
      || (data.imageHeight && data.imageHeight !== frontImageHeight.value)) {
      ElMessage.warning('识别图片与当前预览尺寸不同，请刷新样张后重试');
      return;
    }
    mergeDetections(data);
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

function portBox(port: TemplatePort): DeviceImageBox | undefined {
  if (port.needsPosition || port.x == null || port.y == null || !port.width || !port.height) return;
  const { x, y, width, height } = port;
  if (x >= 0 && y >= 0 && width > 0 && height > 0
    && x + width <= frontImageWidth.value + 1e-7 && y + height <= frontImageHeight.value + 1e-7) {
    return { x, y, width, height };
  }
}

function isLegacyPlaceholder(port: TemplatePort) {
  const width = Number(port.originalWidth || port.image_width || RACK_FRONT_WIDTH);
  const height = Number(port.originalHeight || port.image_height || RACK_FRONT_HEIGHT);
  return /^P\d+$/.test(port.port_name || '') && port.port_purpose === 'UNKNOWN'
    && port.port_type === 'RJ45' && port.x === 0 && port.y === 0
    && Math.abs(Number(port.width) / width - 0.024) < 0.0001
    && Math.abs(Number(port.height) / height - 0.18) < 0.0001;
}

function setPortBox(port: TemplatePort, box: DeviceImageBox) {
  const centerX = box.x + box.width / 2;
  const centerY = box.y + box.height / 2;
  const previous = portBox(port);
  if (previous && port.indicator_center_x != null && port.indicator_center_y != null) {
    port.indicator_center_x = roundPixel(Math.max(0, Math.min(frontImageWidth.value,
      port.indicator_center_x + centerX - previous.x - previous.width / 2)));
    port.indicator_center_y = roundPixel(Math.max(0, Math.min(frontImageHeight.value,
      port.indicator_center_y + centerY - previous.y - previous.height / 2)));
  }
  Object.assign(port, box, {
    center_x: roundPixel(centerX),
    center_y: roundPixel(centerY),
    originalWidth: frontImageWidth.value,
    originalHeight: frontImageHeight.value,
    needsPosition: false
  });
}

function roundPixel(value: number) {
  return Number(value.toFixed(2));
}

function setPanelImageSize(size: ImageSize) {
  loadedPanel.value = { ...size, url: editablePanelImageUrl.value };
  resizePortDrafts(size);
}

function resizePortDrafts({ width, height }: ImageSize) {
  for (const port of templatePorts.value) {
    const scaleX = width / Number(port.originalWidth || port.image_width || width);
    const scaleY = height / Number(port.originalHeight || port.image_height || height);
    if (scaleX === 1 && scaleY === 1) continue;
    const left = port.x ?? 0;
    const top = port.y ?? 0;
    if (port.x != null) port.x = roundPixel(left * scaleX);
    if (port.y != null) port.y = roundPixel(top * scaleY);
    if (port.width != null) port.width = roundPixel(roundPixel((left + port.width) * scaleX) - (port.x ?? 0));
    if (port.height != null) port.height = roundPixel(roundPixel((top + port.height) * scaleY) - (port.y ?? 0));
    if (port.indicator_center_x != null) port.indicator_center_x = roundPixel(port.indicator_center_x * scaleX);
    if (port.indicator_center_y != null) port.indicator_center_y = roundPixel(port.indicator_center_y * scaleY);
    port.originalWidth = width;
    port.originalHeight = height;
  }
}

function mergeDetections(result: PortDetection) {
  const candidates = [...result.ports];
  const hadExistingPorts = templatePorts.value.length > 0;
  const matches = new Map<TemplatePort, DetectedPort>();
  if (result.calibrated) {
    for (const port of templatePorts.value) {
      const index = candidates.findIndex((candidate) => candidate.port.toUpperCase() === port.port_name?.toUpperCase());
      if (index >= 0) matches.set(port, candidates.splice(index, 1)[0]);
    }
  }
  for (const port of templatePorts.value) {
    if (matches.has(port)) continue;
    const previous = portBox(port);
    const nearby = previous ? candidates.filter((candidate) => boxesOverlap(previous, candidate)) : [];
    if (nearby.length !== 1) continue;
    const [match] = nearby;
    matches.set(port, match);
    candidates.splice(candidates.indexOf(match), 1);
  }
  for (const [port, match] of matches) {
    const { x, y, width, height } = match;
    setPortBox(port, { x, y, width, height });
    port.row_no = match.row;
  }

  const capacity = MAX_PORTS - templatePorts.value.length;
  const added = Math.min(capacity, candidates.length);
  for (const candidate of candidates.slice(0, added)) {
    const { x, y, width, height } = candidate;
    addPortDraft({ x, y, width, height }, candidate.type, candidate.row,
      result.calibrated || !hadExistingPorts ? candidate.port : undefined);
  }
  if (candidates.length > capacity) {
    ElMessage.warning(`已更新 ${matches.size} 个，新增 ${added} 个，端口已达 ${MAX_PORTS} 个上限`);
  } else {
    ElMessage.success(`已更新 ${matches.size} 个，新增 ${added} 个候选，请核对编号与位置`);
  }
}

function boxesOverlap(left: DeviceImageBox, right: DeviceImageBox) {
  const overlapX = Math.min(left.x + left.width, right.x + right.width) - Math.max(left.x, right.x);
  const overlapY = Math.min(left.y + left.height, right.y + right.height) - Math.max(left.y, right.y);
  return overlapX > 0 && overlapY > 0 && overlapX * overlapY >= 0.6 * Math.max(left.width * left.height, right.width * right.height);
}

function selectTemplatePort(port: TemplatePort) {
  selectedTemplatePortKey.value = portKey(port);
}

function portKey(port: TemplatePort) {
  return port.id !== undefined ? `saved-${port.id}` : `draft-${port.port_order}`;
}

function beginPortNameEdit(port: TemplatePort) {
  if (portEditDisabled.value) {
    ElMessage.warning('当前暂无法编辑端口名称');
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

function removeTemplatePort(port: TemplatePort, rowIndex: number) {
  if (portEditDisabled.value || rowIndex < 0 || templatePorts.value[rowIndex] !== port) return;
  const key = portKey(port);
  templatePorts.value.splice(rowIndex, 1);
  if (port.id && !removedPortIds.value.includes(port.id)) {
    removedPortIds.value.push(port.id);
  }
  if (selectedTemplatePortKey.value === key) {
    stopDrawing();
    selectedTemplatePortKey.value = undefined;
  }
}

function addTemplatePort() {
  if (portEditDisabled.value || !panelReady.value || templatePorts.value.length >= MAX_PORTS) return;
  drawingMode.value = drawingMode.value === 'add' ? undefined : 'add';
}

function redrawTemplatePort() {
  if (portEditDisabled.value || !panelReady.value || !selectedTemplatePort.value) return;
  drawingMode.value = drawingMode.value === 'redraw' ? undefined : 'redraw';
}

function stopDrawing() {
  drawingMode.value = undefined;
}

function addPortDraft(box: DeviceImageBox, type = isFiber.value ? '' : 'RJ45', row = 1, name?: string) {
  const orders = new Set(templatePorts.value.map((port) => Number(port.port_order || 0)));
  const nextOrder = Math.max(0, ...orders) + 1;
  let order = nextOrder <= MAX_PORTS ? nextOrder : 1;
  while (orders.has(order)) order++;
  const names = new Set(templatePorts.value.map((port) => port.port_name?.trim().toUpperCase()));
  if (!name || names.has(name.toUpperCase())) {
    let suffix = order;
    while (names.has(`P${suffix}`)) suffix++;
    name = `P${suffix}`;
  }
  const port: TemplatePort = { port_name: name, port_type: type, port_purpose: 'UNKNOWN',
    port_order: order, row_no: row, col_no: order };
  setPortBox(port, box);
  templatePorts.value.push(port);
  selectTemplatePort(port);
}

function finishPortDraw(box: DeviceImageBox) {
  if (portEditDisabled.value) return;
  if (drawingMode.value === 'redraw' && selectedTemplatePort.value) {
    setPortBox(selectedTemplatePort.value, box);
    stopDrawing();
  } else if (drawingMode.value === 'add' && templatePorts.value.length < MAX_PORTS) {
    addPortDraft(box);
    if (templatePorts.value.length === MAX_PORTS) stopDrawing();
  }
}

function editPosition(port: TemplatePort) {
  if (port.x || port.y) port.needsPosition = false;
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
  if (panelBusy.value || !validateTemplate()) {
    return;
  }
  stopDrawing();
  portsSaving.value = true;
  try {
    await http.put(`/device-model-management/models/${form.id}/configuration`, {
      expectedVersion: Number(form.version || 0),
      brand_id: form.brand_id,
      model_code: form.model_code,
      device_category: form.device_category,
      panel_medium: form.panel_medium,
      supports_rfid: isPanelModel(form.device_category) ? !isPassivePanel.value : undefined,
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
  const originalWidth = frontImageWidth.value;
  const originalHeight = frontImageHeight.value;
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
      </div>
      <div class="toolbar-actions">
        <el-button :icon="Refresh" :disabled="panelBusy" @click="loadModels()">刷新</el-button>
        <el-button v-if="canManageModel" type="primary" :icon="Plus" :disabled="panelBusy" @click="openCreateDialog">新增型号</el-button>
      </div>
    </div>

    <div class="device-template-grid">
      <aside class="device-template-list">
        <el-table :data="models" border height="360" highlight-current-row :current-row-key="selectedModelId" row-key="id" @row-click="selectModel">
          <el-table-column prop="model_code" label="设备型号" min-width="180" show-overflow-tooltip />
          <el-table-column prop="brand_name" label="品牌" min-width="130" show-overflow-tooltip />
          <el-table-column label="类型" width="152" show-overflow-tooltip>
            <template #default="{ row }">
              {{ modelLabel(row) }}
            </template>
          </el-table-column>
          <el-table-column label="端口数量" align="center" width="96">
            <template #default="{ row }">
              {{ row.port_count || 0 }}
            </template>
          </el-table-column>
          <el-table-column label="设备高度" align="center" width="96">
            <template #default="{ row }">{{ Number(row.u_height || 1) }}U</template>
          </el-table-column>
          <el-table-column label="状态" align="center" width="88">
            <template #default="{ row }">
              <el-tag v-if="row.configuration_status === 'READY'" size="small" type="success">已完成</el-tag>
              <el-tag v-else size="small" type="warning">待配置</el-tag>
            </template>
          </el-table-column>
        </el-table>
      </aside>

      <main class="device-template-detail">
        <template v-if="!canConfigurePanel">
          <h3>{{ form.model_code || '请选择设备型号' }}</h3>
          <p v-if="form.id">{{ modelLabel(form) }} · {{ selectedModel?.brand_name }} · {{ form.u_height }}U
            <span v-if="canConfigurePorts"> · 正面端口 {{ templatePorts.length }}</span>
            <span v-if="isFiber"> · 仅限型号管理，暂不支持设备接入</span>
          </p>
          <el-button v-if="form.id && canManageModel" type="primary" :disabled="panelBusy" @click="editingModel = true">编辑型号</el-button>
        </template>
        <el-form v-else label-width="96px" class="device-template-form">
          <el-row :gutter="16">
            <el-col :span="8">
              <el-form-item label="设备型号" required>
                <el-input v-model="form.model_code" maxlength="128" :disabled="!canManageModel || panelBusy" />
              </el-form-item>
            </el-col>
            <el-col :span="8">
              <el-form-item label="设备类型" required>
                <el-select :model-value="isPassivePanel ? 'ELECTRONIC_PATCH_PANEL' : form.device_category" :disabled="!canManageModel || panelBusy || panelLocked" @change="onTypeChange">
                  <el-option v-for="type in typeOptions(form.device_category)" :key="type.code" :label="type.name" :value="type.code" :disabled="!type.enabled" />
                </el-select>
              </el-form-item>
            </el-col>
            <el-col :span="8">
              <el-form-item label="设备品牌" required>
                <el-select v-model="form.brand_id" filterable :disabled="!canManageModel || panelBusy" placeholder="请选择品牌">
                  <el-option v-for="brand in brands" :key="brand.id" :label="`${brand.code} / ${brand.name}`" :value="brand.id" />
                </el-select>
              </el-form-item>
            </el-col>
            <el-col v-if="isPanelModel(form.device_category)" :span="24">
              <PanelModelFields :category="form.device_category" :medium="form.panel_medium" :locked="panelLocked"
                :busy="panelBusy" @category-change="onTypeChange" @medium-change="changeMedium" />
            </el-col>
            <el-col v-if="canConfigurePorts" :span="8">
              <el-form-item label="端口数量">
                <el-input-number :model-value="form.configuration_status === 'DRAFT' && !templatePorts.length ? form.port_count : templatePorts.length" :min="0" :max="MAX_PORTS" disabled />
              </el-form-item>
            </el-col>
            <el-col :span="8">
              <el-form-item label="设备高度">
                <el-select v-if="isSpecialized" v-model="form.u_height" :disabled="!canManageModel || panelBusy" @change="onHeightChange">
                  <el-option v-for="height in sampleFormat.uHeights" :key="height" :label="`${height}U`" :value="height" />
                </el-select>
                <el-input-number v-else v-model="form.u_height" :min="1" :max="42" :disabled="!canManageModel || panelBusy" @change="onHeightChange" />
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
                    v-if="!isPassivePanel && !isFiber"
                    :model-value="matchingDefaultSamples.some((sample) => sample.imageUrl === form.panel_image_url) ? form.panel_image_url : ''"
                    placeholder="选择默认样张"
                    :disabled="!canConfigurePanel || !form.id || panelBusy || matchingDefaultSamples.length === 0"
                    @change="selectDefaultSample"
                  >
                    <el-option v-for="sample in matchingDefaultSamples" :key="sample.imageUrl" :label="sample.label" :value="sample.imageUrl" />
                  </el-select>
                  <el-upload :show-file-list="false" :http-request="uploadPanelImage" accept=".png,.jpg,.jpeg" :disabled="uploadDisabled">
                    <el-button :icon="UploadFilled" :loading="uploading" :disabled="uploadDisabled">上传样张</el-button>
                  </el-upload>
                </div>
                <div class="field-tip">建议上传对应实物的正面 PNG 或 JPG。{{ sampleFormat.uHeights.map((height) => `${height}U ${sampleFormat.width}×${sampleFormat.heightPerU * height}`).join('、') }} px</div>
              </el-form-item>
            </el-col>
          </el-row>
        </el-form>

        <div v-if="canConfigurePanel" class="toolbar-actions template-actions">
          <el-button :disabled="panelBusy" @click="editingModel = false; loadEditor()">退出编辑</el-button>
          <span v-if="selectedType" class="muted-text">
            当前类型：{{ modelLabel(form) }} · {{ isFiber ? '暂仅用于型号管理' : isCableManager ? '理线架仅占U位，保存样张即可完成型号，无需端口识别' : '只有完成端口确认的型号才可分配给设备' }}
          </span>
          <el-button v-if="canManageModel && !form.system_default" type="danger" plain :icon="Delete" :disabled="!form.id || panelBusy" @click="deleteCurrentModel">删除型号</el-button>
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
        :disabled="!form.id || panelBusy || form.u_height !== selectedModel?.u_height"
      >
        <el-button :icon="UploadFilled" :loading="rearUploading" :disabled="!form.id || panelBusy || form.u_height !== selectedModel?.u_height">
          上传背面样张
        </el-button>
      </el-upload>
    </div>
    <div v-if="panelSide === 'rear'" class="rear-panel-preview">
      <p v-if="form.id && !form.system_default && !form.panel_rear_image_url && rearImageUrl">未上传背面样张，沿用正面</p>
      <img v-if="form.id && rearImageUrl" :src="rearImageUrl" alt="设备背面样张" :style="{ aspectRatio: String(panelAspect) }" />
      <el-empty v-else :description="form.id ? '请上传设备背面样张' : '请选择设备型号'" />
    </div>
    <div v-show="panelSide === 'front'" class="page-toolbar">
      <div>
        <h2 v-if="isCableManager">理线架样张</h2>
        <h2 v-else>{{ canOperate ? (isFiber ? '光纤端口配置' : '端口识别') : '正面样张' }}</h2>
        <p v-if="selectedTemplatePort && canConfigurePorts">{{ selectedTemplatePort.port_name }} · {{ selectedTemplatePort.needsPosition ? '待定位' : [selectedTemplatePort.x, selectedTemplatePort.y].join(', ') }}</p>
      </div>
      <div class="toolbar-actions">
        <el-button v-if="panelReady" :icon="zoomed ? ZoomOut : ZoomIn" :disabled="!!drawingMode" @click="zoomed = !zoomed">{{ zoomed ? '适合宽度' : '放大样张' }}</el-button>
        <el-button v-if="canOperate && canConfigurePorts && !isFiber && selectedModel?.panel_medium !== 'FIBER' && (isSpecialized || isPassivePanel)" :icon="MagicStick" :loading="detecting" :disabled="panelBusy || !form.id || !panelReady" @click="detectCurrentPanelImage">识别端口</el-button>
        <el-button v-if="canOperate && canConfigurePorts" :icon="Plus" :type="drawingMode === 'add' ? 'primary' : 'default'" :disabled="panelBusy || !form.id || !panelReady || templatePorts.length >= MAX_PORTS" @click="addTemplatePort">{{ drawingMode === 'add' ? '结束新增' : '新增端口' }}</el-button>
        <el-button v-if="canOperate && canConfigurePorts" :icon="Crop" :type="drawingMode === 'redraw' ? 'primary' : 'default'" :disabled="panelBusy || !panelReady || !selectedTemplatePort" @click="redrawTemplatePort">{{ drawingMode === 'redraw' ? '取消重画' : '重画选中端口' }}</el-button>
        <el-button v-if="canOperate" type="primary" :icon="Select" :loading="portsSaving" :disabled="!form.id || panelBusy" @click="savePorts">保存并完成型号</el-button>
      </div>
    </div>

    <div v-if="isPassivePanel && !isFiber && canOperate && panelSide === 'front' && pendingCopperPorts.length" class="panel-draw-help">
      {{ pendingCopperPorts.length }} 个数字或 P 加数字命名的 RJ45 端口用途待核对。其他端口请逐个设置，只有业务口可规划。
      <el-button link type="primary" :disabled="panelBusy" @click="confirmCopperPorts">批量确认业务口</el-button>
    </div>
    <div v-show="panelSide === 'front'" class="template-editor-layout" @keydown.esc="stopDrawing">
      <p v-if="canOperate && (drawingMode || pendingPosition.length)" class="panel-draw-help" role="status">
        <template v-if="drawingMode === 'add'">在样张中拖出端口框。可以连续框选多个端口，完成后点击「结束新增」。</template>
        <template v-else-if="drawingMode === 'redraw'">在样张中为 {{ selectedTemplatePort?.port_name }} 拖出新的端口框。</template>
        <template v-else>{{ pendingPosition.length }} 个端口待定位。选中表格中的端口并重画。</template>
      </p>
      <DevicePortImage
        class="template-panel-editor"
        :image-url="editablePanelImageUrl"
        :image-width="frontImageWidth"
        :image-height="frontImageHeight"
        :ports="overlayPorts"
        :selected-port-key="selectedTemplatePortKey"
        :panel-aspect="panelAspect"
        :drawing="!!drawingMode"
        :zoomed="zoomed"
        show-labels
        @image-load="setPanelImageSize"
        @port-click="(port) => selectTemplatePort(port as TemplatePort)"
        @port-dblclick="(port) => canOperate && beginPortNameEdit(port as TemplatePort)"
        @port-draw="finishPortDraw"
      />
      <div v-if="canConfigurePorts && canOperate" class="port-coordinate-table-card">
        <div class="port-coordinate-table-scroll">
          <el-table
            class="port-coordinate-table"
            :data="templatePorts"
            border
            max-height="calc(100vh - 360px)"
            empty-text="暂无端口坐标"
            highlight-current-row
            :row-key="portKey"
            :current-row-key="selectedTemplatePortKey"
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
                  <small v-if="row.needsPosition" class="pending-port-label">待定位</small>
                </button>
              </template>
            </el-table-column>
            <el-table-column label="端口类型" min-width="130">
              <template #default="{ row }">
                <el-select v-model="row.port_type" filterable placeholder="未确认" :disabled="portEditDisabled || portCatalog.error.value">
                  <el-option v-for="option in portCatalog.options(row.port_type).filter(option => compatiblePort(option.code))" :key="option.code" :label="option.name" :value="option.code" :disabled="!option.enabled" />
                </el-select>
              </template>
            </el-table-column>
            <el-table-column label="用途" min-width="130">
              <template #default="{ row }">
                <el-select v-model="row.port_purpose" placeholder="待核对" :disabled="portEditDisabled">
                  <el-option v-for="option in portPurposes" :key="option.value" v-bind="option" />
                </el-select>
              </template>
            </el-table-column>
            <!-- Disabled el-input-number still writes clamped values back on mount. Wait for the actual image bounds. -->
            <el-table-column label="X" min-width="140">
              <template #default="{ row }"><el-input-number v-if="panelReady" v-model="row.x" :min="0" :max="frontImageWidth" :precision="2" :disabled="portEditDisabled" @change="editPosition(row)" /></template>
            </el-table-column>
            <el-table-column label="Y" min-width="140">
              <template #default="{ row }"><el-input-number v-if="panelReady" v-model="row.y" :min="0" :max="frontImageHeight" :precision="2" :disabled="portEditDisabled" @change="editPosition(row)" /></template>
            </el-table-column>
            <el-table-column label="宽" min-width="140">
              <template #default="{ row }"><el-input-number v-if="panelReady" v-model="row.width" :min="1" :max="frontImageWidth" :precision="2" :disabled="portEditDisabled" /></template>
            </el-table-column>
            <el-table-column label="高" min-width="140">
              <template #default="{ row }"><el-input-number v-if="panelReady" v-model="row.height" :min="1" :max="frontImageHeight" :precision="2" :disabled="portEditDisabled" /></template>
            </el-table-column>
            <el-table-column v-if="!isPassivePanel && !isFiber" label="灯 X" min-width="140">
              <template #default="{ row }"><el-input-number v-if="panelReady" v-model="row.indicator_center_x" :min="0" :max="frontImageWidth" :precision="2" :disabled="portEditDisabled" /></template>
            </el-table-column>
            <el-table-column v-if="!isPassivePanel && !isFiber" label="灯 Y" min-width="140">
              <template #default="{ row }"><el-input-number v-if="panelReady" v-model="row.indicator_center_y" :min="0" :max="frontImageHeight" :precision="2" :disabled="portEditDisabled" /></template>
            </el-table-column>
            <el-table-column label="操作" align="center" width="96" fixed="right">
              <template #default="{ row, $index }">
                <el-button v-if="canOperate" size="small" type="danger" plain :icon="Delete" :disabled="portEditDisabled" @click.stop="removeTemplatePort(row, $index)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>
        </div>
      </div>
    </div>
  </section>

  <el-dialog v-model="createDialogVisible" title="新增设备型号" width="min(600px, 96vw)" class="model-create-dialog" destroy-on-close>
    <el-form label-width="116px">
      <el-form-item label="设备类型" required>
        <el-select :model-value="isPanelModel(createForm.device_category) ? 'ELECTRONIC_PATCH_PANEL' : createForm.device_category" @change="onCreateTypeChange">
          <el-option v-for="type in typeOptions()" :key="type.code" :label="type.name" :value="type.code" />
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
      <PanelModelFields v-if="isPanelModel(createForm.device_category)" :category="createForm.device_category"
        :medium="createForm.panel_medium" :busy="createSaving" @medium-change="createForm.panel_medium = $event"
        @category-change="changeDraftCategory" />
      <el-form-item v-if="createType?.supports_ports" label="端口数量预设" required>
        <div>
          <el-input-number v-model="createForm.port_count" :min="specialized.has(createForm.device_category) || createForm.device_category === 'PASSIVE_PATCH_PANEL' ? 1 : 0" :max="256" />
          <div class="field-tip">{{ createForm.panel_medium === 'FIBER' ? '仅用于创建草稿，最终数量以手工确认的端口列表为准。' : '仅用于创建草稿，不限制识别数量。最终数量以“保存并完成型号”时确认的端口列表为准。' }}</div>
        </div>
      </el-form-item>
      <el-form-item label="设备高度" required>
        <el-select v-if="specialized.has(createForm.device_category)" v-model="createForm.u_height">
          <el-option v-for="height in sampleFormat.uHeights" :key="height" :label="`${height}U`" :value="height" />
        </el-select>
        <el-input-number v-else v-model="createForm.u_height" :min="1" :max="42" />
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
:global(.el-dialog.model-create-dialog) { margin-block: 3vh; max-height: 94dvh; display: flex; flex-direction: column; }
:global(.model-create-dialog > .el-dialog__body) { overflow-y: auto; padding-right: 8px; }
@media (max-width: 760px) {
  .device-template-form .el-col { flex: 0 0 100%; max-width: 100%; }
}
.rear-panel-preview {
  padding: 16px;
  border-radius: var(--el-border-radius-base);
  background: var(--spp-canvas);
}

.rear-panel-preview img {
  display: block;
  width: min(100%, 1600px);
  margin-inline: auto;
  object-fit: contain;
}

.field-tip {
  margin-top: 5px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
  line-height: 1.55;
}

.panel-draw-help {
  margin: 0;
  color: var(--el-color-primary);
  font-size: 14px;
}

.pending-port-label {
  margin-inline-start: 5px;
  color: var(--el-color-warning-dark-2);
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
