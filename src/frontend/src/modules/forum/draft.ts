import type { PublishInput } from '../../api/forum'

export type Draft = { input: PublishInput; key: string }
export type DraftState = { input: PublishInput; submission: Draft | null }

export const draftStorageKey = (userId: string) => 'community:post-draft:' + userId

export function fingerprint(input: PublishInput): string {
  return JSON.stringify([input.boardId, input.title.trim(), input.body, input.isAnonymous])
}

export function prepareSubmission(input: PublishInput, previous: Draft | null, newKey: () => string): Draft {
  const copy = { ...input }
  if (previous && fingerprint(previous.input) === fingerprint(copy)) return { input: copy, key: previous.key }
  return { input: copy, key: newKey() }
}

function validInput(input: Partial<PublishInput> | null): input is PublishInput {
  return !!input && typeof input.boardId === 'string' && typeof input.title === 'string'
    && typeof input.body === 'string' && typeof input.isAnonymous === 'boolean'
}

export function readDraft(storage: Storage, userId: string): DraftState | null {
  try {
    const parsed = JSON.parse(storage.getItem(draftStorageKey(userId)) ?? 'null')
    if (!parsed || !validInput(parsed.input)) return null
    const submission = parsed.submission
    if (submission === null || (typeof submission?.key === 'string' && /^[\w-]{1,128}$/.test(submission.key)
      && validInput(submission.input))) return { input: parsed.input, submission }
  } catch { /* A malformed draft is ignored. */ }
  return null
}
