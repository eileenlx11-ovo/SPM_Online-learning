# C 岗验收记录（首页、公告与帮助）

- 分支：`featC`
- 版本：`0.1.0-SNAPSHOT`（JDK 21、Spring Boot 3.5.16）
- 自测日期：2026-12-17
- 自动化基线：`AnnouncementFlowTest`、`AnnouncementRealtimeTest`、`AnnouncementEventHubTest`、`AnnouncementMysqlProfileTest`
- 复测结论：**C 自测通过；待 B 岗换账号复测**
- 测试数据：仅使用 README 的 `1001/1002` 课程、`demo-admin`、`demo-teacher`、`demo-a`、`demo-b` 及临时测试公告；不含真实凭据或个人信息。

## 逐项记录

| WBS 编号 | 功能 | 复现步骤 | 预期 | 实际（自测） | 证据 |
| --- | --- | --- | --- | --- | --- |
| 1.1.1.1 | 课程介绍 | 管理员 PATCH `/api/v1/courses/1001` 修改简介；访客 GET 课程并刷新首页 | 首页立即读取 A 的新简介，不使用写死数据 | 返回 `访客刷新后应立即看到的新课程简介。`；浏览器切换 1002 显示真实课程简介 | `AnnouncementFlowTest.wbs_1_1_1_1_to_3_courseInfoTeamAndPublicAnnouncementsUsePlatformAndDatabase`；`home-desktop.png` |
| 1.1.1.2 | 教学团队 | 访客分别读取 1001、1002 课程并在首页切换 | 团队成员、分工与课程资料一致 | 1001 为「示例教师 / 主讲教师」，1002 为「示例教师 / 实践指导」；浏览器切换同步变化 | 同上；`returned-course.png` |
| 1.1.1.3 | 课程公告 | 访客读取 1001、1002 公告；教师只在 1001 发布后再次读取 | 首页只列本课程已发布未下线公告，点标题可看全文 | 1002 始终为空；1001 列表不含 1002；详情标题和正文对应 | 同上；`wbs_1_3_1_1_to_3_teacherPublishesUpdatesDeletesWithRealPermissionAndAudit` |
| 1.1.3.1 | 公告列表 | 教师连续发布两条公告，访客读取列表 | 按发布时间倒序，无重复、无漏项 | 返回顺序为 `[第二条, 第一条, 1201]`，共 3 条，ID 无重复 | `AnnouncementFlowTest.wbs_1_1_3_1_and_2_twoAnnouncementsAreNewestFirstWithoutDuplicatesAndDetailsMatch` |
| 1.1.3.2 | 公告详情弹窗 | 首页滚动到公告区 553px，依次打开不同公告并关闭 | 弹窗标题、正文与所选公告一致；关闭后列表位置保留 | 1201 标题与正文一致；关闭后滚动位置 553px → 553px | 浏览器实测（Edge）；`home-desktop.png` |
| 1.1.4.1 | 操作指南 | 打开帮助中心，核对「教师发卷」「学生交卷」入口和步骤 | 已开放的页面能从对应课程进入，未接入的页面不提供失效链接 | 答卷入口为 `/attempts/study.html`，保留课程编号。教师发卷待 F 接入后联调 | `AnnouncementFlowTest.wbs_1_1_4_1_to_3_helpCatalogCoversGuidesFaqAboutAndStaticPages` |
| 1.1.4.2 | 常见问题 | 查看帮助中心 FAQ | 可找到登录失败、课件打不开、交卷异常的处理方法 | 三项说明均存在，交卷异常与学生交卷使用相同入口 | 同上；浏览器实测 FAQ 3 项 |
| 1.1.4.3 | 关于我们 | 从课程 1002 首页进入帮助 #about，再点「返回课程首页」 | 可查看项目介绍和团队说明，并返回原课程 1002 | 显示「项目介绍」「团队说明」；返回 URL 保留 `courseId=1002`，页面标题为「项目管理实践」 | 同上；浏览器实测；`returned-course.png` |
| 1.3.1.1 | 发布公告 | 未登录、缺 CSRF、学生、非成员教师、空标题、空正文、合法教师请求分别提交 | 未授权被拒；合法内容 201 且访客/学生可读；非法内容不落库 | 分别返回 401/403/403/403/400/400；合法请求 201，访客和学生均可读，并写 `PUBLISH` 日志 | `AnnouncementFlowTest.wbs_1_3_1_1_to_3_teacherPublishesUpdatesDeletesWithRealPermissionAndAudit` |
| 1.3.1.2 | 更新公告 | 教师 PATCH 正文后读取首页、详情和列表 | 首页与详情为新正文，列表中该公告仍只有一条 | 正文更新；同 ID 匹配数量为 1；空标题 400 且原正文不变；写 `UPDATE` 日志 | 同上；浏览器弹窗正文实时更新 |
| 1.3.1.3 | 删除公告 | 教师 DELETE 测试公告后访问列表与旧详情 | 列表不显示，旧链接 404，操作日志保留 | DELETE 200；公开列表不含该 ID；详情 404；写 `DELETE` 日志 | 同上；浏览器实测弹窗关闭且 API 404 |
| 1.3.1.4 | 公告实时同步 | 访客首页保持打开；教师另开页面发布、修改、删除；管理员下线 | 首页无需刷新即同步；更新正文；删除/下线后关闭弹窗 | 浏览器发布/修改/删除后同一首页 URL 和导航计数不变，新公告出现、弹窗内容更新、删除后弹窗关闭；事务提交后收到 SSE 事件 | `AnnouncementRealtimeTest.wbs_1_3_1_4_committedWritesBroadcastToOpenCourseHome`；`AnnouncementEventHubTest` |
| 1.4.3.1 | 编辑异常公告 | 教师发异常公告；管理员 PATCH 修正；访客、学生读取；管理员查日志 | 访客和学生看到修正内容，日志记录管理员修正 | 管理员修正 200；访客/学生读取新正文；`UPDATE` 日志 actorId=1、success=true；学生查日志 403 | `AnnouncementFlowTest.wbs_1_4_3_1_and_2_adminCorrectsOfflinesAndMaintainsRecords`；`admin-desktop.png` |
| 1.4.3.2 | 下线异常公告 | 管理员 POST offline；访客/学生读列表和旧详情；教师尝试再改/删；管理员查列表与日志 | 公开列表和旧链接不可读；管理员仍能查公告与处理记录 | 公开列表移除，详情 404；管理员列表仍保留且状态 `OFFLINE`；再次修改/删除 409；`OFFLINE` 日志 actorId=1 | 同上；浏览器实测；`admin-desktop.png` |

