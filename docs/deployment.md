# 课程站部署与恢复

## 从空库启动

使用 JDK 21、MySQL 8.0.37 和独立的 utf8mb4 数据库。构建前运行 `./mvnw verify`（Windows 用 `.\mvnw.cmd verify`）。保留发行版本的提交号、`target/learning-0.1.0-SNAPSHOT.jar` 和对应的配置。不要将备份、密码或上传目录放进静态网站目录或提交到仓库。

1. 由数据库管理者准备空库，例如 `CREATE DATABASE spm CHARACTER SET utf8mb4;`。专用账号仅使用该库，需要能执行 Flyway 建表、索引、外键和字段变更，以及日常读写。
2. 建立可持久化的上传目录，给应用进程设置下表环境变量。数据库和应用建议同机，仅由本机访问。不同环境分别设置数据库名和文件目录。
3. 运行 `java -jar learning-0.1.0-SNAPSHOT.jar`。确认启动日志中迁移成功，访问根路径应进入课程首页 `/announcements/index.html`。空库只有预置管理员，不会载入课堂样例，首页显示「暂无课程」。首次登录成功后从启动配置移除初始化密码，重启不会改动现有账号。管理员可从 `/platform/` 进入课程目录创建课程。
4. 用新的浏览器会话提交教师和学生注册申请。管理员在账号页审核通过后，新建课程并勾选教师、填写分工、选择学生、录入章节。查看公开详情与管理员操作日志。确认退出后再查日志返回 401，学生请求返回 403。已有本地演示数据请保留在开发环境。

| 环境变量 | 配置方法 |
| --- | --- |
| SPRING_PROFILES_ACTIVE | 设为 `mysql`。省略时使用重启即清空的本机 H2 样例环境 |
| SPM_DB_HOST、SPM_DB_PORT、SPM_DB_NAME | 默认 `127.0.0.1`、`3306`、`spm` |
| SPM_DB_USER、SPM_DB_PASSWORD | 由运行环境安全注入数据库账号和密码 |
| SPM_ADMIN_LOGIN、SPM_ADMIN_PASSWORD | 登录名默认 `admin`。空库首次启动必须设置独立密码，至少 8 位 |
| SPM_STORAGE_ROOT | 指向持久化上传目录，建议使用绝对路径。头像、作业附件和学生提交分别存入 `accounts/avatars`、`assignments` 和 `submissions`。如旧版作业文件在其他目录，上线前按原相对路径复制到这里并核对下载。 |
| SERVER_PORT、SPM_HTTPS | 应用默认只监听 `127.0.0.1:8080`。默认 Cookie 要求 HTTPS。仅在本机回环 HTTP 测试时设 `SPM_HTTPS=false` |

## 接入已有 HTTPS 站点

使用 [Nginx 配置示例](../deploy/nginx.conf.example)。替换站点域名、已有证书和私钥路径，核对转发端口与应用一致，保持 `SPM_HTTPS=true`。检查配置后再加载。只开放代理入口，禁止直接开放数据库、Java 端口或 local 环境。

由另一台设备检查 HTTP 跳转到 HTTPS、证书域名、登录后刷新会话、退出、归档及权限。核对 `/dev.js` 和 `POST /api/v1/auth/init-admin` 在 mysql 下均返回 404。没有实际站点及异机结果时，不勾选整站部署验收。

## 备份与恢复

[备份工具](../deploy/snapshot.py) 需要 Python 3.11+ 和 MySQL 8 的 mysql、mysqldump。若工具不在 PATH，用 `MYSQL_BIN` 指向其 bin 目录。沿用上述数据库配置，显式指定 `SPM_DB_NAME` 和 `SPM_STORAGE_ROOT`。工具不会读取应用的默认配置文件。

1. 确认备份窗口内无写入或迁移，防止文件与库表时间不一致。进入仓库根目录执行 `python deploy/snapshot.py backup /backup/spm-01`，目标必须是新目录。留存 database.sql、files、sha256.json 和此次部署的版本信息。备份含账号摘要和学生数据，按私有数据保管。
2. 恢复时使用可信的完整备份。另建全新的空库，将环境变量切到新库和一个尚不存在的上传目录。核对目标后执行 `python deploy/snapshot.py restore /backup/spm-01`。校验不符、目标库有表或文件目录已存在时会拒绝。若导入中断，保留现场，改用另一空库和新目录重试。
3. 使用相同版本的应用和新端口连接恢复库。核对账号与课程数量、教师分工、已归档课程、日志、文件内容和历史答卷。用学生甲乙分别查询本人已发布的成绩，交换编号应返回 404。课堂样例的答卷 5001、5002 预期分别为 70、100 分，仅用于导入了该样例的独立演练库。
4. 核对成功后才安排切换。原数据库和文件目录保持不变，切换前确认没有遗漏备份后产生的数据。回退时成套恢复原版本、数据库连接和文件目录，不能让旧应用直接使用升级后的结构。
