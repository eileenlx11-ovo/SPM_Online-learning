# 接口约定 v1

统一前缀 `/api/v1`，正文为 UTF-8 JSON。路径中的花括号替换为数字编号。除公开课程、公告、帮助、注册和登录等入口外，按登录身份校验课程成员与资源归属。

## 本机可读取的接口

| 负责 | GET 路径 | data 返回字段 |
| --- | --- | --- |
| A | /courses/{courseId} | id、title、description、status、team |
| B | /me | id、displayName、role、status |
| C | /courses/{courseId}/announcements | 数组，每项有 id、title、content、publishedAt |
| D | /chapters/{chapterId}/materials | 数组，每项有 id、title、fileId、originalName、sizeBytes |
| E | /assignments/{assignmentId} | id、title、description、maxScore、dueAt |
| F | /quizzes/{quizId} | id、title、requirements、maxAttempts |
| G | /me/attempts/{attemptId} | id、quizId、status、attemptNo |
| H | /me/grades/{attemptId} | attemptId、quizId、totalScore、publishedAt |

测试数据共用课程 1001、对照课程 1002、章节 1101、作业 2001、测验 3001。用户 1 为管理员、2 为教师、101 和 102 为学生甲乙。先登录学生甲（见 [本机试用](../README.md#拉下来后先跑起来)），访问 [本人已发布成绩](http://127.0.0.1:8080/api/v1/me/grades/5001) 返回 200。换成乙的 5002 返回 404，不暴露他人数据。

```json
{"code":"OK","message":"","data":{"attemptId":5001,"quizId":3001,"totalScore":70.00,"publishedAt":"2026-01-13T10:00:00Z"}}
```

```json
{"code":"NOT_FOUND","message":"找不到对应的资源","data":null}
```

## 所有模块沿用的规则

- 查询 GET，创建或触发操作 POST，完整保存 PUT，局部修改 PATCH，删除 DELETE。成功用 200，创建可用 201。统一返回 [ApiResponse](../src/main/java/cn/spm/learning/common/ApiResponse.java)。文件流例外，失败仍返回 JSON。
- 非法输入用 400 INVALID_ARGUMENT，未登录用 401 UNAUTHENTICATED，无操作权限用 403 FORBIDDEN，资源不存在或不属于本人用 404 NOT_FOUND，状态冲突用 409 CONFLICT，服务异常用 500 INTERNAL_ERROR。message 给出用户能理解的原因，不包含 SQL、密码或异常栈。
- ID 是正整数，字段名用小驼峰，角色和状态与数据库枚举一致。时刻为 UTC 的 ISO 8601 字符串，如 `2026-01-13T08:00:00Z`。分数为数字，最多两位小数。列表为空返回 []。分页时使用 page、size，从 1 开始，默认 20 条，上限 100，返回 data.items、data.total、data.page、data.size。
- 正式登录由 B 管理同源会话，后端从 CurrentUser 取得身份，学生操作不得由请求体指定 studentId。写操作检查会话、课程权限和 CSRF 令牌。访客只读公开课程、公告和帮助。学生只能看自己的作业、答卷和成绩。
- 文件通过 multipart/form-data 的 file 字段提交，通用文件上限 30 MB。服务端校验内容、类型、归属和大小，返回 fileId、originalName、sizeBytes、contentType。下载时按业务对象授权，前端不接触真实存储路径。当前账号页单独通过 `POST /me/avatar` 上传 JPG、PNG、GIF 或 BMP 头像，上限 5 MB、1600 万像素。

## 课程、身份和日志

课程、账号、操作日志和个人已发布成绩支持 local 与 mysql。访客可读开课列表、课程详情和章节。学生名单仅管理员可读。

| 请求 | 数据与权限 |
| --- | --- |
| GET /courses | 按编号倒序列出开课中的课程，含 id、title、description、status |
| GET /courses/{courseId} | 另有 team 数组，每项含 userId、displayName、responsibility。已归档返回 404 |
| GET /courses/{courseId}/chapters | 按 positionNo 升序返回 id、title、positionNo |
| POST /courses | 管理员新建，title、description 必填。选填 team、studentIds、chapters。返回 201 及课程详情 |
| PATCH /courses/{courseId} | 管理员修改。未提供的字段保留，传入的成员列表整体替换。关联了教学记录的教师不可移除。归档只需传 `{"status":"ARCHIVED"}`，已归档课程不可再编辑 |
| POST /courses/{courseId}/chapters | 管理员按顺序追加章节，传 title，返回 201 及章节编号 |
| GET /admin/courses?status=ARCHIVED | 仅管理员。按状态返回列表，默认已归档 |
| GET /admin/courses/{courseId} | 仅管理员。返回 course 和 studentIds |
| GET /admin/audit-logs | 仅管理员。按写入顺序从新到旧分页。可选 action、targetType、targetId、actorId、success、page、size。记录含 id、actorId、actorName、action、targetType、targetId、success、createdAt |

管理员创建课程的示例请求体如下。成员编号取自 `GET /admin/users`，教师或学生须处于启用状态。章节编号由服务端生成。

```json
{"title":"项目过程管理","description":"学习范围与成本管理","team":[{"userId":2,"responsibility":"主讲"}],"studentIds":[101,102],"chapters":["范围管理","成本计划"]}
```

- B 的 `POST /auth/register` 接受 loginName、displayName、password、role（STUDENT 或 TEACHER），返回待审账号。`POST /auth/login` 接受 loginName、password，成功后设置同源会话，返回 account、csrfToken。刷新页面后 `GET /auth/session` 可恢复这两个字段，访客 data 为 null。登录后的写请求（含 `POST /auth/logout`）带 `X-CSRF-Token`。管理员通过 `POST /admin/users/{id}/review` 传 approved 审核，`PATCH /users/{id}/status` 传 ACTIVE 或 DISABLED，`POST /admin/users/{id}/reset-password` 可传 newPassword。改密后重新登录。
- 内容模块在自己的写入事务中注入 [AuditLog](../src/main/java/cn/spm/learning/platform/AuditLog.java)，例如 `audit.record(currentUser.requireId(), AuditLog.Action.OFFLINE, AuditLog.Target.ANNOUNCEMENT, id, true)`。发布、编辑、删除分别用 PUBLISH、UPDATE、DELETE。服务端从登录会话取操作人，不接受客户端自报日志。登录查无账号时编号为空。
- E、G 在验证身份和归属后，在同一个写入事务中调用 [SubmissionGuard](../src/main/java/cn/spm/learning/platform/SubmissionGuard.java)。交作业前用 `guard.assignment(assignmentId)`，创建答卷前用 `guard.quiz(quizId)`，暂存、交卷前用 `guard.attempt(attemptId)`。课程已归档时返回 409。已提交的回执和已发布成绩按原有权限读取。归档检查不代替截止时间、次数和归属检查。

## 首页、公告与帮助

教师通过 `POST /courses/{courseId}/announcements` 提交 `title`、`content` 发布公告，通过 `PATCH` 或 `DELETE /announcements/{id}` 维护原公告。管理员可修正或下线公告。公开详情、实时订阅、管理权限及帮助接口见 [首页、公告与帮助模块说明](announcements.md)。

## 跨模块接口

表内均省略统一前缀。

| 负责人 | 请求 | 输入和结果 |
| --- | --- | --- |
| D | POST /files，GET /files/{fileId} | 上传附 purpose，取值 AVATAR、MATERIAL（带 chapterId）、ASSIGNMENT 或 SUBMISSION（带 courseId）。下载返回文件流 |
| D | GET /me/courses，GET /courses/{courseId}/materials | 本人的在读或任教课程、按章列出的课件及本人进度。按名称检索也可用 `GET /chapters/{chapterId}/materials?q=关键词` |
| D | POST /chapters/{chapterId}/materials | 教师提交 file 和可选 title，返回课件编号和文件信息 |
| D | PUT 或 DELETE /materials/{id}?fileId={fileId} | 替换、改名或移除。文件版本已变返回 409 |
| D | GET 或 PUT /me/chapters/{chapterId}/progress | completed、studySeconds、lastMaterialId、lastPage、lastScroll、fileId、revision。lastPage 从 1 开始，表示 PDF 页、DOCX 手动分段或 PPTX 幻灯片编号。lastScroll 为页内纵向滚动比例，0 表示顶部，10000 表示底部。保存累计值，重复请求不叠加，修改时传读取到的版本号 |
| E | POST /courses/{courseId}/assignments | title、description、dueAt（MySQL TIMESTAMP 范围）、maxScore、attachmentFileId。只接受本人为本课程上传的作业附件，返回作业 id |
| E | PUT /assignments/{assignmentId}/submission | fileId，返回 id、submittedAt。截止后拒绝覆盖 |
| E | PUT /submissions/{submissionId}/grade | fileId（必填，取自教师打开的提交记录）、score、feedback。文件已替换时返回 409。日志类型为 ASSIGNMENT_GRADE，H 按提交编号读取 |
| F | POST /courses/{courseId}/quizzes | title、requirements、maxAttempts、questions。题目按顺序传 questionId、points |
| F | PUT /quizzes/{quizId} | 教师修改未发布的草稿，正文与新建相同，携带 `X-Draft-Revision`。过期返回 409 |
| F | POST /quizzes/{quizId}/publish | 携带预览时的 `X-Draft-Revision`，校验题目，固定试卷快照，返回 id、status、publishedAt |
| F | GET /quizzes/{quizId}/questions | 返回 questionId、type、content、options、points。学生响应不得含 correctAnswer |
| G | POST /quizzes/{quizId}/attempts | 有草稿时返回原草稿，否则按次数限制创建，返回 id、quizId、attemptNo、status |
| G | PUT /me/attempts/{attemptId}/answers | answers 数组，按 questionId 覆盖当前草稿，返回答卷编号和状态 |
| G | POST /me/attempts/{attemptId}/submit | 服务端按快照判客观题，重试返回同一回执。返回 id、quizId、status、attemptNo |
| F | PUT /attempts/{attemptId}/questions/{questionId}/grade | 教师提交 score、feedback。调用 G 的保存逻辑，返回 attemptId、status |
| H | POST /quizzes/{quizId}/grades/publish | 有待批题返回 409。成功后返回 quizId、publishedAt |
| H | GET /me/grades，GET /quizzes/{quizId}/grades.csv | 学生仅见自己已发布的记录，教师按测验导出明细 |
| H | GET /grades/context，GET /courses/{courseId}/learning | 本人可选课程和测验、教师查阅的本课程作业和章节统计 |
| H | GET /me/grades/{attemptId}/mistakes | 已发布且已批完的本人答卷中答错的客观题，含所选答案和正确答案 |
| G | GET /me/wrong-questions | 可传 courseId，仅返回本人已发布测验中的客观错题，重练不修改原答卷 |

### 课程讨论

`/courses/{courseId}/discussions` 仅供在读学生和任课教师使用。GET 用 `q` 搜标题或正文，`mine=true` 只看本人发起的讨论，`page` 从 1 开始。POST 提交 `title` 与 `content`。在同一路径追加 `/{topicId}` 读取主题和回复，默认显示最后一页，每页 20 条。追加 `/{topicId}/replies` 可用 POST 提交 `content`。本人或任课教师可以对主题或 `/{topicId}/replies/{replyId}` 发 DELETE 撤下，后者只影响一条回复。日志仅保存操作信息。

### 题型与判分

单选 `SINGLE`、多选 `MULTIPLE` 共用 2 至 26 个选项。多选用逗号分隔不重复的大写选项字母，如 `A,C`，正确答案至少两项。提交时顺序无关，集合完全相同才得分。判断 `TRUE_FALSE` 传 `TRUE` 或 `FALSE`。填空 `FILL` 每题一空，教师可按行列出最多 20 种答案，学生填写一行，单项最多 200 字。判分忽略首尾空白、英文字母大小写和 ASCII 全半角差异，保留内部空格和数学符号。空白客观题得 0 分。简答 `SHORT` 由教师批改，错题重练复用原卷的判分规则。

### 交接示例

开卷回执、答卷详情和保存回执均返回 `revision`（从 0 开始）。暂存和交卷请求须携带 `X-Draft-Revision`，值为打开答卷或上次成功暂存时收到的版本。每次暂存后使用新版本。缺少版本返回 400，版本过期返回 409，请保留本地作答并刷新核对。已交卷的重复提交仍返回原回执。

成绩发布后，答卷只可查看，不能开卷、暂存或交卷。H 发布时应在同一事务先锁定对应的测验行，再检查待批卷并写入发布记录，与 G 的写入顺序一致。

测验 3001 使用题号 4001、4002、4003。单选值用 A、B、C 等选项字母，判断值用字符串 TRUE 或 FALSE，简答用文本。保存草稿的请求体如下，分数由服务端计算。

```json
{
  "answers": [
    {"questionId": 4001, "answerText": "A"},
    {"questionId": 4002, "answerText": "FALSE"},
    {"questionId": 4003, "answerText": "每个工作包能明确负责人并估算工作量。"}
  ]
}
```

甲答对单选、答错判断，客观题得 30。教师为简答提交 `{"score":40,"feedback":"补充验收标准"}`。H 以 5001 为键查询到 70。重复批改后分数仍为 70，发布后 G 才把判断题收入错题本。
