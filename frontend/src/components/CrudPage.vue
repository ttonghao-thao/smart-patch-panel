<script setup lang="ts">
import { isPanelModel } from '../utils/panelModel';
import { menuOptionsKey } from '../utils/menuAccess';
import SppIcon from '../icons/SppIcon.vue'
import SppIconPicker from '../icons/SppIconPicker.vue'
import { refreshCatalog } from '../composables/useBasicData'
import { Delete, Edit, Plus, Refresh, Search } from '@element-plus/icons-vue';
import type { FormInstance, FormRules } from 'element-plus';
import { ElMessage, ElMessageBox } from 'element-plus';
import { computed, inject, reactive, ref, watch } from 'vue';
import http from '../api/http';
import { useAuthStore } from '../stores/auth';
import type { CrudColumn, CrudConfig, CrudField } from '../types/resource';
import { readApiErrorMessage } from '../utils/apiError';

type EntityRow = Record<string, any> & { id?: number };

const props = defineProps<{
  config: CrudConfig;
  extraParams?: Record<string, unknown>;
  hidePageHeading?: boolean;
}>();

const context = computed(() => props.config.apiPath.endsWith('/info-point-types') ? 'point' : 'device')
const auth = useAuthStore();
const menuOptions = inject(menuOptionsKey, []);
const fixedAdmin = computed(() => props.config.apiPath === '/users' && form.role === 'SUPER_ADMIN');
const visibleFields = computed(() => props.config.fields.filter(field => !fixedAdmin.value || field.prop !== 'menuPaths'));
const canWrite = computed(() => {
  if (!auth.canWrite || props.config.readOnly) {
    return false;
  }
  const roles = props.config.writeRoles;
  const role = String(auth.user?.role || '').toUpperCase();
  return role === 'SUPER_ADMIN' || !roles?.length || roles.includes(role);
});

const loading = ref(false);
const saving = ref(false);
const dialogVisible = ref(false);
const current = ref(1);
const size = ref(10);
const total = ref(0);
const keyword = ref('');
const rows = ref<EntityRow[]>([]);
const editingId = ref<number | null>(null);
const deletingId = ref<number | null>(null);
const formRef = ref<FormInstance>();
const form = reactive<EntityRow>({});
const remoteOptions = ref<Record<string, { label: string; value: string | number | boolean }[]>>({});
const lookupOptions = ref<Record<string, Map<string | number | boolean, string>>>({});
const deviceTypes = computed(() => props.config.apiPath === '/system/device-types');
const enabledLocked = ref(false);
const assetFields = ['supports_rack', 'supports_ports', 'supports_ip'];
const assetLockReason = computed(() => {
  if (!deviceTypes.value || !editingId.value) return '';
  if (form.builtin) return '系统内置类型，以下三项不可修改。';
  return form.assetCapabilitiesLocked ? '已有设备或型号使用此类型，以下三项不可修改。' : '';
});
const editPasswordMask = '********';
const maskedPasswordFields = new Set<string>();

const rules = computed<FormRules>(() => {
  const nextRules: FormRules = {};
  visibleFields.value.forEach((field) => {
    if (field.required) {
      nextRules[field.prop] = [
        { required: true, message: `请选择或输入${field.label}`, trigger: field.type === 'select' ? 'change' : 'blur' }
      ];
    }
  });
  return nextRules;
});

watch(
  () => [props.config.apiPath, JSON.stringify(props.extraParams || {})],
  () => {
    current.value = 1;
    remoteOptions.value = {};
    lookupOptions.value = {};
    loadData();
  },
  { immediate: true }
);

async function loadData() {
  if (loading.value) {
    return;
  }
  loading.value = true;
  try {
    const data = await http
      .get<{ records: EntityRow[]; total: number }>(props.config.apiPath, {
        params: { current: current.value, size: size.value, keyword: keyword.value || undefined, ...(props.extraParams || {}) }
      })
      .then((response) => response.data);
    rows.value = data.records;
    total.value = data.total;
    void loadLookupOptions();
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, '读取列表失败'));
  } finally {
    loading.value = false;
  }
}

