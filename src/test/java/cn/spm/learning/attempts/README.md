# G · 答卷与错题复测记录

版本为 `feat/g-attempts`，基于 `c66deec`。2026-12-17 在 Windows、Java 21.0.9、Maven 3.9.9、H2 MySQL 模式下自测。H 负责独立复测，测试站结论待填写。

## 如何演练

在 IDEA 用 Java 21 运行测试目录的 [AttemptBrowserPreview.main](AttemptBrowserPreview.java)，进入 [独立演练页](http://127.0.0.1:18082/attempts/study.html)。此进程使用单独的内存库，重启后恢复到学生甲尚未作答的状态。课程 1001 中的「G 模块作答演练」供首次交卷，原样卷「工作分解结构」供查阅答卷和错题。运行常规应用时进入 [业务页](http://127.0.0.1:8080/attempts/study.html)，使用 F 发布的测验和原有样例。

| WBS | 复测步骤 | 预期与本地实测 |
| --- | --- | --- |
| 1.2.3.1 | 在课程 1001 和 1002 之间切换，提交后返回列表 | 1001 仅列已发布测验，1002 显示空列表。提交后状态与次数更新。 |
| 1.2.3.2 | 打开「查看测验要求」 | 单选 30、判断 20、简答 50，合计 100 分，限交一次。学生响应无标准答案。 |
| 1.2.3.3 | 在演练卷选 A、错误，填写简答，保存草稿后刷新 | 三项均恢复。模拟另一学生读写原卷返回 404，非法选项或重复题号返回 400。 |
| 1.2.3.4 | 确认交卷，按原答卷编号重试，再申请新卷 | 服务端客观分 30，简答分为空，状态为待批。发布前学生响应隐藏分数。重试返回同一编号，超次和改已交答案均返回 409。 |
| 1.2.4.1 | 模拟取消、恢复样卷成绩发布，再分别以学生甲乙查错题 | 发布前为空。发布后甲只见 4002，乙为空。简答题不归集。 |
| 1.2.4.2 | 在「我的错题」先空答，再选错误、正确并分别检查 | 空答有提示，后两次分别反馈答错、答对。练习次数递增，甲的原答案仍为 FALSE，原总分仍为 70，原交卷次数仍为 1。 |

## 测试与交接

- 在仓库根目录执行 `.\mvnw.cmd -B -ntp verify` 或 IDEA 的 Maven verify。本机直接使用 Maven 3.9.9 的 verify，30 项通过，其中 G 模块 18 项。运行 `python tests/test_wbs.py` 核对 WBS。测试报告见构建目录 `target/surefire-reports`。
- [流程测试](AttemptWorkflowTest.java) 覆盖学生隔离、归档、校验令牌、判分和简答分覆盖。[环境测试](AttemptProductionIsolationTest.java) 用独立 H2 验证 mysql 配置缺少登录身份时拒绝访问。[并发测试](AttemptConcurrencyTest.java) 验证同一账号重试与 50 个模拟学生同时交卷。此次 MockMvc 实测 50/50 返回 200，平均 147.22 ms，逐人核对 50 份答卷与 150 条答案。每次执行在 Maven 输出中记录 `quiz=7002` 明细。
- B 用 `CurrentUser.requireId()` 提供身份。写请求携带会话和 `X-CSRF-Token`，页面从 `GET /api/v1/me/attempts/security` 读取令牌。C 的业务导航可指向 `/attempts/study.html`。
- F 可调用 `AttemptService.submittedForReview(quizId)` 读取已交卷，按 `SUBMITTED` 筛选待批记录。教师接口调用 `gradeShortAnswer(attemptId, questionId, score, feedback)`，保存评分和评语后返回答卷状态。客观题按发布的 `quiz_questions` 快照判分。
- H 按 `attempt_id` 汇总 `answers.score`。各题均已评分才进入 `GRADED`。H 写入 `grade_publications` 后，学生下次打开错题本时自动归集。真实会话、教师发卷及批改、成绩发布和测试站并发仍待联合复测。
