import { beforeEach, describe, expect, it } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createAppRouter } from '../router'
import { useSessionStore } from '../stores/session'

describe('admin route guard', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
  })

  it('redirects unauthenticated admin access to login', async () => {
    const router = createAppRouter()
    await router.push('/admin/users')
    await router.isReady()
    expect(router.currentRoute.value.path).toBe('/login')
  })

  it('shows 403 for a store manager', async () => {
    const session = useSessionStore()
    session.authenticated = true
    session.me = {
      tenantId: '11111111-1111-1111-1111-111111111111',
      userId: 'u-1',
      displayName: '店长',
      roles: ['store_manager'],
      scope: { stores: ['S001'], categories: [] }
    }

    const router = createAppRouter()
    await router.push('/admin/users')
    await router.isReady()
    expect(router.currentRoute.value.path).toBe('/403')
  })

  it('allows tenant admin to reach admin users', async () => {
    const session = useSessionStore()
    session.authenticated = true
    session.me = {
      tenantId: '11111111-1111-1111-1111-111111111111',
      userId: 'u-2',
      displayName: '管理员',
      roles: ['tenant_admin'],
      scope: { stores: [], categories: [] }
    }

    const router = createAppRouter()
    await router.push('/admin/users')
    await router.isReady()
    expect(router.currentRoute.value.path).toBe('/admin/users')
  })
})
