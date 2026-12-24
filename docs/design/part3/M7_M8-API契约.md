# M7 跑腿任务与 M8 虚拟宠物 API 契约

**第 15 周 · v0.7 · 待联调评审**　2026-12-24

[数据库设计与 ER 图](M7_M8-数据库ER设计.md) · [分析模型 V2](../C-跑腿任务与虚拟宠物-设计初稿.md) · [SRS v1.1](../校园社区SRS-v1.1.md) · [公共格式参考](M2_M3-API契约.md)

## 1. 公共约定

所有路径相对 API 根路径，均需 M1 有效会话。身份、权限和业务日期由服务端提供。未声明正文的请求只传路径、查询参数及请求头，正文使用 JSON。拒绝未声明字段。整数 ID 用正十进制字符串，时间为 UTC ISO 8601，金额为正整数分，版本为整数。私有响应使用 `Cache-Control: private, no-store`。

列表支持 `page`、`pageSize`，默认 1、20，每页 1 至 50 条。除纠纷发言按时间和 ID 升序外，按创建时间和 ID 倒序。`Page<T>` 返回 `items` 数组、`page`、`pageSize` 和布尔值 `hasNext`，超出范围返回空数组。未标注为可选的输入均必填。路径中的 `id` 为任务号，`rid` 为申请号，`did` 为纠纷号。创建取消申请和纠纷时使用任务路径。后续操作按申请号或纠纷号反查任务，校验参与者和操作角色。参与者专属操作先核对任务归属，非参与者或资源不存在统一返回 404 RESOURCE_UNAVAILABLE，再对参与者校验操作角色，角色不符返回 403 FORBIDDEN。管理接口另行实时鉴权，权限不足返回 403 PERMISSION_DENIED。

| 响应类型 | 字段与含义 |
| --- | --- |
| `Task` | `id, summary, rewardCents, deadlineAt, status, createdAt`。状态为 OPEN、ACCEPTED、AWAITING_CONFIRMATION、COMPLETED、CANCELLED 或 EXPIRED。 |
| `Progress` | `taskId, status, version`。返回提交后的进度或重试时的当前进度。 |
| `Cancellation` | `requestId, status, reason, viewerRole, expiresAt, task`。viewerRole 由当前用户、申请人及任务双方计算，另一名参与者为答复人，取 REQUESTER（发起人）或 RESPONDER（答复人）。task 为 Progress，申请状态见下文。 |
| `Dispute` | `id, taskId, status, description, createdAt, resolution`。description 取首条发言。未结案时 resolution 为 null，结案时含 `opinion, reason, beforeStatus, afterStatus, handledAt`。不公开内部确认依据或审计信息。 |
| `Pet` | `id, growthValue, stage, ruleVersion, ruleDescription, dailyGrowth, checkedInToday`。阶段和说明为字符串，当日签到标志为布尔值。 |

## 2. M7 任务查询与履约

| 需求 / 用例 | 请求与参数 | 成功 | 主要异常 |
| --- | --- | --- | --- |
| FR-30 / UC-34 | `GET /errands`，可选 status、minRewardCents、maxRewardCents | 200 Page<Task>，默认只查未过期 OPEN | 400 金额范围倒置、状态非法 |
| FR-30 / UC-34 | `GET /errands/{id}` | 200 Task 增加 content 和 viewerRole，不含交接信息 | 404 任务不存在 |
| FR-31 / UC-35 | `POST /errands`，请求头 `Idempotency-Key`，正文见示例 | 201 Progress 增加 duplicate=false，回放为 200 和 true | 400 字段非法，403 无发布权，409 键冲突，503 结果未知 |
| FR-32 / UC-36 | `POST /errands/{id}/accept`，无正文 | 200 Progress，仅首次成功通知发布者 | 400 自接单，409 已过期或他人已接 |
| FR-33 / UC-37 | `GET /me/errands`，必填 role 为 publisher 或 acceptor | 200 Page<Task>，含本人历史记录 | 400 非法视角或指定他人账号 |
| FR-33 / UC-37 | `GET /errands/{id}/private-handover` | 200 `{privateHandover}`，无内容时字段为 null | 404 非参与者或不存在 |
| FR-32 / UC-40 | `POST /errands/{id}/submit-completion`，无正文 | 200 Progress，接单人将 ACCEPTED 推进到 AWAITING_CONFIRMATION | 404 非参与者或任务不存在，403 角色错误，409 进度不符或取消待答复 |
| FR-31 / UC-41 | `POST /errands/{id}/confirm-completion`，无正文 | 200 Progress，发布者将待确认任务改为 COMPLETED | 同上 |

