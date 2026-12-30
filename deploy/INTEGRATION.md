# 框架与 M2/M3 集成验收边界

基础分支由 #226 本地工程草稿与 M2/M3 本地实现合并到最新 main（d8ae3b7）。保留独立基础提交。基础的 `board` 迁移、启动配置、HTTPS 入口、CI 与锁定依赖继续有效，M2/M3 统一使用同一个 Spring Boot JAR、同一 MySQL 数据源和同一 Vue 应用。

| 部署图节点 | 实现 |
| --- | --- |
| 浏览器、Vue 静态资源 | `src/frontend`，Vite 开发端口 5173，统一 Vue Router、Pinia、相对 /api |
| Nginx HTTPS 443 | `deploy/nginx.conf` 保持 /api 原路径，SPA 路由才回落 index.html |
| Spring Boot 4 / Java 21 | `src/backend`，一个 JAR，回环 8080 |
| MySQL 8.4 | `deploy/compose.yaml`（本地回环），Flyway 迁移；演示私网数据库，由迁移账号发布 |
| SMTP / 本地 Mailpit | `application-local.properties`、`application-demo.properties` 和 Compose；生产凭据不入库 |
| 独立备份存储、隔离恢复 | 沿用部署说明，真实 SFTP 和教学主机需负责人配置 |

## 接口与迁移

- M2/M3 采用原开发分支的代码和专项测试：板块、帖子查询/编辑/删除/幂等发布、互动、匿名展示和治理/通知调用边界。
- `V20261218000001_1__forum_integration_contract.sql` 是依据已有 M1/M4/M6 ER 的共享前置表，仅保证 M2/M3 可以从空库运行。没有实现 M1 登录注册、M4 管理接口、M6 通知列表，也没有预置生产账号。相关负责人接入实际模块时评审列约束、迁移版本和接口，不重复建表。
- M2/M3 的临时 JDBC 适配器在正式模块 Bean 存在时替换；未接入的 API 返回 404，不开放伪登录接口。
- #228 起 M4 治理端口由 `community.governance.GovernanceService` / `RestrictionService` 实现：按 `user_restriction` 生效时间窗口检查发帖/评论限制，到期记录惰性持久化为 `EXPIRED`，并提供匿名别名生成与投影。限制检查在 M2/M3 写事务之前执行，事务内复核只做只读判定；到期清理使用调用方连接（无外层事务时自动提交）。M1 账号/会话与 M6 通知适配器仍为临时实现，待对应模块接入后替换。
- M1、M4、M5、M6、M7、M8 继续使用同一工程，包命名参照技术选型方案。未来新增 API 必须配置明确的权限链（优先级早于默认拒绝链），禁止通过前端状态代替后端鉴权。
- 测试数据只存在 local/test 夹具；正常演示迁移不加载它们。真实登录与组内跨模块验收仍待完成。正式 PR 前需模块负责人核对共享迁移；不得直接发布到教学环境。

## 回归

2026-12-26 核查：M4 正式治理实现已上传 PR #257（`54728146`），尚未合入 main。本次与 M2/M3 新增迁移契约测试临时组合，H2 38 项、MySQL 53 项全部通过，并明确断言使用 `community.governance.GovernanceService`。main 上现有 JDBC 适配器仍保留，M1/M6 正式代码尚未上传。详见[三条 Issue 交付复验](../tests/ITERATION_ACCEPTANCE.md)。不把组合测试工作区视作线上已合并版本。

`.github/workflows/ci.yml` 统一构建前后端，并分别跑 H2 专项、真实隔离 MySQL 的迁移及 M2/M3 测试以及 Playwright 浏览器验证；实际 CI 结果以远程运行记录为准。

- `community_test`: Flyway 从空库迁移及匿名板块读取（基础集成）
- `community_m2m3_test`: M2/M3 专项测试会清理本测试库的表，只允许回环地址与专属名称
- Playwright 使用 `testsupport.ForumBrowserFixture`（内存 H2，只编入测试 classpath），不是真实 M1 登录

历史本地测试记录 `tests/M2_M3-测试报告.md` 来自原开发分支，不视作本合并提交后的测试结果。两阶段实现的 AI 协助情况沿用各自产出记录，最终验收与成员贡献需如实确认。
