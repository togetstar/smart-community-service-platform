export class ApiError extends Error {
  constructor(
    readonly status: number,
    readonly code: string,
    message: string,
  ) {
    super(message)
  }
}

export async function request<T>(path: string, init: RequestInit = {}): Promise<T> {
  const response = await fetch('/api' + path, { ...init, credentials: 'same-origin' })
  if (response.status === 204) return undefined as T
  if (response.ok) return response.json() as Promise<T>

  const error = await response.json().catch(() => null)
  throw new ApiError(response.status, error?.code ?? 'REQUEST_FAILED',
    error?.message ?? '暂时无法完成请求')
}
