# M2/M3 编码任务与 DevOps 验收

基线为 main `7b75bc5`。对应 #226、#229、#232、#236，按第 16 周检查点和全组迭代计划执行。本轮补充正式 Flyway 表结构下的真实 HTTP 写入验证，使用独立 MySQL community_test，测试账号和会话仅由测试代码插入，测试结束删除本次数据。

## 已有实现与测试入口

| Issue | 实现与可复验入口 | 正式联调依赖 |
| --- | --- | --- |
| #229 | Board/PostController、Feed/Editor/Detail；ForumHttpTest 覆盖 T01–T04 的筛选、权限、重试与并发。FoundationTest 新增正式迁移表上的首次 201、重试 200、异文 409、访客详情与撤销会话 401。 | M1 注册登录退出与 M4 实际限制入口 |
| #232 | PostService、InteractionService 和本人帖子/详情页面；T05–T08 的编辑删除、点赞、评论撤回、开关及通知回滚。新迁移测试复验评论写入、通知、关评及编辑保留互动。 | M4 管理授权审计、M6 真实通知服务与跳转 |
| #236 | Favorite API 与 Favorites 页面；T09–T10 的重复收藏、账号隔离、匿名摘要和失效占位。新迁移测试复验真实唯一键、删除后 post=null、取消收藏。 | M4 正式匿名服务 |

现有 CI 的 backend 执行 Maven verify，自动发现新增 FoundationTest。前端继续运行类型检查、8 项单测和 7 项浏览器流程。通过构建的前端静态文件和 JAR 分别作为 frontend-dist、backend-jar 保存，可从同一次运行下载用于复现。以 PR 的实际 Actions 运行及提交 SHA 为验收版本。

本次本地执行环境为 Windows、Temurin 21.0.13.1+2、Node 24.24.0、MySQL 8.4.8，2026-12-25 的 Maven verify 共 34 项通过（27 项 HTTP/事务、5 项单元、2 项正式迁移集成）。前端类型检查、8 项单测、生产构建及 7 项 Playwright/Edge 测试通过。三次弱网首屏为 1857、1862、1861 毫秒。MySQL 运行于本机专用测试实例，CI 容器结果由远程运行补录。

## 组员配合的具体步骤

1. 任一其他组员按 deploy/README.md 从干净 clone 安装固定版本，准备本地 MySQL 与 Mailpit，启动前后端。检查板块列表和 /api/posts，重启后端再检查。将操作系统、git rev-parse HEAD、版本、命令和实际响应附到 #226。本机由 Codex 执行的测试无法代替另一成员的独立复现。
2. Sylfae-Wisc 在 #227 提供真实注册、登录、退出和 GET /me/profile。使用 community_session Cookie，对照共享迁移补齐字段，加入独立 SecurityFilterChain。M2 测试夹具不能作为正式登录交付。
3. CPUrising 在 #228/#231/#237 接入 ForumPorts 的 Governance/Notifications 服务，按 #225 核对方法、事件参数及同数据源事务，验证限制 403、匿名白名单、通知失败整体回滚和跳转授权。迁移使用新版本，避免重复建共享表。
4. 3984450675q-code 按迭代计划的“首轮验收脚本”执行 #230，真实登录发帖、丢响应重试、双窗口搜索和退出失效、重启后读取。记录通过、失败或阻塞及提交 SHA。第二轮由 #235 负责人复验互动与通知，第三轮共同复验 #236 的匿名收藏。
5. 由实际评审人批准本 PR。验收通过后，负责人按全组计划为对应 main 提交创建 v0.1.0 Tag 和 Release，附 CI 链接、产物和已知问题。后续两轮同样记录版本和回顾。

## 部署条件

已提供 Nginx HTTPS 443、回环后端 8080、私网 MySQL 3306、SMTP 587 STARTTLS 的配置模板。#241 负责人需提供教学主机、域名、证书、部署账号及 GitHub 环境凭据，方可完成真实自动部署。独立 SFTP 备份与隔离恢复按部署说明执行。当前可下载的构建产物供成员复现，实际服务器部署结果待记录。

AI 使用记录：Codex 补充迁移集成测试、CI 产物归档和验收步骤。核心实现与评审记录沿用原 PR #246，真实登录、人工验收、评审签字和首轮版本放行由实际参与人完成。
