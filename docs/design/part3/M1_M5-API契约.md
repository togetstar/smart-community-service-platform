# M1 访问与账号、M5 私信 API 契约

**版本** v0.6 · 联调评审稿

**依据** [SRS v1.1](../校园社区SRS-v1.1.md) · [M2/M3 API 公共约定](M2_M3-API契约.md) · [数据库 ER 设计](M1_M5-数据库ER设计.md) · [OpenAPI 3.1](M1_M5-OpenAPI.yaml)

## 1. 公共约定

- 所有路径相对于后端 API 根路径。带 JSON 请求体的接口使用 `application/json`，`204` 无响应正文。输入类型错误、值越界和未知请求字段返回 `400 INVALID_INPUT`。时间为 UTC ISO 8601 字符串，ID 为正十进制字符串。
- 成功响应按 OpenAPI 中的字段白名单序列化。错误正文为 `{"code":"AUTH_REQUIRED","message":"请重新登录"}`，客户端按 `code` 分支。受保护接口的会话无效时优先返回 `401 AUTH_REQUIRED`。私信资源查询将无权限和不存在统一返回同一个 `404`。
- 分页沿用 `{items,page,pageSize,hasNext}`，默认第 1 页、每页 20 条，每页允许 1～50 条。越过尾页返回空数组及 `hasNext:false`。申请按 `createdAt DESC, id DESC`，消息按 `sentAt DESC, id DESC`，会话按 `COALESCE(lastMessageAt, createdAt) DESC, contactId DESC` 排序。ID 排序使用数据库整数值。
- 个人资料、私信列表及消息读取响应使用 `Cache-Control: no-store`。开通与登录响应同样禁止缓存。

### Cookie 会话与写请求

登录成功后设置 `community_session` Cookie。生产环境使用 HTTPS、`Secure`、`HttpOnly`，同站部署采用 `SameSite=Lax`，路径为 `/`，省略 `Domain`。Cookie 只携带不透明令牌，服务端按令牌摘要查找会话，校验状态和过期时间后生成 `CurrentUser`。业务写入的当前用户来自该上下文。

浏览器写请求由服务端检查 `Origin` 是否为部署配置中的允许来源。缺失或未获授权的来源返回 `403 INVALID_ORIGIN`。正常联调使用同源部署或代理。跨站部署时需复核 Cookie 属性、精确来源及凭证式 CORS 配置。退出使当前有效会话失效，并用同名、同路径的过期 Cookie 清除浏览器凭证。会话缺失或已失效时也返回 `204` 并清除 Cookie，前端随后清理个人页面状态。

## 2. M1 访问与账号

| 需求 | HTTP 操作与输入 | 成功响应 | 常见业务失败 |
| --- | --- | --- | --- |
| FR-01 | `GET /community-policy` | `200`，发布规范、举报方式与资料使用说明 | — |
| FR-02 | `POST /account-verification-codes`，`{email}` | `202 {status:"ACCEPTED"}`，邮件服务已受理 | `400 INVALID_INPUT`、`429 VERIFICATION_RATE_LIMITED`、`503 VERIFICATION_DELIVERY_UNAVAILABLE` |
| FR-01、FR-02 | `POST /accounts`，`{email,verificationCode,rulesConfirmed}` | `201 {userId,initialPassword}` | `400 INVALID_INPUT / RULES_CONFIRMATION_REQUIRED / VERIFICATION_CODE_INVALID`、`409 ACCOUNT_ALREADY_OPEN`、`500 INTERNAL_ERROR` |
| FR-03 | `POST /auth/login`，`{email,password}` | `200 {userId,expiresAt}`，设置会话 Cookie | `400 INVALID_INPUT`、`401 INVALID_CREDENTIALS` |
| FR-04 | `POST /auth/logout`，无正文 | `204`，清除会话 Cookie | 写请求来源错误时返回公共错误 |
| FR-05 | `GET /me/profile` | `200 Profile` | `401 AUTH_REQUIRED` |
| FR-05 | `PATCH /me/profile`，提交至少一个可修改字段 | `200 Profile` | `400 INVALID_INPUT`、`401 AUTH_REQUIRED` |
| FR-22、NFR-02 对接 | `GET /me/permissions`，需登录 | `200 {permissions}` | `401 AUTH_REQUIRED` |

- `permissions` 为当前用户去重后的权限码数组，无授权时为空。用于按 FR-22 展示管理入口，实际访问仍由服务端实时鉴权。
- 注册和登录接受 QQ 邮箱，提交前可去除首尾空格，服务端对邮箱规范化后查找。邮箱不存在与密码错误统一返回 `INVALID_CREDENTIALS`。拟用 6 位数字验证码，按字符串提交以保留前导零。校验邮箱和规则确认后再验证开通资格。已验证的开通重试只返回已开通状态，初始密码仅随首次成功响应展示。
- `Profile` 包含 `userId`、`nickname`、`avatarUrl`、`bio`、`updatedAt`。可修改字段为 `nickname`、`avatarUrl` 和 `bio`，`userId` 由会话确定。昵称去除首尾空白后保留 1～40 个字符，简介最多 300 字符。头像允许最长 2048 字符的 HTTPS URL，`null` 清空头像，空字符串清空简介。PATCH 中省略字段表示保留原值。字符限制为评审稿联调建议。

## 3. M5 私信

所有操作都需要有效会话。分页接口会返回空页给没有对应记录的本人。申请列表的 `direction` 默认为 `ALL`，可选 `INCOMING`、`OUTGOING`，也可用 `status` 过滤。会话列表包含双方仍可读取的已终止会话。

