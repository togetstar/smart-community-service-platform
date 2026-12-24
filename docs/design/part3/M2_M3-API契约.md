# 校园社区平台 M2/M3 API 契约

**v0.8 · 第 15 周对齐 M4/M6 进程内调用，待联调评审**

**配套材料**　[数据库 ER 设计](M2_M3-数据库ER设计.md) · [概要设计规约](M2_M3概要设计规约.md) · [ADR-001 应用架构](ADR-001-应用架构.md)

## 1. 公共约定

- 以下路径相对于后端 API 根路径。含正文的请求使用 `Content-Type: application/json`。成功按表内字段返回 JSON，`204` 响应无正文。错误响应为 `{"code":"POST_UNAVAILABLE","message":"帖子不存在或不可访问"}`，客户端按 `code` 分支。
- M2 的板块、列表、详情可匿名访问。详情仅在有有效会话时返回本人互动状态。本人管理、发帖、编辑、删除及互动变更需要有效 M1 会话。`userId` 和 `authorId` 由服务端取得，写请求禁止传入。采用 [M1 会话约定](M1_M5-API契约.md) 的 `community_session` Cookie，浏览器写请求检查 Origin，失败返回 `403 INVALID_ORIGIN`。
- 在 HTTP 中把数据库整数 ID 表示为正十进制字符串，路径与查询中也采用相同表示。时间为 UTC ISO 8601 字符串。数量、页码及排序值使用 JSON 整数。
- `Page<T>` 包含 `items: T[]`、`page: int`、`pageSize: int` 和 `hasNext: boolean`。默认 `page=1`、`pageSize=20`，每页 1–50 条。详情使用同样取值范围的 `commentPage`、`commentPageSize`。页超出尾页时返回空数组和 `hasNext:false`。
- 公开列表及本人列表按 `publishedAt DESC, id DESC` 排序。评论按 `createdAt ASC, id ASC`，收藏按 `createdAt DESC, postId DESC` 排序。板块按 `sortOrder ASC, id ASC` 排序。
- 拟定字符上限为查询词 100、标题 120、帖子正文 10000、评论正文 2000。标题和查询词以去除首尾空白后的值处理。正文保留原值，纯空白正文按空处理。非预期 JSON 字段、非法类型及越界输入均返回 `400 INVALID_INPUT`。

- 详情、本人列表和本人收藏建议发出 `Cache-Control: private, no-store`，防止会话相关数据进入共享缓存。

### 响应字段

| 类型 | 字段 |
| --- | --- |
| `BoardItem` | `id`、`name`（字符串）、`sortOrder`（整数）。只列出启用板块。 |
| `AuthorView` | `NAMED` 必须返回 `{kind,userId,displayName}`，可用 userId 作为联系申请的 recipientId。`ANONYMOUS` 仅返回 `{kind,displayName}`，省略 userId，禁止提供联系入口。列表、搜索、详情及收藏共用此规则。 |
| `PostSummary` | `id`、`title`、`board`（`{id,name}`）、`publishedAt`、`author: AuthorView`、`likeCount`、`commentCount`。计数只针对可公开父帖。 |
| `PostDetail` | `PostSummary` 的字段，加 `body`、`commentsEnabled`（布尔）、`comments: Page<CommentItem>`、`viewer`。有效会话的 `viewer` 为 `{isAuthor, liked, favorited}`，三个值均为布尔。服务端比较会话用户与 Post.author_id 得出 isAuthor，匿名帖也适用。该值只控制界面显示，写操作仍校验归属和帖子状态。无有效会话时为 `null`。 |
| `ManagedPost` | `id`、`title`、`board`（`{id,name}`）、`status`（`VISIBLE/HIDDEN/DELETED`）、`publishedAt`。 |
| `CommentItem` | `id`、`body`、`author: AuthorView`、`createdAt`。评论作者使用 M1 的公开展示信息。 |
| `FavoriteItem` | `postId`、`createdAt`（收藏时间）、`available`（布尔）、`post`。可见时 `post: PostSummary`，失效时 `post:null`。 |

## 2. M2 板块与帖子

