import { request } from './http'

export interface LoginResponse {
  userId: string
  tenantId: string
  displayName: string
}

export interface MeResponse {
  tenantId: string
  userId: string
  displayName: string
  roles: string[]
  scope: { stores: string[]; categories: string[] }
}

export interface ScopeResponse {
  stores: string[]
  categories: string[]
  expiresAt: string
}

export function login(tenantCode: string, username: string, password: string) {
  return request<LoginResponse>('/api/auth/login', {
    body: { tenantCode, username, password },
    csrf: false
  })
}

export function logout() {
  return request<void>('/api/auth/logout', { method: 'POST' })
}

export function me() {
  return request<MeResponse>('/api/me')
}

export function scope() {
  return request<ScopeResponse>('/api/me/scope')
}