function resetForm(record?: EntityRow) {
  maskedPasswordFields.clear();
  Object.keys(form).forEach((key) => delete form[key]);
  Object.assign(form, props.config.defaults || {}, record || {});
  props.config.fields.forEach((field) => {
    if (!(field.prop in form)) {
      form[field.prop] = field.type === 'switch' ? false : undefined;
    }
    if (field.multipleCsv) {
      form[field.prop] = String(form[field.prop] || '').split(',').filter(Boolean);
    }
    if (record && field.type === 'password') {
      const shouldMask = field.editMaskFrom && Boolean(record[field.editMaskFrom]);
      form[field.prop] = shouldMask ? editPasswordMask : '';
      if (shouldMask) {
        maskedPasswordFields.add(field.prop);
      }
    }
  });
}

function beginPasswordEdit(field: CrudField) {
  if (field.type === 'password' && maskedPasswordFields.delete(field.prop)) {
    form[field.prop] = '';
  }
}

function markPasswordEdited(field: CrudField) {
  if (field.type === 'password') {
    maskedPasswordFields.delete(field.prop);
  }
}

function buildSubmitPayload() {
  const payload = { ...form };
  if (deviceTypes.value) {
    delete payload.category_name;
    delete payload.assetCapabilitiesLocked;
    if (assetLockReason.value) assetFields.forEach(key => delete payload[key]);
  }
  if (props.config.apiPath === '/system/info-point-types') delete payload.color;
  props.config.fields.filter((field) => field.multipleCsv).forEach((field) => {
    payload[field.prop] = (form[field.prop] || []).join(',');
  });
  if (fixedAdmin.value) delete payload.menuPaths;
  maskedPasswordFields.forEach((prop) => {
    payload[prop] = '';
  });
  return payload;
}

async function openCreate() {
  if (!canWrite.value) {
    ElMessage.warning('当前角色只有查看权限');
    return;
  }
  editingId.value = null;
  enabledLocked.value = false;
  resetForm();
  dialogVisible.value = true;
  await Promise.all([loadRemoteOptions(), loadCreateDefaults()]);
}

function openEdit(row: EntityRow) {
  if (!canWrite.value) {
    ElMessage.warning('当前角色只有查看权限');
    return;
  }
  editingId.value = Number(row.id);
  enabledLocked.value = deviceTypes.value && Boolean(row.builtin && row.enabled);
  resetForm(row);
  dialogVisible.value = true;
  void loadRemoteOptions();
}

async function submit() {
  if (saving.value || !canWrite.value) {
    return;
  }
  saving.value = true;
  try {
    await formRef.value?.validate();
    const payload = buildSubmitPayload();
    if (editingId.value) {
      await http.put(`${props.config.apiPath}/${editingId.value}`, payload);
      ElMessage.success('已保存');
    } else {
      await http.post(props.config.apiPath, payload);
      ElMessage.success('已创建');
    }
    dialogVisible.value = false;
    await Promise.all([loadData(),refreshCatalog(props.config.apiPath)]);
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, '保存失败，请检查输入内容'));
  } finally {
    saving.value = false;
  }
}

async function remove(row: EntityRow) {
  if (!canWrite.value) {
    ElMessage.warning('当前角色只有查看权限');
    return;
  }
  if (!row.id || deletingId.value === row.id) {
    return;
  }
  try {
    await ElMessageBox.confirm(`确认删除 ${row.name || row.code || row.id}？`, '删除确认', {
      type: 'warning'
    });
  } catch {
    return;
  }
  deletingId.value = Number(row.id);
  try {
    await http.delete(`${props.config.apiPath}/${row.id}`);
    ElMessage.success('已删除');
    await Promise.all([loadData(),refreshCatalog(props.config.apiPath)]);
  } catch (error) {
    ElMessage.error(readApiErrorMessage(error, '删除失败，请稍后重试'));
  } finally {
    deletingId.value = null;
  }
}

