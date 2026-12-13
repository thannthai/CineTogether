import { env } from '../../config/env'
import { ApiError, problemFrom } from './apiError'
import { getAccessToken } from './supabase'

type Query = Record<string, string | number | undefined>
type Options = { query?: Query; body?: unknown; signal?: AbortSignal; auth?: boolean; keepalive?: boolean }

// The token is sent only when `auth` is set: the backend answers 401 to a bad token even on public endpoints.
async function request<T>(method: string, path: string, { query = {}, body, signal, auth, keepalive }: Options): Promise<T> {
  const params = new URLSearchParams()
  for (const [key, value] of Object.entries(query)) {
    if (value !== undefined && value !== '') params.set(key, String(value))
  }
  const search = params.toString()

  const headers: Record<string, string> = {}
  if (auth) {
    const token = await getAccessToken()
    if (!token) throw new ApiError(401, 'UNAUTHENTICATED')
    headers.Authorization = `Bearer ${token}`
  }
  if (body !== undefined) headers['Content-Type'] = 'application/json'

  const response = await fetch(`${env.apiBaseUrl}${path}${search ? `?${search}` : ''}`, {
    method,
    headers,
    body: body === undefined ? undefined : JSON.stringify(body),
    signal,
    // The request may outlive the page (a save while it closes); only small bodies are allowed with it.
    keepalive,
  })
  if (!response.ok) {
    const problem: unknown = await response.json().catch(() => null)
    throw new ApiError(response.status, problemFrom(problem).code)
  }
  // 204 (kick, end): there is no body to read.
  if (response.status === 204) return undefined as T
  return (await response.json()) as T
}

export const apiGet = <T>(path: string, query: Query = {}, signal?: AbortSignal) =>
  request<T>('GET', path, { query, signal })

export const apiGetAuth = <T>(path: string, query: Query = {}, signal?: AbortSignal) =>
  request<T>('GET', path, { query, signal, auth: true })

export const apiPatchAuth = <T>(path: string, body: unknown, signal?: AbortSignal) =>
  request<T>('PATCH', path, { body, signal, auth: true })

// An empty body is allowed: the user in the token is always the one acting, so many calls need nothing else.
export const apiPostAuth = <T>(path: string, body?: unknown, signal?: AbortSignal, keepalive?: boolean) =>
  request<T>('POST', path, { body, signal, auth: true, keepalive })

export const apiPutAuth = <T>(path: string, body: unknown, { signal, keepalive }: { signal?: AbortSignal; keepalive?: boolean } = {}) =>
  request<T>('PUT', path, { body, signal, auth: true, keepalive })

export const apiDeleteAuth = <T>(path: string, signal?: AbortSignal) => request<T>('DELETE', path, { signal, auth: true })