| 需求 | HTTP 操作与输入 | 成功响应 | 常见业务失败 |
| --- | --- | --- | --- |
| FR-26、FR-29 | `POST /contact-requests`，`{recipientId}` | 新建 `201 ContactRequest`，同一双方已有待处理申请时 `200 ContactRequest` | `400 INVALID_INPUT`，含向本人申请；`404 CONTACT_TARGET_UNAVAILABLE`、`409 CONTACT_ALREADY_ACTIVE`、`503 SERVICE_UNAVAILABLE`（通知写入失败，申请一并回滚） |
| FR-26 | `GET /me/contact-requests`，可选 `requestId`、`direction`、`status` 和分页 | `200 Page<ContactRequest>` | `400 INVALID_INPUT` |
| FR-26、FR-28 | `POST /contact-requests/{id}/decision`，`{decision:"ACCEPT"｜"REJECT"}` | `200 {request,contactId}`，拒绝时 contactId 为空 | `400 INVALID_INPUT`、`404 CONTACT_REQUEST_UNAVAILABLE`、`409 CONTACT_REQUEST_ALREADY_DECIDED` |
| FR-27、FR-28 | `GET /me/contacts`，可选分页 | `200 Page<ContactSummary>` | `400 INVALID_INPUT` |
| FR-27、FR-28 | `GET /contacts/{id}/messages`，可选分页 | `200 Page<PrivateMessage>` | `400 INVALID_INPUT`、`404 CONTACT_UNAVAILABLE` |
| FR-27、FR-28 | `POST /contacts/{id}/messages`，`{body}` | `201 PrivateMessage` | `400 INVALID_INPUT`、`404 CONTACT_UNAVAILABLE`、`409 CONTACT_INACTIVE` |
| FR-28 | `POST /contacts/{id}/terminate`，无正文 | `200 {id,status,terminatedAt,terminatedBy}` | `400 INVALID_INPUT`、`404 CONTACT_UNAVAILABLE`、`409 CONTACT_ALREADY_TERMINATED` |

`ContactRequest` 包含申请人与接收人 ID、状态、申请时间、处理时间及 `peer: {userId,nickname,avatarUrl}`。对方头像允许为 null。服务端根据当前用户从 M1 读取另一方的公开资料，收到的申请显示发起人，发出的申请显示接收人。创建、重复申请、列表和决定响应中的申请对象均遵守此规则。

`requestId` 为正十进制 ID，与方向和状态筛选取交集，先限定本人参与的记录再筛选、分页。格式错误返回 400，非本人或不存在返回 200 空页。通知定位使用 `GET /me/contact-requests?requestId=51`，无需逐页搜索。

会话摘要由联系关系和消息查询组装，包含联系关系 ID、对方公开展示信息、联系状态、创建时间和最近一条消息时间。非空消息正文拟限 2000 字符，纯空白返回 `INVALID_INPUT`，其余保留原文。

首次同意创建联系关系，消息路径中的 id 为 contactId。终止后仍可读取历史，发送返回 `409 CONTACT_INACTIVE`。再次申请并获同意时，决定响应返回原 `contactId`，后续消息继续写入该会话。只有申请接收方可以决定申请，只有会话双方可以读写私信或终止联系。

## 4. 进程内模块接口

| 调用方及接口 | 契约 |
| --- | --- |
| M2 至 M8 → M1 `AuthContext.requireUser(session)` | 验证当前请求的会话凭证，返回含 `userId` 的 `CurrentUser`。M2 公开详情走允许无有效会话的读取分支。 |
| M4、M5 → M1 `AccountQueryService.exists(userId)` | 验证目标账号存在。M4 有权限的匿名追溯另走 `getMinimalAccount(userId, fieldSet)`，获批字段由 M4 对接确认。 |
| M2、M3、M5 → M1 `PublicAuthorView.project(userId)` | 具名作者返回 userId 和公开展示名。联系申请按页批量读取对方 ID、昵称和头像，不返回邮箱。匿名帖子仅经 M4 投影，禁止输出真实 ID。M5 会话摘要使用公开展示名和对方用户 ID。 |
| M5 → M6 联系申请通知 | 新申请和接收人的 CONTACT_REQUEST 通知在同一事务中写入，使用申请 ID 作为事件号。重复申请返回已有记录，不再新增通知。通知写入失败时整体回滚，返回 `503 SERVICE_UNAVAILABLE`。见 [M6 契约](M6-API契约.md) 和 [M5 详细设计](M5详细设计规约.md)。 |

## 5. 联调验收

| 场景 | 预期结果 |
| --- | --- |
| FR-01～FR-02，未确认规则和未通过验证码校验 | 返回对应 `400`，数据库没有开通账号的部分记录；同邮箱并发成功开通最多一次。 |
| FR-03～FR-05，登录、更新资料和退出 | 登录设置 Cookie，PATCH 只更新本人资料；退出后，旧 Cookie 无法读取本人资料或私信。 |
| FR-22，管理入口 | 角色权限撤销后，管理请求立即被拒绝，刷新本人权限后隐藏相关入口。 |
| FR-26，双向重复申请、越权或重复决定 | 同向或反向重试命中同一待处理申请；非接收方决定返回 `404`；接收方重复决定返回 `409`。 |
| FR-27～FR-28，发送、终止、恢复及隐私 | 第三方读取返回 `404`。终止后双方读取成功、发送返回 `409`，再获同意后使用原联系关系 ID 发送新消息。 |
| FR-26、FR-29，通知定位 | 双方按同一 requestId 查询，各自只看到对方的 peer。第三人和不存在的 ID 均返回空页。 |
| FR-29，申请通知 | 新申请提交后接收方可见一条通知；重复申请复用原申请，通知跳转仍需满足申请访问权限。 |

会话有效期、验证码有效期和限流阈值由部署配置给出。联调评审需确认配置值、资料及消息字段限制、跨站部署需求和联系申请答复通知的范围。
