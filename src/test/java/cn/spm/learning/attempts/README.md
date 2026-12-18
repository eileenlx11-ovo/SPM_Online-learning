# G · 答卷与错题复测记录

2026-12-17 在个人分支 `feat/g-attempts` 上组合 G 版本 `edd2aed`、主分支 `a0b25f0` 和本次会话及归档适配进行自测。环境为 Windows、JDK 21.0.9、Maven 3.9.9、H2 MySQL 模式。H 负责独立复测，测试站结论待填写。

## 如何演练

1. 在 IntelliJ IDEA 中选择 JDK 21，运行测试目录的 [AttemptBrowserPreview.main](AttemptBrowserPreview.java)。首次从模拟身份版切换时，若启动提示 `sampleStudent` 和 `sessionCurrentUser` 冲突，在 IDEA 执行「构建 → 重新构建项目」清理旧编译缓存。
2. 打开控制台 `G browser preview ready` 后的地址。首选端口为 18082，占用时自动分配空闲端口，也可在 IDEA 的程序参数中填 `--server.port=18083` 指定空闲端口。演练进程使用独立会话和 H2 内存库，以下步骤都在同一主机和端口进行。
3. 新启动的演练环境需先准备样例账号。点「返回首页」和「初始化本地管理员」，保存显示的一次性密码。在同一端口打开 `/accounts/index.html`，在「登录 / 退出」区域用页面返回的管理员账号和密码登录。
4. 管理员分别输入学生甲编号 `101` 和学生乙编号 `102`，点「重置密码」，各自保存返回的临时密码。退出管理员，用 `demo-a` 或 `demo-b` 和对应密码登录，回到 `/attempts/study.html`。若页面仍提示登录，点「我已登录，继续」。
5. 在课程 1001 中用「G 模块作答演练」测试首次交卷，用样卷「工作分解结构」核对答卷和错题。重启演练进程会重建样例和登录信息。运行常规应用时，业务路径同为 `/attempts/study.html`，可使用 F 发布的测验和原有样例。

| WBS | 复测步骤 | 预期与本地实测 |
| --- | --- | --- |
| 1.2.3.1 | 从 `/attempts/study.html?courseId=1002` 进入，切换至 1001，刷新并从答卷返回列表 | 先选中 1002 并显示空列表。切换后地址与所选课程一致，刷新后仍为 1001。提交后状态与次数更新。 |
| 1.2.3.2 | 打开「查看测验要求」 | 单选 30、判断 20、简答 50，合计 100 分，限交一次。学生响应无标准答案。 |
| 1.2.3.3 | 在演练卷选 A、错误，填写简答，保存草稿后刷新。换学生乙打开甲的答卷链接 | 三项均恢复。乙读写甲的答卷返回 404，页面提示答卷不可用并显示乙的测验列表。非法选项或重复题号返回 400。 |
| 1.2.3.4 | 确认交卷，按原答卷编号重试，再申请新卷 | 服务端客观分 30，简答分为空，状态为待批。发布前学生响应隐藏分数。重试返回同一编号，超次和改已交答案均返回 409。 |
| 1.2.4.1 | 在独立测试库验证成绩发布前后，再用甲乙两个账号打开「我的错题」 | 发布前为空。发布后甲只见判断题 4002，乙为空。简答题不归集。 |
| 1.2.4.2 | 在「我的错题」先空答，再选错误、正确并分别检查 | 空答有提示，后两次分别反馈答错、答对。练习次数递增，甲的原答案仍为 FALSE，原总分仍为 70，原交卷次数仍为 1。 |

## 测试与交接

- 在仓库根目录执行 `.\mvnw.cmd -B -ntp verify` 或 IDEA 的 Maven verify，再执行 `python tests/test_wbs.py`。本机使用 Maven 3.9.9 离线执行 verify，共 55 项通过，其中 G 模块 18 项，WBS 检查通过。测试报告见 `target/surefire-reports`。
- [流程测试](AttemptWorkflowTest.java) 使用真实登录会话验证学生隔离、退出、停用、令牌校验、课程归档、判分和简答分覆盖。[环境测试](AttemptProductionIsolationTest.java) 用独立 H2 验证 mysql 配置下访客访问返回 401，首页跳转至课程目录。
- [并发测试](AttemptConcurrencyTest.java) 验证同一账号重试和 50 个学生分别登录后同时交卷。MockMvc 本次交卷 50/50 返回 200，平均 34.68 ms，核对 50 份答卷与 150 条答案。Maven 输出可搜索 `quiz=7002`。A、G 在测试站另测首页、登录、课件列表和交卷的端到端并发。
- B 提供 `GET /api/v1/auth/session`。页面读取账号和令牌，写请求携带 `X-CSRF-Token`，服务端用 `CurrentUser` 校验身份与令牌。A 的 `SubmissionGuard` 在创建、暂存及交卷事务中检查课程归档。归档后新建、暂存和交卷返回 409，已交卷重试仍返回原回执。
- F 可调用 `AttemptService.submittedForReview(quizId)` 读取已交卷，按 `SUBMITTED` 筛选待批记录。教师接口校验会话和令牌后调用 `gradeShortAnswer(attemptId, questionId, score, feedback)`，同一事务保存评分、评语并按答卷编号记录 `UPDATE / GRADE`。客观题按发布的 `quiz_questions` 快照判分。
- H 按 `attempt_id` 汇总 `answers.score`。各题均已评分才进入 `GRADED`。H 写入 `grade_publications` 后，学生下次打开错题本时自动归集。教师发卷、批改和成绩发布全流程待 F、H 联合复测。
