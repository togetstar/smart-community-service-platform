# 共享开发环境

后端 API 地址为 `http://124.223.208.74:8090/api`。可直接访问[板块列表](http://124.223.208.74:8090/api/boards)检查服务状态。MySQL 只监听服务器的 `127.0.0.1:13306`，本地运行后端时需先建立 SSH 隧道。

## 前端联调

只运行前端时，在 `src/frontend` 目录首次执行 `npm ci`，再执行 `npm run dev`。打开 [127.0.0.1:5173](http://127.0.0.1:5173)，Vite 会将 `/api` 请求转发到服务器，无需 SSH 隧道。调试本地后端时改用 `npm run local`。

## 本地后端连接共享数据库

本机需安装 JDK 21 和 OpenSSH。启动前向部署负责人获取共享数据库密码。

### 1. 建立 SSH 隧道

在第一个终端执行以下命令，连接后保持窗口打开。示例使用服务器现有的 `ubuntu` 账号。它有服务器管理权限，已有其他 SSH 账号的成员请替换用户名。

```powershell
ssh -N -o ExitOnForwardFailure=yes -L 127.0.0.1:13306:127.0.0.1:13306 ubuntu@124.223.208.74
```

- 本地端口 `13306` 映射到服务器回环的 `13306`（MySQL 容器）。
- 连接信息：`127.0.0.1:13306`，库 `community_dev`，账号 `community_app`，密码为负责人给出的 `MYSQL_PASSWORD`。
- 安装了 MySQL 8 客户端可直接验证：

```powershell
mysql.exe --no-defaults -h 127.0.0.1 -P 13306 -u community_app -p community_dev
```

### 2. 启动本地后端

在 IDEA 的运行配置中设置 `SPRING_DATASOURCE_PASSWORD`，或在第二个终端用 PowerShell 7 从仓库根目录执行以下命令。

```powershell
$env:SPRING_PROFILES_ACTIVE = 'local'
$env:SPRING_DATASOURCE_PASSWORD = Read-Host '输入共享数据库密码' -MaskInput
Set-Location src/backend
./mvnw.cmd spring-boot:run
```

访问[本地板块接口](http://127.0.0.1:8080/api/boards)验证连接。需要联调前端时，另开终端启动前端（`Set-Location src/frontend; npm ci; npm run local`），打开 [127.0.0.1:5173](http://127.0.0.1:5173)。

> 本机隔离调试仍可用 `deploy/compose.yaml` 的 MySQL（`127.0.0.1:3306`）：按[本机调试说明](../README.md)将 `SPRING_DATASOURCE_URL` 覆盖回 `3306`。

## 数据使用约定

本地 `local` 默认关闭 Flyway。服务器 Compose 的 `app` 显式设置 `SPRING_FLYWAY_ENABLED=true`，部署启动时检查共享库并执行未应用的迁移。服务重启也会校验迁移历史。不要在本地设置这个变量来覆盖默认值。

全组共用 `community_app` 账号，所有人的写入都会互相影响。使用虚构账号，避免批量清空数据。自动化测试和 CI 继续使用独立的 `community_test` 库。变更表结构时，在 `src/backend/src/main/resources/db/migration` 下新增迁移脚本，合并后由部署负责人发布。

## 发布后端

在仓库根目录运行发布脚本。脚本打包时跳过测试，上传构建产物和容器配置后重建后端。日常发布沿用服务器上的 `.env`。

```powershell
.\deploy\server\deploy.ps1
```

默认连 `ubuntu@124.223.208.74:/home/ubuntu/smart-community`，可用 `-ServerHost`、`-ServerUser`、`-RemoteDir` 覆盖。脚本等待数据库和后端健康检查通过后返回。首次启动 MySQL 会自动创建 `community_dev` 库和 `community_app` 账号；后端启动时由 Flyway 建表并写入示例板块。

发布完成后检查公网接口。

```powershell
curl http://124.223.208.74:8090/api/boards
```

若接口无响应，可在本机查看容器状态和后端日志。

```powershell
ssh ubuntu@124.223.208.74 'cd ~/smart-community && docker compose ps && docker compose logs --tail 100 app'
```

部署负责人可以在服务器上运行 `grep "^MYSQL_PASSWORD=" ~/smart-community/.env` 查看共享库密码。只向组员提供这一项，勿整份转发配置文件。服务器 SSH 密码与数据库密码分别使用。

## 初始化新服务器

服务器需安装 Docker 和 Docker Compose。将下列命令中的主机地址替换为新服务器地址，确认目标目录中没有现有 `.env` 后，再上传模板并设置密码。

```powershell
ssh ubuntu@新服务器地址 'mkdir -p ~/smart-community'
scp .\deploy\server\.env.example ubuntu@新服务器地址:smart-community/.env
ssh ubuntu@新服务器地址 'chmod 600 ~/smart-community/.env && nano ~/smart-community/.env'
```

`.env` 中 `MYSQL_PASSWORD` 就是全组共享的数据库密码；`MYSQL_ROOT_PASSWORD` 仅服务器内部使用。

设置完成后，运行发布脚本并用 `-ServerHost` 指定新服务器地址。

## 部署文件

| 文件 | 作用 |
| --- | --- |
| [deploy.ps1](deploy.ps1) | 本机构建，上传 `app.jar`、`Dockerfile`、`compose.yaml`，在服务器重建 `app` 容器 |
| [compose.yaml](compose.yaml) | `mysql` + `app` 两个服务 |
| [.env.example](.env.example) | 服务器 `.env` 的模板（真实密码不进 Git） |
| [src/backend/Dockerfile](../../src/backend/Dockerfile) | 运行 JAR 的镜像，基础镜像 `eclipse-temurin:21-jre` |