## 权限、异常与兼容补充

| 检查 | 结果 |
| --- | --- |
| 未登录写公告 | 401 `UNAUTHENTICATED` |
| 已登录但缺 CSRF | 403 `FORBIDDEN` |
| 学生写公告 | 403 `FORBIDDEN` |
| 非本课程教师写公告 | 403 `FORBIDDEN` |
| 非管理员读取管理员公告列表/操作日志 | 403 `FORBIDDEN` |
| 不存在、已下线、已删除、归档课程的公开详情 | 404 `NOT_FOUND` |
| 已下线再修改/删除、已归档课程写入 | 409 `CONFLICT` |
| 浏览器断开 SSE 后继续发布 | 只移除失效订阅，已提交写请求不受影响（回归测试 `brokenBrowserConnectionDoesNotBreakPublishing`） |
| 回滚不广播 | `AnnouncementEventHubTest.announcementEventIsSentOnlyWhenTheTransactionCommits` |
| `mysql` 配置根路径 | `/` 跳转 `/announcements/index.html`；不加载本地样例（`AnnouncementMysqlProfileTest`） |
| 桌面/窄屏 | Edge 1440px 与 390px 实测首页、帮助、公告管理无横向溢出；390px 页面宽度均为 390px |
| JavaScript 语法 | 全部公告页面模块通过 `node --check` |

## 复测步骤（B 岗）

1. 使用 `main` 最新代码检出 `featC`，用 JDK 21 执行 `./mvnw verify` 并启动本地联调。
2. 访客打开 `/announcements/index.html?courseId=1001`，切换 1002 核对课程简介、教学团队和公告隔离；打开公告弹窗并关闭，确认滚动位置未跳回顶部。
3. 从课程 1002 打开帮助中心，核对 FAQ 三项及「关于我们」。页面未接入时应显示暂未开放。接入 G 后分别点击「学生交卷」和「交卷异常」中的答卷链接，确认已加入该课的学生进入课程 1002。返回帮助页后可回到原课程。
4. 管理员初始化本地管理员，重置教师与学生甲密码；教师登录 `/announcements/manage.html`。
5. 保持访客首页打开，在教师页发布公告，确认无需刷新即可出现；点开该公告后分别修改、删除，确认正文更新/弹窗关闭，旧 API 链接 404。
6. 教师再发布一条测试公告；管理员进入 `/announcements/admin.html` 修正并下线，核对访客/学生不可读、管理员列表可见 `OFFLINE`、右侧维护记录及课程管理日志可追溯。
7. 复测完成后在 PR 勾选 14 项并记录复测账号、时间、浏览器版本；由组长合并，不直接推送 `main`。

## 已知边界

- SSE 广播是单实例内存实现，适用于当前单进程测试站；多实例部署需要共享消息总线。
- 发卷、交卷和课件渲染分别由 F、G、D 页面负责。整站验收需在相关页面接入后，由搭档实际完成发卷和交卷。
