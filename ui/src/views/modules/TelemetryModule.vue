<script setup lang="ts">
import { Dialog, VAlert, VButton, VCard } from '@halo-dev/components'
import { computed, onMounted, onScopeDispose, ref } from 'vue'
import { utils } from '@halo-dev/ui-shared'
import {
  requestFailure,
  time,
  useTelemetryRequest,
  type RequestFailure,
} from '../../composables/use-telemetry-request'
import {
  telemetryApi,
  telemetryOutcomeLabels,
  type TelemetryPreview,
  type TelemetrySettings,
} from '../../api/qsl-telemetry-api'
import TelemetryRequestBody from '../../components/TelemetryRequestBody.vue'
import TelemetryReportLog from '../../components/TelemetryReportLog.vue'
import TelemetryCounts from '../../components/TelemetryCounts.vue'

const props = defineProps<{ editPermission: string }>()
const canEdit = computed(
  () =>
    Boolean(utils.permission.getUserPermissions()) && utils.permission.has([props.editPermission]),
)

const saved = useTelemetryRequest<TelemetrySettings>()
const preview = useTelemetryRequest<TelemetryPreview>()
const consent = ref(false)
const busy = ref(false)
const error = ref('')
const success = ref('')
const needsReload = ref(false)
const pollError = ref('')
let polling = false
let pollTimer: ReturnType<typeof setInterval> | undefined
let active = true
onScopeDispose(() => {
  active = false
  if (pollTimer !== undefined) clearInterval(pollTimer)
})

const disabled = computed(() => busy.value || saved.loading.value || needsReload.value)
const commandDisabled = computed(
  () => !canEdit.value || disabled.value || Boolean(saved.data.value?.auditPending),
)
const needsStopConfirmation = computed(
  () =>
    saved.data.value &&
    !saved.data.value.enabled &&
    saved.data.value.participationPending &&
    saved.data.value.lastResult.outcome === 'PAUSED',
)
const needsConsent = computed(() =>
  Boolean(saved.data.value?.enabled && saved.data.value.consentProtocolVersion !== 2),
)
const canParticipate = computed(
  () =>
    !commandDisabled.value &&
    saved.data.value?.receiverConfigured &&
    Boolean(saved.data.value.currentSiteUrl) &&
    consent.value &&
    (!saved.data.value.enabled || saved.data.value.urlChanged || needsConsent.value),
)
const canRetry = computed(
  () =>
    !commandDisabled.value &&
    saved.data.value?.receiverConfigured &&
    saved.data.value.participationPending &&
    !needsConsent.value &&
    (!saved.data.value.enabled || !saved.data.value.urlChanged),
)
const remoteLabels: Record<TelemetrySettings['remoteState'], string> = {
  UNKNOWN: '尚未确认',
  ENABLED: '已参与，纳入统计',
  STOPPED: '已停止，保留统计',
  EXCLUDED: '已停止，不纳入统计',
}

function accessDenied(failure: RequestFailure) {
  saved.clear()
  preview.clear()
  error.value = ''
  success.value = ''
  pollError.value = ''
  consent.value = false
  saved.failure.value = failure
}

async function load() {
  if (busy.value || saved.loading.value) return
  preview.clear()
  consent.value = false
  const value = await saved.run(telemetryApi.get)
  if (!active) return
  if (value) {
    consent.value = false
    needsReload.value = false
    error.value = ''
    success.value = ''
    pollError.value = ''
  } else if (saved.failure.value?.forbidden) {
    preview.clear()
    consent.value = false
  }
}
onMounted(async () => {
  pollTimer = setInterval(() => void refreshStatus(), 5000)
  await load()
})

async function refreshStatus() {
  const before = saved.data.value
  if (
    !before ||
    (!before.enabled && !before.pendingReportId && !before.participationPending) ||
    disabled.value ||
    polling
  )
    return
  polling = true
  try {
    const value = await telemetryApi.get()
    if (!active || disabled.value || saved.data.value?.version !== before.version) return
    if (
      value.currentSiteUrl !== before.currentSiteUrl ||
      value.receiverUrl !== before.receiverUrl ||
      value.revision !== before.revision
    ) {
      consent.value = false
      preview.clear()
      success.value = ''
    }
    saved.data.value = value
    pollError.value = ''
  } catch (cause) {
    if (!active || saved.data.value?.version !== before.version) return
    const failure = requestFailure(cause)
    if (failure.forbidden) accessDenied(failure)
    else pollError.value = failure.message
  } finally {
    polling = false
  }
}

async function inspect() {
  if (!canEdit.value || disabled.value || !saved.data.value || preview.loading.value) return
  await preview.run(telemetryApi.preview)
  if (preview.failure.value?.forbidden) accessDenied(preview.failure.value)
}

