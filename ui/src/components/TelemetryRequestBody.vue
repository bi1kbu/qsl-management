<script setup lang="ts">
import type { TelemetryPreview, TelemetryReportDetail } from '../api/qsl-telemetry-api'

defineProps<{ data: TelemetryPreview | TelemetryReportDetail }>()
</script>

<template>
  <details class="telemetry-body">
    <summary>查看报文原文</summary>
    <p v-if="!('outcome' in data)">
      这份报文仅供预览，未发送。报告编号和参与设置版本为示例，正式上报时以实际发送的内容为准。
    </p>
    <p v-else-if="data.outcome === 'SUCCEEDED'">接收方已确认收到这份报告。</p>
    <p v-else-if="data.attemptCount === 0 && !data.lastAttemptAt">这份报告尚未发送。</p>
    <p v-else>接收方尚未确认收到这份报告。</p>
    <p>这里只显示报文正文，不含请求头或密钥。</p>
    <pre>{{ data.requestBody }}</pre>
  </details>
</template>

<style scoped>
.telemetry-body {
  min-width: 0;
}
.telemetry-body summary {
  cursor: pointer;
}
.telemetry-body p {
  margin: 8px 0;
}
.telemetry-body pre {
  max-width: 100%;
  padding: 12px;
  border-radius: 6px;
  background: #f8fafc;
  font:
    13px/1.6 ui-monospace,
    monospace;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
  user-select: text;
}
</style>
