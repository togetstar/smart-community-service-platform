import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { useSession } from './session'

const profile = { userId: '42', nickname: '同学', avatarUrl: null, bio: '', updatedAt: '2026-12-31T00:00:00Z' }
beforeEach(() => { setActivePinia(createPinia()) })
afterEach(() => vi.unstubAllGlobals())

it('loads the private profile after login and clears it on logout', async () => {
  const fetch = vi.fn()
    .mockResolvedValueOnce(Response.json({ userId: profile.userId }))
    .mockResolvedValueOnce(Response.json(profile))
    .mockResolvedValueOnce(new Response(null, { status: 204 }))
  vi.stubGlobal('fetch', fetch)
  const session = useSession()
  await session.login('example@qq.com', 'test-input')
  expect(session.user).toEqual(profile)
  await session.logout()
  expect(session.user).toBeNull()
  expect(fetch.mock.calls.map(([url]) => url)).toEqual(['/api/auth/login', '/api/me/profile', '/api/auth/logout'])
})

it('ignores an old profile response after logout', async () => {
  let resolve!: (response: Response) => void
  const delayed = new Promise<Response>(done => { resolve = done })
  vi.stubGlobal('fetch', vi.fn().mockReturnValueOnce(delayed).mockResolvedValueOnce(new Response(null, { status: 204 })))
  const session = useSession()
  const old = session.refresh()
  await session.logout()
  resolve(Response.json(profile))
  await old
  expect(session.user).toBeNull()
})

it('keeps a visitor signed out after an expired session', async () => {
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue(Response.json({ code: 'AUTH_REQUIRED' }, { status: 401 })))
  const session = useSession()
  await session.refresh()
  expect(session.checked).toBe(true)
  expect(session.user).toBeNull()
})
