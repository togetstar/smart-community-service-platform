# 第二轮联调记录 · 跑腿履约、取消、通知与宠物签到

**[任务 #263](https://github.com/togetstar/smart-community-service-platform/issues/263) 本次验收通过。** A 发布两单，B 接单。一单确认完成，一单协商取消。6 条任务通知均送达指定接收人。A 重复签到后仍为 5 点，切换到 B 为 0，再切回 A 仍为 5。

[逐步执行记录](events.txt) · [M7 详细设计](https://github.com/togetstar/smart-community-service-platform/blob/5d16d23f60741289c5f368d35713cff53f479ae5/docs/design/part3/M7详细设计规约.md) · [迭代与测试计划](https://github.com/togetstar/smart-community-service-platform/blob/5d16d23f60741289c5f368d35713cff53f479ae5/docs/design/part3/迭代与测试计划.md)

## 版本与环境

- 2027 年 1 月 2 日，北京时间。测试基线为 [main · 5d16d23](https://github.com/togetstar/smart-community-service-platform/commit/5d16d23f60741289c5f368d35713cff53f479ae5)，[同版本 CI](https://github.com/togetstar/smart-community-service-platform/actions/runs/53180986806) 的 frontend 和 backend 均成功。
- 从该提交单独导出 `src`，执行 `mvn -o -B verify`（80 项通过），前端执行 `npm ci --offline`、`npm run typecheck`、`npm test`（24 项通过）和 `npm run build`。下列端到端操作由本地命令行另行执行，不计入上述单测数量。
- Windows、JDK 21.0.2、Maven 3.9.11、MySQL 8.4.8、Playwright 1.66.1 与无头 Edge 159。Node.js 为 24.14.0，与项目声明的 24.24.0 有差异，安装时有版本提示。
- Vite 代理对接真实后端。使用迁移脚本初始化独立 MySQL 测试库，在本机 SMTP 捕获验证码，不外发邮件。测试账号从开通页面注册，并通过登录接口建立会话。仅回环 HTTP 环境关闭 Cookie 的 Secure 属性，保留 HttpOnly 和 SameSite=Lax。测试结束关闭服务并回收临时库。

## A 发布、B 接单

A、B 分别在独立窗口登录。A 从跑腿大厅发布两条公开内容为“取预约书”的测试任务，报酬 5 元，截止时间为北京时间 2099 年 5 月 1 日 14:30，另填测试交接内容。每次由 B 打开新任务详情。正常流程通过页面按钮操作，重复提交及角色越权用同一浏览器会话直接请求接口验证。

| 步骤 | 实测结果 |
| --- | --- |
| 发布与交接权限 | 发布 201，A 不能接自己的单，返回 400。接单前 B 读交接接口为 404，公开列表和页面无交接内容。接单 200，B 可点开查看。 |
| 重复接单 | B 对同一任务再次接单，返回 200，响应和首次相同，版本仍为 2。两单都只有一条接单通知。 |
| 任务 1 交付 | A 代为提交完成返回 403。B 提交 200 进入待确认，B 越权确认返回 403。A 刷新后确认 200，双方均见已完成，重复确认 409。 |
| 任务 2 取消 | B 提出取消申请 201，自行同意返回 403。等待答复时页面隐藏提交完成入口，直接提交返回 409。A 同意 200，重复同意仍为 200，改为拒绝及取消后再交付均为 409。双方均见已取消。 |

独立连接查库恰有两条任务，发布者均为 A、接单人均为 B。任务 1 为 `COMPLETED`，任务 2 为 `CANCELLED`，任务 2 只有一条 B 提出且状态为 `APPROVED` 的申请。

## 逐条核对 M6 通知

| 通知目标 | A 收到 | B 收到 |
| --- | --- | --- |
| 任务 1 | 已接单、已提交完成 | 发布者已确认完成 |
| 任务 2 | 已接单、收到取消申请 | 取消申请已有处理结果 |

- 用收件人的 `GET /api/me/notifications` 读取摘要，逐条请求对应的 `/target`。同时核对通知内容与目标任务编号，避免把两条同文接单通知配错。6 条目标均为对应的 `ERRAND`，摘要中没有交接内容。
- 对每条通知，换成另一名学生读取目标和标记已读，均返回 404。B 从通知页点击“查看详情”，打开的是任务 2，显示已取消。
- 数据库中 `TASK_PROGRESS` 共 6 条，事件编号互不重复，两单的收件顺序均为 A、A、B。重复接单与重复同意取消没有多发通知。

## 在同一个窗口切换账号

| 操作 | 实际界面、接口与落库结果 |
| --- | --- |
| 访客访问 | 查询宠物、尝试签到均为 401。 |
| A 首次打开宠物页 | 查询 404，页面自动初始化返回 201。再次 PUT 返回 200，宠物编号相同，成长值为 0。 |
| A 签到并再次请求 | 首次 201，增加 5 点。重复请求 200，duplicate 为 true，增量为 0。刷新后成长值为 5，“今日已签到”按钮禁用。 |
| A 退出，原窗口登录 B | 退出后查询为 401。B 初始化另一只宠物，成长值 0，“每日签到”可用。原有独立窗口中的 B 看到同一只宠物。 |
| B 退出，再登录 A | 退出后查询为 401。A 读到原来的宠物编号，成长值仍为 5，不能再次签到。 |

以下查询仅用于本批独立测试库，输出用 A、B 代替账号标识。

```sql
SELECT p.user_id, p.growth_value, COUNT(r.id) AS entries,
       COALESCE(SUM(r.growth_delta), 0) AS total_growth
FROM pet p LEFT JOIN check_in_record r ON p.id = r.pet_id
GROUP BY p.id, p.user_id, p.growth_value
ORDER BY p.user_id;
```

| 学生 | 成长值 | 签到记录数 | 累计增量 |
| --- | ---: | ---: | ---: |
| A | 5 | 1 | 5 |
| B | 0 | 0 | 0 |

唯一签到记录的业务日期为 2027-01-02。以上覆盖同日重复签到和切号隔离，未模拟真实跨日。准备脚本时按 M7-04 修正了本人重复接单的预期，并将通知匹配从只看文案改为同时核对任务编号。没有修改产品代码。本轮未发现阻断项，统一数据和前端联调变更后仍需回归。
