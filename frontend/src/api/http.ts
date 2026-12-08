export class HttpError extends Error {
  constructor(public readonly status: number) {
    super(`HTTP ${status}`)
  }
}

interface CsrfToken {
  token: string
  headerName: string
}

let csrfToken: CsrfToken | null = null

export function resetCsrfToken() {
  csrfToken = null
}

async function loadCsrfToken(): Promise<CsrfToken> {
  if (!csrfToken) {
    const response = await fetch('/api/auth/csrf', { credentials: 'include' })
    if (response.status === 401) {
      window.location.assign('/login')
      throw new HttpError(401)
    }
    if (!response.ok) {
      throw new HttpError(response.status)
    }
    csrfToken = (await response.json()) as CsrfToken
  }
  return csrfToken
}

interface RequestOptions {
  method?: string
  body?: unknown
  csrf?: boolean
}

export async function request<T>(path: string, options: RequestOptions = {}): Promise<T> {
  const method = options.method ?? (options.body === undefined ? 'GET' : 'POST')
  const headers: Record<string, string> = {}
  if (options.body !== undefined) {
    headers['Content-Type'] = 'application/json'
  }
  if (method !== 'GET' && method !== 'HEAD' && options.csrf !== false) {
    const token = await loadCsrfToken()
    headers[token.headerName] = token.token
  }

  const response = await fetch(path, {
    method,
    headers,
    credentials: 'include',
    body: options.body === undefined ? undefined : JSON.stringify(options.body)
  })

  if (response.status === 401) {
    window.location.assign('/login')
    throw new HttpError(401)
  }
  if (!response.ok) {
    throw new HttpError(response.status)
  }
  if (response.status === 204) {
    return undefined as T
  }
  const text = await response.text()
  return (text ? JSON.parse(text) : undefined) as T
}
