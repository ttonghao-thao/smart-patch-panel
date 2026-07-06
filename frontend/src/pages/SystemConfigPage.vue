<script setup lang="ts">
import CrudPage from '../components/CrudPage.vue';
import { resourceConfigs } from './resourceConfigs';
</script>

<template>
  <section class="page-block system-config-intro">
    <div>
      <h2>系统配置</h2>
      <p>NMS 作为客户端连接 MQTT；每条客户端配置绑定一个租户ID，租户ID 即 MQTT 规范中的 customer_id。</p>
    </div>
    <el-alert
      type="info"
      show-icon
      :closable="false"
      title="本期限定：一个 NMS 只对接一个 MQTT 服务；同一个 MQTT 服务可配置多个租户ID；租户类型 0 表示系统默认，1 表示普通。"
    />
  </section>

  <section class="system-config-steps">
    <div class="step-heading">
      <span>配置</span>
      <strong>NMS MQTT 客户端配置</strong>
    </div>
    <CrudPage :config="resourceConfigs.mqttConfigs" />
  </section>
</template>

<style scoped>
.system-config-intro {
  display: grid;
  gap: 12px;
}

.system-config-intro h2 {
  margin: 0 0 6px;
}

.system-config-intro p {
  margin: 0;
  color: var(--el-text-color-secondary);
}

.system-config-steps {
  display: grid;
  gap: 12px;
}

.step-heading {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 0 4px;
}

.step-heading span {
  border: 1px solid var(--el-color-primary);
  color: var(--el-color-primary);
  border-radius: 4px;
  padding: 2px 8px;
  font-size: 12px;
}

.step-heading strong {
  font-size: 16px;
}
</style>
