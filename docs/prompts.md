# AI 使用说明与核心 Prompt

## 1. 第一阶段使用的 AI 工具

本记录按资料来源区分原始指令、项目书模板和依据提交整理的实施记录。科研业务见第 3 节，Codex 辅助修改及评审见第 8–11 节。第 12 节整理了资源缓存、预约通知与并发审批的技术问答。

| 项 | 内容 |
| --- | --- |
| 工具 | DeepSeek Harness（编码 Agent，模型 `deepseek-flash`） |
| 使用阶段 | 第一阶段（可运行底座）：设计文档、后端认证与 RBAC、前端页面、测试 |
| 使用日期 | 2026-11-25 |
| 输入材料 | `doc/期末项目任务书.docx`、`doc/科研实验室智能协同管理平台.docx`（项目书 V1.1） |
| 产出范围 | `backend/` 全部 Java 代码与迁移脚本、`frontend/` 全部页面、`docs/` 设计文档 |
| 人工确认 | 每位成员须能说明自己负责的代码，复核范围见第 7 节 |

## 2. 任务级提示词（原文）

```text
https://github.com/1-Vast/Intelligent-Collaborative-Management-Platform-for-Scientific-Research-Laboratories.git
@doc\科研实验室智能协同管理平台.docx 以及这个项目书，完成初步设计，并把第一阶段代码上传到该仓库；
@doc\期末项目任务书.docx 要求在这边
```

> 注：上面的提示词按原文保留（当时仓库名为长名），仓库后续重命名为 `1-Vast/Research-Laboratories`，GitHub 侧仍可通过重定向访问旧地址。

## 3. 模块级提示词与实现依据（项目书 §39）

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

以下三个文本框摘自项目书第 39 节，均为需求模板。仓库没有保存这三个模块开发初期的完整逐字对话、后续追问或逐行手工编辑记录。下文将当时留下的需求约束、代码改动和验证结果分别列出。

