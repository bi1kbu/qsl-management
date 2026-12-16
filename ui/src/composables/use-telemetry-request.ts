import { isAxiosError } from 'axios'
import { onScopeDispose, shallowRef } from 'vue'

export interface RequestFailure {
  forbidden: boolean
  message: string
}

export function requestFailure(error: unknown): RequestFailure {
  const response = isAxiosError<{ message?: string }>(error) ? error.response : undefined
  if (response?.status === 401 || response?.status === 403) {
    return {
      forbidden: true,
      message: '仅本站超级管理员可访问用户体验改善计划，请确认登录状态和权限。',
    }
  }
  return {
    forbidden: false,
    message: response?.data?.message || '读取或保存失败，请检查网络后重试。',
  }
}

export function time(value: string | null, timeZone?: string) {
  if (!value) return '尚无记录'
  try {
    return new Date(value).toLocaleString('zh-CN', { timeZone, hour12: false })
  } catch {
    return value
  }
}

// 切换页码、关闭详情或离开页面时，清除请求结果并使旧请求失效。
export function useTelemetryRequest<T>() {
  const data = shallowRef<T>()
  const loading = shallowRef(false)
  const failure = shallowRef<RequestFailure>()
  let revision = 0

  function clear() {
    revision++
    data.value = undefined
    failure.value = undefined
    loading.value = false
  }

  async function run(load: () => Promise<T>) {
    clear()
    const current = revision
    loading.value = true
    try {
      const result = await load()
      if (current === revision) {
        data.value = result
        return result
      }
    } catch (error) {
      if (current === revision) failure.value = requestFailure(error)
    } finally {
      if (current === revision) loading.value = false
    }
  }

  onScopeDispose(clear)
  return { data, loading, failure, clear, run }
}
