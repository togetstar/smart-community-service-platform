# M7 跑腿任务与 M8 虚拟宠物 API 契约

**第 14 周 · v0.1 · 待联调评审**　2026-12-17

[数据库设计与 ER 图](M7-M8-数据库设计.md) · [分析模型 V2](../C-跑腿任务与虚拟宠物-设计初稿.md) · [SRS v1.1](../校园社区SRS-v1.1.md) · [公共格式参考](API契约.md)

## 1. 公共约定

所有路径相对 API 根路径，均需 M1 有效会话。身份、权限和业务日期由服务端提供。未声明正文的请求只传路径、查询参数及请求头，正文使用 JSON。拒绝未声明字段。整数 ID 用正十进制字符串，时间为 UTC ISO 8601，金额为正整数分，版本为整数。私有响应使用 `Cache-Control: private, no-store`。

列表支持 `page`、`pageSize`，默认 1、20，每页 1 至 50 条。按创建时间和 ID 倒序。`Page<T>` 返回 `items` 数组、`page`、`pageSize` 和布尔值 `hasNext`，超出范围返回空数组。未标注为可选的输入均必填。路径中的 `id` 为任务号，`rid` 为申请号，`did` 为纠纷号。

| 响应类型 | 字段与含义 |
| --- | --- |
| `Task` | `id, summary, rewardCents, deadlineAt, status, createdAt`。状态为 OPEN、ACCEPTED、AWAITING_CONFIRMATION、COMPLETED、CANCELLED 或 EXPIRED。 |
| `Progress` | `taskId, status, version`。返回提交后的进度或重试时的当前进度。 |
| `Cancellation` | `requestId, status, reason, viewerRole, expiresAt, task`。viewerRole 由会话和申请记录计算，取 REQUESTER（发起人）或 RESPONDER（答复人）。task 为 Progress，申请状态见下文。 |
| `Dispute` | `id, taskId, status, description, createdAt, resolution`。未结案时 resolution 为 null，结案时含 `opinion, reason, beforeStatus, afterStatus, handledAt`。不公开内部确认依据或审计信息。 |
| `Pet` | `id, growthValue, stage, ruleVersion, ruleDescription, dailyGrowth, checkedInToday`。阶段和说明为字符串，当日签到标志为布尔值。 |

## 2. M7 任务查询与履约

| 需求 / 用例 | 请求与参数 | 成功 | 主要异常 |
| --- | --- | --- | --- |
| FR-30 / UC-34 | `GET /errands`，可选 status、minRewardCents、maxRewardCents | 200 Page<Task>，默认只查未过期 OPEN | 400 金额范围倒置、状态非法 |
| FR-30 / UC-34 | `GET /errands/{id}` | 200 Task 增加 content，不含交接信息 | 404 任务不存在 |
| FR-31 / UC-35 | `POST /errands`，请求头 `Idempotency-Key`，正文见示例 | 201 Progress 增加 duplicate=false，回放为 200 和 true | 400 字段非法，403 无发布权，409 键冲突，503 结果未知 |
| FR-32 / UC-36 | `POST /errands/{id}/accept`，无正文 | 200 Progress，仅首次成功通知发布者 | 400 自接单，409 已过期或他人已接 |
| FR-33 / UC-37 | `GET /me/errands`，必填 role 为 publisher 或 acceptor | 200 Page<Task>，含本人历史记录 | 400 非法视角或指定他人账号 |
| FR-33 / UC-37 | `GET /errands/{id}/private-handover` | 200 `{privateHandover}`，无内容时字段为 null | 404 非参与者或不存在 |
| FR-32 / UC-40 | `POST /errands/{id}/submit-completion`，无正文 | 200 Progress，接单人将 ACCEPTED 推进到 AWAITING_CONFIRMATION | 403 角色错误，409 进度不符或取消待答复 |
| FR-31 / UC-41 | `POST /errands/{id}/confirm-completion`，无正文 | 200 Progress，发布者将待确认任务改为 COMPLETED | 同上 |

**发布与重试**　`POST /errands` 携带 `Idempotency-Key: 0bc9cfe0-2146-4606-8f5e-f75a13b27601`。概要和内容去除首尾空白后不可为空，截止时间必须晚于首次创建时的数据库时钟。报酬仅作线下约定。

```json
{"summary":"代取资料","content":"请在图书馆取一份资料","rewardCents":500,"deadlineAt":"2026-12-20T08:00:00Z","privateHandover":"接单后在北门交接"}
```

首次返回 201。

```json
{"taskId":"701","status":"OPEN","version":1,"duplicate":false}
```

`privateHandover` 可省略。键由 1 至 128 个 ASCII 字母、数字、连字符或下划线组成。请求头映射到分析模型的 requestKey。提议按固定顺序数组 `[trim(summary),trim(content),rewardCents,deadlineAt,privateHandover]` 的紧凑 UTF-8 JSON 计算 SHA-256，时间规范化到 UTC，缺省交接值为 null。在会话和发布权限校验通过后，以本人、发布操作和键查询回执，再校验新建截止时间。同键同摘要返回原任务号，不同摘要返回冲突。任务和回执同时提交，并发唯一冲突回滚后重查。网络中断保留表单和原键，修改内容重新提交才换键。

