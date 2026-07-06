<script setup lang="ts">
import { Delete, Edit, Plus, Refresh, Search } from '@element-plus/icons-vue';
import type { FormInstance, FormRules } from 'element-plus';
import { ElMessage, ElMessageBox } from 'element-plus';
import { computed, reactive, ref, watch } from 'vue';
import http from '../api/http';
import type { CrudColumn, CrudConfig, CrudField } from '../types/resource';

type EntityRow = Record<string, any> & { id?: number };

const props = defineProps<{
  config: CrudConfig;
  extraParams?: Record<string, unknown>;
}>();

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

const rules = computed<FormRules>(() => {
  const nextRules: FormRules = {};
  props.config.fields.forEach((field) => {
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
  } finally {
    loading.value = false;
  }
}

function resetForm(record?: EntityRow) {
  Object.keys(form).forEach((key) => delete form[key]);
  Object.assign(form, props.config.defaults || {}, record || {});
  props.config.fields.forEach((field) => {
    if (!(field.prop in form)) {
      form[field.prop] = field.type === 'switch' ? false : undefined;
    }
    if (record && field.type === 'password') {
      form[field.prop] = '';
    }
  });
}

function openCreate() {
  editingId.value = null;
  resetForm();
  dialogVisible.value = true;
  void loadRemoteOptions();
}

function openEdit(row: EntityRow) {
  editingId.value = Number(row.id);
  resetForm(row);
  dialogVisible.value = true;
  void loadRemoteOptions();
}

async function submit() {
  if (saving.value) {
    return;
  }
  saving.value = true;
  try {
    await formRef.value?.validate();
    if (editingId.value) {
      await http.put(`${props.config.apiPath}/${editingId.value}`, form);
      ElMessage.success('已保存');
    } else {
      await http.post(props.config.apiPath, form);
      ElMessage.success('已创建');
    }
    dialogVisible.value = false;
    await loadData();
  } catch (error) {
    ElMessage.error(readErrorMessage(error));
  } finally {
    saving.value = false;
  }
}

async function remove(row: EntityRow) {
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
    await loadData();
  } catch (error) {
    ElMessage.error(readErrorMessage(error));
  } finally {
    deletingId.value = null;
  }
}

function renderValue(row: EntityRow, column: CrudColumn) {
  const value = row[column.prop];
  if (column.lookupApiPath) {
    return lookupOptions.value[column.prop]?.get(value) || value || '-';
  }
  if (column.options) {
    return column.options.find((option) => option.value === value || String(option.value) === String(value))?.label || value || '-';
  }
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
  if (['failed', 'critical', 'unhandled', 'offline', 'disabled', 'mismatch', 'illegal_connect', 'illegal_disconnect'].includes(text)) {
    return 'danger';
  }
  if (['ignored', 'closed', 'free'].includes(text)) {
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
  return field.options || remoteOptions.value[field.prop] || [];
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

function readErrorMessage(error: unknown) {
  if ((error as { name?: string }).name === 'CanceledError') {
    return '重复提交已拦截，请等待当前操作完成';
  }
  const status = (error as { response?: { status?: number } }).response?.status;
  if (status === 401) {
    return '登录状态已失效或当前页面使用了旧 token，请重新登录后再提交';
  }
  if (status === 428) {
    return '当前账号需要先修改初始密码';
  }
  const responseData = (error as { response?: { data?: unknown } }).response?.data;
  if (typeof responseData === 'string') {
    return responseData;
  }
  if (responseData && typeof responseData === 'object') {
    const message = (responseData as { message?: string; detail?: string; error?: string }).message
      || (responseData as { detail?: string }).detail
      || (responseData as { error?: string }).error;
    if (message) {
      return message;
    }
  }
  return '保存失败，请检查输入内容';
}
</script>

<template>
  <section class="page-block">
    <div class="page-toolbar">
      <div>
        <h2>{{ config.title }}</h2>
        <p>{{ config.description || '分页浏览、编辑和维护基础数据' }}</p>
      </div>
      <div class="toolbar-actions crud-toolbar-actions">
        <el-input v-model="keyword" placeholder="关键词" clearable class="table-search" @keyup.enter="loadData">
          <template #prefix>
            <el-icon><Search /></el-icon>
          </template>
        </el-input>
        <el-button :icon="Refresh" :loading="loading" :disabled="saving || deletingId !== null" @click="loadData">刷新</el-button>
        <el-button type="primary" :icon="Plus" :disabled="saving || deletingId !== null" @click="openCreate">新增</el-button>
      </div>
    </div>

    <el-table v-loading="loading" :data="rows" border stripe class="data-table" table-layout="fixed">
      <el-table-column
        v-for="column in config.columns"
        :key="column.prop"
        :prop="column.prop"
        :label="column.label"
        :width="column.width"
      >
        <template #default="{ row }">
          <el-tag v-if="shouldRenderTag(column)" :type="tagType(row[column.prop])" effect="light" size="small">
            {{ renderValue(row, column) }}
          </el-tag>
          <span v-else class="cell-text">{{ renderValue(row, column) }}</span>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="170" fixed="right">
        <template #default="{ row }">
          <el-button size="small" :icon="Edit" :disabled="saving || deletingId !== null" @click="openEdit(row)">编辑</el-button>
          <el-button
            size="small"
            type="danger"
            :icon="Delete"
            :loading="deletingId === row.id"
            :disabled="saving || deletingId === row.id"
            @click="remove(row)"
          >
            删除
          </el-button>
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

    <el-dialog v-model="dialogVisible" :title="editingId ? `编辑${config.title}` : `新增${config.title}`" width="min(720px, calc(100vw - 32px))">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="120px" class="crud-form">
        <el-form-item v-for="field in config.fields" :key="field.prop" :label="field.label" :prop="field.prop">
          <el-input-number
            v-if="field.type === 'number'"
            v-model="form[field.prop]"
            :min="field.min ?? 0"
            controls-position="right"
            class="full-input"
          />
          <el-select v-else-if="field.type === 'select'" v-model="form[field.prop]" class="full-input" filterable clearable>
            <el-option
              v-for="option in selectOptions(field)"
              :key="String(option.value)"
              :label="option.label"
              :value="option.value"
            />
          </el-select>
          <el-switch v-else-if="field.type === 'switch'" v-model="form[field.prop]" />
          <el-input
            v-else
            v-model="form[field.prop]"
            :type="fieldComponent(field)"
            :rows="3"
            :placeholder="field.placeholder"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button :disabled="saving" @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" :disabled="saving" @click="submit">保存</el-button>
      </template>
    </el-dialog>
  </section>
</template>