| 需求 | 请求 | 成功响应 | 业务错误 |
| --- | --- | --- | --- |
| FR-06 | `GET /boards`，无参数 | `200 {items: BoardItem[]}` | 无启用板块时返回空数组 |
| FR-06、FR-08 | `GET /posts`，可选 `boardId`、`q`、`page`、`pageSize` | `200 Page<PostSummary>` | `400 INVALID_INPUT`、`404 BOARD_UNAVAILABLE` |
| FR-07 | `GET /posts/{id}`，可选 `commentPage`、`commentPageSize` | `200 PostDetail` | `400 INVALID_INPUT`、`404 POST_UNAVAILABLE` |
| FR-10 | `GET /me/posts`，可选 `page`、`pageSize` | `200 Page<ManagedPost>` | `400 INVALID_INPUT`、`401 AUTH_REQUIRED` |
| FR-09、NFR-04、FR-24 对接 | `POST /posts`，请求头 `Idempotency-Key` 必填。JSON 含 `boardId`、`title`、`body`，可选 `isAnonymous`（布尔，默认 `false`） | 首次 `201 {postId}`，成功回放 `200 {postId}` | `400 INVALID_INPUT`、`401 AUTH_REQUIRED`、`403 POSTING_RESTRICTED`、`409 BOARD_UNAVAILABLE / IDEMPOTENCY_CONFLICT`、`503 SUBMISSION_NOT_CONFIRMED` |
| FR-11 | `PATCH /posts/{id}`，JSON 含 `title`、`body`、`boardId` 中至少一项 | `200 ManagedPost` | `400 INVALID_INPUT`、`401 AUTH_REQUIRED`、`404 POST_UNAVAILABLE`、`409 POST_NOT_EDITABLE / BOARD_UNAVAILABLE` |
| FR-12 | `DELETE /posts/{id}`，无正文 | `204`，本人重复删除返回 `204` | `401 AUTH_REQUIRED`、`404 POST_UNAVAILABLE` |

`GET /posts` 中 `q` 省略或去除空白后为空即无关键词条件。非空时查询标题或正文，包括按字面字符匹配数据库通配符。传入 `boardId` 时必须是启用板块，缺失或停用板块均返回 404。评审稿采用的历史帖规则是停用板块的可见帖子仍可出现在无板块过滤的查询，也可直达详情。编辑仅在实际迁板时校验目标板块。公开详情及翻评论页均使用 `GET /posts/{id}`，每次重新校验父帖。

### 读请求示例

`GET /boards` → `200`

```json
{"items":[{"id":"12","name":"校园问答","sortOrder":10}]}
```

`GET /posts?boardId=12&q=自习室&page=1&pageSize=20` → `200`。省略 `q` 时使用相同结构浏览板块。

```json
{
  "items": [{
    "id":"301", "title":"自习室开放时间", "board":{"id":"12","name":"校园问答"},
    "publishedAt":"2026-12-10T08:30:00Z",
    "author":{"kind":"ANONYMOUS","displayName":"匿名用户-7K3F"},
    "likeCount":2, "commentCount":1
  }],
  "page":1, "pageSize":20, "hasNext":false
}
```

`GET /posts/301?commentPage=1&commentPageSize=20` → `200`（有效会话）。

```json
{
  "id":"301", "title":"自习室开放时间", "body":"周末几点开门？",
  "board":{"id":"12","name":"校园问答"}, "publishedAt":"2026-12-10T08:30:00Z",
  "author":{"kind":"ANONYMOUS","displayName":"匿名用户-7K3F"},
  "likeCount":2, "commentCount":1, "commentsEnabled":true,
  "comments":{
    "items":[{
      "id":"501", "body":"周六八点开放。",
      "author":{"kind":"NAMED","userId":"42","displayName":"小林"}, "createdAt":"2026-12-10T08:35:00Z"
    }],
    "page":1, "pageSize":20, "hasNext":false
  },
  "viewer":{"isAuthor":false,"liked":true,"favorited":false}
}
```

`GET /me/posts?page=1&pageSize=20` → `200`（帖主登录，帖子已下架）。

```json
{
  "items":[{
    "id":"301", "title":"自习室开放时间", "board":{"id":"12","name":"校园问答"},
    "status":"HIDDEN", "publishedAt":"2026-12-10T08:30:00Z"
  }],
  "page":1, "pageSize":20, "hasNext":false
}
```

### 发帖、编辑和删除示例

`POST /posts` 带 `Idempotency-Key: 2b144aab-08c4-4cc5-8bc0-2e1fd5e5ea0f`。