function renderValue(row: EntityRow, column: CrudColumn) {
  const value = row[column.prop];
  if (column.prop === 'menuPaths') {
    if (row.role === 'SUPER_ADMIN') return '全部菜单';
    const paths = String(value || '').split(',');
    return menuOptions.filter(option => paths.includes(String(option.value))).map(option => option.label).join('、') || '未授权';
  }
  if (column.lookupApiPath) {
    return lookupOptions.value[column.prop]?.get(value) || value || '-';
  }
  if (column.options) {
    return column.options.find((option) => option.value === value || String(option.value) === String(value))?.label || value || '-';
  }
  if (column.prop === 'builtin') return value ? '系统内置' : '自定义'
  if (column.prop === 'code' && !String(value ?? '').trim()) return '未编码（历史）'
  if (column.type === 'boolean') {
    return value ? '启用' : '停用';
  }
  if (column.type === 'datetime' && typeof value === 'string') {
    return value.replace('T', ' ').slice(0, 19);
  }
  return value ?? '-';
}

function tagType(value: unknown) {
  const text = String(value || '').toLowerCase();
  if (['active', 'online', 'success', 'resolved', 'handled', 'matched', 'normal', '启用'].includes(text)) {
    return 'success';
  }
  if (['pending', 'running', 'warning', 'medium', 'partial_success', 'open'].includes(text)) {
    return 'warning';
  }
  if (['failed', 'critical', 'unhandled', 'offline', 'disabled', 'mismatch', 'illegal_connect', 'illegal_disconnect', 'abnormal'].includes(text)) {
    return 'danger';
  }
  if (['ignored', 'closed', 'free', 'unknown'].includes(text)) {
    return 'info';
  }
  return 'primary';
}

function shouldRenderTag(column: { prop: string; type?: string }) {
  return column.type === 'boolean' || /status|severity|result|online|active/i.test(column.prop);
}

function fieldComponent(field: CrudField) {
  if (field.type === 'textarea') {
    return 'textarea';
  }
  if (field.type === 'password') {
    return 'password';
  }
  return 'text';
}

function selectOptions(field: CrudField) {
  if (field.prop === 'role' && fixedAdmin.value) return [{ label: '超级管理员', value: 'SUPER_ADMIN' }];
  return field.options || remoteOptions.value[field.prop] || [];
}

function isFieldDisabled(field: CrudField) {
  if (enabledLocked.value && field.prop === 'enabled') return true;
  if (assetLockReason.value && assetFields.includes(field.prop)) return true;
  if (fixedAdmin.value && ['username', 'active', 'role'].includes(field.prop)) return true;
  if (field.readonly) {
    return true;
  }
  return Boolean(field.readonlyOnEdit) && editingId.value !== null;
}

function optionLabel(row: EntityRow, fields?: string[]) {
  const parts = (fields?.length ? fields : ['name', 'code', 'username', 'id'])
    .map((field) => row[field])
    .filter((value) => value !== undefined && value !== null && value !== '');
  return parts.length ? parts.join(' · ') : `#${row.id}`;
}

async function loadRemoteOptions() {
  const fields = props.config.fields.filter((field) => field.optionsApiPath);
  await Promise.all(
    fields.map(async (field) => {
      const { data } = await http.get<{ records: EntityRow[] }>(field.optionsApiPath!, {
        params: { current: 1, size: 500 }
      });
      remoteOptions.value[field.prop] = data.records.map((row) => ({
        label: optionLabel(row, field.optionLabelFields),
        value: Number(row.id)
      }));
    })
  );
}

async function loadCreateDefaults() {
  if (!props.config.defaultsApiPath) {
    return;
  }
  const { data } = await http.get<Record<string, unknown>>(props.config.defaultsApiPath);
  Object.assign(form, data);
}

async function loadLookupOptions() {
  const columns = props.config.columns.filter((column) => column.lookupApiPath);
  await Promise.all(
    columns.map(async (column) => {
      const { data } = await http.get<{ records: EntityRow[] }>(column.lookupApiPath!, {
        params: { current: 1, size: 500 }
      });
      lookupOptions.value[column.prop] = new Map(
        data.records.map((row) => [Number(row.id), optionLabel(row, column.lookupLabelFields)])
      );
    })
  );
}

