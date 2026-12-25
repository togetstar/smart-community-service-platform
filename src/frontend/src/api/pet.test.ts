import { afterEach, expect, it, vi } from 'vitest'
import { checkIn, displayDay, loadPet } from './pet'

afterEach(() => vi.unstubAllGlobals())

it('已有宠物刷新只读，复用同源会话', async () => {
  const fetch = vi.fn().mockResolvedValue(Response.json({ id: '81', growthValue: 5 }))
  vi.stubGlobal('fetch', fetch)
  await expect(loadPet()).resolves.toMatchObject({ id: '81', growthValue: 5 })
  expect(fetch).toHaveBeenCalledTimes(1)
  expect(fetch).toHaveBeenCalledWith('/api/me/pet', { credentials: 'same-origin' })
})

it('仅当明确未初始化时才发起无正文 PUT', async () => {
  const fetch = vi.fn().mockResolvedValueOnce(Response.json({ code: 'PET_NOT_FOUND' }, { status: 404 }))
    .mockResolvedValueOnce(Response.json({ id: '81' }, { status: 201 }))
  vi.stubGlobal('fetch', fetch)
  await expect(loadPet()).resolves.toEqual({ id: '81' })
  expect(fetch).toHaveBeenCalledTimes(2)
  expect(fetch).toHaveBeenLastCalledWith('/api/me/pet', { method: 'PUT', credentials: 'same-origin' })
})

it.each([401, 403, 404, 503])('其他错误 %i 不触发创建', async status => {
  const fetch = vi.fn().mockResolvedValue(Response.json({ code: 'OTHER' }, { status }))
  vi.stubGlobal('fetch', fetch)
  await expect(loadPet()).rejects.toMatchObject({ status })
  expect(fetch).toHaveBeenCalledTimes(1)
})

it('丢失签到响应不自动重发，也不提交账号、日期或成长值', async () => {
  const fetch = vi.fn().mockRejectedValue(new TypeError('offline'))
  vi.stubGlobal('fetch', fetch)
  await expect(checkIn()).rejects.toThrow('offline')
  expect(fetch).toHaveBeenCalledTimes(1)
  expect(fetch).toHaveBeenCalledWith('/api/me/pet/check-ins', { method: 'POST', credentials: 'same-origin' })
})

it('同日重复以服务端快照为准', async () => {
  const data = { duplicate: true, growthDelta: 0, pet: { growthValue: 10, checkedInToday: true } }
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue(Response.json(data)))
  await expect(checkIn()).resolves.toEqual(data)
})

it('页面日期在上海零点切换', () => {
  expect(displayDay(new Date('2026-12-24T15:59:59Z'))).toBe('2026-12-24')
  expect(displayDay(new Date('2026-12-24T16:00:00Z'))).toBe('2026-12-25')
})
