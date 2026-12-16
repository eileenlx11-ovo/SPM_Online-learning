# 接口约定 v1

统一前缀 `/api/v1`，正文为 UTF-8 JSON。路径中的花括号替换为数字编号。下方「已接入」可以立即运行，其余为各模块待实现的共同约定。

## 已接入的本机只读接口

| 负责 | GET 路径 | data 返回字段 |
| --- | --- | --- |
| A | /courses/{courseId} | id、title、description、status |
| B | /me | id、displayName、role、status |
| C | /courses/{courseId}/announcements | 数组，每项有 id、title、content、publishedAt |
| D | /chapters/{chapterId}/materials | 数组，每项有 id、title、fileId、originalName、sizeBytes |
| E | /assignments/{assignmentId} | id、title、description、maxScore、dueAt |
| F | /quizzes/{quizId} | id、title、requirements、maxAttempts |
| G | /me/attempts/{attemptId} | id、quizId、status、attemptNo |
| H | /me/grades/{attemptId} | attemptId、quizId、totalScore、publishedAt |

测试数据共用课程 1001、对照课程 1002、章节 1101、作业 2001、测验 3001。用户 1 为管理员、2 为教师、101 和 102 为学生甲乙。默认模拟学生甲，访问 [本人已发布成绩](http://127.0.0.1:8080/api/v1/me/grades/5001) 返回 200。换成乙的 5002 返回 404，不暴露他人数据。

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
- 文件通过 multipart/form-data 的 file 字段提交，文件上限 30 MB。服务端校验内容、类型、归属和大小，返回 fileId、originalName、sizeBytes、contentType。下载时按业务对象授权，前端不接触真实存储路径。

## 待实现的跨模块接口

以下规定调用方需要依赖的路径、参数和结果。各模块内部管理页面按同一规则补充，修改共用字段时同步调用方。

| 负责人 | 请求 | 输入和结果 |
| --- | --- | --- |
| A | GET /courses/{courseId}/chapters | 按顺序返回 id、title、positionNo |
| A | POST /courses，PATCH /courses/{courseId} | title、description、status，返回课程资料。归档后禁止新增提交 |
| B | POST /auth/register | loginName、displayName、password、role，申请学生或教师账号，返回 id、status |
| B | POST /auth/login，POST /auth/logout | 登录提交 loginName、password，返回 /me 同结构并设置会话。退出使会话失效 |
| B | PATCH /users/{userId}/status | 管理员设置 status，返回 id、status |
| C | POST /courses/{courseId}/announcements | title、content，返回公告。PATCH 或 DELETE /announcements/{id} 维护原公告 |
| D | POST /files，GET /files/{fileId} | 上传附 purpose，取值 AVATAR、MATERIAL、ASSIGNMENT、SUBMISSION。下载返回文件流 |
| D | PUT /me/chapters/{chapterId}/progress | completed、studySeconds、lastMaterialId、lastPage。保存累计值，重复请求不叠加 |
| E | POST /courses/{courseId}/assignments | title、description、dueAt、maxScore、attachmentFileId，返回作业 id |
| E | PUT /assignments/{assignmentId}/submission | fileId，返回 id、submittedAt。截止后拒绝覆盖 |
| E | PUT /submissions/{submissionId}/grade | score、feedback，返回该提交的评分。H 按提交编号读取 |
| F | POST /courses/{courseId}/quizzes | title、requirements、maxAttempts、questions。题目按顺序传 questionId、points |
| F | POST /quizzes/{quizId}/publish | 校验题目，固定试卷快照，返回 id、status、publishedAt |
| F | GET /quizzes/{quizId}/questions | 返回 questionId、type、content、options、points。学生响应不得含 correctAnswer |
| G | POST /quizzes/{quizId}/attempts | 有草稿时返回原草稿，否则按次数限制创建，返回 id、quizId、attemptNo、status |
| G | PUT /me/attempts/{attemptId}/answers | answers 数组，按 questionId 覆盖当前草稿，返回答卷编号和状态 |
| G | POST /me/attempts/{attemptId}/submit | 服务端按快照判客观题，重试返回同一回执。返回 id、quizId、status、attemptNo |
| F | PUT /attempts/{attemptId}/questions/{questionId}/grade | 教师提交 score、feedback。调用 G 的保存逻辑，返回 attemptId、status |
| H | POST /quizzes/{quizId}/grades/publish | 有待批题返回 409。成功后返回 quizId、publishedAt |
| H | GET /me/grades，GET /quizzes/{quizId}/grades.csv | 学生仅见自己已发布的记录，教师按测验导出明细 |
| G | GET /me/wrong-questions | 返回已发布测验中的客观错题，重练不修改原答卷 |

### 交接示例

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
