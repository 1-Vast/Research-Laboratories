# AI 使用说明与核心 Prompt

## 1. 第一阶段使用的 AI 工具

后续使用 Codex 的指令和变更记录见第 8 节及以后。

| 项 | 内容 |
| --- | --- |
| 工具 | DeepSeek Harness（编码 Agent，模型 `deepseek-flash`） |
| 使用阶段 | 第一阶段（可运行底座）：设计文档、后端认证与 RBAC、前端页面、测试 |
| 使用日期 | 2026-11-25 |
| 输入材料 | `doc/期末项目任务书.docx`、`doc/科研实验室智能协同管理平台.docx`（项目书 V1.1） |
| 产出范围 | `backend/` 全部 Java 代码与迁移脚本、`frontend/` 全部页面、`docs/` 设计文档 |
| 人工确认 | 每位成员必须逐文件复核并在答辩中解释自己负责的模块；本文末尾列出待人工确认项 |

## 2. 任务级提示词（原文）

```text
https://github.com/1-Vast/Intelligent-Collaborative-Management-Platform-for-Scientific-Research-Laboratories.git
@doc\科研实验室智能协同管理平台.docx 以及这个项目书，完成初步设计，并把第一阶段代码上传到该仓库；
@doc\期末项目任务书.docx 要求在这边
```

> 注：上面的提示词按原文保留（当时仓库名为长名），仓库后续重命名为 `1-Vast/Research-Laboratories`，GitHub 侧仍可通过重定向访问旧地址。

## 3. 模块级提示词（项目书 §39 定义，本次按此实施）

### P01 工程搭建与数据库

```text
按项目书第 13–18 节搭建 Vue 3、Spring Boot、PostgreSQL 仓库。读取现有依赖及 ER 图，生成 frontend、
backend、docs 所需目录和配置。实现 schema.sql、data.sql、主外键与唯一约束，支持本地一键初始化，
准备四角色虚构账号。输出初始化、清洁库复跑方法以及脚本验证结果。
```

实施结果：Flyway `V1__schema.sql`（10 表）+ `V2__seed_data.sql`（4 角色 / 49 权限 / 5 账号 / 2 实验室）；
本地 H2 文件库与 PostgreSQL 共用同一套脚本。

### P02 注册登录与退出

```text
实现 AUTH-01、AUTH-02。检查认证 DTO 和用户表，实现用户名唯一、密码至少 6 位且含字母数字、BCrypt、
默认 RESEARCHER、统一登录失败信息和过期 JWT。JWT 关联数据库会话 sid，退出持久化吊销当前会话。
新增含重复注册、登录成功/失败、过期和退出旧 JWT 返回 401 的断言，说明密码字段隔离和事务边界。
```

实施结果：`AuthService`、`AuthController`、`AccessTokenAuthenticator`、`JwtService`、`AuthSession`；
密码策略取项目书建议的 8 位下限（≥ 课程要求的 6 位）；退出 → `SESSION_REVOKED` 401；
`AuthApiTest` 14 个用例。

### P03 RBAC 与数据范围

```text
依据第 6–8、19 节实现五张 RBAC 表、用户和角色管理、当前用户权限接口。Spring Security 校验独立权限码，
Service 检查 lab/project 成员关系、负责人和作者。列表先按作用域过滤，再计算分页总量。实现角色权限变更后
刷新或重登生效，测试同角色跨项目、改他人 ID、无权限 403、用户禁用及管理接口。
```

实施结果：`AdminUserController` / `AdminRoleController` + `UserAdminService` / `RoleAdminService`；
权限每次请求从数据库加载（同一令牌即时生效）；最后一个管理员与内置角色保护；
`RbacApiTest` 14 个用例。lab/project 成员关系校验随第二阶段业务接口落地。

### P04 至 P06 的来源和核对范围

