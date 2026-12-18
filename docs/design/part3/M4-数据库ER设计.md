# M4 社区治理与匿名交流数据库 ER 设计

**版本** v0.6 · 评审稿

**范围** M4 FR-17～FR-22、FR-24、FR-25，以及 NFR-02、NFR-05（M4 表备份恢复核对）、NFR-06；跨模块涉及 FR-21（板块维护授权与审计）、FR-29（通知对接）。  
**依据** [SRS v1.1](../校园社区SRS-v1.1.md) · [追溯矩阵 v1](../校园社区需求追溯矩阵-v1.md) · [M4 设计初稿](../M4-举报与社区治理-设计初稿.md) · [配套 API 契约](M4-API契约.md)

## 1. 建模约定

- M4 自有表为 `report`、`user_restriction`、`admin_audit_log`；权限支撑表 `role`、`permission`、`user_role`、`role_permission` 为全组共用。`user_account` 属 M1，是上述表的引用目标。
- `report.target_id` 为内容的多态引用（`target_type=POST` 指向 `post.id`，`COMMENT` 指向 `comment.id`），不建物理外键，由 M4 的 `ContentQueryService` 经 M2/M3 只读接口校验、补全摘要；`admin_audit_log.target_id` 按 `target_type` 分别指向 `report.id`、`post.id`、`comment.id`、`user_account.id`、`board.id` 或 `TaskDispute.id`，同样不建物理外键。M4 不直接修改 `post` / `comment` 表。图中只展开有物理外键的账号与权限关系。
- 图中 PK、FK、UK 分别表示主键、外键、唯一键。列默认必填，图中标记 `nullable` 的列可空。时间字段使用 UTC 时间语义，表名和列名使用下划线命名。
- 条件唯一约束（同一举报人对同一目标最多一条待处理举报、同一用户同一限制类型最多一条生效限制）由数据库唯一约束兜底；如数据库选型为 MySQL 8.0，可用生成列加唯一索引实现，具体 SQL 随选型确定，不能只依赖应用层预查。
- `admin_audit_log` 只允许插入；应用层不提供更新或删除路径。实施时建议应用数据库账号对 `admin_audit_log` 仅授予 INSERT/SELECT，或在数据库选型确定后评估只追加约束，避免仅依赖代码不调用更新接口。
- 数据库 CHECK 约束用于兜底下列规则：`report` 中 `action IS NULL` 时 `conclusion`、`operator_id`、`processed_at` 均为空，结案时均非空，动作限于下表三种取值；`reason='OTHER'` 时 `detail` 去除空白后非空；`user_restriction` 中 `end_at` 为空或晚于 `start_at`，`REVOKED` 时 `revoked_at`、`revoked_by` 非空，其余状态为空。SQL CHECK 对空值的比较可能得到 UNKNOWN 并通过检查，不能替代应用层校验与 NOT NULL 约束。

## 2. M4 社区治理与匿名交流

![M4 社区治理与匿名交流数据库 ER 图](<../../../model/images/design-part3/M4-数据库ER图.svg>)

[M4 数据库 ER 图 Mermaid 源码](<../../../model/source/design-part3/M4-数据库ER图.mmd>)

