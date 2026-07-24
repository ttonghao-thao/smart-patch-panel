<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import { Document, Refresh, Search } from '@element-plus/icons-vue';

interface DocumentSection {
  id: string;
  level: number;
  title: string;
  body: string;
}

const sourceUrl = '/docs/mqtt-protocol.md';
const loading = ref(false);
const errorMessage = ref('');
const markdown = ref('');
const keyword = ref('');

const sections = computed<DocumentSection[]>(() => {
  const result: DocumentSection[] = [];
  let current: DocumentSection | undefined;
  for (const line of markdown.value.split(/\r?\n/)) {
    const heading = /^(#{1,4})\s+(.+)$/.exec(line);
    if (heading) {
      current = {
        id: `protocol-section-${result.length + 1}`,
        level: heading[1].length,
        title: heading[2].trim(),
        body: ''
      };
      result.push(current);
      continue;
    }
    if (!current) {
      current = { id: 'protocol-section-0', level: 1, title: '文档说明', body: '' };
      result.push(current);
    }
    current.body += `${line}\n`;
  }
  return result;
});

const visibleSections = computed(() => {
  const query = keyword.value.trim().toLowerCase();
  if (!query) return sections.value;
  return sections.value.filter((section) => `${section.title}\n${section.body}`.toLowerCase().includes(query));
});

const tocSections = computed(() => sections.value.filter((section) => section.level <= 3));

async function loadDocument() {
  loading.value = true;
  errorMessage.value = '';
  try {
    const response = await fetch(sourceUrl, { cache: 'no-store' });
    if (!response.ok) throw new Error(`HTTP ${response.status}`);
    markdown.value = await response.text();
  } catch (error) {
    errorMessage.value = `接口文档加载失败：${error instanceof Error ? error.message : '未知错误'}`;
  } finally {
    loading.value = false;
  }
}

function scrollToSection(id: string) {
  keyword.value = '';
  requestAnimationFrame(() => document.getElementById(id)?.scrollIntoView({ behavior: 'smooth', block: 'start' }));
}

onMounted(loadDocument);
</script>

<template>
  <section class="page-block help-document-page" v-loading="loading">
    <div class="page-toolbar help-document-toolbar">
      <div>
        <h2><el-icon><Document /></el-icon> 线架系统接口帮助文档</h2>
        <p>完整展示《线架系统功能需求与MQTT协议设计》中的 MODBUS-RTU、MQTT Topic、Payload、字段和错误码定义。</p>
      </div>
      <div class="toolbar-actions">
        <el-input v-model="keyword" clearable class="help-document-search" placeholder="搜索 Topic、命令或字段">
          <template #prefix><el-icon><Search /></el-icon></template>
        </el-input>
        <el-button :icon="Refresh" :loading="loading" @click="loadDocument">刷新</el-button>
      </div>
    </div>

    <el-alert v-if="errorMessage" type="error" :closable="false" show-icon :title="errorMessage" />
    <el-alert
      v-else-if="keyword && !visibleSections.length"
      type="info"
      :closable="false"
      show-icon
      title="没有找到匹配的接口定义"
    />

    <div v-if="markdown" class="help-document-layout">
      <aside class="help-document-toc">
        <strong>文档目录</strong>
        <button
          v-for="section in tocSections"
          :key="section.id"
          type="button"
          :class="[`level-${section.level}`]"
          @click="scrollToSection(section.id)"
        >
          {{ section.title }}
        </button>
      </aside>

      <main class="help-document-content">
        <section
          v-for="section in visibleSections"
          :id="section.id"
          :key="section.id"
          class="protocol-section"
          :class="[`level-${section.level}`]"
        >
          <h1 v-if="section.level === 1">{{ section.title }}</h1>
          <h2 v-else-if="section.level === 2">{{ section.title }}</h2>
          <h3 v-else>{{ section.title }}</h3>
          <pre>{{ section.body.trim() }}</pre>
        </section>
      </main>
    </div>
  </section>
</template>

<style scoped>
.help-document-page {
  min-width: 0;
}

.help-document-toolbar h2 {
  display: flex;
  align-items: center;
  gap: 8px;
  margin: 0;
}

.help-document-search {
  width: 300px;
}

.help-document-layout {
  display: grid;
  grid-template-columns: 260px minmax(0, 1fr);
  gap: 20px;
  align-items: start;
}

.help-document-toc {
  position: sticky;
  top: 16px;
  display: flex;
  flex-direction: column;
  max-height: calc(100vh - 120px);
  padding: 16px;
  overflow: auto;
  border: 1px solid #e3e8f0;
  border-radius: 8px;
  background: #f8fafc;
}

.help-document-toc strong {
  margin-bottom: 10px;
  color: #172033;
}

.help-document-toc button {
  padding: 7px 4px;
  border: 0;
  background: transparent;
  color: #475569;
  font: inherit;
  text-align: left;
  cursor: pointer;
}

.help-document-toc button:hover {
  color: var(--el-color-primary);
}

.help-document-toc button.level-3 {
  padding-left: 16px;
  font-size: 13px;
}

.help-document-content {
  min-width: 0;
}

.protocol-section {
  scroll-margin-top: 16px;
  margin-bottom: 18px;
  padding: 18px 20px;
  border: 1px solid #e3e8f0;
  border-radius: 8px;
  background: #ffffff;
}

.protocol-section h1,
.protocol-section h2,
.protocol-section h3 {
  margin: 0 0 14px;
  color: #172033;
}

.protocol-section h1 {
  font-size: 24px;
}

.protocol-section h2 {
  font-size: 20px;
}

.protocol-section h3 {
  font-size: 17px;
}

.protocol-section pre {
  margin: 0;
  overflow: auto;
  color: #334155;
  font: 13px/1.75 "SFMono-Regular", Consolas, "Liberation Mono", monospace;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}

@media (max-width: 980px) {
  .help-document-layout {
    grid-template-columns: 1fr;
  }

  .help-document-toc {
    position: static;
    max-height: 280px;
  }

  .help-document-search {
    width: 100%;
  }
}
</style>
