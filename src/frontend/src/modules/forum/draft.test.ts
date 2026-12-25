import { describe, expect, it } from 'vitest'
import { draftStorageKey, prepareSubmission } from './draft'

describe('post draft', () => {
  const input = { boardId: '12', title: '测试帖子', body: '测试内容', isAnonymous: false }

  it('keeps the same submission key when retrying the same request', () => {
    const first = prepareSubmission(input, null, () => 'key1')
    const second = prepareSubmission({ ...input, title: ' 测试帖子 ' }, first, () => 'key2')
    expect(second.key).toBe('key1')
  })

  it('allocates a fresh key on an actual content change', () => {
    const first = prepareSubmission(input, null, () => 'key1')
    expect(prepareSubmission({ ...input, body: '更新' }, first, () => 'key2').key).toBe('key2')
    expect(prepareSubmission({ ...input, isAnonymous: true }, first, () => 'key3').key).toBe('key3')
  })

  it('keeps personal draft storage separate by account', () => {
    expect(draftStorageKey('1')).not.toBe(draftStorageKey('2'))
  })
})
