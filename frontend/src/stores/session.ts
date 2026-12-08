import { defineStore } from 'pinia'
import { ref } from 'vue'

export const useSessionStore = defineStore('session', () => {
  const authenticated = ref(false)

  function markAuthenticated() {
    authenticated.value = true
  }

  function clear() {
    authenticated.value = false
  }

  return { authenticated, markAuthenticated, clear }
})