async function write(command: () => Promise<TelemetrySettings>, message: string) {
  if (!canEdit.value || disabled.value || !saved.data.value) return
  busy.value = true
  error.value = ''
  success.value = ''
  try {
    const result = await command()
    if (!active || !saved.data.value) return
    saved.data.value = result
    consent.value = false
    if (result.lastResult.outcome === 'SUCCEEDED') success.value = message
  } catch (cause) {
    if (!active) return
    const failure = requestFailure(cause)
    error.value = failure.message
    needsReload.value = true
    if (failure.forbidden) accessDenied(failure)
  } finally {
    if (active) busy.value = false
  }
}

async function participate() {
  const value = saved.data.value
  if (!value || !canParticipate.value) return
  await write(
    () =>
      telemetryApi.participation({
        version: value.version,
        enabled: true,
        consentProtocolVersion: 2,
        included: true,
        confirmSiteUrl: value.currentSiteUrl,
      }),
    value.urlChanged ? '已确认当前网址并恢复参与。' : '已参与用户体验改善计划。',
  )
}

function stop(included: boolean) {
  const value = saved.data.value
  if (
    !value?.siteId ||
    commandDisabled.value ||
    (included && !value.enabled && !(needsStopConfirmation.value && value.included))
  )
    return
  Dialog.warning({
    title: included ? '停止上报并保留本站统计？' : '停止上报并将本站移出统计？',
    description: included
      ? '本站将停止发送新报告。接收方会保留历史数据，并将最近一份报告继续计入公开统计。'
      : '本站将停止发送新报告。接收方会保留历史数据，公开统计将不再包含本站。',
    confirmText: included ? '停止并保留统计' : '停止并移出统计',
    confirmType: 'danger',
    cancelText: '取消',
    showCancel: true,
    onConfirm: async () => {
      if (!active || commandDisabled.value || saved.data.value?.version !== value.version) return
      await write(
        () => telemetryApi.participation({ version: value.version, enabled: false, included }),
        included ? '已停止上报，本站仍计入公开统计。' : '已停止上报，本站已移出公开统计。',
      )
    },
  })
}

async function retry() {
  const value = saved.data.value
  if (!value || !canRetry.value) return
  await write(() => telemetryApi.retry(value.version), '参与状态同步已完成。')
}

async function retryAudit() {
  const value = saved.data.value
  if (!value?.auditPending || disabled.value) return
  await write(() => telemetryApi.retryAudit(value.version), '已补记操作日志。')
}
</script>

