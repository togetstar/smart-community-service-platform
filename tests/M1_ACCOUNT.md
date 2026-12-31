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
