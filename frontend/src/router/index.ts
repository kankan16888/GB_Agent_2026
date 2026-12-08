import { createRouter, createWebHistory, type Router } from 'vue-router'
import { useSessionStore } from '../stores/session'

export function createAppRouter(): Router {
  const router = createRouter({
    history: createWebHistory(),
    routes: [
      {
        path: '/login',
        name: 'login',
        component: () => import('../views/LoginView.vue'),
        meta: { public: true }
      },
      {
        path: '/403',
        name: 'forbidden',
        component: () => import('../views/ForbiddenView.vue')
      },
      {
        path: '/',
        component: () => import('../layouts/AppShell.vue'),
        children: [
          { path: '', name: 'home', component: () => import('../views/HomeView.vue') },
          {
            path: 'admin/users',
            name: 'admin-users',
            component: () => import('../views/admin/UsersView.vue'),
            meta: { requiresRole: 'tenant_admin' }
          },
          {
            path: 'admin/scopes',
            name: 'admin-scopes',
            component: () => import('../views/admin/ScopesView.vue'),
            meta: { requiresRole: 'tenant_admin' }
          },
          {
            path: 'admin/connection',
            name: 'admin-connection',
            component: () => import('../views/admin/ConnectionStatusView.vue'),
            meta: { requiresRole: 'tenant_admin' }
          },
          {
            path: 'admin/audit',
            name: 'admin-audit',
            component: () => import('../views/admin/AuditView.vue'),
            meta: { requiresRole: 'tenant_admin' }
          }
        ]
      }
    ]
  })

  router.beforeEach(async (to) => {
    const session = useSessionStore()
    if (to.meta.public) {
      return true
    }
    if (!session.authenticated && !session.initialized) {
      await session.restore()
    }
    if (!session.authenticated) {
      return { path: '/login', query: { redirect: to.fullPath } }
    }
    const requiredRole = to.meta.requiresRole as string | undefined
    if (requiredRole && !session.hasRole(requiredRole)) {
      return { path: '/403' }
    }
    return true
  })

  return router
}
