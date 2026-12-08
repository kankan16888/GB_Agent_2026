import { request } from './http'

export interface UserSummary {
  id: string
  username: string
  displayName: string
  status: string
  roles: string[]
  stores: string[]
  categories: string[]
}

export interface Option {
  code: string
  name: string
}

export interface ScopeOptions {
  stores: Option[]
  categories: Option[]
}

export interface CreateUserPayload {
  username: string
  displayName: string
  password: string
  roleCodes: string[]
  storeCodes: string[]
  categoryCodes: string[]
}

export interface AuditEvent {
  auditId: number
  action: string
  result: string
  userId: string | null
  traceId: string | null
  occurredAt: string
  detailJson: string
}

export interface AuditPage {
  items: AuditEvent[]
  page: number
  size: number
  total: number
}

export interface VerifyResult {
  valid: boolean
  checked: number
  firstBrokenAuditId: number | null
}

export interface ConnectionStatus {
  configured: boolean
  status: string
  lastCheckAt: string | null
}

export function listUsers() {
  return request<UserSummary[]>('/api/admin/users')
}

export function scopeOptions() {
  return request<ScopeOptions>('/api/admin/users/scope-options')
}

export function createUser(payload: CreateUserPayload) {
  return request<UserSummary>('/api/admin/users', { body: payload })
}

export function updateRoles(id: string, roleCodes: string[]) {
  return request<void>(`/api/admin/users/${id}/roles`, { method: 'PUT', body: { roleCodes } })
}

export function updateScope(id: string, storeCodes: string[], categoryCodes: string[]) {
  return request<void>(`/api/admin/users/${id}/scope`, {
    method: 'PUT',
    body: { storeCodes, categoryCodes }
  })
}

export function disableUser(id: string) {
  return request<void>(`/api/admin/users/${id}/disable`, { method: 'POST' })
}

export function connectionStatus() {
  return request<ConnectionStatus>('/api/admin/connection')
}

export function auditPage(page: number, size: number, action?: string) {
  const params = new URLSearchParams({ page: String(page), size: String(size) })
  if (action) {
    params.set('action', action)
  }
  return request<AuditPage>(`/api/admin/audit?${params.toString()}`)
}

export function verifyAuditChain() {
  return request<VerifyResult>('/api/admin/audit/verify', { method: 'POST' })
}