以下摘自《科研实验室智能协同管理平台》第 39 节。项目书提供了模块模板。实际开发时是否逐字使用、追加了哪些追问、哪些改动由成员手工完成，仍需按原始会话及评审记录确认。下表中的提交用于定位代码，不能单凭提交者判断人工修改的内容。

### P04 项目审批与归档

```text
按第 9、17、20 节实现项目 CRUD、成员管理、分页过滤与状态动作。以 DRAFT→PENDING→ACTIVE→CLOSING→ARCHIVED 为主路径，并实现退回；检查同实验室 PI、本人不可自审和版本冲突。将状态更新与 project_reviews 同事务写入，验证越权、非法状态、草稿删除、并发重复审批和回滚。
```

### P05 任务分派交付与验收

```text
按第 10、17、20 节实现任务 CRUD、受派人校验和 TODO→IN_PROGRESS→SUBMITTED→DONE。退回需理由，重新提交生成独立快照。项目进度由 DONE 除以非取消任务数计算。覆盖外项目成员分派、非本人提交、非法跳转、退回重提和验收后进度更新；提供完整联调请求。
```

### P06 周报与汇总

```text
按第 11、17、20 节实现 reports 和 report_tasks。实现作者草稿 CRUD、按周筛选、提交、审核、退回重提；限制任务同项目，项目负责人本人的周报由 PI 审核。验证数据库唯一约束、他人篡改、跨项目任务和重复提交，输出关联数据和权限判定说明。
```

### 核心代码对应关系

Java 路径相对于 `backend/src/main/java/com/labflow/`，相应测试位于 `backend/src/test/java/com/labflow/`。

| 模块 | 初期提交 | 相关代码 | 回归用例 |
| --- | --- | --- | --- |
| P02 注册与登录 | `c5a02dd` | `identity/application/AuthService.java`、`identity/application/AccessTokenAuthenticator.java` | `AuthApiTest` |
| P03 RBAC | `7675319` | `identity/application/UserAdminService.java`、`identity/application/RoleAdminService.java` | `AdminApiTest`、`RbacApiTest` |
| P04 项目 | `295bac1` | `research/application/ProjectService.java`、`research/interfaces/rest/ProjectController.java` | `ProjectApiTest` |
| P05 任务 | `42f6b1a` | `research/application/TaskService.java`、`research/interfaces/rest/TaskController.java` | `TaskApiTest` |
| P06 周报 | `d7f417f` | `research/application/ReportService.java`、`research/interfaces/rest/ReportController.java` | `ReportApiTest` |

## 4. AI 生成后的人工/自动修正记录

| 问题 | 处理 |
| --- | --- |
| `User.updateProfile` 漏传时间参数导致编译失败 | 修正为 `updateProfile(name, email, now)` |
| JWT 单元测试使用 2026-01-01 固定时钟，令牌被真实时间判为过期 | 测试基准时间改为 `Instant.now()` |
| 用户名归一化测试用例带前后空格，被 DTO 正则先拦截 | 改为仅大小写归一化，空白由 DTO 校验拒绝（符合设计） |
| 覆盖率图表首次渲染数字颜色未设置导致不可见 | 修正绘图脚本后重新生成 |

## 5. 第二阶段加固（同日）的提示词与产出

任务级提示词（原文）：

```text
根据你的想法，对当前阶段进行改良和优化
```

据此确定的改进范围（均已在 CI/测试中验证）：

