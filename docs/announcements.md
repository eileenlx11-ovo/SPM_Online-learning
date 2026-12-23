# 首页、公告与帮助模块说明

本模块代码位于 `cn.spm.learning.announcements`，页面位于 `src/main/resources/static/announcements`。课程名称、简介、教学团队读取 A 的 `courses`、`course_members`、`users`；公告读写使用 `announcements`；发布、更新、删除和下线写入 A 的 `audit_logs`；写操作使用 B 的服务端会话与 `X-CSRF-Token`。没有新增数据库迁移。

## 统一响应

成功和失败都使用 `ApiResponse<T>`：

```json
{"code":"OK","message":"","data":{}}
```

常见错误：`400 INVALID_ARGUMENT`、`401 UNAUTHENTICATED`、`403 FORBIDDEN`、`404 NOT_FOUND`、`409 CONFLICT`。公告正文和标题在服务端去除首尾空白，空值被拒；标题上限 160 字符，正文上限 10000 字符。

## 页面与公共导航

| 页面 | 地址 | 访问身份 |
| --- | --- | --- |
| 课程首页 | `/announcements/index.html?courseId=1001` | 访客、学生、教师、管理员 |
| 帮助中心 | `/announcements/help.html?courseId=1001` | 公开 |
| 教师公告管理 | `/announcements/manage.html?courseId=1001` | 本课程教师、管理员 |
| 管理员异常公告处理 | `/announcements/admin.html?courseId=1001` | 管理员 |

公共导航统一提供「课程首页」「帮助中心」「账号与个人中心」，教师和管理员按身份显示「公告管理」，管理员额外显示「异常公告」。页面切换课程会保留 `courseId`，帮助页和「关于我们」返回时仍回到原课程。

操作指南和交卷异常提示共用答卷入口 `/attempts/study.html?courseId={courseId}`。发卷或答卷页面未包含在当前构建时，帮助接口对应的 `entryPath` 为 `null`，页面仅展示操作说明。

`mysql` 配置的根路径 `/` 由 A 的 `PlatformHome` 跳转到 `/announcements/index.html`；`local` 根路径仍保留本地联调页。

## 公开接口

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/api/v1/courses/{courseId}` | A 的课程资料和教学团队，首页直接读取 |
| GET | `/api/v1/courses/{courseId}/announcements` | 只返回该活跃课程 `PUBLISHED` 公告，按 `publishedAt DESC, id DESC` |
| GET | `/api/v1/announcements/{id}` | 公开详情；草稿不存在，已下线、已删除、归档课程或不存在均返回 404 |
| GET | `/api/v1/help` | 返回 `guides`、`faq`、`about` 三组帮助内容 |
| GET | `/api/v1/help/{guides\|faq\|about}` | 分栏读取帮助内容 |

公告对象：

```json
{
  "id": 1201,
  "courseId": 1001,
  "authorId": 2,
  "authorName": "示例教师",
  "title": "工作分解结构学习安排",
  "content": "请阅读课件并完成作业和测验。",
  "status": "PUBLISHED",
  "publishedAt": "2026-01-05T08:00:00Z"
}
```

## 教师与管理员接口

| 方法 | 路径 | 权限与结果 |
| --- | --- | --- |
| GET | `/api/v1/teaching/courses/{courseId}/announcements` | 本课程教师或管理员；返回已发布和已下线公告 |
| POST | `/api/v1/courses/{courseId}/announcements` | 本课程教师或管理员；请求 `{title,content}`，成功 201 |
| PATCH | `/api/v1/announcements/{id}` | 本课程教师或管理员；可传 `title`、`content` 的任意非空子集 |
| DELETE | `/api/v1/announcements/{id}` | 本课程教师或管理员；硬删除已发布公告，旧详情返回 404 |
| GET | `/api/v1/admin/announcements?courseId=&status=` | 管理员；可按课程和 `PUBLISHED/OFFLINE` 筛选 |
| POST | `/api/v1/admin/announcements/{id}/offline` | 管理员；状态改为 `OFFLINE`，返回更新后的公告 |

所有写请求必须携带登录会话的 `X-CSRF-Token`。未登录返回 401；学生、非本课程教师或角色不匹配返回 403；课程归档或公告状态冲突返回 409。教师只能维护自己所属课程，管理员可修正任意异常公告。下线公告不能再次修改或删除，以便保留处理记录。

发布写入 `PUBLISH`，更新和管理员修正写入 `UPDATE`，删除写入 `DELETE`，管理员下线写入 `OFFLINE`，对象均为 `ANNOUNCEMENT`。管理员页面从 `GET /api/v1/admin/audit-logs?targetType=ANNOUNCEMENT` 读取记录。

## 实时同步

首页通过同源 `EventSource` 连接：

```text
GET /api/v1/courses/{courseId}/announcements/events
Accept: text/event-stream
```

连接后先收到 `event: ready`。每次发布、更新、删除或下线在数据库事务提交后广播：

```text
event: announcement
id: 12
data: {"type":"UPDATED","announcementId":1201,"courseId":1001,"eventId":12}
```

`type` 为 `CREATED`、`UPDATED`、`DELETED`、`OFFLINE`。客户端收到事件后重新读取本课程公开公告列表，不刷新页面：新公告自动出现，正在查看的公告更新正文，删除或下线时自动关闭弹窗。事务回滚不会广播；浏览器断开连接只会移除订阅，不影响已经提交的写请求。

实时广播是单实例内存 SSE。当前部署说明为单个 Spring Boot 进程；如果以后横向扩展多实例，应改用 Redis Pub/Sub 或数据库事件表转发。