接单通过单次条件更新决定唯一成功者。原接单人重试返回当前进度，不重发通知。提交完成和确认完成时均先判断申请是否到期，禁止重复推进终态。

## 3. M7 取消与纠纷

| 需求 / 用例 | 请求与参数 | 成功 | 主要异常 |
| --- | --- | --- | --- |
| FR-34 / UC-38 | `POST /errands/{id}/cancellations`，`{reason}` | 发布者直接取消未过期待接单任务返回 200 Progress。已接单或待确认时任一方发起，返回 201 Cancellation | 403 非参与者，409 终态或应先答复 |
| FR-34 / UC-38 | `GET /errands/{id}/cancellations/{rid}` | 200 Cancellation，仅双方可读 | 404 无权或关联不符 |
| FR-34 / UC-38 | `POST /errands/{id}/cancellations/{rid}/decision`，`{decision}` 取 APPROVE 或 REJECT | 200 Cancellation，仅指定另一方可答复 | 403 答复人错误，409 已失效 |
| FR-34 / UC-38 | `POST /errands/{id}/cancellations/{rid}/withdraw`，无正文 | 200 Cancellation，仅申请人可撤回 | 403 非申请人，409 已失效 |
| FR-35 / UC-39 | `POST /errands/{id}/disputes`，`{description}` | 201 Dispute，已有待处理纠纷返回 200 原记录 | 400 无接单人或空说明，403 非参与者 |
| FR-35 / UC-39 | `GET /errands/{id}/disputes/{did}` | 200 Dispute，参与者查看意见 | 404 无权或关联不符 |
| FR-33 / 管理核查 | `GET /admin/errands/{id}/private-handover` | 200 `{privateHandover}` | 403 缺少 `errand:private:read` |
| FR-35 / UC-42 | `GET /admin/errand-disputes`，可选 status 为 PENDING 或 RESOLVED | 200 Page<Dispute> | 403 无处理权限 |
| FR-35 / UC-42 | `GET /admin/errand-disputes/{did}` | 200 `{dispute,task}`，task 为 Progress | 403 无处理权限，404 不存在 |
| FR-35 / UC-42 | `POST /admin/errand-disputes/{did}/resolution`，见下例 | 200 `{dispute,task}`，纠纷变为 RESOLVED | 403 无权，409 已处理、版本过时或非法调整 |

**取消规则**　reason 为非空字符串。仅 PENDING 允许发起人撤回或指定答复人答复。发起人重试已有 PENDING 返回 200 原申请。双方从任务详情获取关联号，`GET /errands/{id}` 对参与者额外返回 `pendingCancellationId` 和 `disputeIds`，无记录时分别为 null 和空数组。申请、答复和完成共用任务锁。只有 APPROVED 同时取消任务。REJECTED、WITHDRAWN、TIMED_OUT 均保留进度。锁内先核对归属和操作人。已同意或拒绝的申请即使过了期限，原答复人重发相同决定仍返回原决定，冲突答复返回 409。仅 PENDING 到期转为 TIMED_OUT，迟到答复返回 409。授权结案使仍有效的申请变为 CLOSED。

**答复示例**　指定答复人向 `POST /errands/701/cancellations/51/decision` 提交 `{"decision":"REJECT"}`，返回 200，任务仍为已接单。

```json
{"requestId":"51","status":"REJECTED","reason":"时间变更","viewerRole":"RESPONDER","expiresAt":"2026-12-19T08:00:00Z","task":{"taskId":"701","status":"ACCEPTED","version":2}}
```

**处置示例**　管理员先取得任务版本，再调用 `POST /admin/errand-disputes/901/resolution`。

```json
{"opinion":"双方已核对交接记录，按原进度继续。","action":"NONE","expectedVersion":2}
```

三个管理纠纷入口实时检查 `errand:dispute:handle`。意见非空，NONE 不变更任务，意见兼作结案理由。提案中仅允许另有 `errand:state:adjust` 权限者用 COMPLETE 将待确认任务结案，必须附非空 `reason` 和经核实的发布者确认依据 `confirmationRef`。禁止单方取消或恢复终态。处理记录、状态、审计和待投递事件同事务写入。

## 4. M8 查看宠物与签到

| 需求 / 用例 | 请求（均无正文） | 成功 | 主要异常 |
| --- | --- | --- | --- |
| FR-36 / UC-43 | `POST /me/pet/ensure` | 首次 201 Pet，已有或并发创建后回查为 200 Pet | 503 初始化结果未确认，可重试 |
| FR-36 / UC-43 | `GET /me/pet` | 200 Pet，刷新只读 | 404 PET_NOT_FOUND，前端调用 ensure |
| FR-37 / UC-44 | `POST /me/pet/check-ins` | 首次 201，重复 200，均返回 `{businessDate,duplicate,growthDelta,pet}` | 409 PET_NOT_INITIALIZED，503 写入失败 |

