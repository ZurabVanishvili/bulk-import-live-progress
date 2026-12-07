// Typed client for the backend REST API. Session cookie + SPA CSRF cookie (XSRF-TOKEN -> X-XSRF-TOKEN header).

export type ImportStatus = 'QUEUED' | 'RUNNING' | 'COMPLETED' | 'FAILED' | 'CANCELLED' | 'INTERRUPTED'

export const TERMINAL_STATUSES: ReadonlySet<ImportStatus> = new Set(['COMPLETED', 'FAILED', 'CANCELLED'])

export interface ImportJob {
  id: string
  owner: string
  fileName: string
  status: ImportStatus
  totalRows: number
  processedRows: number
  failedRows: number
  cancelRequested: boolean
  resumable: boolean
  errorMessage: string | null
  createdAt: string
  startedAt: string | null
  finishedAt: string | null
}

export interface Page<T> {
  content: T[]
  page: number
  size: number
  totalElements: number
  totalPages: number
}

/** STOMP payload on /user/queue/imports/{jobId}. */
export interface ProgressMessage {
  processed: number
  total: number
  failed: number
  rowsPerSec: number
  status: ImportStatus
}

export interface CurrentUser {
  username: string
  roles: string[]
}

export interface CreateImportResponse {
  jobId: string
  status: ImportStatus
  totalRows: number
}

interface ProblemDetail {
  title?: string
  detail?: string
  status?: number
}

export class ApiError extends Error {
  readonly status: number

  constructor(status: number, message: string) {
    super(message)
    this.status = status
  }
}

const CSRF_COOKIE = 'XSRF-TOKEN'
const CSRF_HEADER = 'X-XSRF-TOKEN'

function readCookie(name: string): string | undefined {
  return document.cookie
    .split('; ')
    .find((c) => c.startsWith(`${name}=`))
    ?.slice(name.length + 1)
}

async function ensureCsrfCookie(): Promise<string> {
  let token = readCookie(CSRF_COOKIE)
  if (!token) {
    await fetch('/api/auth/csrf', { credentials: 'same-origin' })
    token = readCookie(CSRF_COOKIE)
  }
  return decodeURIComponent(token ?? '')
}

async function request<T>(path: string, init: RequestInit = {}): Promise<T> {
  const method = (init.method ?? 'GET').toUpperCase()
  const headers = new Headers(init.headers)
  headers.set('Accept', 'application/json, application/problem+json')
  if (method !== 'GET' && method !== 'HEAD') {
    headers.set(CSRF_HEADER, await ensureCsrfCookie())
  }
  const response = await fetch(path, { ...init, method, headers, credentials: 'same-origin' })
  if (!response.ok) {
    let message = `${response.status} ${response.statusText}`
    try {
      const problem = (await response.json()) as ProblemDetail
      message = problem.detail ?? problem.title ?? message
    } catch {
      // not a problem+json body
    }
    throw new ApiError(response.status, message)
  }
  if (response.status === 204) {
    return undefined as T
  }
  return (await response.json()) as T
}

export const api = {
  me: () => request<CurrentUser>('/api/auth/me'),

  login: (username: string, password: string) =>
    request<CurrentUser>('/api/auth/login', {
      method: 'POST',
      body: new URLSearchParams({ username, password }),
    }),

  logout: () => request<void>('/api/auth/logout', { method: 'POST' }),

  /** XOR-masked token for the STOMP CONNECT frame. */
  stompCsrf: () => request<{ headerName: string; token: string }>('/api/auth/csrf'),

  listImports: (page = 0, size = 20) =>
    request<Page<ImportJob>>(`/api/imports?page=${page}&size=${size}`),

  upload: (file: File) => {
    const body = new FormData()
    body.append('file', file)
    return request<CreateImportResponse>('/api/imports', { method: 'POST', body })
  },

  cancel: (id: string) => request<ImportJob>(`/api/imports/${id}/cancel`, { method: 'POST' }),

  resume: (id: string) => request<ImportJob>(`/api/imports/${id}/resume`, { method: 'POST' }),

  errorReportUrl: (id: string) => `/api/imports/${id}/errors`,
}
