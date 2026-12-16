<script setup lang="ts">
import type { TelemetryCounts } from '../api/qsl-telemetry-api'

defineProps<{ counts: TelemetryCounts }>()
</script>

<template>
  <div class="qsl-table-wrap">
    <table class="qsl-table" aria-label="上报数据明细">
      <thead>
        <tr>
          <th scope="col">记录类型</th>
          <th scope="col">总数</th>
          <th scope="col">已删除</th>
          <th scope="col">已作废</th>
        </tr>
      </thead>
      <tbody>
        <tr>
          <th scope="row">通联</th>
          <td>{{ counts.qsoTotal }}</td>
          <td>{{ counts.qsoDeleted }}</td>
          <td>不适用</td>
        </tr>
        <tr>
          <th scope="row">纸卡（含眼球卡）</th>
          <td>{{ counts.paperTotal }}</td>
          <td>{{ counts.paperDeleted }}</td>
          <td>{{ counts.paperVoided }}</td>
        </tr>
        <tr>
          <th scope="row">电子卡</th>
          <td>{{ counts.eqslTotal }}</td>
          <td>不适用</td>
          <td>{{ counts.eqslVoided }}</td>
        </tr>
      </tbody>
    </table>
  </div>
</template>