按服务端进入业务的时刻确定 Asia/Shanghai 自然日。同日重试返回 duplicate=true 和本次增量 0。跨日新请求按新日期处理，客户端不提交日期、奖励或用户号。以下数值仅作联调示例。

```json
{"businessDate":"2026-12-17","duplicate":false,"growthDelta":5,"pet":{"id":"81","growthValue":5,"stage":"幼年","ruleVersion":"demo-1","ruleDescription":"每日首次签到增加5点","dailyGrowth":5,"checkedInToday":true}}
```

## 5. 错误码与跨模块调用

失败统一返回 `{"code":"CANCELLATION_PENDING","message":"请先处理取消申请"}` 形式的 JSON。按 code 分支。若权限或资源校验失败，不返回业务详情。

| HTTP | code 与适用条件 |
| --- | --- |
| 400 | `INVALID_INPUT` 参数格式、越界、空说明或不满足输入条件，`SELF_ACCEPT` 发布者自接单 |
| 401 | `AUTH_REQUIRED` 会话无效 |
| 403 | `FORBIDDEN` 无发布权限、操作角色不符或管理权限不足 |
| 404 | `RESOURCE_UNAVAILABLE` 目标不存在、私人读取越权或子资源归属不符，`PET_NOT_FOUND` 尚无宠物 |
| 409 | `IDEMPOTENCY_CONFLICT` 同键改内容，`TASK_STATE_CONFLICT` 不可接取或进度不符，`CANCELLATION_PENDING` 有待处理申请，`CANCELLATION_CLOSED` 申请已失效，`DISPUTE_CONFLICT` 重复结案或版本冲突，`PET_NOT_INITIALIZED` 未初始化就签到 |
| 503 | `SUBMISSION_NOT_CONFIRMED` 发布结果未知，`SERVICE_UNAVAILABLE` 其他临时存储故障或审计失败 |

- M1 提供 `currentUserId()`。M7/M8 按当前身份判断资源归属，管理操作经共享权限服务实时检查。M7 发布重试沿用 [M2 契约](API契约.md) 的键格式和冲突码。分析图中的 IDEMPOTENCY_KEY_REUSED 在 HTTP 层统一为 IDEMPOTENCY_CONFLICT。
- M7 调用 M4 的 `appendAudit(tx,operatorId,action,targetType,targetId,reason,extra)`，以纠纷号为目标，附任务号、前后状态和处理记录号。要求共享事务，失败不结案。
- 业务提交后投递器调用 M6 的 `notify(eventId,type,recipientIds,targetType,targetId,payload)`。接单和提交完成通知发布者，确认完成通知接单人。申请和撤回通知另一方，答复通知申请人，超时和纠纷结案通知双方。失败沿用同一事件号重试，按事件号与接收人去重。事件名见分析模型 §4.2。

## 6. 联调验收

| 需求 / 用例 / 设计 | 场景 | 可核对结果 |
| --- | --- | --- |
| FR-31、NFR-04 / UC-35 / §2 发布 | 同一发布键并发重发，响应丢失后再试 | 一条任务和一条成功回执，返回同一任务号。改内容不换键得到 409 |
| FR-32、FR-33、NFR-02、NFR-03 / UC-36、37 / §2 接单与交接 | 两名学生抢同一任务，第三人查询交接信息 | 一人成功、一人 409，第三人 404，仅一条接单事件 |
| FR-32、FR-34 / UC-38、40 / §2–3 取消与履约 | 申请到期后答复和提交完成同时到达 | 迟到同意不生效，接单人可提交，任务不被取消 |
| FR-35、NFR-06 / UC-42 / §3、§5 处置审计 | 处置时审计写入失败 | 纠纷仍待处理，任务版本不变，无成功通知 |
| FR-36、FR-37、NFR-03 / UC-43、44 / §4 初始化与签到 | 多窗口首次进入后并发签到 | 同一宠物号，一次 201，其余 200，成长值只增加一次 |
| FR-37、NFR-03 / UC-44 / §4 业务日 | 北京时间 23:59:59 与次日 00:00:00 分别首次签到 | 两个业务日各一条记录，两次增量都保留 |

以上为设计预期，未执行后端测试。UC-44 暂按签到覆盖。权限名称、字段长度上限、取消时限、管理员调整依据、成长规则数值仍待组内评审。

## 正式评审记录（待填写）

本稿由 Codex 根据团队 SRS、分析模型和接口约定生成并做静态检查，初稿新增文字的 AI 起草比例估计为 100%。不含既有材料和后续人工修订。接口契约由小组人工确认并签字定稿。

| 版本 | 评审范围 | Issue / PR | 日期与评审人 | 问题及修改依据 | 结论与人工签字 |
| --- | --- | --- | --- | --- | --- |
| v0.1 | 21 个接口的权限、幂等、错误码与跨模块约定 | 待关联 | 待评审 | 待记录 | 未签字 |
