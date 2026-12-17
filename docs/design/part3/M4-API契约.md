# M4 社区治理与匿名交流 API 契约

**版本** v0.1 · 联调评审稿  
**依据** [SRS v1.1](../校园社区SRS-v1.1.md) · [M2/M3 API 公共约定](API契约.md) · [M1/M5 API 契约](M1-M5-API契约.md) · [数据库 ER 设计](M4-数据库ER设计.md) · [OpenAPI 3.1](M4-openapi.yaml)

## 1. 公共约定

本文件只列 M4 新增约定，ID、时间、分页、错误体和会话约定沿用 [API契约.md](API契约.md) 与 [M1-M5-API契约.md](M1-M5-API契约.md)。

- 管理接口统一使用 `/admin` 前缀，必须先通过 M1 有效会话校验，再实时校验对应权限点（FR-22 / NFR-02）。未登录或会话失效返回 `401 AUTH_REQUIRED`；已登录但无权限或权限已撤销返回 `403 PERMISSION_DENIED`，且不返回任何管理数据、不改变业务状态。管理接口中的对象级（资源归属）授权失败同样返回 `403 PERMISSION_DENIED`；本人侧资源归属不符与资源不存在统一返回 `404`，不泄露资源是否存在。前端按权限隐藏入口只做体验优化，后端独立校验。
- 权限点初稿：`report:handle`、`account:limit`、`anonymous:trace`；板块维护的 `board:manage` 与审计查看的 `audit:read` 待组内确认。
- 对象级归属（如“本人举报”）在 Service 层二次校验；不属于本人与资源不存在统一返回同一 `404`，不泄露资源是否存在。路径资源一致性校验（如撤销限制时 `{restrictionId}` 不属于路径 `{id}`）按资源不存在返回 `404`，不视为权限拒绝。
- 管理接口不接受客户端传入操作者身份；操作者取自会话。`/me/**` 与 `/admin/**` 响应使用 `Cache-Control: private, no-store`，不进入共享缓存。
- 分页沿用 `{items, page, pageSize, hasNext}`，默认第 1 页、每页 20 条，每页 1～50 条；越过尾页返回空数组与 `hasNext:false`。举报列表（本人及管理待处理列表）按 `createdAt DESC, id DESC` 排序。
- 举报原因 `reason` 枚举为 `SPAM / ABUSE / PORNOGRAPHY / INFRINGEMENT / OTHER`；选择 `OTHER` 时 `detail` 必填，其余原因可选填说明。举报 `detail`、管理处理结论 `conclusion`、管理操作理由 `reason` 均去除首尾空白后校验非空；长度上限为评审建议，见第 7 节。
- FR-24 的发布入口由 M2 `POST /posts` 提供（`isAnonymous` 字段），M4 提供匿名别名投影 `projectAnonymousAuthor(alias)` 与授权追溯能力；`anonymous_alias` 的生成规则待 M4 确认（与概要设计一致）。

### 响应字段

| 类型 | 字段 |
| --- | --- |
| `ReportTargetSummary` | `type`（`POST` / `COMMENT`）、`id`、`summary`（标题或评论摘要）、`available`（布尔）。内容已下架/隐藏/删除时 `available=false`，`summary` 使用统一占位文案，不返回正文。 |
| `MyReport` | `id`、`target`、`reason`、`detail`（未填写为 `null`）、`status`（`PENDING` / `UPHELD` / `REJECTED`）、`conclusion`（待处理为 `null`）、`action`（待处理为 `null`）、`createdAt`、`processedAt`（待处理为 `null`）。 |
| `AdminReport` | 包含 `MyReport` 的举报信息，另含 `reporterId`（仅授权管理核查可见的最小标识，字段范围待 TBD-01）、`operatorId`（未处理为 `null`）；`target` 为管理核查视图，含当前内容状态（`VISIBLE` / `HIDDEN` / `DELETED`）、`anonymous` 匿名标识与 `anonymousAlias`（可空，非匿名或未设置时为 `null`），不返回 `authorId`。`HIDDEN` 内容允许读取摘要供复核（`available=true`）；`DELETED` 内容返回统一占位文案且 `available=false`。 |
| `CurrentRestriction` | `id`、`type`（`POST` / `COMMENT`）、`reason`、`startAt`、`endAt`（永久限制为 `null`）。 |
| `TraceResult` | `auditId`、`postId`、`author`：最小账号信息，默认仅 `userId` 与公开展示名 `nickname`；字段白名单待 TBD-01 确认，不返回学号、手机号等非公开资料。 |