</script>

<template>
  <section class="page-block">
    <div class="page-toolbar">
      <div v-if="!hidePageHeading">
        <h2>{{ config.title }}</h2>
        <p>{{ config.description || '分页浏览、编辑和维护基础数据' }}</p>
      </div>
      <div v-else aria-hidden="true"></div>
      <div class="toolbar-actions crud-toolbar-actions">
        <el-input v-model="keyword" placeholder="关键词" clearable class="table-search" @keyup.enter="loadData">
          <template #prefix>
            <el-icon><Search /></el-icon>
          </template>
        </el-input>
        <el-button :icon="Refresh" :loading="loading" :disabled="saving || deletingId !== null" @click="loadData">刷新</el-button>
        <el-button v-if="canWrite" type="primary" :icon="Plus" :disabled="saving || deletingId !== null" @click="openCreate">新增</el-button>
      </div>
    </div>

    <el-table v-loading="loading" :data="rows" border stripe :fit="true" class="data-table" table-layout="fixed">
      <el-table-column v-if="$slots.expanded" type="expand">
        <template #default="{ row }"><slot name="expanded" :row="row" /></template>
      </el-table-column>
      <el-table-column
        v-for="column in config.columns"
        :key="column.prop"
        :prop="column.prop"
        :label="column.label"
        :width="column.width"
        :min-width="column.minWidth"
        :align="column.align"
        :show-overflow-tooltip="column.prop !== 'iconKey'"
      >
        <template #default="{ row }">
          <SppIcon v-if="column.prop==='iconKey'" :context="context" :code="row.code" :icon-key="row.iconKey" :color="row.color" :size="25" />
          <el-tag v-else-if="shouldRenderTag(column)"  :type="tagType(row[column.prop])" effect="light" size="small">
            {{ renderValue(row, column) }}
          </el-tag>
          <span v-else>{{ renderValue(row, column) }}</span>
        </template>
      </el-table-column>
      <el-table-column v-if="canWrite || $slots['row-actions']" label="操作" align="center" :width="config.operationWidth || 156" fixed="right">
        <template #default="{ row }">
          <div
            :class="[
              'crud-operation-actions',
              { 'crud-operation-actions--equal': config.operationItemsEqual }
            ]"
          >
            <slot name="row-actions" :row="row" :reload="loadData"></slot>
            <el-button v-if="canWrite" size="small" :icon="Edit" :disabled="saving || deletingId !== null" @click="openEdit(row)">编辑</el-button>
            <el-button
              v-if="canWrite && !row.builtin && !(config.apiPath === '/users' && row.username === 'admin')"
              size="small"
              type="danger"
              :icon="Delete"
              :loading="deletingId === row.id"
              :disabled="saving || deletingId === row.id"
              @click="remove(row)"
            >
              删除
            </el-button>
          </div>
        </template>
      </el-table-column>
      <template #empty>
        <el-empty description="暂无数据" :image-size="96" />
      </template>
    </el-table>

    <div class="pagination-row">
      <el-pagination
        v-model:current-page="current"
        v-model:page-size="size"
        :page-sizes="[10, 20, 50, 100]"
        layout="total, sizes, prev, pager, next"
        :total="total"
        @current-change="loadData"
        @size-change="loadData"
      />
    </div>

    <el-dialog v-model="dialogVisible" :title="editingId ? `编辑${config.title}` : `新增${config.title}`" :class="{ 'device-type-dialog': deviceTypes }"
      :width="deviceTypes ? 'min(820px, 96vw)' : 'min(720px, calc(100vw - 32px))'">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="120px" class="crud-form">
        <template v-for="field in visibleFields" :key="field.prop">
          <div v-if="field.sectionTitle" class="type-heading">
            <h3>{{ field.sectionTitle }}</h3>
            <span v-if="field.prop === 'supports_rack' && editingId && isPanelModel(form.code)">
              {{ form.code === 'ELECTRONIC_PATCH_PANEL' ? '电子配线架支持 RFID 读卡。' : '普通配线架不支持 RFID 读卡。' }}
            </span>
            <span v-if="field.prop === 'supports_rack' && assetLockReason">{{ assetLockReason }}</span>
          </div>
          <div v-if="field.type === 'switch' && field.hint" class="type-option" :class="{ capability: field.prop !== 'enabled' }">
            <div>
              <span>{{ field.label }}</span>
              <el-switch v-model="form[field.prop]" :aria-label="field.label" :disabled="isFieldDisabled(field)" />
            </div>
            <p>{{ enabledLocked && field.prop === 'enabled' ? '系统内置类型必须保持启用。' : field.hint }}</p>
          </div>
          <el-form-item v-else :label="field.label" :prop="field.prop">
            <el-checkbox-group class="menu-grants" v-if="field.prop === 'menuPaths'" v-model="form.menuPaths">
              <el-checkbox v-for="option in menuOptions" :key="String(option.value)" :value="option.value">{{ option.label }}</el-checkbox>
            </el-checkbox-group>
            <SppIconPicker v-else-if="field.prop==='iconKey'" v-model="form.iconKey" :context="context" :code="form.code" :color="form.color" :disabled="isFieldDisabled(field)" />
            <el-input-number
              v-else-if="field.type === 'number'"
              v-model="form[field.prop]"
              :min="field.min ?? 0"
              :disabled="isFieldDisabled(field)"
              controls-position="right"
              class="full-input"
            />
            <el-select v-else-if="field.type === 'select'" v-model="form[field.prop]" class="full-input" filterable clearable :multiple="field.multipleCsv" :disabled="isFieldDisabled(field)">
              <el-option
                v-for="option in selectOptions(field)"
                :key="String(option.value)"
                :label="option.label"
                :value="option.value"
              />
            </el-select>
            <el-switch v-else-if="field.type === 'switch'" v-model="form[field.prop]" :disabled="isFieldDisabled(field)" />
            <el-input
              v-else
              v-model="form[field.prop]"
              :type="fieldComponent(field)"
              :rows="3"
              :placeholder="field.placeholder"
              :disabled="isFieldDisabled(field)"
              @focus="beginPasswordEdit(field)"
              @input="markPasswordEdited(field)"
            />
            <p v-if="field.hint" class="field-hint">{{ field.hint }}</p>
          </el-form-item>
        </template>
      </el-form>
      <template #footer>
        <el-button :disabled="saving" @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" :disabled="saving" @click="submit">保存</el-button>
      </template>
    </el-dialog>
  </section>
