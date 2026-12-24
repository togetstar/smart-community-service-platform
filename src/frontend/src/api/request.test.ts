import { afterEach, expect, it, vi } from 'vitest'
import { request } from './request'

afterEach(() => vi.unstubAllGlobals())

it('preserves the API prefix and session cookie policy', async () => {
  const fetch = vi.fn().mockResolvedValue(Response.json({ items: [] }))
  vi.stubGlobal('fetch', fetch)
  await expect(request('/boards')).resolves.toEqual({ items: [] })
  expect(fetch).toHaveBeenCalledWith('/api/boards', { credentials: 'same-origin' })
})

it('preserves a structured API error', async () => {
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue(Response.json(
    { code: 'AUTH_REQUIRED', message: '请先登录' }, { status: 401 },
  )))
  await expect(request('/me/profile')).rejects.toMatchObject({ status: 401, code: 'AUTH_REQUIRED' })
})