## 2. 学生侧举报接口（FR-17 / FR-18）

| 需求 | 请求 | 成功响应 | 业务错误 |
| --- | --- | --- | --- |
| FR-17 | `POST /reports`，JSON `{targetType, targetId, reason, detail?}` | 新建 `201 {reportId}`；同一举报人对同一目标已有待处理举报时 `200 {reportId, duplicate:true}` | `400 INVALID_INPUT / TARGET_SELF_REPORT_NOT_ALLOWED / TARGET_NOT_REPORTABLE`、`401 AUTH_REQUIRED`、`404 TARGET_UNAVAILABLE` |
| FR-18 | `GET /me/reports`，可选 `status`、`page`、`pageSize` | `200 Page<MyReport>` | `400 INVALID_INPUT`、`401 AUTH_REQUIRED` |
| FR-18 | `GET /me/reports/{id}` | `200 MyReport` | `400 INVALID_INPUT`、`401 AUTH_REQUIRED`、`404 REPORT_UNAVAILABLE` |

- 举报对象只能是 `VISIBLE` 或 `HIDDEN` 的帖子/评论；`DELETED` 返回 `400 TARGET_NOT_REPORTABLE`；举报本人内容返回 `400 TARGET_SELF_REPORT_NOT_ALLOWED`；目标不存在返回 `404 TARGET_UNAVAILABLE`（目标校验通过 M4 的 `ContentQueryService` 只读接口，不按公开可见性过滤）。
- 同一举报人对同一目标已有 `PENDING` 记录时沿用已有记录，不新增待处理举报；并发提交由数据库条件唯一约束兜底，唯一冲突回查获胜记录返回 `200`。结案后再次举报生成新记录。
- 普通响应不包含其他用户身份信息；`GET /me/reports` 的 `reporterId` 强制取会话用户，忽略客户端传入值；`GET /me/reports/{id}` 对非本人或不存在记录统一返回 `404 REPORT_UNAVAILABLE`。
- 结案记录返回 `conclusion`、`action`、`processedAt`，无需等待通知即可验收 FR-18；已下架或删除的目标使用统一占位文案。

## 3. 管理接口（FR-19 / FR-20 / FR-21 / FR-25）

所有管理接口按上节公共约定统一鉴权；下表“权限点”为对应路由要求的权限点，无权限或权限已撤销返回 `403 PERMISSION_DENIED`。

