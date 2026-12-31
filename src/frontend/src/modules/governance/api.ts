import { request } from '../../api/request'

export const tabs = [
  { code: 'report:handle', title: '举报处理', path: '/admin/reports' },
  { code: 'account:limit', title: '账号限制', path: '/admin/users' },
  { code: 'board:manage', title: '板块维护', path: '/admin/boards' },
  { code: 'audit:read', title: '审计记录', path: '/admin/audit-logs' },
]
export async function permissions() {
  const data = await request<{ permissions: string[] }>('/me/permissions')
  return tabs.filter(tab => data.permissions.includes(tab.code))
}
export const reasons: Record<string,string> = {
  SPAM: '垃圾信息', ABUSE: '辱骂攻击', PORNOGRAPHY: '色情内容', INFRINGEMENT: '侵权', OTHER: '其他',
}
export const labels: Record<string,string> = {
  POST: '帖子', COMMENT: '评论', ACTIVE: '有效', DISABLED: '已停用', EXPIRED: '已过期', REVOKED: '已解除',
  PENDING: '待处理', REJECTED: '已驳回', UPHELD: '举报成立', NONE: '驳回', CONTENT_REMOVED: '下架内容',
  VIOLATION_CONFIRMED: '确认违规，保留内容',
}
export function write<T>(path: string, data: object, method = 'POST') {
  return request<T>(path, { method, body: JSON.stringify(data) })
}
