import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { qslMenuModules } from '../../../constants/menu-modules'
import type { TelemetrySettings } from '../../../api/qsl-telemetry-api'
import TelemetryModule from '../TelemetryModule.vue'

const state = vi.hoisted(() => ({
  get: vi.fn(),
  post: vi.fn(),
  confirm: vi.fn(),
  edit: true,
}))
vi.mock('@halo-dev/api-client', () => ({ axiosInstance: { get: state.get, post: state.post } }))
vi.mock('@halo-dev/ui-shared', () => ({
  utils: {
    permission: {
      getUserPermissions: () => ['plugin:qsl-management:telemetry:view'],
      has: (permissions: string[]) =>
        state.edit && permissions[0] === 'plugin:qsl-management:telemetry:edit',
    },
  },
}))
vi.mock('@halo-dev/components', async () => {
  const { defineComponent, h } = await import('vue')
  const panel = defineComponent({
    props: { title: String, description: String },
    setup:
      (props, { slots }) =>
      () =>
        h('section', [props.title, props.description, slots.default?.(), slots.footer?.()]),
  })
  return {
    Dialog: { warning: state.confirm },
    VAlert: panel,
    VButton: defineComponent({
      props: { disabled: Boolean },
      setup:
        (props, { slots }) =>
        () =>
          h('button', { disabled: props.disabled }, slots.default?.()),
    }),
    VCard: panel,
    VEmpty: panel,
    VModal: panel,
  }
})

const base = '/apis/console.api.qsl-management.bi1kbu.com/v1alpha1/telemetry'
const menu = qslMenuModules.find((item) => item.key === 'telemetry')!
const counts = {
  qsoTotal: 123,
  qsoDeleted: 0,
  paperTotal: 45,
  paperDeleted: 0,
  paperVoided: 0,
  eqslTotal: 0,
  eqslVoided: 0,
}
const settings = (): TelemetrySettings => ({
  version: 9,
  receiverUrl: 'https://stats.example.test',
  receiverConfigured: true,
  siteUrl: null,
  currentSiteUrl: 'https://station.example.test',
  siteId: null,
  enabled: false,
  included: false,
  revision: 0,
  consentProtocolVersion: null,
  participationPending: false,
  urlChanged: false,
  auditPending: false,
  pendingReportId: null,
  pendingReportNextRetryAt: null,
  pendingReportAttemptCount: 0,
  scheduleTimeZone: 'Asia/Shanghai',
  nextScheduledAt: null,
  lastScheduledDate: null,
  lastResult: {
    operation: 'NONE',
    outcome: 'NOT_ATTEMPTED',
    at: null,
    message: '',
    reportId: null,
  },
  remoteState: 'UNKNOWN',
})
const previewBody = '{"pluginVersion": "2.3.37", "reportId":"<b>预览</b>", "revision":1}'
const timestamp = '2026-12-16T08:00:00Z'
let wrapper: VueWrapper
let current: TelemetrySettings
const findButton = (label: string) =>
  wrapper.findAll('button').find((button) => button.text() === label)

async function render() {
  wrapper = mount(TelemetryModule, { props: { editPermission: menu.editPermission } })
  await flushPromises()
}
beforeEach(() => {
  vi.clearAllMocks()
  state.edit = true
  current = settings()
  state.get.mockImplementation(async (url: string) => {
    if (url === base) return { data: current }
    if (url === base + '/logs') return { data: { items: [], total: 0, page: 1, size: 20 } }
    throw new Error('出现非预期的查询')
  })
  state.post.mockImplementation(async (url: string) => {
    if (url === base + '/preview')
      return {
        data: {
          siteUrl: current.currentSiteUrl,
          counts,
          pluginVersion: '2.3.37',
          requestBody: previewBody,
          startedAt: timestamp,
          completedAt: timestamp,
        },
      }
    return {
      data: { ...current, version: 10, enabled: true, included: true, consentProtocolVersion: 2 },
    }
  })
})
afterEach(() => {
  wrapper.unmount()
  vi.useRealTimers()
})

it('配置菜单的编辑权限依赖查看权限，只读时不提供预览或写入口', async () => {
  expect(menu).toMatchObject({
    title: '用户体验改善计划',
    group: '配置',
    viewPermission: 'plugin:qsl-management:telemetry:view',
    editPermission: 'plugin:qsl-management:telemetry:edit',
    editDependencies: ['plugin:qsl-management:telemetry:view'],
  })
  state.edit = false
  await render()
  expect(wrapper.text()).toContain('只读模式')
  expect(wrapper.find('input').exists()).toBe(false)
  expect(findButton('预览上报内容')).toBeUndefined()
  expect(state.post).not.toHaveBeenCalled()
})

