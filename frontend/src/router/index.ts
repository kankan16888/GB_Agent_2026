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
        path: '/',
        name: 'home',
        component: () => import('../views/HomeView.vue')
      }
    ]
  })

  router.beforeEach((to) => {
    const session = useSessionStore()
    if (to.meta.public) {
      return true
    }
    if (!session.authenticated) {
      return { path: '/login', query: { redirect: to.fullPath } }
    }
    return true
  })

  return router
}
