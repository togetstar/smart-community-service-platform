# M2/M3 开发入口

本分支依据 M2/M3 v0.4 详细设计和 API 契约，使用 Java 21、Spring Boot 4、Spring JDBC、Flyway 和 Vue 3 实现帖子及互动功能。前后端通过相对路径 /api 通信。

## 独立自动测试

安装 Java 21、Node.js 24 后，在仓库根目录分别执行以下命令。

```powershell
Set-Location src/backend
./mvnw.cmd -Dtest=ForumUnitTest,ForumHttpTest test
```

后端测试启动实际 HTTP 服务，默认使用每次重置的内存 H2 测试库。M1、M4、M6 的测试表仅在测试中建立。若要使用 MySQL 验证原始迁移 SQL 和并发，须先创建专用的空测试库 community_m2m3_test，设置 FORUM_TEST_MYSQL_URL（仅允许 127.0.0.1）、FORUM_TEST_MYSQL_USER 与 FORUM_TEST_MYSQL_PASSWORD，再运行同一套测试。每个测试会清理专用测试库中的测试表。

```powershell
Set-Location src/frontend
npm ci
npm test
npm run build
```

## 联调

框架迁移依次建立 board、M1/M4/M6 共享前置表以及 post、post_like、comment 和 favorite；设计与正式接线边界见 deploy/INTEGRATION.md。跨模块接口通过 ForumPorts 接入。M4 真实治理服务（GovernanceService、RestrictionService）已替换临时治理适配器，负责 user_restriction 生效判定、到期惰性清理和匿名别名投影；限制检查在发帖/评论写事务前执行，事务内复核只做只读判定，到期清理不随业务失败回滚。M1 会话账号与 M6 评论通知仍使用临时 JDBC 适配器，正式联调时接入模块应用服务并校验 M1 的会话存储、M4 管理权限和 M6 通知事务。

配置 SPRING_DATASOURCE_URL、SPRING_DATASOURCE_USERNAME、SPRING_DATASOURCE_PASSWORD 和 APP_ALLOWED_ORIGINS 后，通过 ./mvnw.cmd spring-boot:run 启动后端。前端使用 npm run dev，Vite 将 /api 代理到本地 8080。登录与退出页面由 M1 提供，发帖页面以 /me/profile 的有效用户 ID 作为会话草稿存储的边界。

M4 可通过内部 BoardAdminService、PostService.hide、PostService.getRealAuthor、InteractionService.hideComment 连接治理事务，通过两个模块的 getModerationTarget / batchGetModerationTargets 进行核查。M4 负责管理权限和审计，核查投影中的作者 ID 仅供自举报校验。M6 通过 PostService.batchGetPublicSummaries 复核 POST 跳转目标。这些调用在应用进程内完成。
