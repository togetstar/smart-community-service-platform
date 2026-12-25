import { request, ApiError } from '../../api/request'

export const labels = {
  OPEN: '待接单', ACCEPTED: '已接单', AWAITING_CONFIRMATION: '待确认',
  COMPLETED: '已完成', CANCELLED: '已取消', EXPIRED: '已过期',
}
export type Status = keyof typeof labels
export interface Page<T> { items: T[]; page: number; pageSize: number; hasNext: boolean }
export interface Task {
  id: string; summary: string; rewardCents: number; deadlineAt: string; status: Status; createdAt: string
}
export interface Detail extends Task {
  content: string; viewerRole: 'PUBLISHER' | 'ACCEPTOR' | 'NONE'; hasAcceptor: boolean
  pendingCancellationId?: string | null; disputeIds?: string[]
}
export interface Cancellation {
  requestId: string; reason: string; viewerRole: 'REQUESTER' | 'RESPONDER'; status: string; expiresAt: string
}
export interface Dispute {
  id: string; taskId: string; description: string; status: 'PENDING' | 'RESOLVED'; createdAt: string
  resolution: null | { opinion: string; reason: string; beforeStatus: Status; afterStatus: Status; handledAt: string }
}
export interface Message { id: string; senderRole: 'PUBLISHER' | 'ACCEPTOR'; content: string; createdAt: string }
export interface Review { dispute: Dispute; task: { status: Status; version: number } }

export const dateText = (value: string) => new Date(value).toLocaleString('zh-CN', {
  timeZone: 'Asia/Shanghai', year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit',
})
export const money = (cents: number) => '¥' + (cents / 100).toFixed(2)
export function cents(value: string, zero = false) {
  if (!/^\d+(?:\.\d{1,2})?$/.test(value)) throw Error('请输入金额，最多保留两位小数')
  const [yuan, fraction = ''] = value.split('.')
  const amount = Number(yuan) * 100 + Number(fraction.padEnd(2, '0'))
  if (amount < (zero ? 0 : 1) || amount > 2147483647) throw Error('金额超出范围')
  return amount
}
export function message(error: unknown) {
  if (error instanceof ApiError) return error.status === 401 ? '请登录后使用跑腿服务' : error.message
  if (error instanceof TypeError) return '网络连接中断，请检查连接后重试'
  return error instanceof Error ? error.message : '加载失败，请稍后刷新'
}
export function post<T>(path: string, body?: object) {
  return request<T>(path, { method: 'POST', body: body ? JSON.stringify(body) : undefined })
}

export interface Draft { summary: string; content: string; reward: string; deadline: string; handover: string }

// 只在当前编辑器内存中保留重试数据。请求丢失时不换键，也不把交接内容写入本地存储。
export function publisher() {
  let last = ''
  let key = ''
  return (draft: Draft) => {
    const summary = draft.summary.trim(), content = draft.content.trim()
    if (!summary || !content) throw Error('请填写概要和任务内容')
    const date = new Date(draft.deadline + ':00+08:00')
    if (Number.isNaN(date.getTime())) throw Error('请填写有效的北京时间')
    const body = JSON.stringify({ summary, content, rewardCents: cents(draft.reward), deadlineAt: date.toISOString(),
      privateHandover: draft.handover.trim() || undefined })
    if (body !== last) {
      if (date.getTime() <= Date.now()) throw Error('接单截止时间应晚于当前时间')
      key = crypto.randomUUID()
      last = body
    }
    return request<{ taskId: string; duplicate: boolean }>('/errands', {
      method: 'POST', headers: { 'Idempotency-Key': key }, body,
    })
  }
}

export function canAdvance(task: Detail) {
  if (task.pendingCancellationId) return false
  return (task.status === 'ACCEPTED' && task.viewerRole === 'ACCEPTOR')
    || (task.status === 'AWAITING_CONFIRMATION' && task.viewerRole === 'PUBLISHER')
}

export function resolutionBody(review: Review, messages: Message[], hasNext: boolean, opinion: string,
  adjust: boolean, reason: string, confirmationRef: string) {
  if (hasNext || !messages.length) throw Error('请先读完全部发言')
  if (!opinion.trim()) throw Error('请填写处理意见')
  if (adjust && (!reason.trim() || !confirmationRef.trim())) throw Error('调整进度须填写理由及发布者确认依据')
  return { opinion: opinion.trim(), action: adjust ? 'COMPLETE' : 'NONE', expectedVersion: review.task.version,
    expectedMessageCount: new Set(messages.map(m => m.id)).size,
    ...(adjust && { reason: reason.trim(), confirmationRef: confirmationRef.trim() }) }
}