</template>

<style scoped>
:deep(.device-type-dialog) {
  margin-block: 3vh;
  max-height: 94dvh;
  display: flex;
  flex-direction: column;
}
:deep(.device-type-dialog .el-dialog__body) {
  overflow-y: auto;
  padding: 2px 4px;
}
.device-type-dialog .crud-form {
  grid-template-columns: repeat(6, minmax(0, 1fr));
  column-gap: 24px;
}
.device-type-dialog .el-form-item,
.type-option { grid-column: span 3; }
.device-type-dialog .el-form-item:has(textarea),
.type-heading { grid-column: 1 / -1; }
.type-heading {
  display: flex;
  align-items: baseline;
  flex-wrap: wrap;
  gap: 4px 12px;
  border-top: 1px solid var(--el-border-color-light);
  padding: 12px 0 6px;
}
.type-heading h3 { margin: 0; }
.type-option { margin-bottom: 14px; }
.type-option.capability { grid-column: span 2; }
.type-option > div {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-weight: 500;
}
.type-heading span, .type-option p, .field-hint {
  margin: 0;
  font-size: 13px;
  line-height: 1.5;
  color: var(--el-text-color-regular);
}
@media (max-width: 720px) {
  .device-type-dialog .crud-form > * { grid-column: 1 / -1; }
  .device-type-dialog .crud-form { column-gap: 0; }
}
</style>