| 方向 | 产出文件 | 验证方式 |
| --- | --- | --- |
| 登录失败限流 | `identity/application/LoginThrottle.java`、`AuthService` | `SecurityHardeningApiTest`、`LoginThrottleTest` |
| Cookie 接口来源校验 | `shared/security/TrustedOriginValidator.java`、`AuthController` | `SecurityHardeningApiTest` |
| 数据库控制台仅 dev 放行 | `shared/security/SecurityConfig.java` | `h2ConsoleIsNotPublicOutsideDev` |
| 拒绝事件独立审计 | `shared/audit/AuditRecorder.java`、`GlobalExceptionHandler`、`RestAccessDeniedHandler` | `deniedAccessIsAudited`、`failedLoginIsAudited` |
| 审计查询（作用域收敛） | `shared/audit/AuditQueryService.java`、`AdminAuditController` | `auditQueryIsScopedForNonAdmin`、`researcherCannotReadAudit` |
| 列表白名单排序 | `shared/api/SortSpec.java`、仓储端口与适配器 | `AdminApiTest`、`SortSpecTest` |
| 覆盖率门禁 + CI | `backend/pom.xml`（jacoco check）、`.github/workflows/ci.yml` | CI 运行记录 45564892809 |
| 前端 token 仅内存 + 审计页 | `frontend/src/stores/auth.ts`、`views/AuditView.vue` | 构建通过（浏览器逐页点测待补） |

仍需人工确认：限流的 5 次/10 分钟阈值是否适合课堂演示、审计查询对 PI 的作用域收紧是否符合教师预期。

## 6. 第三阶段加固（同日）的提示词与产出

任务级提示词（原文）：`根据你的想法，对当前阶段进行改良和优化`（同日第二次下达）。

据此确定的改进范围与验证方式：

| 方向 | 产出文件 | 验证方式 |
| --- | --- | --- |
| 真实 PostgreSQL 验证 | `src/test/java/com/labflow/PostgresApiTest.java`、`application-pgtest.yml`、`pom.xml`（按平台激活嵌入式 PG 二进制） | 本机 PG 16.16 + GitHub Linux Runner 均 6/6 通过 |
| 自助改密 | `AuthService.changePassword`、`MeController`、`ChangePasswordRequest` | `PasswordChangeApiTest` 7 个用例 + 真实 HTTP 冒烟 |
| 访问日志与 traceId | `shared/web/RequestLoggingFilter`、`application.yml` 日志格式 | 实测日志行含 traceId 与用户名 |
| 移除默认内存用户 | `LabFlowApplication` 排除 `UserDetailsServiceAutoConfiguration` | 启动日志不再出现 `Using generated security password` |
| 前端改密入口 | `frontend/src/views/WorkbenchView.vue`、`api/auth.ts` | 构建通过；接口联调待浏览器点测 |

待人工确认：改密后是否应保留当前会话（当前实现为全部吊销并要求重新登录）。

## 7. 待人工确认事项

1. 分工表中姓名和贡献比例已经确认，学号仅在本地课程提交版中填写；
2. 逐文件理解代码，尤其是 `AccessTokenAuthenticator`、`AuthService.refresh`、`SecurityConfig` 三处安全关键逻辑；
3. 在本机按 README 步骤从零跑一遍建库、启动、演示、测试；
4. 核实各模块开发时的原始指令和人工改动，按实际记录注明对应文件、提交和验证结果；
5. 若教师要求，补充截图（Swagger、覆盖率 HTML、演示界面）。

## 8. 资源流程与后续代码检查（2026-12-11）

以下保留本次会话中实际收到的用户指令，未将概述改写为虚构的详细 prompt：

```text
先合并远程最新进展，再连成完整流程
```

```text
利用6.2Sol进行多代理排查问题并改进框架，还要注意任务要求中对附加分的研究，前端也要注意美观
```

工具与范围：Codex 和 `gpt-6.2-sol` 多代理，涉及 `frontend/src/` 的资源预约与布局、`backend/src/main/java/com/labflow/research/` 的并发控制、相关测试、Compose 和课程要求核对。具体变更及验证记录见 `log/2026-12-11.md` 与 Git 提交。上述记录不代替此前项目、任务、周报功能开发时的真实 prompt；对应原文和每位成员实际人工修改仍需组员从记录中补齐并核实。

## 9. 实验室与成果附件（2026-12-11）

本轮用户实际指令：

