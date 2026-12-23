# 开发约定

## 每个人如何开工

一个仓库、一个 Java 应用、一个数据库结构。用 [根目录的构建配置](../pom.xml) 和仓库里的 Maven Wrapper。统一 Java 21、Spring Boot 3.5.16、Spring MVC、Spring JDBC 的 JdbcClient、Flyway 和 MySQL 8.0.37。页面用 UTF-8、HTML、CSS、原生 JavaScript 模块，同源请求接口。Java 包名与页面文件夹同名。

| 人 | 负责的表 | 现在能独立做的事 | 最后和谁联调 |
| --- | --- | --- | --- |
| A · platform | courses、course_members、chapters、audit_logs | 用两个示例课程做课程维护、归档和日志查询。负责公共配置与部署 | B 提供身份，C 接课程资料，各模块写日志 |
| B · accounts | users | 用四个模拟用户做注册审核、密码和会话。实现 CurrentUser | A 核对课程成员，全组核对权限 |
| C · announcements | announcements | 用课程 1001 的公告做首页、通知、帮助和公共导航 | A 课程，B 权限 |
| D · materials | stored_files、materials、learning_progress | 从章节 1101 读取课件，先做进度，再接真实文件 | 与 E 共用存储，向 H 提供进度 |
| E · assignments | assignments、submissions | 用作业 2001 和两份同名文件记录做列表、评分和反馈 | D 提供文件读写，H 读取作业分 |
| F · quizzes | questions、quizzes、quiz_questions | 用测验 3001 做题库、组卷与发布。用答卷 5001 做简答批改 | 通过 G 的服务更新简答得分与批改状态 |
| G · attempts | attempts、answers、wrong_questions | 读取已发布试卷快照，做暂存、交卷、客观判分、错题练习 | F 提供题目与简答分，H 发布后归集错题 |
| H · grades | grade_publications | 从两份答卷汇总 70、100，核对平均分 85、导出和历史成绩 | D 进度，E 作业，F 和 G 答卷 |

**可以独立完成页面和模块测试，最终验收要等真实接口接通。** 例如 H 可以立即写统计查询。G 合并交卷功能后，再用新答卷验证 H 的结果。样例中已有已批试卷和过期作业，测试首次提交时请另建一份未截止的作业和新试卷，避免修改大家共用的基准值。

## 项目结构与修改边界

- 后端放在 `src/main/java/cn/spm/learning/<模块>`，页面放在 `src/main/resources/static/<模块>`，测试放在 `src/test/java/cn/spm/learning/<模块>`。入口见 [README](../README.md)。联调页位于 `src/main/resources/workbench`，组员写业务页面时无需改它。
- Controller 接收参数并返回明确的响应对象，Service 负责业务规则、权限与事务，Repository 用参数化 SQL。现有示例是单条只读查询，新增业务时按这三个职责拆分。跨模块写入调用负责人的服务，避免两人同时维护同一条保存逻辑。
- 开发阶段示例 Controller 标有 `@Profile("local")`。在原路径上接入真实服务并补齐权限测试后，再移除该限制，避免同一路径注册两次。B 的 [CurrentUser](../src/main/java/cn/spm/learning/accounts/CurrentUser.java) 是当前身份入口，从服务端会话读取登录用户，未登录返回 401。管理员操作使用 `requireAdmin()`，写操作还需 `requireCsrf(token)`。
- 负责自己模块的代码和测试。共用接口变更先同步 [接口约定](api.md) 和调用方测试。合并请求写明对应 WBS 编号、验证步骤、实测结果和仍在等待的依赖。示例数据能显示只代表可开始接入。

## 数据库与环境

[建表脚本](../src/main/resources/db/migration/V1__schema.sql) 是字段、外键、枚举和唯一约束的依据。[本地样例](../src/main/resources/db/local/R__sample.sql) 只随 local 加载。表名、字段用小写下划线，接口字段用小驼峰。主键为 BIGINT，金额和分数用 BigDecimal，时间存 UTC。修改结构时新增 `V<年月日时分秒>__<模块>_<内容>.sql`，合并前检查版本号唯一。已由其他人运行的脚本不改原文。

| 环境 | 数据和用途 |
| --- | --- |
| local，默认 | 仅本机 127.0.0.1，H2 的 MySQL 模式，启动时自动建表并插入样例。重启恢复，文件只有元数据，账号没有密码 |
| mysql，联调 | 独立数据库，Flyway 自动建表，根路径进入课程首页，课程目录保留在 `/platform/`。仅装载真实会话，不装载本地联调页及样例。 |

由 A 在 MySQL 创建独立的 UTF-8 数据库，例如 `CREATE DATABASE spm CHARACTER SET utf8mb4;`。在本机运行配置里填写以下环境变量，不把真实凭据放进代码、截图或群聊。

| 变量 | 值 |
| --- | --- |
| SPRING_PROFILES_ACTIVE | mysql |
| SPM_DB_HOST、SPM_DB_PORT、SPM_DB_NAME | 默认 127.0.0.1、3306、spm |
| SPM_DB_USER、SPM_DB_PASSWORD | 必填，使用专用数据库账号 |
| SPM_ADMIN_PASSWORD | 空库第一次运行时必填。已有管理员时不会重设密码 |
| SPM_STORAGE_ROOT、SPM_HTTPS | 上传文件的持久目录和安全 Cookie 设置，详见[部署说明](deployment.md) |

只选一个环境。联调库禁止清库重建，迁移出错先核对 Flyway 历史。测试时只接自己的数据库。切换到 MySQL 后核对 `flyway_schema_history`，所有版本应成功，首次启动仅有预置管理员。

## 共同维护的数据规则

1. 同一用户使用相同的 userId。角色为 STUDENT、TEACHER、ADMIN，访客无登录会话。审核通过且状态为 ACTIVE 才可登录。管理员预置。教师与学生通过 course_members 关联课程。展示、写入和下载都要核对所属课程与对象权限。
2. D 保存文件元数据及独立存储键，B、D、E 只保存 fileId。文件原名用于展示，重名文件不得互相覆盖。删除课件前处理关联的续读位置。文件下载前按课件或作业归属鉴权。
3. F 在组卷时复制题干、类型、选项、答案和分值，发布后冻结快照。G 按快照判客观题，标准答案留在服务端。未批分为 null，答错为 0。F 提交简答评分时，G 在同一事务里保存评语、得分并更新状态。分数只覆盖原值。
4. 每次作答唯一键为测验、学生、次数。草稿 DRAFT 提交为 SUBMITTED，全部题目有分后为 GRADED。重复交卷返回同一答卷。H 确认该卷无待批答卷后写入 grade_publications，按答卷聚合得分。学生只能看本人已发布的成绩，练习不改原分。作业单独列示。
5. 全组用 [第一周 WBS 验收清单](../README.md#逐项验收) 核对结果。每人补充正常、错误输入和越权测试。拉取最新 main 后跑完整构建，合并后使用同一测试站重新验收。
