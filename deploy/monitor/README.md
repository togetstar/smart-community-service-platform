# 校园社区可用性巡检

工作流进入 main 后，在 Actions → API availability → Run workflow 选择 main 即可试跑。定时任务每小时第 7、22、37、52 分钟触发，GitHub 排队可能延迟。默认目标取自共享开发环境说明。切换演示服务器时，在 Settings → Secrets and variables → Actions → Variables 设置 COMMUNITY_API_BASE 为包含 /api 的公网地址，优先使用 HTTPS。GitHub 托管运行器需要能访问该地址，仓库需启用 Issues 并允许工作流写入 Issue。

访客读取板块和帖子第一页（允许空列表）、社区规则以及个人资料。前三项要求 JSON 200，个人资料要求 401 和 AUTH_REQUIRED。每项限时 8 秒，禁止跳转。摘要只保留路径、状态和耗时。

任一异常时等 30 秒再检查全部接口。同一路径两次失败则任务标红并创建告警，持续异常查看各次 Summary。一次完整的全绿巡检会评论并关闭机器人创建的告警。短暂异常仅警告。排查时先核对部署提交、反向代理及数据库。若仅规则和资料 404，核对账号模块是否已部署。修复后手动运行一次，保留失败、告警和恢复链接供 #266 引用。

仓库根目录使用 Node 24 验证，第二条命令只打印结果，不创建 Issue。

~~~sh
node --test deploy/monitor/check.test.cjs
node -e "require('./deploy/monitor/check.cjs').monitor('http://127.0.0.1:8080/api').then(console.log)"
~~~