```json
{"boardId":"12","title":"自习室开放时间","body":"周末几点开门？","isAnonymous":true}
```

首发响应 `201`，同账号同键同内容成功回放响应 `200`。两次响应体均为：

```json
{"postId":"301"}
```

`PATCH /posts/301` 示例请求及响应。

```json
{"title":"周末自习室开放时间"}
```

```json
{
  "id":"301", "title":"周末自习室开放时间", "board":{"id":"12","name":"校园问答"},
  "status":"VISIBLE", "publishedAt":"2026-12-10T08:30:00Z"
}
```

`DELETE /posts/301` → `204`。此后尝试公开读取 `GET /posts/301` 返回 `404 POST_UNAVAILABLE`。

### 发帖重试顺序

客户端每次开始一次新提交时生成一个键，拟使用 1–128 个 ASCII 字母、数字、连字符或下划线。网络超时或返回 `503 SUBMISSION_NOT_CONFIRMED` 后保留原草稿和键。变更内容后使用新键开始新提交。

1. 服务端校验有效会话、请求结构和键格式。摘要按 UTF-8 JSON 的固定顺序数组 `[boardId, trim(title), body, isAnonymous]` 计算 SHA-256，其中 `isAnonymous` 省略按 `false` 处理。
2. 按 `(authorId, idempotencyKey)` 查询已发布的帖子。摘要相同直接回放 `200` 与原 `postId`，摘要不同返回 `409 IDEMPOTENCY_CONFLICT`。原帖子失效时仍可回放 ID，后续公开详情照常校验可见性。
3. 没有匹配帖子时检查当前发帖权限，再锁定板块复核启用状态。将键与原始摘要随帖子一并插入。若命中幂等唯一约束，回滚本次写入，在新事务回查获胜记录并按摘要决定回放或冲突。

## 3. M3 互动及收藏

| 需求 | 请求 | 成功响应 | 业务错误 |
| --- | --- | --- | --- |
| FR-13 | `PUT /posts/{id}/like` 或 `DELETE /posts/{id}/like`，无正文 | `200 {liked,likeCount}` | `401 AUTH_REQUIRED`、`404 POST_UNAVAILABLE` |
| FR-15 | `PUT /posts/{id}/comment-setting`，JSON `{commentsEnabled: boolean}` | `200 {commentsEnabled}` | `400 INVALID_INPUT`、`401 AUTH_REQUIRED`、`404 POST_UNAVAILABLE`、`409 POST_NOT_EDITABLE` |
| FR-14、FR-29 对接 | `POST /posts/{id}/comments`，JSON `{body: string}` | `201 {comment: CommentItem,commentCount}` | `400 INVALID_INPUT`、`401 AUTH_REQUIRED`、`403 COMMENTING_RESTRICTED`、`404 POST_UNAVAILABLE`、`409 COMMENTS_CLOSED`、`503 SERVICE_UNAVAILABLE` |
| FR-16 | `DELETE /comments/{id}`，无正文 | 父帖可见为 `200 {commentCount}`，父帖失效为 `204` | `401 AUTH_REQUIRED`、`404 COMMENT_UNAVAILABLE` |
| FR-23 | `PUT /posts/{id}/favorite` 或 `DELETE /posts/{id}/favorite`，无正文 | `200 {favorited}` | `401 AUTH_REQUIRED`，新增时父帖不可见为 `404 POST_UNAVAILABLE` |
| FR-23 | `GET /me/favorites`，可选 `page`、`pageSize` | `200 Page<FavoriteItem>` | `400 INVALID_INPUT`、`401 AUTH_REQUIRED` |

点赞与收藏设置目标关系状态，重复新增只保留一条关系，重复取消仍成功。点赞操作只针对可见父帖，取消收藏也可操作失效帖。关评期间仍可读取和撤回已有评论，评论撤回的计数只包含可见评论。删除路径的 id 是评论 ID。服务端按评论反查父帖，在父帖写锁内复核评论归属和状态，仅评论作者可以删除。

### 写请求与收藏列表示例