| 需求 | 权限点 | 请求 | 成功响应 | 业务错误 |
| --- | --- | --- | --- | --- |
| FR-19 | `report:handle` | `GET /admin/reports`，可选 `status`（默认 `PENDING`）、`page`、`pageSize` | `200 Page<AdminReport>` | `400 INVALID_INPUT`、`401 AUTH_REQUIRED`、`403 PERMISSION_DENIED` |
| FR-19 | `report:handle` | `POST /admin/reports/{id}/handle`，JSON `{action, conclusion, reason}` | `200 {reportId, status, action, processedAt}` | `400 INVALID_INPUT`、`401 AUTH_REQUIRED`、`403 PERMISSION_DENIED`、`404 REPORT_UNAVAILABLE`、`409 REPORT_ALREADY_HANDLED` |
| FR-20 | `account:limit` | `POST /admin/users/{id}/restrictions`，JSON `{type, reason, startAt?, endAt?}` | `201 {restrictionId, type, status, startAt, endAt}` | `400 INVALID_INPUT`、`401 AUTH_REQUIRED`、`403 PERMISSION_DENIED`、`404 USER_UNAVAILABLE`、`409 RESTRICTION_ALREADY_ACTIVE` |
| FR-20 | `account:limit` | `POST /admin/users/{id}/restrictions/{restrictionId}/revoke`，JSON `{reason}` | `200 {restrictionId, status:"REVOKED", revokedAt}` | `400 INVALID_INPUT`、`401 AUTH_REQUIRED`、`403 PERMISSION_DENIED`、`404 RESTRICTION_UNAVAILABLE`、`409 RESTRICTION_NOT_ACTIVE` |
| FR-25 | `anonymous:trace` | `POST /admin/posts/{id}/trace-anonymous`，JSON `{reason}` | `200 TraceResult` | `400 INVALID_INPUT / POST_NOT_ANONYMOUS`、`401 AUTH_REQUIRED`、`403 PERMISSION_DENIED`、`404 POST_UNAVAILABLE` |
| FR-21 | `board:manage`（待确认） | `POST /admin/boards`，JSON `{name, sortOrder}` | `201 {boardId}` | `400 INVALID_INPUT`、`401 AUTH_REQUIRED`、`403 PERMISSION_DENIED` |
| FR-21 | `board:manage`（待确认） | `PATCH /admin/boards/{id}`，JSON `{name?, sortOrder?}` | `200 {id, name, status, sortOrder}` | `400 INVALID_INPUT`、`401 AUTH_REQUIRED`、`403 PERMISSION_DENIED`、`404 BOARD_UNAVAILABLE` |
| FR-21 | `board:manage`（待确认） | `POST /admin/boards/{id}/disable`，无正文 | `200 {id, name, status:"DISABLED", sortOrder}` | `400 INVALID_INPUT`、`401 AUTH_REQUIRED`、`403 PERMISSION_DENIED`、`404 BOARD_UNAVAILABLE`、`409 BOARD_ALREADY_DISABLED` |

**处理举报（FR-19）**　请求只传 `action`（`NONE` / `VIOLATION_CONFIRMED` / `CONTENT_REMOVED`），不单独传 `decision`；结案状态由固定映射推导：`action=NONE` → `REJECTED`，`action=VIOLATION_CONFIRMED` 或 `CONTENT_REMOVED` → `UPHELD`，与 M4 设计初稿 A13 及 M4-3.3 时序图一致。`conclusion`、`reason` 必填。处置时重新读取目标状态：请求 `action=NONE` 时无论目标状态均按 `REJECTED` 结案并只写一条 `REPORT_REJECTED`；请求 `action=CONTENT_REMOVED` 时，目标已为 `DELETED` 则不调用隐藏服务（不得把 `DELETED` 恢复为 `HIDDEN`），有效动作降级为 `VIOLATION_CONFIRMED`，只写一条 `REPORT_UPHELD` 审计，响应 `action` 返回降级后的值；目标已为 `HIDDEN` 时隐藏幂等，有效动作保持 `CONTENT_REMOVED` 并写 `REPORT_UPHELD` + `CONTENT_HIDE` 两条审计。审计条数：`REJECTED` 写一条 `REPORT_REJECTED`；`UPHELD` 未下架写一条 `REPORT_UPHELD`；`UPHELD` 且下架/隐藏写 `REPORT_UPHELD` + `CONTENT_HIDE` 两条。处理、内容隐藏（由 M2 / M3 领域服务执行）、审计写入处于同一事务，任一步失败整体回滚；提交成功后才发送 M6 通知。重复处理返回 `409 REPORT_ALREADY_HANDLED`，不重复写审计与通知。

**限制与解除账号（FR-20）**　`type` 取 `POST` 或 `COMMENT`；`startAt` 省略按当前时间，`endAt` 省略表示永久，且非空的 `endAt` 必须晚于 `startAt`。同时限制发帖和评论需分别调用两次，生成两条记录。已有同用户同类型 `ACTIVE` 限制（含尚未到 `startAt` 的记录）返回 `409 RESTRICTION_ALREADY_ACTIVE`；创建与解除均在同一事务内先对已过 `endAt` 的 `ACTIVE` 记录惰性置为 `EXPIRED` 后再判冲突或执行解除。调整期限或范围采用“先解除旧记录 + 再新建记录”。限制、解除分别写 `ACCOUNT_LIMIT`、`ACCOUNT_UNLIMIT` 审计并与业务同事务，提交后才发送 M6 通知。解除接口路径中的 `{id}` 为被限制账号 ID，`{restrictionId}` 须属于该账号；记录不存在或不属于该账号返回 `404 RESTRICTION_UNAVAILABLE`，已解除或已到期返回 `409 RESTRICTION_NOT_ACTIVE`。受限用户查看当前限制的强制兜底接口见第 4 节。

