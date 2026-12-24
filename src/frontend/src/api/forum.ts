export type Board = { id: string; name: string; sortOrder: number }
export type Author = { kind: 'NAMED'; userId: string; displayName: string }
  | { kind: 'ANONYMOUS'; displayName: string }
export type Page<T> = { items: T[]; page: number; pageSize: number; hasNext: boolean }
export type Post = {
  id: string; title: string; board: Pick<Board, 'id' | 'name'>; publishedAt: string
  author: Author; likeCount: number; commentCount: number
}
export type Comment = { id: string; body: string; author: Author; createdAt: string }
export type Detail = Post & {
  body: string; commentsEnabled: boolean; comments: Page<Comment>
  viewer: { isAuthor: boolean; liked: boolean; favorited: boolean } | null
}
export type ManagedPost = Pick<Post, 'id' | 'title' | 'board' | 'publishedAt'> & {
  status: 'VISIBLE' | 'HIDDEN' | 'DELETED'
}
export type Favorite = { postId: string; createdAt: string; available: boolean; post: Post | null }
export type PublishInput = { boardId: string; title: string; body: string; isAnonymous: boolean }
export type EditInput = Pick<PublishInput, 'boardId' | 'title' | 'body'>

import { request } from './request'
export { request, ApiError } from './request'

function query(values: Record<string, string | number>): string {
  return '?' + new URLSearchParams(Object.entries(values).map(([key, value]) => [key, String(value)]))
}

function change<T>(method: string, path: string, body?: object): Promise<T> {
  return request<T>(path, { method, ...(body ? { body: JSON.stringify(body) } : {}) })
}

export const forum = {
  boards: () => request<{ items: Board[] }>('/boards'),
  posts: (page: number, q = '', boardId = '') => request<Page<Post>>('/posts' + query({ page,
    ...(q ? { q } : {}), ...(boardId ? { boardId } : {}) })),
  detail: (id: string, page = 1) => request<Detail>('/posts/' + id + query({ commentPage: page })),
  mine: (page: number) => request<Page<ManagedPost>>('/me/posts' + query({ page })),
  favorites: (page: number) => request<Page<Favorite>>('/me/favorites' + query({ page })),
  publish: (input: PublishInput, key: string) => request<{ postId: string }>('/posts', {
    method: 'POST', headers: { 'Idempotency-Key': key }, body: JSON.stringify(input),
  }),
  edit: (id: string, input: EditInput) => change<ManagedPost>('PATCH', '/posts/' + id, input),
  remove: (id: string) => change<void>('DELETE', '/posts/' + id),
  like: (id: string, liked: boolean) => change<{ liked: boolean; likeCount: number }>(
    liked ? 'PUT' : 'DELETE', '/posts/' + id + '/like'),
  favorite: (id: string, favorited: boolean) => change<{ favorited: boolean }>(
    favorited ? 'PUT' : 'DELETE', '/posts/' + id + '/favorite'),
  comment: (id: string, body: string) => change<{ comment: Comment; commentCount: number }>(
    'POST', '/posts/' + id + '/comments', { body }),
  deleteComment: (id: string) => change<{ commentCount: number } | undefined>('DELETE', '/comments/' + id),
  commentSetting: (id: string, commentsEnabled: boolean) => change<{ commentsEnabled: boolean }>(
    'PUT', '/posts/' + id + '/comment-setting', { commentsEnabled }),
}

export const errorText = (error: unknown) => error instanceof Error ? error.message : '操作失败，请重试'
