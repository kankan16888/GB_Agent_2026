import { afterEach, vi } from 'vitest'

// 单元测试不访问真实网络：未登录路由守卫会请求 /api/me，必须快速失败而不是等待超时。
vi.stubGlobal(
  'fetch',
  vi.fn(() => Promise.reject(new TypeError('fetch disabled in unit tests')))
)

afterEach(() => {
  vi.clearAllMocks()
})
