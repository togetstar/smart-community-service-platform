# M2 板块与帖子、M3 互动与收藏数据库 ER 设计

[概要设计规约](M2_M3概要设计规约.md) · [API 契约](M2_M3-API契约.md) · [详细设计规约](M2_M3详细设计规约.md)

![M2、M3 及关联模块数据库 ER 图](../../../model/images/design-part3/M2_M3-数据库ER图.svg)

[ER 图 DOT 源码](../../../model/source/design-part3/M2_M3-数据库ER图.dot)

## 表与约束

图中双竖线表示恰好一条记录，圆圈加乌鸦脚表示零到多条。PK、FK、UK 分别标识主键、外键和唯一键，复合约束见下表。

| 表（归属） | 主键、外键与唯一约束 |
| --- | --- |
| `Board`（M2） | `id` 为主键。`status` 为 `ACTIVE` 或 `DISABLED`。板块与帖子是一对多。 |
| `Post`（M2） | 主键 `id`，外键 `board_id → Board.id`、`author_id → UserAccount.id`。非空且区分大小写的 `idempotency_key` 与作者构成 `UNIQUE(author_id,idempotency_key)`，`payload_hash` 保存首次发布的规范化请求摘要。 |
| `PostLike`（M3） | `(post_id, user_id)` 为复合主键，两列分别引用 `Post.id` 与 `UserAccount.id`。用户和帖子各自与点赞记录构成一对多。 |
| `Comment`（M3） | `id` 为主键。`post_id → Post.id`，`author_id → UserAccount.id`。帖子与评论、用户与评论分别为一对多。 |
| `Favorite`（M3） | 与点赞相同，以 `(post_id,user_id)` 为复合主键，两列分别引用 `Post.id` 和 `UserAccount.id`。 |
| `UserAccount`（M1） | 图中保留 `id` 引用。`Post.removed_by` 与 `Comment.removed_by` 为可空外键，引用治理操作人的 `UserAccount.id`。 |

发帖时将键和摘要随帖子一次写入。编辑、隐藏和软删除保留原键和摘要。同一作者重用提交键时，比对首次摘要，相同则返回原帖子 ID，否则返回 409。

帖子和评论共用 `VISIBLE / HIDDEN / DELETED`。作者删除或管理员隐藏通过状态变更保存，相关外键保持有效。`removed_by`、`removed_at`、`remove_reason` 记录治理处置，未处置时可空。`comments_enabled` 属于帖子。`is_anonymous` 和可空的 `anonymous_alias` 采用 M4 草稿已有字段，建议别名按帖存储，生成规则由 M4 确认。

## 第三范式检查

- 板块名称、排序和状态由 `Board.id` 决定。帖子只引用板块 ID。账号资料保留在 `UserAccount`，帖子、评论、点赞和收藏只保存对应的关系键。某条内容的处置人、时间和理由取决于该条内容记录。
- 点赞和收藏时间均由完整的 `(post_id,user_id)` 决定。
- 帖子 ID 和 `(author_id,idempotency_key)` 都是候选键，均能确定原始请求摘要。
- 点赞数按点赞关系聚合，可见评论数按 `Comment.status = VISIBLE` 聚合。首版按页批量读取计数。响应里的板块名、作者展示和计数均由查询组装。按图示依赖，M2/M3 范围内的关系满足第三范式。