<template>
  <div class="qsl-block telemetry-module">
    <p v-if="saved.loading.value" class="qsl-muted">正在读取参与状态…</p>
    <template v-if="saved.failure.value">
      <VAlert type="error" :closable="false" :title="saved.failure.value.message" />
      <div v-if="!saved.failure.value.forbidden" class="qsl-actions">
        <VButton @click="load">刷新状态</VButton>
      </div>
    </template>
    <VAlert
      v-if="error"
      type="error"
      :closable="false"
      title="请核对操作结果"
      :description="error"
    />
    <VAlert v-if="success" type="success" :closable="false" :title="success" />
    <VAlert
      v-if="pollError"
      type="warning"
      :closable="false"
      title="暂时无法获取最新状态"
      :description="pollError"
    />
    <VAlert
      v-if="needsReload && saved.data.value"
      type="warning"
      :closable="false"
      title="请先刷新参与状态"
      description="上一次操作可能已经生效。请先刷新页面，核对参与状态后再继续。"
    />
    <template v-if="saved.data.value">
      <VCard title="参与说明">
        <div class="qsl-meta-list">
          <p>
            您的参与有助于我们了解各版本的使用情况，改进通联记录和卡片管理功能。本计划默认关闭。本站超级管理员可以自愿参加，也可以随时退出。
          </p>
          <dl class="qsl-form-grid">
            <div>
              <dt class="qsl-field__label">统计接收方</dt>
              <dd>{{ saved.data.value.receiverUrl || '尚未配置' }}</dd>
            </div>
            <div>
              <dt class="qsl-field__label">本站当前网址</dt>
              <dd>{{ saved.data.value.currentSiteUrl || '尚未配置' }}</dd>
            </div>
          </dl>
          <div>
            <p><strong>会发送哪些信息？</strong></p>
            <p>
              报告包含插件版本、通联记录数和纸卡数。使用 3.x
              时，还会统计电子卡数量，以及已删除或已作废的记录数。为避免重复统计，报告还包含随机生成的站点编号、报告编号和统计时间。
            </p>
            <p>
              插件不会发送呼号、通联明细、卡片内容、通信地址或联系方式。您可以先在下方预览，预览时不会发送任何信息。
            </p>
          </div>
          <div>
            <p><strong>何时发送？</strong></p>
            <p>
              首次参与时，插件只登记本站网址，不会立即发送统计报告。此后，插件每天零点（按服务器时间）和每次成功启动后各发送一次报告。停机期间错过的报告不会补发。
            </p>
          </div>
          <div>
            <p><strong>谁能查看这些信息？</strong></p>
            <p>
              接收方只公开总体统计和按主版本（2.x、3.x）汇总的数据。本站网址、具体插件版本和本站统计记录仅供接收站超级管理员查看。
            </p>
          </div>
          <div>
            <p><strong>如何退出？</strong></p>
            <p>
              在“参与状态”中停止上报时，您可以选择是否将本站最后一份报告继续计入公开统计。无论您如何选择，接收方都会长期保留历史记录。
            </p>
          </div>
          <p>在 2.x 和 3.x 之间切换时，本站会保留您的选择和上报记录，仍按一个站点统计。</p>
        </div>
        <VAlert
          v-if="!saved.data.value.receiverConfigured"
          class="telemetry-notice"
          type="warning"
          :closable="false"
          title="暂时无法向接收方发送数据"
          description="请联系站点维护人员核对接收地址。您仍可预览本站数据。"
        />
      </VCard>

      <VCard title="参与状态">
        <dl class="qsl-form-grid">
          <div>
            <dt class="qsl-field__label">本站上报</dt>
            <dd>
              {{
                needsConsent
                  ? '已暂停，等待您确认上报内容'
                  : saved.data.value.enabled
                    ? saved.data.value.urlChanged
                      ? '已暂停，等待您确认本站网址'
                      : '已启用'
                    : '已停止'
              }}
            </dd>
          </div>
          <div>
            <dt class="qsl-field__label">是否计入公开统计</dt>
            <dd>
              {{
                saved.data.value.siteId
                  ? saved.data.value.included
                    ? '纳入统计'
                    : '不纳入统计'
                  : '尚未参与'
              }}
            </dd>
          </div>
          <div>
            <dt class="qsl-field__label">接收方上次确认的状态</dt>
            <dd>{{ remoteLabels[saved.data.value.remoteState] }}</dd>
          </div>
          <div>
            <dt class="qsl-field__label">服务器时区</dt>
            <dd>{{ saved.data.value.scheduleTimeZone }}</dd>
          </div>
          <div>
            <dt class="qsl-field__label">下次定时上报</dt>
            <dd>
              {{
                !needsConsent && !saved.data.value.urlChanged && saved.data.value.nextScheduledAt
                  ? time(saved.data.value.nextScheduledAt, saved.data.value.scheduleTimeZone)
                  : '尚未排定'
              }}
            </dd>
          </div>
          <div>
            <dt class="qsl-field__label">上次定时统计日期</dt>
            <dd>{{ saved.data.value.lastScheduledDate || '尚无记录' }}</dd>
          </div>
        </dl>
        <VAlert
          v-if="saved.data.value.participationPending && !needsConsent"
          class="telemetry-notice"
          type="warning"
          :closable="false"
          :title="
            saved.data.value.enabled
              ? '已保存您的选择，正在等待接收方确认'
              : '本站已停止上报，正在等待接收方确认'
          "
          description="您可以点击“重新同步参与状态”。接收方确认前，公开统计可能仍按您之前的选择显示。"
        />
        <VAlert
          v-if="needsStopConfirmation"
          class="telemetry-notice"
          type="warning"
          :closable="false"
          title="请再次确认是否保留统计"
          description="本站已停止上报，但接收方记录的选择与本站不同。请查看下方的操作结果，再确认是否将本站计入公开统计。"
        />
        <VAlert
          v-if="saved.data.value.urlChanged"
          class="telemetry-notice"
          type="warning"
          :closable="false"
          title="本站网址已更改"
          :description="`原登记网址：${saved.data.value.siteUrl}。请核对新网址，确认后再继续上报。`"
        />
        <VAlert
          v-if="saved.data.value.auditPending"
          class="telemetry-notice"
          type="warning"
          :closable="false"
          title="上次更改尚未记入操作日志"
          description="请点击“补记操作日志”，完成后即可继续。"
        />
        <VAlert
          v-if="needsConsent"
          class="telemetry-notice"
          type="warning"
          :closable="false"
          title="上报内容新增了插件版本，请重新确认"
          description="插件已暂停自动统计和上报。请阅读新的参与说明，再决定是否继续参与。您也可以直接停止上报。"
        />
        <p v-if="!canEdit" class="qsl-muted telemetry-notice">当前为只读模式。</p>
        <label
          v-if="
            canEdit && (!saved.data.value.enabled || saved.data.value.urlChanged || needsConsent)
          "
          class="telemetry-consent"
        >
          <input
            type="checkbox"
            v-model="consent"
            :disabled="
              commandDisabled ||
              !saved.data.value.receiverConfigured ||
              !saved.data.value.currentSiteUrl
            "
          />
          我已核对接收方和本站网址，同意按上述说明发送本站网址、插件版本和统计数据，并将本站计入公开统计。此选择适用于
          2.x 和 3.x。
        </label>
        <p v-if="!saved.data.value.currentSiteUrl" class="qsl-muted">
          请先在 Halo 设置中填写本站的外部访问地址。
        </p>
        <div class="qsl-actions telemetry-notice">
          <template v-if="canEdit">
            <VButton
              v-if="!saved.data.value.enabled || saved.data.value.urlChanged || needsConsent"
              type="primary"
              :disabled="!canParticipate"
              @click="participate"
              >{{
                saved.data.value.urlChanged
                  ? '确认当前网址并继续'
                  : needsConsent
                    ? '同意并继续参与'
                    : saved.data.value.siteId
                      ? '重新参与'
                      : '同意并参与'
              }}</VButton
            >
            <VButton
              v-if="saved.data.value.participationPending && !needsConsent"
              :disabled="!canRetry"
              @click="retry"
              >重新同步参与状态</VButton
            >
            <VButton
              v-if="
                saved.data.value.siteId &&
                (saved.data.value.enabled || (needsStopConfirmation && saved.data.value.included))
              "
              type="danger"
              :disabled="commandDisabled"
              @click="stop(true)"
              >{{ needsStopConfirmation ? '再次确认停止并保留统计' : '停止并保留统计' }}</VButton
            >
            <VButton
              v-if="
                saved.data.value.siteId &&
                (saved.data.value.enabled || saved.data.value.included || needsStopConfirmation)
              "
              type="danger"
              :disabled="commandDisabled"
              @click="stop(false)"
              >{{ needsStopConfirmation ? '再次确认停止并移出统计' : '停止并移出统计' }}</VButton
            >
            <VButton v-if="saved.data.value.auditPending" :disabled="disabled" @click="retryAudit"
              >补记操作日志</VButton
            >
          </template>
          <VButton :disabled="busy || saved.loading.value" @click="load">刷新状态</VButton>
        </div>
      </VCard>

      <VCard title="最近一次操作结果">
        <dl class="qsl-form-grid" aria-live="polite">
          <div>
            <dt class="qsl-field__label">结果</dt>
            <dd>{{ telemetryOutcomeLabels[saved.data.value.lastResult.outcome] }}</dd>
          </div>
          <div>
            <dt class="qsl-field__label">时间</dt>
            <dd>{{ time(saved.data.value.lastResult.at) }}</dd>
          </div>
          <div v-if="saved.data.value.lastResult.message">
            <dt class="qsl-field__label">说明</dt>
            <dd>{{ saved.data.value.lastResult.message }}</dd>
          </div>
        </dl>
        <p
          v-if="saved.data.value.pendingReportId && !needsConsent"
          class="qsl-muted telemetry-notice"
        >
          这份报告还在处理中。您可以在下方的“上报记录”中查看进度和重试时间。
        </p>
      </VCard>

      <VCard v-if="canEdit" title="本站上报预览">
        <div class="qsl-meta-list">
          <div class="qsl-actions">
            <VButton :disabled="disabled || preview.loading.value" @click="inspect">{{
              preview.loading.value ? '正在读取…' : '预览上报内容'
            }}</VButton>
            <span class="qsl-muted">预览只在本站进行，不会发送数据。</span>
          </div>
          <p>
            2.x
            的通联数不含收听记录。纸卡按不同版本分别计数，不包括标记为“不发卡”或“不创建卡片”的记录，也不包括线下活动中尚未制作的空白卡。
          </p>
          <p>电子卡、已删除和已作废的数量在 2.x 中均显示为 0。</p>
          <VAlert
            v-if="preview.failure.value"
            type="error"
            :closable="false"
            :title="preview.failure.value.message"
          />
          <template v-if="preview.data.value">
            <p>插件版本：{{ preview.data.value.pluginVersion }}</p>
            <p>本站网址：{{ preview.data.value.siteUrl || '尚未配置' }}</p>
            <TelemetryCounts :counts="preview.data.value.counts" />
            <p>
              采集时间（浏览器时区）：{{ time(preview.data.value.startedAt) }} 至
              {{ time(preview.data.value.completedAt) }}
            </p>
            <TelemetryRequestBody :data="preview.data.value" />
          </template>
        </div>
      </VCard>
      <TelemetryReportLog :revision="saved.data.value.version" @access-denied="accessDenied" />
    </template>
  </div>
</template>

<style scoped>
.telemetry-module {
  overflow-wrap: anywhere;
}
.telemetry-notice,
.telemetry-consent {
  margin-top: 14px;
}
.telemetry-consent {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  font-size: 14px;
  line-height: 1.6;
}
.telemetry-consent input {
  margin-top: 4px;
}
</style>