| 表 | 基数、键及字段规则 |
| --- | --- |
| `report` | `reporter_id` 引用账号；`target_type` 取 `POST` 或 `COMMENT`，与 `target_id` 共同确定举报对象。`reason` 取 `SPAM / ABUSE / PORNOGRAPHY / INFRINGEMENT / OTHER`，选择 `OTHER` 时 `detail` 必填，其余原因可选填说明。举报状态只在查询时推导。`action` 为空返回 `PENDING`，`NONE` 返回 `REJECTED`，`VIOLATION_CONFIRMED` 或 `CONTENT_REMOVED` 返回 `UPHELD`。待处理时 `conclusion`、`action`、`operator_id`、`processed_at` 为空；结案时写入结论、动作、处理人和处理时间。同一 `reporter_id` 对同一 `(target_type, target_id)` 在 `action IS NULL` 时最多一条，已结案记录只保留历史。 |
| `report` 的处置动作 | `REJECTED` 对应 `NONE`；`UPHELD` 且未下架/隐藏对应 `VIOLATION_CONFIRMED`；`UPHELD` 且已下架帖子或隐藏评论对应 `CONTENT_REMOVED`。状态与动作的对应关系固定，写入前校验，数据库尽量用 CHECK 约束兜底。 |
| `user_restriction` | `user_id` 引用账号；`type` 取 `POST` 或 `COMMENT`。`reason` 非空；`start_at` 为生效起点，`end_at` 为空表示永久限制。`status` 取 `ACTIVE / REVOKED / EXPIRED`；`created_by` 为设置人；`revoked_at`、`revoked_by` 仅在 `REVOKED` 时填写。同一 `(user_id, type)` 在 `status='ACTIVE'` 时最多一条，由条件唯一约束保证。生效条件为 `status='ACTIVE'` 且当前时间不早于 `start_at`、早于 `end_at`（`end_at` 为空视为无上限）。 |
| `admin_audit_log` | `operator_id` 引用账号；`action` 取 `REPORT_UPHELD / REPORT_REJECTED / CONTENT_HIDE / ACCOUNT_LIMIT / ACCOUNT_UNLIMIT / TRACE_ANONYMOUS / BOARD_CREATE / BOARD_UPDATE / BOARD_DISABLE / ERRAND_DISPUTE_RESOLVED`；`target_type` 取 `REPORT / POST / COMMENT / USER / BOARD / ERRAND_DISPUTE`，与 `target_id` 定位目标；`reason` 为操作理由。`extra_json` 只保存审计元数据（匿名追溯的帖子 ID、返回字段名等），禁止保存学号、手机号等敏感字段值。只增不改不删。板块操作以 BOARD 和板块 ID 为目标，理由取管理员填写的 reason。纠纷结案以 ERRAND_DISPUTE 和纠纷 ID 为目标，理由取调整理由或不调整时的处理意见。审计与相应业务同时提交或回滚。 |
| `role`、`permission` | `role` 保存角色，`permission` 保存权限点，`permission.code` 唯一。权限点初稿为 `report:handle`、`account:limit`、`anonymous:trace`；板块维护和只读审计分别使用 `board:manage`、`audit:read`。 |
| `user_role`、`role_permission` | 均为联合主键的关联表，分别引用账号与角色、角色与权限点。权限判定每次请求按 `user_role → role_permission → permission.code` 实时查询；如引入缓存，角色或权限变更时必须主动失效相关用户的缓存。 |

### 写入与异常

1. **提交举报（FR-17）**：通过 `ContentQueryService` 只读接口校验目标存在、非举报人本人内容、目标不为 `DELETED`，不按公开可见性过滤；`VISIBLE` 与 `HIDDEN` 内容均可举报。先查当前用户对同一目标是否存在 `PENDING` 记录，有则返回已有记录；无则插入 `PENDING`。并发插入命中条件唯一约束时回滚本次写入并回查获胜记录，返回已有记录。结案后再次举报生成新记录。
2. **处理举报（FR-19）**：在事务中 `SELECT ... FOR UPDATE` 锁定举报行，已处理返回冲突；仍为 `action IS NULL` 时更新 `conclusion`、`action`、`operator_id`、`processed_at`。处置时重新读取目标状态：请求 `action=NONE` 时无论目标状态均按 `REJECTED` 结案，只写一条 `REPORT_REJECTED`（`target_type=REPORT`、`target_id=reportId`）；请求 `action=CONTENT_REMOVED` 时，目标已为 `DELETED` 则不再调用隐藏服务（`DELETED` 为终态，不得恢复为 `HIDDEN`），有效动作降级为 `VIOLATION_CONFIRMED`，仅写一条 `REPORT_UPHELD`（`REPORT`、`reportId`）；目标已为 `HIDDEN` 时隐藏幂等，保持 `CONTENT_REMOVED` 并写 `REPORT_UPHELD`（`REPORT`、`reportId`）与 `CONTENT_HIDE`（`POST` 或 `COMMENT`、`targetId`）两条审计；目标为 `VISIBLE` 时在同一事务内调用 M2 / M3 的隐藏领域服务写入 `status='HIDDEN'` 及 `removed_by`、`removed_at`、`remove_reason`，并写 `REPORT_UPHELD` 与 `CONTENT_HIDE` 两条审计。请求 `action=VIOLATION_CONFIRMED` 时只写一条 `REPORT_UPHELD`（`REPORT`、`reportId`）。M6 在同一事务内写入举报人结案通知，失败整体回滚。
3. **账号限制与解除（FR-20）**：设置时校验理由非空、`end_at` 为空或晚于 `start_at`；在事务内先对同用户同类型已过 `end_at` 的 `ACTIVE` 记录惰性置为 `EXPIRED`，再检查同用户同类型 `ACTIVE` 记录（含尚未到 `start_at` 的记录），已存在则返回冲突，并发由条件唯一约束兜底。限制与 `ACCOUNT_LIMIT` 审计同事务，同一事务内由 M6 写入 `account_restricted`。解除时在同一事务内先对过期 `ACTIVE` 记录惰性置为 `EXPIRED`，再仅对仍 `ACTIVE` 且未到期的记录更新为 `REVOKED` 并填写 `revoked_at`、`revoked_by`；未更新到记录时按“不存在/不属于该用户”与“已解除/已到期”分别返回 `404`、`409`。解除与 `ACCOUNT_UNLIMIT` 审计同事务，同一事务内由 M6 写入 `account_restored`。到期不依赖管理员操作：发帖/评论校验或受限用户查询时惰性判定并持久化为 `EXPIRED`，定时清理任务兜底；到期只更新状态，不写审计、不重复发送限制/恢复通知（是否补发恢复通知待组内确认）。调整期限或范围采用“解除旧记录 + 新建记录”，不修改历史记录。
4. **匿名追溯（FR-25）**：仅匿名帖可追溯，`VISIBLE / HIDDEN / DELETED` 状态均可。通过 `PostService.getRealAuthor` 取真实作者 ID，只返回核查所需的最小账号信息（字段白名单待 TBD-01）。同一事务写入一条 `TRACE_ANONYMOUS` 审计，`extra_json` 只记录返回字段名与帖子 ID，不记录敏感字段值。公开列表、搜索、详情仍只返回匿名标识。
5. **审计不可变与读取（NFR-06）**：举报处理、账号限制/解除、匿名追溯的审计写入与业务写入同一事务；任一步失败整体回滚。所有管理接口通过统一鉴权（FR-22）后才可写审计，未授权请求不产生业务数据和审计记录。审计记录仅授权人员可读（权限点 `audit:read`，通过 `GET /admin/audit-logs` 查询），应用层不提供更新或删除路径。

