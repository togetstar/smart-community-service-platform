# M6 站内通知 API 契约

第 14 周 · v0.6 评审稿 · FR-29 / UC-33 · NFR-02

[数据库 ER 设计](M6-数据库ER设计.md)

## 本人通知

全部请求由 M1 会话确定接收人，响应使用 `Cache-Control: private, no-store`。未登录返回 `401 AUTH_REQUIRED`，非法 ID、分页或额外参数返回 `400 INVALID_INPUT`。写请求来源不合法返回 `403 INVALID_ORIGIN`。他人通知与不存在的通知统一返回 `404 NOTIFICATION_UNAVAILABLE`。

| 需求 | 请求 | 成功响应 | 业务规则 |
| --- | --- | --- | --- |
| FR-29 | `GET /me/notifications`，可选 page、pageSize | `200 Page<NotificationItem>` | 按 createdAt、id 倒序，只读列表，不标记已读。 |
| FR-29 | `POST /me/notifications/{id}/read`，无正文 | `200 {"id":"91","readAt":"2026-12-17T08:01:00Z","isRead":true}` | 重复标记返回相同状态。 |
| FR-29 | `GET /me/notifications/{id}/target` | `200 {"targetType":"POST","targetId":"301"}` | 目标已失效或无权访问返回 `404 TARGET_UNAVAILABLE`，不返回目标标识，不改变已读状态。 |

`title` 为通知标题，`summary` 为安全摘要。`readAt` 为首次阅读的 UTC 时间，未读为 null。`isRead` 按 `readAt != null` 计算，重复标记返回首次时间。

列表响应示例

```json
{"items":[{"id":"91","type":"COMMENT","title":"收到新评论","summary":"你的帖子有新评论","readAt":null,"isRead":false,"createdAt":"2026-12-17T08:00:00Z"}],"page":1,"pageSize":20,"hasNext":false}
```

## 进程内通知服务

来源模块在当前数据库事务内调用 `NotificationService.notify(eventId,type,recipientIds,targetType,targetId,payload)`。M6 使用同一事务生成安全标题与摘要，按接收人写入 `Notification`。所有写入使用调用方的数据库连接和事务。

1. 来源模块确认本次业务变更有效，按下表构造稳定的事件号和接收人集合。
2. M6 按 `(user_id,type,event_id)` 唯一键执行原子插入。仅在该键已存在且目标一致时视为重复成功，不改原记录的标题、时间或已读状态。键相同但目标不同视为冲突。
3. 全部通知、业务变更及必要审计一起提交。任一接收人的写入失败或目标冲突时整体回滚。通知去重不替代来源模块自身的业务防重。

| 来源 | 归一后的 type | 接收人和目标 | 跳转校验 |
| --- | --- | --- | --- |
| M3 新增评论 | COMMENT | 帖主，POST 指向父帖，事件号用评论 ID | M2 复核帖子公开状态 |
| M5 新联系申请 | CONTACT_REQUEST | 被申请人，CONTACT_REQUEST 指向申请，事件号用申请 ID | M5 复核接收人，以 targetId 调用 `GET /me/contact-requests?requestId={targetId}`。空页提示目标不可用 |
| M7 任务状态变化 | TASK_PROGRESS | 按 [M7 契约](M7_M8-API契约.md) 分配接收人，ERRAND 指向任务，按任务版本、申请状态或纠纷号生成事件号 | M7 按当前身份和进度校验详情权限 |

M4 的 report_result 映射为 REPORT_RESULT，指向本人 REPORT。account_restricted、account_restored 分别映射为 ACCOUNT_RESTRICTED、ACCOUNT_RESTORED，指向本人 RESTRICTION，打开当前限制列表。由 M4 校验归属，使用对应审计记录号区分事件。保留 M4 本人查询入口。

## 联调验收

1. 分别产生评论、申请和任务进度事件。接收人查到对应未读摘要，使用同一事件号重复调用后每人每事件仍只有一条。
2. 对同一任务事件通知两人，甲标记已读两次，乙仍未读。乙尝试操作甲的通知时读取目标和标记均返回 404。
3. 阅读后下架父帖，跳转返回 TARGET_UNAVAILABLE。若校验后才下架，打开详情时 M2 再次拒绝访问。两种情况下都保留已读状态。
4. 纠纷结案时模拟第二条通知写入失败。结案、审计和第一条通知均未提交。重试成功后双方各一条。