it('预览仅调用本站接口，展示版本与七项数量，勾选后才提交共享参与决定', async () => {
  await render()
  expect(state.post).not.toHaveBeenCalled()
  expect(findButton('同意并参与')!.attributes('disabled')).toBeDefined()
  expect(wrapper.text()).toContain('不会发送呼号、通联明细')
  expect(wrapper.text()).toContain('不会立即发送统计报告')
  expect(wrapper.text()).toContain('接收站超级管理员')
  expect(wrapper.text()).toContain('长期保留历史记录')
  await findButton('预览上报内容')!.trigger('click')
  await flushPromises()
  expect(state.post).toHaveBeenCalledExactlyOnceWith(base + '/preview')
  expect(wrapper.text()).toContain('2.3.37')
  expect(wrapper.text()).toContain('不含收听记录')
  expect(wrapper.text()).toContain('插件版本：2.3.37')
  expect(wrapper.text()).toContain('本站网址：https://station.example.test')
  const disclosure = wrapper.get('details')
  expect(disclosure.get('summary').text()).toBe('查看报文原文')
  expect(disclosure.attributes('open')).toBeUndefined()
  expect(disclosure.text()).toContain('仅供预览，未发送')
  expect(disclosure.text()).toContain('不含请求头或密钥')
  expect(disclosure.get('pre').element.textContent).toBe(previewBody)
  expect(disclosure.find('b').exists()).toBe(false)
  expect(wrapper.text().replace(previewBody, '')).not.toMatch(
    /pluginVersion|siteUrl|qsoTotal|QSO（|eQSL（/,
  )
  expect(wrapper.findAll('tbody td').map((item) => item.text())).toEqual([
    '123',
    '0',
    '不适用',
    '45',
    '0',
    '0',
    '0',
    '不适用',
    '0',
  ])
  await wrapper.get('input[type="checkbox"]').setValue(true)
  await findButton('同意并参与')!.trigger('click')
  await flushPromises()
  expect(state.post).toHaveBeenLastCalledWith(base + '/participation', {
    version: 9,
    enabled: true,
    included: true,
    consentProtocolVersion: 2,
    confirmSiteUrl: current.currentSiteUrl,
  })
  expect(wrapper.find('input').exists()).toBe(false)
})

it('原参与者须重新同意，旧决定不能补办，但仍可明确停止并排除统计', async () => {
  Object.assign(current, {
    enabled: true,
    included: true,
    siteId: 'site',
    participationPending: true,
  })
  await render()
  expect(wrapper.text()).toContain('上报内容新增了插件版本')
  expect(findButton('同意并继续参与')!.attributes('disabled')).toBeDefined()
  expect(findButton('重新同步参与状态')).toBeUndefined()
  await findButton('停止并移出统计')!.trigger('click')
  expect(state.post).not.toHaveBeenCalled()
  await state.confirm.mock.calls[0][0].onConfirm()
  expect(state.post).toHaveBeenCalledExactlyOnceWith(base + '/participation', {
    version: 9,
    enabled: false,
    included: false,
  })
})

it('状态拒绝访问时显示超级管理员限制，不读取日志或预览', async () => {
  state.get.mockRejectedValueOnce({ isAxiosError: true, response: { status: 403 } })
  await render()
  expect(wrapper.text()).toContain('仅本站超级管理员')
  expect(state.get).toHaveBeenCalledExactlyOnceWith(base)
  expect(state.post).not.toHaveBeenCalled()
})

const report = (id: string) => ({
  reportId: id,
  siteId: 'site',
  trigger: 'STARTUP',
  outcome: 'UNKNOWN',
  createdAt: timestamp,
  attemptCount: 1,
  lastAttemptAt: timestamp,
  nextRetryAt: timestamp as string | null,
  report: {
    reportId: id,
    protocolVersion: 2,
    pluginVersion: '2.3.37',
    revision: 4,
    counts,
    startedAt: timestamp,
    completedAt: timestamp,
  },
})
const page = (...items: ReturnType<typeof report>[]) => ({
  data: { items, page: 1, total: items.length, size: 20 },
})

it('报文只在详情显示，按编号原样读取，刷新列表时保留原文并更新接收状态', async () => {
  const item = report('report/1')
  const requestBody = '{ "reportId":"report/1", "revision":4, "pluginVersion":"2.3.37" }'
  state.get
    .mockResolvedValueOnce({ data: current })
    .mockResolvedValueOnce(page(item))
    .mockResolvedValueOnce({ data: { ...item, requestBody } })
    .mockResolvedValueOnce(page({ ...item, outcome: 'SUCCEEDED', nextRetryAt: null }))
  await render()
  expect(state.get).toHaveBeenNthCalledWith(2, base + '/logs', { params: { page: 1, size: 20 } })
  expect(wrapper.find('pre').exists()).toBe(false)
  await findButton('查看上报内容')!.trigger('click')
  await flushPromises()
  expect(state.get).toHaveBeenLastCalledWith(base + '/logs/report%2F1')
  expect(wrapper.get('details').text()).toContain('站点编号：site')
  expect(wrapper.get('details').text()).toContain('上报协议版本：2')
  expect(wrapper.get('details').text()).toContain('参与设置版本：4')
  expect(wrapper.text().replace(requestBody, '')).not.toMatch(
    /pluginVersion|reportId|protocolVersion|revision|qsoTotal/,
  )
  expect(wrapper.get('pre').element.textContent).toBe(requestBody)
  expect(wrapper.text()).toContain('尚未确认收到')
  await findButton('刷新上报记录')!.trigger('click')
  await flushPromises()
  expect(wrapper.get('pre').element.textContent).toBe(requestBody)
  expect(wrapper.text()).toContain('已确认收到')
})

it('切换报告后，迟到的详情不会覆盖当前报文', async () => {
  const first = report('first')
  const second = report('second')
  let finish!: (value: unknown) => void
  state.get
    .mockResolvedValueOnce({ data: current })
    .mockResolvedValueOnce(page(first, second))
    .mockImplementationOnce(() => new Promise((resolve) => (finish = resolve)))
    .mockResolvedValueOnce({ data: { ...second, requestBody: '{"reportId":"second"}' } })
  await render()
  const actions = wrapper.findAll('button').filter((item) => item.text() === '查看上报内容')
  await actions[0]!.trigger('click')
  await actions[1]!.trigger('click')
  finish({ data: { ...first, requestBody: '{"reportId":"first"}' } })
  await flushPromises()
  expect(wrapper.get('pre').element.textContent).toBe('{"reportId":"second"}')
  await findButton('关闭')!.trigger('click')
  expect(wrapper.find('pre').exists()).toBe(false)
})