**任务详情**　`viewerRole` 由会话账号和任务的发布者、接单者计算，分别为 `PUBLISHER`、`ACCEPTOR`，其他登录用户为 `NONE`。未接单时不会返回 ACCEPTOR。前端结合任务状态与待处理取消申请决定按钮，服务端每次写入重新校验。

**发布与重试**　`POST /errands` 携带 `Idempotency-Key: 0bc9cfe0-2146-4606-8f5e-f75a13b27601`。概要和内容去除首尾空白后不可为空，截止时间必须晚于首次创建时的数据库时钟。报酬仅作线下约定。

```json
{"summary":"代取资料","content":"请在图书馆取一份资料","rewardCents":500,"deadlineAt":"2026-12-20T08:00:00Z","privateHandover":"接单后在北门交接"}
```

首次返回 201。

```json
{"taskId":"701","status":"OPEN","version":1,"duplicate":false}
```

`privateHandover` 可省略。键由 1 至 128 个 ASCII 字母、数字、连字符或下划线组成。请求头映射到分析模型的 requestKey。提议按固定顺序数组 `[trim(summary),trim(content),rewardCents,deadlineAt,privateHandover]` 的紧凑 UTF-8 JSON 计算 SHA-256，时间规范化到 UTC，缺省交接值为 null。在会话和发布权限校验通过后，以发布者和 request_key 查询任务并比较 payload_hash，再校验新建截止时间。同键同摘要返回原任务号，不同摘要返回冲突。发布键和摘要随任务一次写入，并发唯一冲突回滚后重查。网络中断保留表单和原键，修改内容重新提交才换键。

接单通过单次条件更新决定唯一成功者。原接单人重试返回当前进度，不重发通知。提交完成和确认完成时均先判断申请是否到期，禁止重复推进终态。

## 3. M7 取消与纠纷

| 需求 / 用例 | 请求与参数 | 成功 | 主要异常 |
| --- | --- | --- | --- |
| FR-34 / UC-38 | `POST /errands/{id}/cancellations`，`{reason}` | 发布者直接取消未过期待接单任务返回 200 Progress。已接单或待确认时任一方发起，返回 201 Cancellation | 404 非参与者或任务不存在，409 终态或应先答复 |
| FR-34 / UC-38 | `GET /cancellations/{rid}` | 200 Cancellation，仅双方可读 | 404 无权或关联不符 |
| FR-34 / UC-38 | `POST /cancellations/{rid}/decision`，`{decision}` 取 APPROVE 或 REJECT | 200 Cancellation，仅指定另一方可答复 | 404 非参与者或申请不存在，403 答复人错误，409 已失效 |
| FR-34 / UC-38 | `POST /cancellations/{rid}/withdraw`，无正文 | 200 Cancellation，仅申请人可撤回 | 404 非参与者或申请不存在，403 非申请人，409 已失效 |
| FR-35 / UC-39 | `POST /errands/{id}/disputes`，`{description}` | 201 Dispute，同时保存首条发言。已有待处理纠纷返回 200 原记录，不追加发言 | 400 无接单人或空说明，404 非参与者或任务不存在 |
| FR-35 / UC-39 | `GET /disputes/{did}` | 200 Dispute，参与者查看意见 | 404 无权或关联不符 |
| FR-33 / 管理核查 | `GET /admin/errands/{id}/private-handover` | 200 `{privateHandover}` | 403 缺少 `errand:private:read` |
| FR-35 / UC-42 | `GET /admin/errand-disputes`，可选 status 为 PENDING 或 RESOLVED | 200 Page<Dispute> | 403 无处理权限 |
| FR-35 / UC-42 | `GET /admin/errand-disputes/{did}` | 200 `{dispute,task}`，task 为 Progress | 403 无处理权限，404 不存在 |
| FR-35 / UC-42 | `POST /admin/errand-disputes/{did}/resolution`，见下例 | 200 `{dispute,task}`，纠纷变为 RESOLVED | 400 缺少必填项或格式错误，403 无权，409 已处理、任务版本或消息数变化、非法调整 |

**纠纷对话**　创建时 `description` 作为首条发言。后续双方交替或连续发言，管理员只读对话并通过结案接口填写唯一处理意见。消息 `DisputeMessage` 含 `id, disputeId, senderId, senderRole, content, createdAt`。发送人取会话，参与者和管理员查询及新增响应中的 `senderRole` 均由 senderId 与任务双方匹配得出，取 `PUBLISHER` 或 `ACCEPTOR`。客户端不得指定身份或角色，正文去除首尾空白后不能为空。读取按创建时间、消息 ID 升序分页，结案后保留可读历史。任务、纠纷与消息的归属逐层校验。