**匿名追溯（FR-25）**　仅匿名帖可追溯，`VISIBLE / HIDDEN / DELETED` 状态均可；`reason` 必填。追溯不以公开可见性过滤：`HIDDEN`、`DELETED` 的匿名帖仍可追溯，仅在帖子不存在时返回 `404 POST_UNAVAILABLE`，非匿名帖返回 `400 POST_NOT_ANONYMOUS`。追溯只返回本次管理响应，公开列表、搜索、详情仍只返回匿名标识。系统同事务写入一条 `TRACE_ANONYMOUS` 审计：审计行包含操作者、时间、目标、动作与理由，`extra_json` 只记录返回字段名与帖子 ID，不记录敏感字段值。真实作者只能经 `PostService.getRealAuthor(postId)` 获取（不得复用 `ContentQueryService` 的作者字段），该接口需能区分“帖子不存在 / 非匿名 / 返回作者 ID”，或由 M4 先经 `ContentQueryService` 读取目标状态与匿名标记后再调用。

**板块维护（FR-21，提案）**　路由为 M4 提案，待 M2 联调评审确认。M4 负责 `board:manage` 鉴权与审计，M2 的板块服务负责实际写入，停用操作须与发布、迁板使用同一板块写锁。停用后禁止向该板块新发帖并保留已有帖子；重复停用返回 `409 BOARD_ALREADY_DISABLED`。当前 `AuditAction` 尚未包含板块操作、`AuditTargetType` 尚未包含 `BOARD`，需确认扩展 `BOARD_CREATE`、`BOARD_UPDATE`、`BOARD_DISABLE` 与 `BOARD` 目标类型，或改由 M2 独立审计。

## 4. 受限用户查看当前限制（FR-20）

| 需求 | 请求 | 成功响应 | 业务错误 |
| --- | --- | --- | --- |
| FR-20 | `GET /me/restrictions/current` | `200 {items: CurrentRestriction[]}`，无有效限制返回空数组 | `401 AUTH_REQUIRED` |

只返回当前有效的限制（`status=ACTIVE` 且当前时间处于 `[startAt, endAt)`）；查询时惰性判定到期并持久化为 `EXPIRED`。该接口是“向受限用户说明理由”的强制兜底，不依赖 M6 通知是否接入。M2/M3 的发帖与评论接口通过 M4 进程内接口校验当前限制，命中时分别返回既有错误 `403 POSTING_RESTRICTED`、`403 COMMENTING_RESTRICTED`；错误体为固定 `{code, message}`，不携带理由与期限，受限用户通过本接口查看理由与期限。

## 5. 错误码