```text
先把检查出的三个后端问题修复，再继续补齐项目书要求的实验室管理、成员维护和附件成果功能，完成后多轮测试并上传到 main；那个名称就改为001，不用林予安了
```

使用 Codex 和 `gpt-6.2-sol` 多代理，范围涉及实验室授权、项目及任务审批、成果与任务附件、前端、数据库迁移和测试。用户确认 `001` 是界面展示名称；上次出现的姓名来自模拟截图，仓库代码及本地数据中未发现同名账号，因此没有改动其他账号。实际贡献与人工复核仍需组员按真实情况填写。

## SMTP 邮件通知（2026-12-13）

用户原始指令为「可以，你继续开发 SMTP 邮件通知功能，测试通过后推送并创建 PR」。

Codex 依据项目书的预约提醒、任务分派和审核要求，接入事务内邮件队列、收件权限复核、SMTP 后台投递与重试，并为 Compose 配置 Mailpit。验证包括 H2、PostgreSQL、GreenMail 收件测试，以及临时 Mailpit 停机、独立数据库后端重启和恢复投递。人工审阅以实际 PR 记录为准。

## 预约实时通知（2026-12-12）

在讨论用独立分支实现 WebSocket 预约通知、通过 PR 交给队友评审后，用户的原始指令为「可以，请你帮我完成」。

Codex 修改了 `BookingService`、`BookingChanged`、`BookingSocket`、`BookingSocketConfig`、JWT 握手认证、前端 `bookingEvents.ts`、`App.vue`、`ResourcesView.vue` 和代理配置，并增加 `BookingSocketTest`。自动检查包括完整后端测试、前端构建和三个独立浏览器会话联调。人工修改和评审意见由实际参与者按 PR 记录补充。

## Redis 缓存与登录限流（2026-12-13）

讨论在独立分支接入 Redis 并交给队友评审后，用户的原始指令为「可以，你继续开发」。

Codex 接入 Jedis，修改 `ResourceService`、`LoginThrottle`、Nginx、Compose 和资源冒烟脚本，新增 `ResourcePageCache`、共享连接配置及相关测试。使用独立数据库验证了缓存命中、权限变化、事务提交与回滚、共享限流和断连恢复。人工修改和评审意见按实际 PR 记录补充。


## 10. 期末验收修复（2026-12-17）

本轮使用 Codex，收到的修复指令原文如下。

```text
可以，现在- [ ] 1. 修复用户删除与禁用功能重复的问题。
- [ ] 2. 修复四个列表的分页重复及遗漏。
- [ ] 3. 核对任务书要求的 schema.sql 和 data.sql，补充交付脚本或确认教师接受现有 Flyway 迁移。
- [ ] 4. 修复资源页面权限依赖。
- [ ] 5. 修复周报审批按钮权限判断。
```

| 提交 | Codex 参与的修改 | 复验 |
| --- | --- | --- |
| `836854e` | `UserAdminService.java`、`User.java`、V11 迁移和成员资格处理 | 禁用后能恢复，删除后重新启用返回 404，关联历史保留 |
| `92ce022` | `StablePageRequest.java` 及项目、任务、资源仓储 | H2、PostgreSQL 四个列表各取 6 页，均为 60 个不同 ID |
| `8e22648` | `scripts/export_sql.py`、`sql/schema.sql` 和 `sql/data.sql` | 两种空库对照 Flyway，另运行 PostgreSQL 主流程 |
| `b9eb650` | `frontend/src/views/ResourcesView.vue` 和资源页测试 | 仅有资源读取权限可查看授权设备 |
| `ccdd4d6` | `ReportService.java`、`ReportController.java` 和 `frontend/src/views/ReportsView.vue` | 真实浏览器按作者区分审批人，后端拒绝越权请求 |

Codex 还协助核对 README、设计文档、演示脚本和[测试证据](testing.md)。成员实际修改和评审意见需按事实补充。