| 请求 | 请求正文 | 响应 |
| --- | --- | --- |
| `PUT /posts/301/like` | 无 | `200 {"liked":true,"likeCount":3}` |
| `DELETE /posts/301/like` | 无 | `200 {"liked":false,"likeCount":2}` |
| `PUT /posts/301/comment-setting` | `{"commentsEnabled":false}` | `200 {"commentsEnabled":false}` |
| `POST /posts/301/comments`（开评时） | `{"body":"周日也开放。"}` | `201 {"comment":{"id":"502","body":"周日也开放。","author":{"kind":"NAMED","userId":"42","displayName":"小林"},"createdAt":"2026-12-10T08:40:00Z"},"commentCount":2}` |
| `DELETE /comments/502` | 无 | 父帖可见为 `200 {"commentCount":1}`，父帖失效为 `204` |
| `PUT /posts/301/favorite` | 无 | `200 {"favorited":true}` |
| `DELETE /posts/301/favorite` | 无 | `200 {"favorited":false}` |

`GET /me/favorites?page=1&pageSize=20` → `200`（收藏的帖子已失效）。

```json
{
  "items":[{"postId":"301","createdAt":"2026-12-10T08:42:00Z","available":false,"post":null}],
  "page":1, "pageSize":20, "hasNext":false
}
```

## 4. 错误码与典型场景

| HTTP | `code` | 触发条件及示例消息 `message` |
| --- | --- | --- |
| 400 | `INVALID_INPUT` | 参数格式错误、正文非法、分页越界等。带资源路径 ID 的接口遇到格式无效的 ID 也返回 400。例：`请求参数不合法` |
| 401 | `AUTH_REQUIRED` | 受保护接口缺少有效会话。例：`请登录后重试` |
| 403 | `POSTING_RESTRICTED` / `COMMENTING_RESTRICTED` | 已登录但无相应发帖或评论权限。例：`当前账号不可发帖` |
| 404 | `POST_UNAVAILABLE` | 公开父帖不存在、下架或删除时使用同一响应。本人管理操作遇到资源不存在或非本人时也使用此码。例：`帖子不存在或不可访问` |
| 404 / 409 | `BOARD_UNAVAILABLE` | 查询指定板块使用 404，发布或迁板时使用 409。例：`所选板块不可用` |
| 404 | `COMMENT_UNAVAILABLE` | 待撤回评论不存在或非本人所有。例：`评论不存在或不可访问` |
| 409 | `POST_NOT_EDITABLE` | 本人帖子已失效，不能编辑或更新评论开关。例：`当前帖子状态不允许修改` |
| 409 | `COMMENTS_CLOSED` | 发表评论前父帖仍可见但评论开关关闭。例：`该帖已关闭评论` |
| 409 | `IDEMPOTENCY_CONFLICT` | 同一账号用已成功的键提交不同内容。例：`同一提交键已用于其他内容` |
| 503 | `SUBMISSION_NOT_CONFIRMED` | 发布遇到临时存储故障且无法确认结果。例：`发布结果待确认，请使用原请求重试` |
| 503 | `SERVICE_UNAVAILABLE` | 新增评论的通知写入失败，评论与本次通知整体回滚。例：`评论未保存，请稍后重试` |

- 他人发送 `PATCH /posts/301`，响应为 `404 {"code":"POST_UNAVAILABLE","message":"帖子不存在或不可访问"}`。帖子下架后访问同一公开详情或提交新点赞也返回该响应。
- 已登录但受限的学生发新帖，响应为 `403 {"code":"POSTING_RESTRICTED","message":"当前账号不可发帖"}`。个人草稿保留。
- 首次请求已成功后，同账号、同键改标题重发，响应为 `409 {"code":"IDEMPOTENCY_CONFLICT","message":"同一提交键已用于其他内容"}`。原帖保持已提交的内容。
- 可见帖已关评时，新增评论响应为 `409 {"code":"COMMENTS_CLOSED","message":"该帖已关闭评论"}`。

## 5. 进程内模块调用

