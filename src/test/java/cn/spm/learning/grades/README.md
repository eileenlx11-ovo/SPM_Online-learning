# H 成绩与学情 · 本机演示与复测

基线为 main 的 a0b25f0，分支 feat/h-grades。IDEA 打开 pom.xml，项目和 Maven 选择 JDK 21。运行 LearningApplication，默认使用 local 和 H2。重启后恢复样例。

1. 在本地联调页 http://127.0.0.1:8080/ 初始化管理员并登录。通过账号管理分别重置 demo-teacher、demo-a、demo-b 的密码，退出管理员。
2. 分别用教师、学生甲和乙登录，切换账号后重新打开 http://127.0.0.1:8080/grades/index.html。多账户同时演示请用隔离的浏览器会话。
3. 样卷 3001 已发布，发布按钮应禁用。首次发布可用新测验验证，或运行 GradeTest.blockPendingThenPublishOnce。完整检查在项目根目录执行 `.\mvnw.cmd verify`。

## G 复测清单

以下为本地自测预期，搭档复测待进行。联调时使用统一测试站和真实会话。为每项保留版本、步骤、实际结果、脱敏截图或日志及复测人结论。

|WBS|操作与预期|自动测试|
|---|---|---|
|1.2.4.3|甲查 5001 得 70，改为 5002 返回 404。乙只查到 100|personalFeedbackAndPermissions|
|1.2.4.4|发第二次测验，按名称与本地发布日期筛选。两次独立记录按发布时间倒序，退出课程后不可读取|twoQuizzesAndCourseIsolation 验证历史数据|
|1.2.4.5|点甲的评分详情，依次核对 30、0、40 和教师评语。无标准答案字段|personalFeedbackAndPermissions|
|1.3.5.2|核对作业 86、95 和测验 70、100。缺交、待批、已批 0 分分别显示|missingAndZeroAreDifferent|
|1.3.5.3|新测验留一题待批，学生退课后仍禁止发布和导出。批完后发布，重试只保留一条发布记录。无令牌返回 403|blockPendingThenPublishOnce、removedStudentCannotLeaveAFrozenUnmarkedAttempt|
|1.3.5.4|导出 CSV，用 UTF-8 打开，按答卷号对照页面逐题分及总分，两条数据|reportAndCsvAgree|
|1.3.5.5|提交 2 人，均分 85，第一章 1 人完成。乙标记后刷新应变为 2 人|reportAndCsvAgree、missingAndZeroAreDifferent|

## 联调交接

- B 提供 CurrentUser 和 GET /api/v1/auth/session。发布时用 X-CSRF-Token 提交会话令牌，后端执行 requireCsrf。GET /api/v1/grades/context 获取当前角色和可见测验。C 可将导航指向 /grades/index.html。
- 教师选测验后 GET /api/v1/quizzes/{quizId}/grades。按任课教师的课程成员关系授权。pending 只统计当前名单内的待批答卷。gradingComplete 为真表示当前名单有提交，且整份测验的所有已交答卷都已批完。D 的章节完成标记按课程成员统计，E 的作业按提交编号读取，作业分不并入测验分。
- F、G 按答卷及题号保存分数。发布前锁定测验、答卷和答案，核对每份非草稿答卷的批改状态和所有快照题。请 F、G 在发布后冻结交卷和评分，现有表仅记录测验发布时间，不保存发布时的分数副本。多次提交时每份答卷独立列示和计入均分，提交人数去重。
- POST /api/v1/quizzes/{quizId}/grades/publish 写 grade_publications。G 据此归集错题，复练后核对原分。导出路径为 GET /api/v1/quizzes/{quizId}/grades.csv。首次发布时通过 A 的 AuditLog 服务记录 PUBLISH / GRADE，重复请求沿用原发布时间。
- 学生 GET /api/v1/me/grades 或 /api/v1/me/grades/{attemptId}，仅返回本人的完整已发布成绩。页面按浏览器本地日期筛选，接口时间为 UTC。


## 本机自测记录

基于 a0b25f0，JDK 21，H2 MySQL 模式。Maven Wrapper verify 共 44 项通过，含 GradeTest 7 项，失败、错误及跳过均为 0。另通过 WBS 检查、前端模块语法检查。

打包启动后分别走账号登录与 HTTP 接口。教师查询提交 2 人、均分 85。CSV 实测 5001 为 30、0、40，合计 70，5002 为 30、20、50，合计 100。学生甲、乙分别仅见 5001 和 5002，学生导出均返回 403。自动测试覆盖首次发布和重复发布、待批拦截、跨课程访问、移出课程后统计与 CSV 一致性等。统计按当前课程学生名单计算。统一站点、真实新交卷流程和 G 复测待进行。
