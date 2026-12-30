# 工程启动说明

本地与 CI 按[技术选型](../docs/design/part3/技术选型与开发环境方案.md)配置。教学环境按[部署图及说明](../docs/design/part3/部署说明.md)配置。

组员本地运行后端并连接服务器共享 dev 数据库，请先看[共享 dev 环境说明](server/README.md)；服务器的发布步骤也见该文档。下文的本机 MySQL 方案用于隔离调试。

## 版本

| 工具 | 固定版本 |
| --- | --- |
| Java | Eclipse Temurin 21.0.13.1+2，见 `.java-version` |
| Spring Boot | 4.0.1，见 `src/backend/pom.xml` |
| Maven | 3.9.11，使用仓库 Wrapper |
| Node.js | 24.24.0，见 `.nvmrc` |
| 前端库 | 直接依赖锁定在 `package.json`，传递依赖锁定在 `package-lock.json` |
| MySQL / Mailpit | 8.4.8 / 1.35.1，见 `compose.yaml` |

## 前端开发

首次运行时，在仓库根目录执行 `Set-Location src/frontend` 和 `npm ci`。在该目录选择一条命令启动前端，浏览器打开 [127.0.0.1:5173](http://127.0.0.1:5173)。

| 启动命令 | Vite 将 `/api` 转发到 | 适用场景 |
| --- | --- | --- |
| `npm run dev` | `http://124.223.208.74:8090` | 使用共享后端，无需启动本地后端或 SSH 隧道 |
| `npm run local` | `http://127.0.0.1:8080` | 调试本机运行的后端。连接共享库时按[接入说明](server/README.md)打开隧道 |

切换时按 Ctrl+C 停止 Vite，再运行另一条命令。终端会显示实际代理地址。访问[板块接口](http://127.0.0.1:5173/api/boards)可检查代理。两个模式共用浏览器站点，切换后如遇登录状态异常，请重新登录。

代理地址集中在 [vite.config.ts](../src/frontend/vite.config.ts)。环境变量 `FORUM_API_PROXY` 优先于两种模式，供自动化测试或自定义后端使用。前端请求始终使用相对路径 `/api`。切换前端命令只改变后端地址，实际使用的数据库由后端决定。

## 本机独立数据库调试

以下命令从仓库根目录开始。先执行 `Copy-Item deploy/.env.example deploy/.env`，在本地文件填入两个不同的开发密码。隔离调试需要已有表结构的本机库，新空库请先手动按版本顺序导入 `src/backend/src/main/resources/db/migration` 的 SQL，再导入 `db/fixtures` 下的示例板块。该文件被 Git 忽略。

```powershell
docker compose --env-file deploy/.env -f deploy/compose.yaml up -d --wait mysql mailpit
$env:SPRING_PROFILES_ACTIVE = 'local'
$env:SPRING_DATASOURCE_URL = 'jdbc:mysql://127.0.0.1:3306/community_dev?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true'
$env:SPRING_DATASOURCE_PASSWORD = Read-Host '输入 deploy/.env 中的 MYSQL_PASSWORD' -MaskInput
Set-Location src/backend
./mvnw.cmd spring-boot:run
```

`application-local.properties` 的默认数据源指向 SSH 隧道端口 `127.0.0.1:13306/community_dev`（连接服务器共享 dev 库）；使用上面这套本机 MySQL 时，必须像示例那样用 `SPRING_DATASOURCE_URL` 覆盖回 `3306`。

在另一个终端从仓库根目录运行：

```powershell
Set-Location src/frontend
npm ci
npm run local
```

打开 [127.0.0.1:5173](http://127.0.0.1:5173)。页面经 Vite 将 `/api/boards` 原路径转发到回环地址 8080，显示启用的“问答”和“闲聊”板块。直接访问 `http://127.0.0.1:8080/api/boards` 可检查后端和数据库。开发邮件使用 SMTP `127.0.0.1:1025`，捕获的邮件可在 [localhost:8025](http://localhost:8025) 查看。

其他系统将 `mvnw.cmd` 换为 `./mvnw`，按本机 shell 设置同名环境变量。没有 Docker 时可使用同版 MySQL 和 Mailpit，准备独立的 `community_dev`、本地应用账号及权限，必要时覆盖 `SPRING_DATASOURCE_URL`、`SPRING_DATASOURCE_USERNAME` 和 `SPRING_MAIL_HOST`。默认 DB 为 `community_dev`，使用 InnoDB、utf8mb4、UTC 数据时间，业务日时区 `Asia/Shanghai`。数据库、SMTP 和收件界面只映射本机回环地址。

## 测试与迁移

- 前端执行 `npm ci`、`npm run typecheck`、`npm test`、`npm run build`。后端 Maven Wrapper 执行 `verify`。后端测试连接本机隔离库 `community_test`，设置 `COMMUNITY_TEST_DB_PASSWORD` 并按需覆盖 `COMMUNITY_TEST_DB_PORT` 和 `COMMUNITY_TEST_DB_USER`。CI 在 push 和 PR 触发，使用独立 MySQL 与 Mailpit 检查迁移、HTTP 和邮件捕获。
- Flyway 从空库按顺序建立 board、共享前置表与 M2/M3 帖子及互动表。本地启动默认关闭 Flyway。服务器部署及独立的 Maven 测试库加载三条板块数据，普通迁移位置不含测试板块。不同环境使用不同数据库；同一个库不要在包含与不包含测试迁移的配置之间切换。
- M2/M3 已整合，保持原 board 迁移并追加共享前置表及 M2/M3 迁移；正式 M1/M4/M6 负责人须评审共享迁移。共享迁移中已执行的版本通过追加新脚本修正；合并前核对版本号及外键依赖，先接入 M1 的用户表。

## 教学环境设计（当前未部署）

`nginx.conf` 是教学环境的 HTTPS 443 入口模板。由部署负责人填写教学域名、证书和 Vue 构建目录，通过 `nginx -t` 后启用。Nginx 保留 `/api` 前缀，将请求转发到同一主机的 `127.0.0.1:8080`。Vue 的路由回退应用于前端页面。

运行 JAR 时设置 `SPRING_PROFILES_ACTIVE=demo`。配置私网 MySQL 3306、业务账号、实际 HTTPS Origin。演示配置默认关闭应用启动迁移；发布前用单独的迁移账号开启 Flyway 和相同的业务库连接执行迁移，再由业务账号启动服务。演示 SMTP 凭据和供应商地址由环境注入，按图使用 587 和 STARTTLS。独立 SFTP 备份与隔离恢复接入待教学基础设施提供，届时按部署说明验证。

本次框架整合 M2/M3，公开板块、帖子列表与详情已接入；真实账号/治理/通知业务待正式模块联调。见 [集成边界](INTEGRATION.md)。首轮登录、发帖、访客跨窗口浏览由 #227、#228、#229 完成后共同验收。AI 使用记录：Codex 按已合并设计搭建工程脚手架、配置与自动化检查，合并放行由小组人工评审。