| 需求 | 请求 | 成功响应 | 业务错误 |
| --- | --- | --- | --- |
| FR-35 / UC-39 | `GET /disputes/{did}/messages`，可选 page、pageSize | 200 Page<DisputeMessage> | 404 非参与者或关联不符 |
| FR-35 / UC-39 | `POST /disputes/{did}/messages`，`{"content":"我已交给值班人员"}` | 201 DisputeMessage | 400 空内容，404 非参与者或关联不符，409 DISPUTE_CONFLICT 已结案 |
| FR-35 / UC-42 | `GET /admin/errand-disputes/{did}/messages`，可选 page、pageSize | 200 Page<DisputeMessage> | 403 无处理权限，404 不存在 |

**取消规则**　reason 为非空字符串。仅 PENDING 允许发起人撤回或指定答复人答复。有效期内发起人重试已有 PENDING 返回 200 原申请。申请到期后，双方均可在任务仍为已接单或待确认时重新申请。锁内先将到期记录转为 TIMED_OUT，再以新编号和新期限创建申请，返回 201。对旧编号的迟到操作不影响新申请。双方从任务详情获取关联号，`GET /errands/{id}` 对参与者额外返回 `pendingCancellationId` 和 `disputeIds`，无记录时分别为 null 和空数组。申请、答复和完成共用任务锁。只有 APPROVED 同时取消任务。REJECTED、WITHDRAWN、TIMED_OUT 均保留进度。锁内先核对归属和操作人。已同意或拒绝的申请即使过了期限，原答复人重发相同决定仍返回原决定，冲突答复返回 409。仅 PENDING 到期转为 TIMED_OUT，迟到答复返回 409。授权结案使仍有效的申请变为 CLOSED。

**答复示例**　指定答复人向 `POST /cancellations/51/decision` 提交 `{"decision":"REJECT"}`，返回 200，任务仍为已接单。

```json
{"requestId":"51","status":"REJECTED","reason":"时间变更","viewerRole":"RESPONDER","expiresAt":"2026-12-19T08:00:00Z","task":{"taskId":"701","status":"ACCEPTED","version":2}}
```

**处置示例**　管理员先取得任务版本，按页读完对话，按消息 ID 去重后共看到 2 条发言（含首条描述），再调用 `POST /admin/errand-disputes/901/resolution`。

```json
{"opinion":"双方已核对交接记录，按原进度继续。","action":"NONE","expectedVersion":2,"expectedMessageCount":2}
```

结案必填 `expectedVersion` 和 `expectedMessageCount`。后者为管理员本次已查看的消息总数，必须是正整数。消息仅追加，发言与结案共用任务和纠纷锁。服务端锁内复核当前消息数，若与请求不符，即使任务版本未变也返回 409 DISPUTE_CONFLICT，不写入结案、审计或通知。客户端保留草稿，提示管理员查看新发言后重新提交。

管理纠纷入口均实时检查 `errand:dispute:handle`。意见非空，NONE 不变更任务，意见兼作结案理由。提案中仅允许另有 `errand:state:adjust` 权限者用 COMPLETE 将待确认任务结案，必须附非空 `reason` 和经核实的发布者确认依据 `confirmationRef`。禁止单方取消或恢复终态。处理记录、状态、审计和双方通知同事务写入。

## 4. M8 查看宠物与签到

| 需求 / 用例 | 请求（均无正文） | 成功 | 主要异常 |
| --- | --- | --- | --- |
| FR-36 / UC-43 | `PUT /me/pet`，无正文，不接受成长值或规则版本 | 首次 201 Pet，已有或并发创建后回查为 200 Pet，保留原宠物与成长进度 | 503 初始化结果未确认，可重试 |
| FR-36 / UC-43 | `GET /me/pet` | 200 Pet，刷新只读 | 404 PET_NOT_FOUND，前端调用上面的初始化接口 |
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
| 403 | `FORBIDDEN` 无发布权限或操作角色不符，管理权限不足统一为 `PERMISSION_DENIED` |
| 404 | `RESOURCE_UNAVAILABLE` 目标不存在、非参与者访问私有资源或执行参与者专属操作、子资源归属不符，`PET_NOT_FOUND` 尚无宠物 |
| 409 | `IDEMPOTENCY_CONFLICT` 同键改内容，`TASK_STATE_CONFLICT` 不可接取或进度不符，`CANCELLATION_PENDING` 有待处理申请，`CANCELLATION_CLOSED` 申请已失效，`DISPUTE_CONFLICT` 已结案、任务版本冲突或消息数变化，`PET_NOT_INITIALIZED` 未初始化就签到 |
| 503 | `SUBMISSION_NOT_CONFIRMED` 发布结果未知，`SERVICE_UNAVAILABLE` 临时存储故障、审计或通知写入失败 |

