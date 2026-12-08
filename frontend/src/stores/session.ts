import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import * as authApi from '../api/auth'
import { resetCsrfToken } from '../api/http'

export const useSessionStore = defineStore('session', () => {
  const authenticated = ref(false)
  const initialized = ref(false)
  const me = ref<authApi.MeResponse | null>(null)
  const scope = ref<authApi.ScopeResponse | null>(null)

  const roles = computed(() => me.value?.roles ?? [])

  function markAuthenticated() {
    authenticated.value = true
    initialized.value = true
  }

  function hasRole(code: string) {
    return roles.value.includes(code)
  }

  async function loadMe() {
    me.value = await authApi.me()
    scope.value = await authApi.scope()
  }

  async function restore() {
    if (initialized.value) {
      return authenticated.value
    }
    try {
      await loadMe()
      authenticated.value = true
    } catch {
      authenticated.value = false
      me.value = null
      scope.value = null
    } finally {
      initialized.value = true
    }
    return authenticated.value
  }

  async function login(tenantCode: string, username: string, password: string) {
    await authApi.login(tenantCode, username, password)
    resetCsrfToken()
    authenticated.value = true
    initialized.value = true
    await loadMe()
  }

  async function logout() {
    try {
      await authApi.logout()
    } finally {
      resetCsrfToken()
      authenticated.value = false
      initialized.value = true
      me.value = null
      scope.value = null
    }
  }

  function clear() {
    authenticated.value = false
    me.value = null
    scope.value = null
  }

  return {
    authenticated,
    initialized,
    me,
    scope,
    roles,
    markAuthenticated,
    hasRole,
    loadMe,
    restore,
    login,
    logout,
    clear
  }
})
