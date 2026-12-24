import { afterEach, describe, expect, it, vi } from 'vitest'
import { ApiError, forum } from './forum'

afterEach(() => vi.unstubAllGlobals())

describe('forum API client', () => {
  it('retains the caller submission key', async () => {
    const fetch = vi.fn().mockResolvedValue(new Response('{"postId":"301"}', { status: 201 }))
    vi.stubGlobal('fetch', fetch)
    await expect(forum.publish({ boardId: '12', title: '标题', body: '正文', isAnonymous: false }, 'same-key'))
      .resolves.toEqual({ postId: '301' })
    const [url, init] = fetch.mock.calls[0]
    expect(url).toBe('/api/posts')
    expect(new Headers(init.headers).get('Idempotency-Key')).toBe('same-key')
    expect(init.credentials).toBe('same-origin')
  })

  it('handles a 204 deletion without attempting JSON parsing', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(null, { status: 204 })))
    await expect(forum.remove('301')).resolves.toBeUndefined()
  })

  it('exposes structured failures so the draft can be kept', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(
      new Response('{"code":"SUBMISSION_NOT_CONFIRMED","message":"结果待确认"}', { status: 503 })))
    await expect(forum.publish({ boardId: '12', title: '标题', body: '正文', isAnonymous: false }, 'key'))
      .rejects.toMatchObject({ status: 503, code: 'SUBMISSION_NOT_CONFIRMED' } satisfies Partial<ApiError>)
  })
})
