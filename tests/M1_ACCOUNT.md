# M1 账号开通与会话联调（#227）

本次覆盖 FR-01～04 和 GET /api/me/profile。资料编辑与私信留给 #234。

## 开发环境

按 [启动说明](../deploy/README.md) 使用独立 MySQL 和 Mailpit。已有数据库需要追加
`V20261231000001__m1_account_verification.sql`，保留已有的账号和会话表。
本地默认关闭自动迁移。仅在本机隔离开发库使用 `SPRING_FLYWAY_ENABLED=true` 时，
先核实数据源和历史迁移，local 配置会同时载入示例板块。前端使用 `npm run local`。

## 手动验收

1. 在 http://127.0.0.1:5173/ 点击登录，选择开通社区账号。确认规则可读，确认框默认未选中。
2. 使用虚构的 QQ 邮箱发送验证码。在 http://127.0.0.1:8025/ 查看本地捕获邮件，输入六位数字并确认规则。
3. 开通成功后保存仅显示一次的初始密码，再用邮箱和密码登录。刷新后打开个人菜单，查看昵称和社区 ID。
4. 发帖后，在无登录 Cookie 的另一窗口访问该帖。公开帖子应能阅读，访客不能发帖。
5. 在个人菜单退出并刷新，确认恢复访客状态。测试记录中不要保存验证码、密码或 Cookie。

## 回归检查

按项目 CI 准备独立的 community_test 和 community_m2m3_test，禁止把测试 URL 指向开发库。
后端运行 `./mvnw.cmd -B verify`。AccountHttpTest 使用真实 HTTP 和 MySQL，以模拟邮件适配器控制失败和回执顺序。
覆盖并发开通、事务回滚、错误次数、重发限制、旧码保留、会话隔离、到期、发帖与访客读取。
前端运行 `npm run typecheck`、`npm test`、`npm run build`。浏览器收信步骤使用真实 Mailpit 单独验证。

## 2026-12-31 本机验收记录

[Issue #227](https://github.com/togetstar/smart-community-service-platform/issues/227) 的业务代码版本为
`0b693bc`，基线为 `8a162c4`。本轮补测使用的 AccountHttpTest.java 的 Git blob 为
`137caefaeec662449a020507cf212117c42992fd`。未修改业务代码或数据库迁移。

| 验收项 | 结果与依据 |
| --- | --- |
| 规则、邮箱验证和开通 | 上轮 Chrome 已核对开通、登录、刷新和退出。本轮通过 Vite 本地代理请求发码，Mailpit 捕获邮件，使用原码开通虚构账号返回 201。演示时可按上方步骤使用新的虚构邮箱，凭据单独交付。 |
| 到期与重复使用 | `expiredCodeIsRevokedWithoutOpeningAccount` 将有效挑战的到期时间设为数据库当前 UTC 时间。原码提交返回 400 和 `VERIFICATION_CODE_INVALID`，挑战变为 REVOKED，未创建账号。并发开通分别返回 201、409，重放返回 409，消费时间已记录。 |
| 发信故障 | `failedResendPreservesOriginal` 模拟邮件适配器异常，收到 503 和 `VERIFICATION_DELIVERY_UNAVAILABLE`，旧码仍可开通。 |
| 发帖与退出 | `concurrentOpeningAndIndependentSessions` 验证登录发帖 201、访客读取 200、退出后旧会话发帖和读取本人资料均为 401，另一会话仍可用。本轮另以演示账号实测同一 Cookie 在退出前后读取资料分别为 200 和 401，退出返回 204。 |

Java 21、MySQL 8.4.8 下 Maven verify 通过 80 项，其中账号 6 项，失败、错误和跳过均为 0。
Windows 沙箱内 Mockito 动态加载受阻，重跑时通过 JVM 的 `-javaagent` 预加载当前依赖 mockito-core 5.20.0。
Node 24.24.0 下前端类型检查、24 项测试和生产构建全部通过。

本轮未连接共享库，未执行 #230 团队双窗口验收。正式部署前仍需确认下列参数及发信配置。

## 待评审配置

| Spring 配置 | 当前默认值 |
| --- | --- |
| account.code-ttl | 5m |
| account.resend-delay | 60s，前端倒计时也为 60 秒 |
| account.hourly-limit | 每邮箱 10 次 |
| account.max-attempts | 5 |
| account.session-ttl | 7d |
| account.secure-cookie | 默认 true，本机 HTTP local 为 false |
| account.mail-from | community@example.invalid，仅用于本地捕获 |
| account.code-key | 未配置时进程启动随机生成，重启后此前验证码不能再用 |

部署前用环境配置提供稳定的高熵验证码摘要密钥、可用的发件人和 SMTP 参数，保持 HTTPS 和 Secure Cookie。
按邮箱串行化仅适用于单个应用实例。开通响应丢失后重试不会再次返回初始密码，本轮没有密码找回功能。