| HTTP | `code` | 触发条件及示例消息 `message` |
| --- | --- | --- |
| 400 | `INVALID_INPUT` | 参数格式错误、枚举非法、`OTHER` 缺少说明、`endAt` 不晚于 `startAt` 等；带资源路径 ID 的接口遇到格式无效的 ID 也返回此码。例：`请求参数不合法` |
| 400 | `TARGET_SELF_REPORT_NOT_ALLOWED` | 举报本人发布的帖子或评论。例：`不能举报自己的内容` |
| 400 | `TARGET_NOT_REPORTABLE` | 举报目标已处于 `DELETED` 状态。例：`该内容当前不可举报` |
| 401 | `AUTH_REQUIRED` | 受保护接口缺少有效会话。例：`请登录后重试` |
| 403 | `PERMISSION_DENIED` | 管理接口缺少所需权限点或权限已被撤销；不返回管理数据。例：`无权执行该管理操作` |
| 403 | `POSTING_RESTRICTED` / `COMMENTING_RESTRICTED` | 账号处于有效发帖/评论限制中（由 M2/M3 接口返回）。例：`当前账号不可发帖` |
| 404 | `TARGET_UNAVAILABLE` | 举报目标不存在（不按公开可见性过滤）。例：`举报目标不存在` |
| 404 | `REPORT_UNAVAILABLE` | 举报不存在、不属于当前用户，或管理处理目标不存在。例：`举报记录不存在或不可访问` |
| 404 | `USER_UNAVAILABLE` | 被限制账号不存在。例：`账号不存在或不可访问` |
| 404 | `RESTRICTION_UNAVAILABLE` | 限制记录不存在或不属于指定用户。例：`限制记录不存在或不可访问` |
| 404 | `POST_UNAVAILABLE` | 管理追溯的帖子不存在（公开查询中的 `POST_UNAVAILABLE` 覆盖下架/删除；M4 追溯不以公开可见性过滤，仅帖子不存在时返回）。例：`帖子不存在或不可访问` |
| 404 | `BOARD_UNAVAILABLE` | 板块不存在。例：`板块不存在或不可访问` |
| 409 | `REPORT_ALREADY_HANDLED` | 举报已被处理，不能重复结案。例：`该举报已处理，请刷新列表` |
| 409 | `RESTRICTION_ALREADY_ACTIVE` | 同用户同类型已有 `ACTIVE` 限制（含尚未到 `startAt` 的记录）。例：`已存在同类型有效限制` |
| 409 | `RESTRICTION_NOT_ACTIVE` | 待解除的限制已解除或已到期。例：`该限制已解除或已到期` |
| 409 | `BOARD_ALREADY_DISABLED` | 板块已停用。例：`该板块已停用` |
| 400 | `POST_NOT_ANONYMOUS` | 追溯目标不是匿名帖。例：`该帖子不是匿名帖，无需追溯` |

## 6. 进程内模块接口

| 调用方及接口 | 契约 |
| --- | --- |
| M2、M3 → M4 `RestrictionService.currentRestriction(userId, type)` | 返回当前有效限制对象（含理由、`startAt`、`endAt`），无有效限制返回空；到期惰性判定并持久化为 `EXPIRED`。命中时 M2/M3 拒绝新发帖/评论并返回 `403 POSTING_RESTRICTED` / `403 COMMENTING_RESTRICTED`。`API契约.md` §5 旧表述为返回“当前是否受限”，以本契约返回限制对象为准，待同步。 |
| M4 `ContentQueryService`（M4 侧查询门面）→ M2/M3 只读接口 `getModerationTarget(type, id)` / `batchGetModerationTargets(targets)` | 只读核查接口：返回目标当前状态（`VISIBLE` / `HIDDEN` / `DELETED`）、内容摘要、真实作者 ID（仅用于 FR-17 自举报校验，不得用于 FR-25 追溯）、匿名标记与匿名别名。M4 用于 FR-17 目标校验、FR-18 摘要补齐与 FR-19 管理核查；接口名与批量返回结构待 M2/M3 确认。 |
| M2 → M4 `AnonymousAuthorService.projectAnonymousAuthor(alias)` → `AuthorView` | 只传入公开别名；投影不读取真实作者，也不回查公开详情。 |
| M4 → M2 `PostModerationService.hide(postId, operatorId, reason)` / M4 → M3 `CommentModerationService.hide(commentId, operatorId, reason)` | 处置由数据归属模块加锁并写入 `status='HIDDEN'` 及 `removed_by`、`removed_at`、`remove_reason`；M4 负责授权校验与审计，调用与审计处于同一事务。评论隐藏后由 M3 同步更新或重算可见评论数。命名与 M2 详细设计中的 `PostMutationService.hide` 待联调统一。 |
| M4 → M2 `PostService.getRealAuthor(postId)` → `authorId`（提供方归属待确认） | 帖子数据归 M2 存储，本稿按 M2 提供记录（`API契约.md` 也记为 M2，M4-3.5 时序图标注 M5，需联调统一）。仅供授权追溯链路调用；调用前必须校验 `anonymous:trace` 与追溯理由；M4 写 `TRACE_ANONYMOUS` 审计并最小化返回。接口需能区分“帖子不存在 / 非匿名 / 返回作者 ID”，或由 M4 先经 `ContentQueryService` 读取状态与匿名标记。 |
| M4 → M1 `AuthContext.requireUser(session)`、`AccountQueryService.exists(userId)` / `getMinimalAccount(userId, fieldSet)` | 会话到 `CurrentUser`；目标账号存在性校验；追溯最小字段经 `getMinimalAccount` 获取，字段白名单待 TBD-01 确认。 |
| M4 → M6 `NotificationService.notify(...)` | 业务事务提交后发送 `report_result`、`account_restricted`、`account_restored` 事件；失败不回滚业务，查询接口兜底。限制到期仅更新状态，不发送恢复通知（是否补发待确认）。 |
| M4 → M2 `BoardAdminService`（FR-21） | `create` / `update` / `disable`；M4 负责鉴权与审计，M2 实际写入并与发布、迁板共用板块写锁。接口名与路由待 M2 评审确认。 |