[第二阶段 README 第 14 节](https://github.com/1-Vast/Research-Laboratories/blob/20e4d25/README.md#L464-L468) 记载，团队使用 DeepSeek Harness（`deepseek-flash`）辅助开发三条工作流、前端和测试。记录中明确写入提示词的约束包括非法状态迁移返回 409、交付快照保留历史、按 ID 先查归属再校验成员资格。[11 月 26 日开发日志](../log/2026-11-26.md) 记录了参与者、项目书章节和实际验证过程。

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

### 三次可追溯的修正

以下内容依据当时的开发日志和代码差异整理。表中的初期提交号来自各 PR 分支，合并后可通过对应 PR 回看。测试文件链接指向交付源码。

| 业务场景 | 发现的问题与处理 | 文件与验证 |
| --- | --- | --- |
| 项目成员管理 · [PR #3](https://github.com/1-Vast/Research-Laboratories/pull/3) | 正常用例在草稿阶段添加成员，收到 409。保留领域限制，先提交项目并审批通过，再添加成员。草稿场景独立验证拒绝结果。 | [ProjectApiTest](../backend/src/test/java/com/labflow/research/ProjectApiTest.java) 的 `draftProjectRejectsMemberChange`，见 `295bac1` 和开发日志第 4 节。 |
| 任务退回与重提 · [PR #4](https://github.com/1-Vast/Research-Laboratories/pull/4) | 初版冒烟脚本把退回当作进行中。修正后先断言 `RETURNED` 直接提交返回 409，再重新开始并提交，检查第二份快照和第一份正文。 | `42f6b1a` 的 [TaskApiTest](../backend/src/test/java/com/labflow/research/TaskApiTest.java) 中有 `submitKeepsSnapshotHistory`。`ff7bc76` 引入[真实 HTTP 检查](../scripts/e2e_smoke.py)。 |
| 周报关联任务 · [PR #5](https://github.com/1-Vast/Research-Laboratories/pull/5)、[PR #6](https://github.com/1-Vast/Research-Laboratories/pull/6) | 列表没有回填 `taskIds`，从列表编辑草稿可能清空关联。`248767b` 在 [ReportRepositoryAdapter](../backend/src/main/java/com/labflow/research/infrastructure/persistence/ReportRepositoryAdapter.java) 和 `ReportService` 中批量查询并回填关联。 | [ReportApiTest](../backend/src/test/java/com/labflow/research/ReportApiTest.java) 的 `linksOwnTask` 和 HTTP 脚本检查列表回显。 |

日志能确认 `renyz1121` 参与了上述开发和验证。提交署名只能说明提交归属，无法据此划分 AI 生成和个人手写的代码行。下文将可核查的评审决定与工具执行的修改分开记录。

## 4. 第一阶段修正记录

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

## 7. 成员复核与资料边界

- 组员已确认[分工与贡献比例](../README.md#2-团队与分工表)。含学号的材料仅用于本地课程提交。
- 身份模块复核重点为 `AccessTokenAuthenticator`、`AuthService.refresh` 和 `SecurityConfig`。科研模块复核重点为成员归属、审批权限、状态迁移与事务回滚。
- 已保存的材料能够说明修改原因、涉及文件和测试结果。缺少原始会话或个人编辑记录时，保留可验证的事实。答辩时由成员分别说明实际参与部分。

## 8. 资源流程与后续代码检查（2026-12-11）

以下保留本次会话中实际收到的用户指令，未将概述改写为虚构的详细 prompt：

```text
先合并远程最新进展，再连成完整流程
```

```text
利用6.2Sol进行多代理排查问题并改进框架，还要注意任务要求中对附加分的研究，前端也要注意美观
```

工具与范围：Codex 和 `gpt-6.2-sol` 多代理，涉及 `frontend/src/` 的资源预约与布局、`backend/src/main/java/com/labflow/research/` 的并发控制、相关测试、Compose 和课程要求核对。具体变更及验证记录见 `log/2026-12-11.md` 与 Git 提交。早期三个模块的证据范围见第 3 节。

## 9. 实验室、通知和前端修正

### 实验室与成果附件（2026-12-11）

本轮用户实际指令：

```text
先把检查出的三个后端问题修复，再继续补齐项目书要求的实验室管理、成员维护和附件成果功能，完成后多轮测试并上传到 main；那个名称就改为001，不用林予安了
```

使用 Codex 和 `gpt-6.2-sol` 多代理，范围涉及实验室授权、项目及任务审批、成果与任务附件、前端、数据库迁移和测试。用户确认 `001` 是界面展示名称；上次出现的姓名来自模拟截图，仓库代码及本地数据中未发现同名账号，因此没有改动其他账号。对应合并记录见 [PR #9](https://github.com/1-Vast/Research-Laboratories/pull/9)。

### SMTP 邮件通知（2026-12-13）

用户原始指令为「可以，你继续开发 SMTP 邮件通知功能，测试通过后推送并创建 PR」。

Codex 依据项目书的预约提醒、任务分派和审核要求，接入事务内邮件队列、收件权限复核、SMTP 后台投递与重试，并为 Compose 配置 Mailpit。验证包括 H2、PostgreSQL、GreenMail 收件测试，以及临时 Mailpit 停机、独立数据库后端重启和恢复投递。见 [PR #14](https://github.com/1-Vast/Research-Laboratories/pull/14)。

### 预约实时通知（2026-12-12）

在讨论用独立分支实现 WebSocket 预约通知、通过 PR 交给队友评审后，用户的原始指令为「可以，请你帮我完成」。

Codex 修改了 `BookingService`、`BookingChanged`、`BookingSocket`、`BookingSocketConfig`、JWT 握手认证、前端 `bookingEvents.ts`、`App.vue`、`ResourcesView.vue` 和代理配置，并增加 `BookingSocketTest`。自动检查包括完整后端测试、前端构建和三个独立浏览器会话联调。见 [PR #10](https://github.com/1-Vast/Research-Laboratories/pull/10)。

### Redis 缓存与登录限流（2026-12-13）

讨论在独立分支接入 Redis 并交给队友评审后，用户的原始指令为「可以，你继续开发」。

Codex 接入 Jedis，修改 `ResourceService`、`LoginThrottle`、Nginx、Compose 和资源冒烟脚本，新增 `ResourcePageCache`、共享连接配置及相关测试。使用独立数据库验证了缓存命中、权限变化、事务提交与回滚、共享限流和断连恢复。见 [PR #13](https://github.com/1-Vast/Research-Laboratories/pull/13)。


### 周报选择与任务列表

本轮给 Codex 的原始指令为「先处理 Issue #11 和 #12，修复后分别测试并提交 PR。」

- [PR #15](https://github.com/1-Vast/Research-Laboratories/pull/15) 的 `add6498` 调整 `ReportTaskPicker.vue` 和 `ReportsView.vue`，保留跨页选择并隐藏自审操作。见 `scripts/reports_browser_test.py`。
- [PR #16](https://github.com/1-Vast/Research-Laboratories/pull/16) 的 `0f6fab0` 调整 `App.vue` 和 `TasksView.vue`，切换任务范围后重置页面并忽略过期响应。见 `scripts/tasks_browser_test.py`。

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

## 11. 删除保护与复审

本次交给 Codex 的指令原文为「可以，先帮我完成第1～3项，修复后测试通过，直接在原 PR #23 上提交修改，等郑淼重新 Review。」

1. **问题来源。** 郑淼在 [PR #23 首次评审](https://github.com/1-Vast/Research-Laboratories/pull/23#pullrequestreview-6387767709)中记录了借助 Codex 复现的问题。删除仍负责草稿项目的用户返回 204，导致原项目失去可继续操作的负责人。评审要求返回 409，并核对 PI 的同类风险。
2. **修改。** Codex 在 [e8fff1e](https://github.com/1-Vast/Research-Laboratories/commit/e8fff1e9c403dbdd7e617c5834f88a89ffba0784) 中修改 `LabManagementService`、`ProjectService`、`UserDirectoryAdapter` 及相关仓储。删除在同一事务内检查未归档项目和在任 PI，冲突时回滚。立项和成员操作锁定用户行，防止并发绕过检查。
3. **验证与决定。** `ProjectApiTest` 验证会话和成员资格保留、负责人重新登录后可提交草稿，以及普通成员可删除。`LabManagementApiTest` 覆盖多实验室任命，`PostgresApiTest` 覆盖并发立项。郑淼[复审批准](https://github.com/1-Vast/Research-Laboratories/pull/23#pullrequestreview-6405624269)并合并。其本地 400 项包含额外复现用例，交付代码自带 399 项。
4. **交付材料。** Codex 根据历史文档、Git 差异和测试产物整理本记录、README 与[测试说明](testing.md)，从 `6b741df` 的 JaCoCo 报告重新截取首页。

## 12. 资源目录与预约的技术问答

以下三组问题由团队选定，使用 Codex 对照交付版本 [6b741df](https://github.com/1-Vast/Research-Laboratories/commit/6b741df11baea0b480561a6ed62dc2448ebacaf9) 的源码和测试整理。提问是本次复盘时补拟的，开发时留存的原始指令见第 8、9 节。本轮选取资源缓存、实时通知和预约冲突三个场景复核实现。团队确认选题，Codex 核对代码并复跑下列测试。

| 复核场景 | 对应提交 | 本轮通过 |
| --- | --- | ---: |
| Redis 资源目录 | `fe734ab` | 7 项 |
| WebSocket 通知 | `23c4fee` | 4 项 |
| 预约冲突与权限 | `4fb37a8`、`689ad0d`、`4d29a30` | 19 项 |

在 `backend` 目录执行 `mvnw.cmd -o -B -ntp "-Dtest=ResourcePageCacheTest,BookingSocketTest,BookingApiTest,BookingConcurrencyTest" test`，30 项均通过，无跳过。这些用例包含在[全量 399 项测试](testing.md)中。缓存单元测试模拟 Redis，预约接口和并发测试使用 H2。真实 Redis 复验步骤见[集成测试说明](testing.md#redis-集成与故障回退)。

### 第 4 组 · Redis 资源目录缓存

**提问**

> 请求 A 查到了设备的旧名称，还没来得及写入 Redis。请求 B 修改设备名称，提交事务并使缓存失效。A 随后才写回旧名称。如何实现缓存，让 A 的迟到写入不影响后续查询？同一个用户加入或退出实验室后，怎样保证他只读到当前有权查看的设备？

**实现与验证**

1. [ResourceService.list](../backend/src/main/java/com/labflow/research/application/ResourceService.java) 每次先查询用户所属实验室，再检查指定实验室是否在范围内。查全部实验室时，用排序后的实验室 ID 集合作为范围。指定实验室时，用校验通过的单个 ID。缓存命中后还要检查每条资源的实验室归属。
2. [ResourcePageCache.read](../backend/src/main/java/com/labflow/research/infrastructure/ResourcePageCache.java) 在查询数据库前取得缓存代号。实验室范围、启用状态、关键词、排序和分页参数共同决定查询摘要。以同一查询为例，A 预先确定的键是 `resources:page:g1:<摘要>`。B 在事务提交后把代号切换为 `g2`，后续查询读取 `resources:page:g2:<摘要>`。A 仍写入旧键，原请求可能返回旧值，但不会覆盖新一代数据。例中的代号是简写，实际使用 UUID。
3. [ResourcePageCacheTest](../backend/src/test/java/com/labflow/research/application/ResourcePageCacheTest.java) 的 `lateReadCannotOverwriteNewGeneration` 在查询返回前触发失效，断言首次查询返回旧值、下次查询返回新值。其他用例覆盖权限变化、缓存损坏、事务回滚和断连恢复。

**追问**

> 如果 B 提交时 Redis 恰好断开，另一台后端先恢复连接，它一定能立刻读到新名称吗？

不能保证。Redis 不可用时，查询直接访问数据库。写入实例用内存中的 `pendingInvalidation` 记住待处理的失效操作，恢复后再次访问缓存时重试。另一实例看不到该标记。缓存页的有效期为写入后 60 秒，不能据此推断从数据库提交起最多只会读到 60 秒旧值。跨实例恢复可进一步考虑把失效事件和资源修改写进同一数据库事务，投递成功前保留重试记录。该扩展尚未实现。

### 第 5 组 · WebSocket 预约通知与断线恢复

**提问**

> 学生申请设备后，同实验室两位 PI 都开着审批页。如何让两人及时看到申请，而在其中一人审批后，只给申请人弹出审批结果，两个 PI 的页面都静默刷新？如果审批事务回滚、用户退出登录或同一条消息重复到达，又该怎么处理？

**实现与验证**

1. [BookingService](../backend/src/main/java/com/labflow/research/application/BookingService.java) 保存申请、审批或取消结果时发布 `BookingChanged`。[BookingSocket.onChange](../backend/src/main/java/com/labflow/research/interfaces/websocket/BookingSocket.java) 通过事务事件监听器在提交成功后分发，回滚时不推送。每次发送前重新检查会话和 `booking:read`。除申请人外，接收者还须具有 `booking:review` 且是该实验室在任 PI。
2. 假设预约 42 的审批版本为 1。申请人收到 `{"id":42,"status":"APPROVED","version":1}`，符合条件的 PI 收到 `{"id":42,"type":"REFRESH","version":1}`。推送不携带预约用途或审批意见。
3. [bookingEvents.ts](../frontend/src/stores/bookingEvents.ts) 按预约 ID 保存已处理的消息版本，跳过重复或更旧的消息。断线后按退避间隔重试，重连前检查用户身份和权限。重新连通时递增 `bookingRevision`，触发[资源页面](../frontend/src/views/ResourcesView.vue)从 REST 接口重新读取当前列表。此流程恢复列表状态，不逐条回放离线通知。
4. [BookingSocketTest](../backend/src/test/java/com/labflow/research/BookingSocketTest.java) 使用真实 WebSocket 连接验证握手鉴权、失败审批不推送、同实验室多 PI 刷新和退出后停止接收。

**追问**

> 如果学生的连接在实例 A，审批却由实例 B 处理，如何让 A 也收到事件？断线期间的历史消息怎么补齐？

当前连接表只保存在本实例内，[Nginx](../frontend/nginx.conf) 负责协议升级。多实例部署可在审批提交后通过 Redis Pub/Sub 分发事件，每个实例只向经过授权的本地连接推送。若还需补齐每条历史通知，需另外持久化事件和用户确认进度，重连时按进度补取。跨实例广播与离线补发均未纳入当前版本。

### 第 6 组 · 并发审批与预约时段互斥

**提问**

> 两位 PI 同时批准同一台设备的两份申请，一份是 09:00–12:00，另一份是 11:00–13:00。如何实现只有一份能获批，同时允许多个待审批申请并存、相邻时段连续使用、已批准预约取消后释放时段？只校验每份申请自己的版本号够吗？

**实现与验证**

两份申请的版本号彼此独立，两个请求都可能通过各自的版本检查。系统需要让它们对同一台设备的审批依次执行。

1. [BookingService.review 和 cancel](../backend/src/main/java/com/labflow/research/application/BookingService.java) 先查出所属资源和实验室 ID，依次锁定实验室行、资源行，再读取预约并校验版本。审批和取消遵循相同的加锁顺序。
2. [BookingRepositoryAdapter](../backend/src/main/java/com/labflow/research/infrastructure/persistence/BookingRepositoryAdapter.java) 仅检查同一资源上已批准的其他预约。[重叠查询](../backend/src/main/java/com/labflow/research/infrastructure/persistence/ResourceBookingJpaRepository.java)使用条件 `已有开始 < 新结束 AND 新开始 < 已有结束`。因此 09:00–10:00 与 10:00–11:00 可以相邻。上例中先获批的申请提交后，后一个请求会发现重叠，返回 HTTP 409 和 `BOOKING_OVERLAP`。取消后状态变为 `CANCELED`，该时段随即退出占用查询。
3. [BookingConcurrencyTest](../backend/src/test/java/com/labflow/research/application/BookingConcurrencyTest.java) 的 `concurrentOverlappingApprovalsYieldSingleWinner` 使用同一个 PI 账号发起两个并发审批请求，覆盖上述重叠时段。测试断言一个请求成功、另一个发生冲突，数据库中恰好保留一条已批准记录。[BookingApiTest](../backend/src/test/java/com/labflow/research/BookingApiTest.java) 另验相邻时段和取消后再次审批。

**追问**

> 如果以后新增批量审批，开发者漏掉了加锁和冲突检查，能否让 PostgreSQL 在写入时再拦一次？本地 H2 应该怎样处理？

[现有预约表迁移](../backend/src/main/resources/db/migration/V4__resource_booking.sql)没有时段排斥约束，以上并发保证依赖各写入入口遵守加锁协议。可选方案是在 PostgreSQL 上先检查历史重叠，再为已批准记录增加以资源 ID 和半开时间范围为条件的 GiST 排斥约束。H2 继续使用现有逻辑。若采用该方案，还需分别验证迁移路径、指定约束的冲突映射和真实 PostgreSQL 并发写入。目前未引入该约束。

## 13. 早期业务实现与复核线索

以下按 Git 提交回溯。提交作者能说明谁提交了改动，无法据此区分每一行由人或 AI 编写。三个模块的早期完整对话仍缺失，第 3 节模板和本节说明均不作为原始指令。

| 模块 | 实现记录 | 可复核的行为 |
| --- | --- | --- |
| 项目 | 郑如意在 [2b8b72e](https://github.com/1-Vast/Research-Laboratories/commit/2b8b72e) 提交立项、结项与作用域校验 | 对照 ProjectService 和 ProjectServiceTest，检查非实验室成员创建项目被拒、创建者自动成为项目成员 |
| 任务 | 郑如意在 [cd028ce](https://github.com/1-Vast/Research-Laboratories/commit/cd028ce) 提交分派、交付快照和退回重提 | 对照 TaskService 和 TaskApiTest，检查草稿派工和非受派人启动任务被拒 |
| 周报 | 郑如意在 [4acb3fc](https://github.com/1-Vast/Research-Laboratories/commit/4acb3fc) 提交周报流程，在 [add6498](https://github.com/1-Vast/Research-Laboratories/commit/add6498) 修正跨页关联任务和自审入口 | 对照 ReportService 与 ReportApiTest，检查周起始日归一、草稿可见范围和审核人身份 |

本次使用 Codex 对照任务书、分工表、提交历史和测试方法整理项目书、郑淼个人简历和本节索引。本次文档整理未修改业务代码。
