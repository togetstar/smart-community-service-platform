export class ApiError extends Error {
  constructor(readonly status: number, readonly code: string, message: string) { super(message) }
}

export async function request<T>(path: string, init: RequestInit = {}): Promise<T> {
  const headers = new Headers(init.headers)
  if (init.body) headers.set('Content-Type', 'application/json')
  const result = await fetch('/api' + path, { ...init, ...(headers.keys().next().done ? {} : { headers }), credentials: 'same-origin' })
  if (result.status === 204) return undefined as T
  const data = await result.json().catch(() => null)
  if (result.status === 401 && data?.code === 'AUTH_REQUIRED' && typeof window !== 'undefined')
    window.dispatchEvent(new Event('session-expired'))
  if (!result.ok) throw new ApiError(result.status, data?.code ?? 'REQUEST_FAILED',
    data?.message ?? '暂时无法完成请求，请稍后重试')
  return data as T
}