## 7. 联调验收

| 场景 | 预期结果 |
| --- | --- |
| FR-17 重复举报与非法目标 | 同举报人对同目标再次提交命中同一待处理记录并返回 `200 duplicate:true`；举报本人内容、`DELETED` 目标分别返回对应 400；并发提交只保留一条 `PENDING`。 |
| FR-18 本人查看与越权 | 举报人看到待处理状态或结案结论；非本人或不存在记录统一 `404 REPORT_UNAVAILABLE`；响应不含其他用户身份。 |
| FR-19 处理/处置与并发 | 待处理举报处理后状态与动作一致；`CONTENT_REMOVED` 后帖子下架或评论隐藏且普通读取不可见；成立且下架写两条审计（`REPORT_UPHELD` + `CONTENT_HIDE`），其余结果一条；重复处理 `409` 且不重复写审计与通知；审计记录含操作者、时间、目标、动作和理由。目标在处理前变为 `DELETED` 时不得恢复为 `HIDDEN`。 |
| FR-20 限制/解除/到期 | 设置后发帖/评论被拒且受限用户可查询理由；到期后限制失效且对应操作恢复；同类型重复设置 `409`（含尚未到 `startAt` 的 `ACTIVE` 记录）；已过 `endAt` 但尚未清理的旧记录不阻塞新建或解除；解除后审计与通知各一条。 |
| FR-22 统一鉴权 | 未登录 `401`；普通用户、权限已撤销管理员访问 `/admin/**` 返回 `403 PERMISSION_DENIED`，不返回管理数据，业务状态不变。 |
| FR-25 匿名追溯 | 授权且理由有效时返回最小账号信息，并写一条 `TRACE_ANONYMOUS` 审计（只记字段名）；未授权 `403`；追溯后公开列表/详情仍为匿名标识。 |
| FR-21 板块维护 | 新增、修改、停用同步反映到公开板块入口；停用后向该板块新发帖被拒；非授权管理员操作被拒；操作写审计。 |
| FR-24 匿名发布对接 | M2 `POST /posts` 接受 `isAnonymous`；M4 的 `projectAnonymousAuthor(alias)` 只返回匿名标识，公开响应不含 `authorId`；别名生成规则待确认。 |

**评审待确认**　TBD-01 追溯最小字段白名单及管理员核查 `reporterId` 字段范围；权限点 `board:manage`、`audit:read` 与板块审计扩展（`AuditAction` 与 `AuditTargetType` 均需增加 `BOARD` 相关取值）；`detail`、`conclusion`、`reason` 的字符上限（本稿按 `detail` 500、`conclusion` 500、`reason` 500 拟）；是否增加 `GET /admin/audit-logs` 审计查询接口；`PostService.getRealAuthor` 提供方归属（M2/M5）与 `hide` 接口命名统一；M4 写接口是否统一套用 M1/M5 的 Origin 校验与 `403 INVALID_ORIGIN`；板块名称长度上限与板块维护操作是否收集审计理由；管理权限错误码与 M7/M8 的 `FORBIDDEN` 风格统一；限制到期是否补发恢复通知及是否需到期审计留痕；设计初稿 §3.4“返回限制理由与期限”以本契约固定错误体口径为准，需同步修订初稿；M4-3.3/3.4/3.5 时序图差异需同步修订：M4-3.4 新建限制 200→201、撤销 409→404/409 拆分与路径 `{restrictionId}`、当前限制响应补 `id`、创建/解除前先惰性过期；M4-3.5 `PostService` 归属 M5→M2 与 400→404/400 错误拆分；M4-3.3 增加 DELETED/HIDDEN 处置分支。
