<script setup lang="ts">
import { Delete, Edit, Plus, Refresh } from '@element-plus/icons-vue';
import type { FormInstance, FormRules } from 'element-plus';
import { ElMessage, ElMessageBox } from 'element-plus';
import { computed, reactive, ref, watch } from 'vue';
import http, { listResource } from '../api/http';
import type { CrudConfig, CrudField } from '../types/resource';

type EntityRow = Record<string, any> & { id?: number };

const props = defineProps<{
  config: CrudConfig;
}>();

const loading = ref(false);
const saving = ref(false);
const dialogVisible = ref(false);
const current = ref(1);
const size = ref(10);
const total = ref(0);
const rows = ref<EntityRow[]>([]);
const editingId = ref<number | null>(null);
const formRef = ref<FormInstance>();
const form = reactive<EntityRow>({});

const rules = computed<FormRules>(() => {
  const nextRules: FormRules = {};
  props.config.fields.forEach((field) => {
    if (field.required) {
      nextRules[field.prop] = [{ required: true, message: `请输入${field.label}`, trigger: 'blur' }];
    }
  });
  return nextRules;
});

watch(
  () => props.config.apiPath,
  () => {
    current.value = 1;
    loadData();
  },
  { immediate: true }
);

async function loadData() {
  loading.value = true;
  try {
    const data = await listResource<EntityRow>(props.config.apiPath, current.value, size.value);
    rows.value = data.records;
    total.value = data.total;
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
}

function openEdit(row: EntityRow) {
  editingId.value = Number(row.id);
  resetForm(row);
  dialogVisible.value = true;
}

async function submit() {
  await formRef.value?.validate();
  saving.value = true;
  try {
    if (editingId.value) {
      await http.put(`${props.config.apiPath}/${editingId.value}`, form);
      ElMessage.success('已保存');
    } else {
      await http.post(props.config.apiPath, form);
      ElMessage.success('已创建');
    }
    dialogVisible.value = false;
    await loadData();
  } finally {
    saving.value = false;
  }
}

async function remove(row: EntityRow) {
  await ElMessageBox.confirm(`确认删除 ${row.name || row.code || row.id}？`, '删除确认', {
    type: 'warning'
  });
  await http.delete(`${props.config.apiPath}/${row.id}`);
  ElMessage.success('已删除');
  await loadData();
}

function renderValue(row: EntityRow, column: { prop: string; type?: string }) {
  const value = row[column.prop];
  if (column.type === 'boolean') {
    return value ? '启用' : '停用';
  }
  if (column.type === 'datetime' && typeof value === 'string') {
    return value.replace('T', ' ').slice(0, 19);
  }
  return value ?? '-';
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
</script>

<template>
  <section class="page-block">
    <div class="page-toolbar">
      <div>
        <h2>{{ config.title }}</h2>
        <p>分页浏览、编辑和维护基础数据</p>
      </div>
      <div class="toolbar-actions">
        <el-button :icon="Refresh" @click="loadData">刷新</el-button>
        <el-button type="primary" :icon="Plus" @click="openCreate">新增</el-button>
      </div>
    </div>

    <el-table v-loading="loading" :data="rows" border stripe class="data-table">
      <el-table-column
        v-for="column in config.columns"
        :key="column.prop"
        :prop="column.prop"
        :label="column.label"
        :width="column.width"
      >
        <template #default="{ row }">
          {{ renderValue(row, column) }}
        </template>
      </el-table-column>
      <el-table-column label="操作" width="170" fixed="right">
        <template #default="{ row }">
          <el-button size="small" :icon="Edit" @click="openEdit(row)">编辑</el-button>
          <el-button size="small" type="danger" :icon="Delete" @click="remove(row)">删除</el-button>
        </template>
      </el-table-column>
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

    <el-dialog v-model="dialogVisible" :title="editingId ? `编辑${config.title}` : `新增${config.title}`" width="560px">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="120px">
        <el-form-item v-for="field in config.fields" :key="field.prop" :label="field.label" :prop="field.prop">
          <el-input-number
            v-if="field.type === 'number'"
            v-model="form[field.prop]"
            :min="field.min ?? 0"
            controls-position="right"
            class="full-input"
          />
          <el-select v-else-if="field.type === 'select'" v-model="form[field.prop]" class="full-input">
            <el-option
              v-for="option in field.options || []"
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
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submit">保存</el-button>
      </template>
    </el-dialog>
  </section>
</template>