- M1 的 `AuthContext.requireUser(session)` 返回 CurrentUser，取其 userId。M7/M8 按当前身份判断资源归属，管理操作经共享权限服务实时检查。M7 发布重试沿用 [M2 契约](M2_M3-API契约.md) 的键格式和冲突码。分析图中的 IDEMPOTENCY_KEY_REUSED 在 HTTP 层统一为 IDEMPOTENCY_CONFLICT。
- M7 调用 M4 的 `appendAudit(tx,operatorId,action,targetType,targetId,reason,extra)`，以纠纷号为目标，附任务号、前后状态和处理记录号。要求共享事务，失败不结案。
- M7 在业务事务内调用 [M6 通知服务](M6-API契约.md)，统一使用 `TASK_PROGRESS` 类型，跳转目标为 `ERRAND` 和任务 ID。只有实际状态变化才写通知。复用原业务记录重试时，事件号保持不变。

| 业务动作 | 接收人 | `event_id` 生成规则 |
| --- | --- | --- |
| 接单、提交完成、确认完成 | 前两项通知发布者，确认完成通知接单人 | `task:{任务ID}:{变更后版本}` |
| 申请取消、撤回、答复、超时 | 申请和撤回通知另一方，答复通知申请人，超时通知双方 | `cancel:{申请ID}:{变更后申请状态}` |
| 纠纷结案 | 双方 | `dispute:{纠纷ID}:RESOLVED` |

同一动作通知两人时共用事件号。管理员结案同时关闭取消申请或调整任务时，只发结案通知。例：任务 88 接单后版本为 2，事件号为 `task:88:2`。取消申请 51 从待处理转为同意时使用 `cancel:51:APPROVED`，即使任务版本未变，申请各阶段也能区分。

## 6. 联调验收

| 需求 / 用例 / 设计 | 场景 | 可核对结果 |
| --- | --- | --- |
| FR-31、NFR-04 / UC-35 / §2 发布 | 同一发布键并发重发，响应丢失后再试 | 一条带原始摘要和发布键的任务，返回同一任务号。改内容不换键得到 409 |
| FR-32、FR-33、NFR-02、NFR-03 / UC-36、37 / §2 接单与交接 | 两名学生抢同一任务，第三人查询交接信息 | 一人成功、一人 409，第三人 404，发布者仅收到一条接单通知 |
| FR-32、FR-34 / UC-38、40 / §2–3 取消与履约 | 申请到期后答复和提交完成同时到达 | 迟到同意不生效，接单人可提交，任务不被取消 |
| FR-31～35 | 发布者、接单者和第三人分别看详情，再尝试答复同一取消申请 | 依次显示 PUBLISHER、ACCEPTOR、NONE。第三人答复返回 404，申请人自行答复返回 403。 |
| FR-35 / UC-39、42 | 双方连续发言，管理员读取后结案，尝试再次发送 | 首条描述只出现一次，双方与管理员看到相同的发言顺序和 senderRole，结案后发送返回 409，保留唯一处理结果 |
| FR-35、NFR-06 / UC-42 / §3、§5 处置审计 | 分别模拟审计失败、第二位接收人通知写入失败 | 纠纷仍待处理，任务版本不变，无成功通知 |
| FR-36、FR-37、NFR-03 / UC-43、44 / §4 初始化与签到 | 多窗口首次进入后并发签到 | 同一宠物号，一次 201，其余 200，成长值只增加一次 |
| FR-37、NFR-03 / UC-44 / §4 业务日 | 北京时间 23:59:59 与次日 00:00:00 分别首次签到 | 两个业务日各一条记录，两次增量都保留 |

以上为设计预期，未执行后端测试。UC-44 暂按签到覆盖。权限名称、字段长度上限、取消时限、管理员调整依据、成长规则数值仍待组内评审。

## 正式评审记录（待填写）

本稿由 Codex 根据团队 SRS、分析模型和接口约定生成并做静态检查，初稿新增文字的 AI 起草比例估计为 100%。不含既有材料和后续人工修订。接口契约由小组人工确认并签字定稿。

| 版本 | 评审范围 | Issue / PR | 日期与评审人 | 问题及修改依据 | 结论与人工签字 |
| --- | --- | --- | --- | --- | --- |
| v0.7 | #216，补充 M7 超时重申请语义及结案必填消息数 | 待关联 | 待评审 | 待记录 | 未签字 |
| v0.6 | 24 个接口的权限、幂等、错误码与跨模块约定 | 待关联 | 待评审 | 待记录 | 未签字 |