## 3. 索引与需求验证

| 场景 | 索引或约束 |
| --- | --- |
| 提交举报防重 | `report(reporter_id, target_type, target_id)` 在 `action IS NULL` 时的条件唯一约束。 |
| 管理待处理举报列表 | `report(action, created_at, id)`。 |
| 本人举报列表 | `report(reporter_id, created_at, id)`。 |
| 按目标核查举报 | `report(target_type, target_id)`。 |
| 查询用户当前限制 | `user_restriction(user_id, status)`；生效防重为 `(user_id, type)` 在 `status='ACTIVE'` 时的条件唯一约束。 |
| 到期限制清理 | `user_restriction(status, end_at)`。 |
| 审计按操作者 / 目标 / 动作查询 | `admin_audit_log(operator_id, created_at, id)`、`(target_type, target_id, created_at, id)`、`(action, created_at, id)`；如提供全局审计列表，补充 `(created_at, id)`。 |
| 权限查询 | `permission(code)` 唯一索引；`user_role`、`role_permission` 联合主键；`user_role(user_id)`。 |

验收重点：同一举报人对同一目标并发提交只保留一条 `PENDING`；结案后重新举报生成新记录并保留历史；同一用户同一类型并发设置限制只保留一条 `ACTIVE`；解除与到期不重复写审计和通知；处理举报时举报更新、内容隐藏、审计写入处于同一事务；匿名追溯只写一条审计且响应只返回最小字段；权限撤销后相关管理请求立即被拒绝；审计读取需校验 `audit:read`，未授权读取被拒绝。恢复核对（NFR-05）覆盖 `report`、`user_restriction`、`admin_audit_log` 与 `role / permission / user_role / role_permission`，恢复后校验举报/限制/审计与账号的引用关系完整，审计记录不被改写或丢失。

## 4. 待确认事项


- TBD-01：匿名追溯返回的最小账号字段白名单，以及管理员核查响应中的举报人标识字段范围。
- NFR-06 审计查询仅返回白名单字段，验收时检查授权读取和禁止修改、删除。
- 限制到期是否补发 `account_restored` 通知，以及到期是否需审计留痕（FR-20 验收提到到期后可查处置记录，本稿以 `user_restriction.status=EXPIRED` 体现、不写审计）。
- 举报 `detail`、处理结论与理由的字符上限，待联调评审确认。
