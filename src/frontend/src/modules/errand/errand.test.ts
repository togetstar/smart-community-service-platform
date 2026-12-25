import { describe, it, expect, vi, afterEach } from 'vitest'
import { cents, canAdvance, publisher, resolutionBody, type Detail, type Message, type Review } from './errand'

afterEach(() => vi.unstubAllGlobals())

describe('跑腿任务', () => {
  it('把元精确转换为分，拒绝负数和多余小数位', () => {
    expect(cents('0.29')).toBe(29)
    expect(cents('1.1')).toBe(110)
    for (const value of ['0', '-1', '0.001', '1e4', '21474836.48']) expect(() => cents(value)).toThrow()
  })

  it('按角色及待处理申请显示履约操作', () => {
    const task = { viewerRole: 'ACCEPTOR', status: 'ACCEPTED' } as Detail
    expect(canAdvance(task)).toBe(true)
    expect(canAdvance({ ...task, pendingCancellationId: '1' })).toBe(false)
    expect(canAdvance({ ...task, viewerRole: 'PUBLISHER' })).toBe(false)
    expect(canAdvance({ ...task, viewerRole: 'PUBLISHER', status: 'AWAITING_CONFIRMATION' })).toBe(true)
  })

  it('丢响应后保留发布键，修改报酬后更换，按北京时间提交', async () => {
    const fetch = vi.fn().mockRejectedValueOnce(new TypeError('network'))
      .mockImplementation(() => Promise.resolve(Response.json({ taskId: '7' })))
    vi.stubGlobal('fetch', fetch)
    const draft = { summary: '取书', content: '图书馆', deadline: '2099-01-01T10:00', reward: '5', handover: '' }
    const publish = publisher()
    await expect(publish(draft)).rejects.toThrow()
    await publish(draft)
    await publish({ ...draft, reward: '6' })
    const keys = fetch.mock.calls.map(([, init]) => init.headers.get('Idempotency-Key'))
    expect(keys[0]).toBeTruthy()
    expect(keys[0]).toBe(keys[1])
    expect(keys[2]).not.toBe(keys[1])
    expect(JSON.parse(fetch.mock.calls[1][1].body).deadlineAt).toBe('2099-01-01T02:00:00.000Z')
  })

  it('结案须读完发言，按已读编号去重并携带原版本', () => {
    const review = { task: { version: 3 } } as Review
    const messages = [{ id: '1' }, { id: '2' }, { id: '2' }] as Message[]
    expect(() => resolutionBody(review, messages, true, '处理', false, '', '')).toThrow()
    expect(() => resolutionBody(review, messages, false, '处理', true, '', '')).toThrow()
    expect(resolutionBody(review, messages, false, '处理', false, '', '')).toEqual({
      expectedVersion: 3, expectedMessageCount: 2, opinion: '处理', action: 'NONE',
    })
  })
})