以下为进程内开发接口，按 [M4/M6 详细设计 PR #225](https://github.com/togetstar/smart-community-service-platform/pull/225) 对齐。跨模块写调用由业务入口开启事务，写锁和状态复核沿用该事务。正式 Bean 接线和签名由模块负责人在联调时确认。

| 调用方 → 提供方 | 输入与输出 | 约束 |
| --- | --- | --- |
| M2/M3 → M1 会话与公开资料 | 会话 → `userId` 或无有效会话。账号 ID → 具名作者的 userId 与公开展示名。 | 普通作者只选取公开字段，写操作的操作者来自有效会话。 |
| M2/M3 → M4 操作限制 | `RestrictionService.currentRestriction(userId, type)` → 有效限制对象（理由、startAt、endAt）或空，type 为 POST 或 COMMENT。 | 发帖首次提交或新增评论时校验有效限制，成功发帖回放只要求身份有效。 |
| M3 → M6 评论通知 | `notify(eventId, "COMMENT", [post.authorId], "POST", targetId, payload)`，其中 `eventId` 与 `targetId` 分别为评论和父帖 ID 的十进制字符串，`payload = {commentId: eventId, postId: targetId}`。 | 接收人为真实帖主，含自评。M6 在来源事务中去重写入，失败由 M3 回滚并返回 `503 SERVICE_UNAVAILABLE`。payload 不含正文或匿名映射。 |
| M6 → M2 POST 目标复核 | `PostService.batchGetPublicSummaries([postId])` 检查是否包含目标 ID。 | 每次跳转读取当前公开状态。缺项由 M6 返回 `404 TARGET_UNAVAILABLE`，不修改通知已读状态。 |
| M2 → M3 互动查询 | `batchGetCounts(postIds)` → 每帖计数。`getVisibleComments(postId,page)` → 评论页。`hasLiked(userId,postId)` → 布尔。 | M2 先确认父帖公开，并在同一读取快照中取互动信息。 |
| M3 → M2 帖子状态 | `lockPostForWrite(postId)` → 锁定的父帖状态、作者和开关。`batchGetPublicSummaries(postIds)` → 按 ID 索引的可见摘要。 | 管理状态由 M2 写入。M3 收藏列表把摘要缺失项映射为失效占位。 |
| M3 → M2 评论开关写入（FR-15） | `setCommentsEnabledLocked(post, enabled)` 接收已锁定的父帖和布尔值，返回写入后的 `commentsEnabled`（布尔值）。 | M3 先校验有效会话，再用 `lockPostForWrite(postId)` 锁定父帖。父帖不存在或非本人时返回 `404 POST_UNAVAILABLE`，本人帖已失效时返回 `409 POST_NOT_EDITABLE`。校验通过后，M2 在同一事务中只更新该帖的 `comments_enabled`，已有评论继续按可见规则读取。 |
| M2 → M3 收藏状态 | `hasFavorited(userId,postId)` → 布尔。 | 只查询 M3 所属收藏表。 |
| M2 → M4 匿名生成与展示 | `generateAlias()` → `匿名用户-XXXX`；`projectAnonymousAuthor(alias)` → `{kind:"ANONYMOUS",displayName}`。 | 随机后缀为 4 位大写字母或数字，发布事务内生成并持久化，不接收账号 ID。公开投影只传已保存的别名，空别名回退为“匿名用户”。 |
| M4 → M2/M3 内容核查 | M2 `PostService`、M3 `InteractionService` 各提供 `getModerationTarget(id)` / `batchGetModerationTargets(ids)` → 单条可空 / 按 ID 索引的核查记录。 | 含状态、摘要、内部作者 ID、匿名标记与别名。隐藏记录可核查，删除记录仅提供状态与内部元数据，摘要为空。作者 ID 只用于自举报校验，管理或公众响应不得透传。 |
| M4 → M2/M3 处置服务 | `PostService.hide(postId,operatorId,reason)` / `InteractionService.hideComment(commentId,operatorId,reason)` → `HideResult{finalStatus,changed}`。 | 处置按 Post → Comment 锁序加入 M4 事务。新隐藏为 `HIDDEN,true`，已隐藏为 `HIDDEN,false`，已删除或缺失为 `DELETED,false` 或 `MISSING,false`。M4 负责授权、有效动作判定、审计。 |
| M4 → M2 授权追溯 | `PostService.getRealAuthor(postId)` → 可追溯帖的内部作者 ID。 | M4 负责权限、理由和同事务审计，按 `{userId,nickname}` 投影响应。可追溯帖包含隐藏和删除状态。 |

FR-21 板块维护管理 API 由 M4 负责授权与审计。M2 的 `BoardAdminService.create/update/disable` 提供实际写入，`listAdminBoards(status,page)` 支持可选 ACTIVE/DISABLED 筛选，默认包含两类板块，按 sortOrder、ID 升序分页。公开 `GET /boards` 只返回启用项。停用与发布、迁板使用同一板块写锁，管理路由见 [M4 契约](M4-API契约.md)。
