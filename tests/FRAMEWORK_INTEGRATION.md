# 框架 + M2/M3 合并后本地验证

2026-12-24 Windows，基于 main d8ae3b7；框架独立提交 f931989。Java 21.0.13.1+2、Maven 3.9.11、Spring Boot 4.0.1、Node 24.24.0、Vite 7.3.8、MySQL 8.4.8、Mailpit 1.35.1。

| 验证 | 结果 |
| --- | --- |
| 基础框架前端 `npm ci`、类型检查、`npm test`、生产构建 | 2/2 测试通过，构建成功 |
| 基础框架后端 `mvn -B verify`（独立空 MySQL） | 1/1 测试通过，Flyway 重复迁移为零，JAR 打包成功 |
| 合并后 `mvn -B clean -Dtest=ForumUnitTest,ForumHttpTest test`（H2） | 32/32（5 单元 + 27 HTTP/事务集成） |
| 合并后 `mvn -B verify`（真实独立 MySQL，两套库） | 33/33（M2/M3 32 + 框架接口/迁移 1），JAR 打包成功 |
| 合并后 `npm run typecheck`、`npm test`、`npm run build` | 类型检查通过，8/8 单元，生产构建成功 |
| 合并后 `npm run test:e2e`（独立无头 Edge，真实 Spring Boot + H2 夹具） | 7/7，包括丢响应后同键重试、未送达重试、板块迟到响应、互动、匿名投影、评论失败回滚与草稿 |
| 新空 MySQL 库启动已打包 JAR，再次启动 | 首次执行三项版本迁移及一条 local fixture 迁移；第二次零迁移，两次均返回两条启用板块和空帖子列表 |
| Mailpit 本地 SMTP | 使用虚构地址投递到本机捕获服务并通过本地 API 查到主题 |
| 未接入 API / 访客写入 | FoundationTest 断言未知 API 404、未登录发帖 401 |

弱网 E2E 三次首屏约 1.861s、1.853s、1.837s（既有测试设定，非线上负载基准）。

## 仍待验收

- 实际运行采用本地独立 MySQL 与 Mailpit 二进制，不是 Docker Compose；本机未安装 Docker，Nginx HTTPS 与教学服务器、私网访问控制、SMTP 587 真投递及 SFTP 备份/隔离恢复未执行。CI 已提供自动化步骤但尚未推送、没有远程 CI 结果。
- 当前 Flyway 版本在 MySQL 8.4 上实测可用，但日志提示其声明验证上限为 MySQL 8.1；小组正式评审时应复核依赖兼容性。
- 正式 M1 登录/会话、M4 管理授权/审计、M6 完整通知服务未接入。浏览器测试的登录身份来自测试夹具，不能替代组内首轮端到端验收。前置表和适配器须与模块所有者确认。
- M2/M3 历史测试报告保留为原始开发记录。本文件仅列本次实际回归，不将旧报告视作新结果。
