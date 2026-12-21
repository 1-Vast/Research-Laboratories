# LabFlow · 科研实验室智能协同管理平台

## 期末答辩与验收

**[课程项目书](docs/项目书.md)　·　[数据库 ER 图](#6-数据库设计)　·　[团队分工与学号](#2-团队与分工表)　·　[郑淼个人简历](docs/郑淼-个人简历.md)　·　[郑如意个人简历](docs/郑如意-个人简历.md)　·　[任务书逐项核对](docs/任务书与附加分核对.md)**

LabFlow 支持实验室从项目立项、任务分派到周报审核和设备预约的日常协作。以下入口按现场验收顺序排列。

| 验收内容 | 现场操作与核对材料 |
| --- | --- |
| **启动与登录** | [本地运行](#9-本地运行) · [四种角色的演示账号](#10-演示账号) · [5 分钟演示脚本](docs/演示脚本.md) |
| **认证与权限** | [角色权限矩阵](#5-rbac-设计) · [接口文档](#8-接口文档) · 退出后旧令牌返回 401，普通用户直接调用管理接口返回 403 |
| **业务流程** | [功能清单](#7-功能清单) · 演示任务交付与验收，再验证草稿项目派工返回 409、修改他人周报返回 403 |
| **架构与数据** | [系统架构](#4-系统架构) · [数据库与实体关系](#6-数据库设计) · [建表脚本](sql/schema.sql) · [演示数据](sql/data.sql) |
| **个人讲解** | [郑淼负责的认证与权限代码](backend/src/main/java/com/labflow/identity/application/) · [郑如意负责的项目、任务与周报代码](backend/src/main/java/com/labflow/research/application/) |
| **AI 使用与代码来源** | [核心提示词、对应文件与修改记录](docs/prompts.md) · [第三方代码声明](#13-第三方代码声明) · [开发日志](log/README.md) |

### 现场运行全量测试

**399 项通过，0 项跳过**　|　**11 个 Service 行覆盖率 95.35%**　|　**整体行覆盖率 93.96%**

在独立测试目录的 `backend` 下打开 Windows PowerShell，开场运行以下命令。

```powershell
.\mvnw.cmd clean verify
```

完成后打开 `backend/target/site/jacoco/index.html` 展示本次结果。上方数据来自交付基线 `6b741df`，可对照 [JaCoCo 报告截图](docs/assets/jacoco-6b741df.png)、[覆盖率计算与测试记录](docs/testing.md) 和 [其他系统运行命令](#11-测试说明)。

### 技术与设计资料

- 技术栈：**Vue 3 + TypeScript / Spring Boot 3.4 / Spring Security + JWT / PostgreSQL（本地 H2）**
- 立项、结项、任务交付、周报、成果和资源预约均可在页面操作。预约申请、审批和取消支持 WebSocket 实时通知。扩展功能及验证方法见[附加分核对表](docs/任务书与附加分核对.md)。
- 设计文档索引：[初步设计总览](docs/design/00-初步设计总览.md) · [架构设计](docs/design/01-架构设计.md) · [数据库设计](docs/design/02-数据库设计.md) · [权限设计](docs/design/03-权限设计.md) · [接口设计](docs/design/04-接口设计.md) · [实施计划](docs/design/05-实施计划.md)

[![CI](https://github.com/1-Vast/Research-Laboratories/actions/workflows/ci.yml/badge.svg)](https://github.com/1-Vast/Research-Laboratories/actions/workflows/ci.yml)

```mermaid
flowchart LR
    Browser[浏览器 · Vue 3] <-->|HTTP 与 WebSocket| Proxy[Vite 或 Nginx]
    Proxy <--> App[Spring Boot · 授权与业务服务]
    App --> DB[(PostgreSQL 或本地 H2)]
    App --> Cache[(Redis 缓存与限流)]
    App --> Files[MinIO 或开发环境本地文件]
    App --> Mail[SMTP 与 Mailpit]
```

---

## 1. 项目简介

**题目**：科研实验室智能协同管理平台（LabFlow）
**一句话描述**：面向高校科研实验室，提供科研项目管理、团队任务协作、科研资源调度、研究进度跟踪、成果审核与附件管理。知识库与 AI 周报仍在规划中。

**解决什么问题**

| 真实痛点 | 系统对应能力 |
| --- | --- |
| 项目推进分散在聊天记录、个人文档、表格中 | 项目立项/审批/结项、成员与进度 |
| 任务交付标准不一致、缺少验收轨迹 | 任务分派、提交快照、退回理由、验收记录 |
| GPU/工作站靠口头预约，时段重叠 | 资源登记、预约审批、半开区间冲突约束 |
| 项目成果和附件难追溯 | 成果审核、私有附件与按权限下载 |
| 多人进展分散 | 按周提交与审核周报，关联项目任务 |
| 跨项目共享账号导致数据越界 | 角色权限 + 实验室/项目作用域 + 数据归属校验 |

**目标用户**：高校科研实验室的系统管理员、实验室负责人（PI）、科研项目负责人、科研人员。

## 2. 团队与分工表

本组共两人，贡献比例各为 50%，合计 100%。下表列出各自主要负责的模块，交叉参与的工作可按提交和评审记录核对。

| 姓名 | 学号 | 负责模块 | 主要文件或目录 | 贡献比例 |
| --- | --- | --- | --- | --- |
| 郑淼（1-Vast） | 24219111204 | 身份认证、RBAC、审计、CI、实验室管理、成果附件与部署，参与资源预约前端及并发修复 | `backend/src/main/java/com/labflow/identity/`、`shared/`、`research/application/ArtifactService.java`、`frontend/src/views/`、`.github/workflows/ci.yml`、`compose.yaml` | 50% |
| 郑如意（renyz1121） | 24219147220 | 项目、任务、周报及对应页面，资源预约后端、WebSocket、Redis、SMTP、分页与用户删除修复、SQL 交付及测试 | `backend/src/main/java/com/labflow/research/`、`identity/application/UserAdminService.java`、`backend/src/test/java/com/labflow/`、`frontend/src/views/`、`scripts/`、`sql/` | 50% |

两位成员均有后端和测试提交。可用 `git log --no-merges --format="%h %an %s" -- backend/src/main backend/src/test` 核对。早期提交使用过不同的作者名，提交次数不直接代表贡献比例。

## 3. 技术栈与实际版本

| 层次 | 技术 | 版本 |
| --- | --- | --- |
| 前端 | Vue | 3.5.46 |
|  | TypeScript / Vite / Vue Router / Axios | 5.7.3 / 6.4.6 / 4.6.5 / 1.21.1 |
| 后端 | JDK | 17（LTS） |
|  | Spring Boot / Spring Security | 3.4.13 / 6.4 |
|  | Spring Data JPA（Hibernate 6） | 3.4 |
|  | JJWT（HS256） | 0.12.6 |
|  | springdoc-openapi（Swagger UI） | 2.8.13 |
| 数据库 | PostgreSQL 14+（生产，已由集成测试验证） | 16（测试实例） |
|  | H2 2.x（本地开发，PostgreSQL 兼容模式） | 随 Boot 管理 |
| 迁移 | Flyway | 10.x |
| 测试 | JUnit 5 / Mockito / MockMvc / AssertJ / JaCoCo | 5.11 / 5.x / 6.x / 3.x / 0.8.12 |

> 版本以 `backend/pom.xml`、`frontend/package-lock.json` 与构建日志为准。

## 4. 系统架构

- 架构图见文首，或 [`docs/design/01-架构设计.md`](docs/design/01-架构设计.md)。
- 后端为 **DDD 模块化单体**：`interfaces → application → domain`，`infrastructure` 实现领域端口；领域层不依赖 Spring MVC / JPA。
- 技术形态：`浏览器 → Vue 3 → (HTTP /api/v1) → Spring Boot（Security → Interfaces → Application → Domain → Infrastructure）→ PostgreSQL / H2`。
- 前端根据权限和业务状态显示操作，后端对每次请求独立鉴权。Compose 另启用 Redis、MinIO、Mailpit，预约通知通过 WebSocket 推送。

### 4.1 后端包结构

```text
backend/src/main/java/com/labflow/
├── shared/            统一响应、异常、traceId、JWT、安全配置、审计、Clock
├── identity/          身份与授权
│   ├── domain/        聚合与仓储端口（User、Role、Permission、AuthSession、RefreshToken…）
│   ├── application/   用例编排（AuthService、UserAdminService、RoleAdminService、认证器）
│   ├── infrastructure/persistence/  JPA 实体、Spring Data 仓储、端口适配器
│   └── interfaces/rest/             Controller、DTO、VO、映射器
└── research/          科研业务（项目 / 任务 / 周报）
    ├── domain/        Project、Task、TaskSubmission、Report、ProjectReview 与状态机
    ├── application/   ProjectService、TaskService、ReportService、ProjectScopeService
    ├── infrastructure/persistence/  JPA 实体、复合主键、仓储适配器、只读目录适配器
    └── interfaces/rest/             ProjectController、TaskController、ReportController、LabController
```

`research` 不依赖 `identity` 的实体：判断"这个人是不是这个实验室的 PI / 成员"时，通过 `LabScopeRepository`、`UserDirectory` 这类端口读取，实现层用 `JdbcTemplate` 只查需要的两列，避免模块间实体耦合。

### 4.2 一次请求的认证时序

```mermaid
sequenceDiagram
    participant C as 浏览器
    participant F as JwtAuthenticationFilter
    participant A as AccessTokenAuthenticator
    participant DB as 数据库
    participant CT as Controller(@PreAuthorize)
    C->>F: GET /api/v1/admin/users + Bearer JWT
    F->>A: 解析并验证签名/issuer/exp
    A->>DB: 查 auth_sessions(sid) 是否吊销/过期
    A->>DB: 查 user + roles + permissions（enabled、auth_version）
    A-->>F: AuthPrincipal(userId, sessionId, authorities)
    F->>CT: 放行，写入 SecurityContext
    CT->>CT: hasAuthority('user:manage')
    CT-->>C: 200 或 403
```

要点：JWT **不携带权限**，只带 `sub/sid/av`；权限每次请求从数据库重载，因此改权限后下一次请求即生效；退出登录 / 禁用账号在服务端吊销会话，旧令牌立即 401。

## 5. RBAC 设计

### 5.1 角色列表

| 角色 | 代码 | 职责 |
| --- | --- | --- |
| 系统管理员 | `SYS_ADMIN` | 用户、角色、权限、实验室登记、PI 任命 |
| 实验室负责人 | `PI` | 审批立项/结项/预约，管理本实验室成员 |
| 科研项目负责人 | `PROJECT_LEADER` | 管理所负责项目的成员、任务、周报、成果审核 |
| 科研人员 | `RESEARCHER` | 承接任务、提交周报、申请资源、共享成果（注册默认角色） |

角色 = 能力，`lab_members` / `project_members` = 范围；两者分离。

### 5.2 角色 × 权限矩阵（节选，完整表见 [权限设计](docs/design/03-权限设计.md)）

| 权限码 | SYS_ADMIN | PI | PROJECT_LEADER | RESEARCHER |
| --- | :-: | :-: | :-: | :-: |
| `user:manage` / `role:manage` | ● | | | |
| `lab:create` / `lab:appoint` | ● | | | |
| `lab:read` | | ● | ● | ● |
| `lab:member:manage` | | ● | | |
| `project:create` / `project:update` / `project:delete` / `project:submit` | | | ● | |
| `project:read` | | ● | ● | ● |
| `project:approve` / `project:close-review` | | ● | | |
| `project:close-request` / `project:member:manage` | | | ● | |
| `task:create` / `task:update` / `task:delete` | | | ● | |
| `task:review` | | ● | ● | |
| `task:read` | | ● | ● | ● |
| `task:start` / `task:submit` | | | ● | ● |
| `report:create` / `report:update` / `report:delete` / `report:submit` | | | ● | ● |
| `report:read` | | ● | ● | ● |
| `report:review` | | ● | ● | |
| `resource:manage` / `booking:review` | | ● | | |
| `resource:read` / `booking:read` / `artifact:read` | | ● | ● | ● |
| `booking:create` / `booking:cancel` | | | ● | ● |
| `artifact:review` | | ● | ● | |
| `artifact:create` / `artifact:update` / `artifact:delete` / `artifact:submit` | | | ● | ● |
| `audit:read` | ● | ● | | |

种子数据包含 **49 个权限码**。控制器的 `@PreAuthorize` 直接检查其中 **41 个**。其余 8 个预留给知识库、通知中心和 AI 周报。管理员可以调整授权，涉及具体记录的操作还要通过业务范围校验。

平台管理员默认可管理用户、角色、创建实验室、任命 PI 和查审计记录，另有两个预留通知权限。默认无权读取项目、任务或周报正文。

### 5.3 权限校验在代码中的位置

| 层 | 文件 | 作用 |
| --- | --- | --- |
| 过滤器 | `shared/security/JwtAuthenticationFilter`、`identity/application/AccessTokenAuthenticator` | 令牌 + 会话 + 账号状态校验，装载权限 |
| 方法级 | `interfaces/rest/AdminUserController`（`hasAuthority('user:manage')`）、`AdminRoleController`（`hasAuthority('role:manage')`） | 接口级强制校验，无权限 403 |
| 服务级 | `UserAdminService`、`RoleAdminService` | 最后管理员保护、内置角色保护、角色引用检查 |
| 领域级 | `User.disable/changePassword` 递增 `auth_version`；`Role.ensureDeletable` | 不变量由聚合维护 |

## 6. 数据库设计

[核心图 SVG](docs/assets/er/core.svg) · [全库图 PNG](docs/assets/er/schema.png) · [全库图 SVG](docs/assets/er/schema.svg) · [Mermaid 源码](docs/assets/er/schema.mmd) · [两页图解 PDF](docs/assets/er/guide.pdf)

![LabFlow 项目、任务、交付、周报与成果关系](docs/assets/er/core.png)

核心图展示 9 张业务表。全库图按 [建表脚本](sql/schema.sql) 标出 24 张表和 40 条外键约束。任务附件关联交付时，交付编号、任务编号和上传人必须同时匹配。

- ER 图（Mermaid）与完整表字典：[`docs/design/02-数据库设计.md`](docs/design/02-数据库设计.md)
- 迁移脚本：`V1__schema.sql`（身份与授权 10 张表）、`V2__seed_data.sql`（种子数据）、`V3__research_core.sql`（科研业务 7 张表）、`V4__resource_booking.sql`（资源与预约 2 张表 + 权限补齐）、`V5__task_pi_review_and_project_member_types.sql`（任务审批和成员标记校正）、`V7__research_artifacts.sql`（成果与附件）、`V8__task_submission_attachments.sql`（任务交付附件）、`V9__short_demo_usernames.sql`（演示账号更名），Flyway 按版本号顺序执行
- `V10__mail_outbox.sql` 增加邮件队列表，共 **24 张表**。
- `V11__user_soft_delete.sql` 增加 `users.deleted_at`。禁用后可以启用。删除会保留用户名和历史记录，撤销会话、角色与成员资格，普通查询和启用该用户返回 404。历史禁用状态不自动转换。
- 用户仍负责未归档项目（含草稿）或仍有实验室 PI 任命时，删除会返回 409，原账号和成员资格不变。请先完成项目交接或归档，并在实验室管理中撤销相关 PI 任命。仅持有 PI 系统角色不影响删除。

**身份与授权（10 张）**

| 表 | 用途 |
| --- | --- |
| `users` | 用户与密码哈希、启用状态、授权版本 |
| `roles` | 角色（4 个内置角色，`protected` 防误删） |
| `permissions` | 权限目录（49 个接口操作码） |
| `user_roles` | 用户-角色多对多 |
| `role_permissions` | 角色-权限多对多（权限动态来源） |
| `auth_sessions` | 服务端会话（退出即吊销） |
| `refresh_tokens` | 刷新令牌哈希（一次性轮换、重放检测） |
| `labs` | 实验室 |
| `lab_members` | 实验室成员与 PI 关系（作用域来源） |
| `audit_events` | 脱敏操作审计（不含正文与令牌） |

**科研业务（7 张，V3）**

| 表 | 用途 | 关键约束 |
| --- | --- | --- |
| `projects` | 项目本体、状态、负责人、结项说明、`version` | `ck_projects_status` 限定 6 个状态；`lab_id` 外键 |
| `project_members` | 项目成员（LEADER / MEMBER） | 复合主键 `(project_id, user_id)` |
| `project_reviews` | 立项/结项审批轨迹，只增不改 | `review_type ∈ {INIT, CLOSE}` |
| `tasks` | 任务、受派人、状态、`version` | `assignee_id` 外键；状态检查约束 |
| `task_submissions` | 交付快照，退回重提不覆盖历史 | `uq_task_submissions_no (task_id, submission_no)` |
| `reports` | 周报正文、状态、审核人、`version` | `uq_reports_week (project_id, author_id, week_start)` |
| `report_tasks` | 周报关联任务 | 复合主键 `(report_id, task_id)` |

两处唯一约束是**业务规则的数据库兜底**，不是可选装饰：`uq_reports_week` 保证同一人在同一项目同一周只有一份周报（周起始已在服务层归一到周一，否则 `2026-11-25` 与 `2026-11-23` 会被当成两周）；`uq_task_submissions_no` 保证快照编号不重，退回重提必然产生新编号。

**资源与预约（2 张，V4）**

| 表 | 用途 | 关键约束 |
| --- | --- | --- |
| `lab_resources` | 实验室资源（工作站 / GPU / 服务器 / 设备）、启停、`version` | `uq_lab_resources_name (lab_id, name)`；`ck_lab_resources_category` 限定 4 类 |
| `resource_bookings` | 资源预约：申请人、半开区间 `[start_at, end_at)`、状态、审批人 | `ck_resource_bookings_window (end_at > start_at)`；驳回必须有理由；状态 4 值 |

**成果和任务附件（4 张，V7–V8）**

| 表 | 用途 |
| --- | --- |
| `artifacts` | 成果元数据、审核状态、版本及作者 |
| `artifact_attachments` | 成果附件的私有对象索引、上传状态与授权归属 |
| `artifact_object_deletions` | 待删除对象持久队列，存储不可用时重试 |
| `task_attachments` | 任务暂存附件与交付快照绑定，保留历史版本 |

**邮件投递（1 张，V10）**

`mail_outbox` 保存事件类型、业务编号、版本、收件用户编号、投递状态及重试时间。前四项组成唯一键。表中不保存邮箱地址、任务正文或审批意见。

**为什么冲突不做成数据库唯一约束**：H2 不支持 PostgreSQL 的排他约束（`EXCLUDE USING gist (resource_id WITH =, tstzrange(...) WITH &&)`），两套库只保留可移植子集。因此冲突判定放在「事务内 `SELECT ... FOR UPDATE` 锁资源行 → 查询已批准重叠区间」上，由 `BookingConcurrencyTest` 用两个真实线程并发审批来证明只有一个成功；只靠 SQL 查重而不加锁，并发下会出现同一时段两条 APPROVED。

## 7. 功能清单

### 7.1 已实现

**身份与授权**

| 角色 | 功能 |
| --- | --- |
| 访客 | 注册（用户名唯一、密码强度后端校验、默认 `RESEARCHER`）、登录 |
| 所有登录用户 | 查看当前用户与权限、退出登录（服务端吊销）、刷新令牌轮换、**自助改密（吊销全部会话）** |
| 系统管理员 | 用户分页/搜索/排序、创建、编辑、启用/禁用、分配角色、逻辑删除；角色增删改查、分配权限；权限目录查询；审计日志查询 |
| 审计查看者（`audit:read`） | 同时具有 `user:manage` 可查看全部脱敏记录，其他审计查看者只见与本人相关的记录 |
| 安全防护 | 登录失败限流（5 次 / 10 分钟 → 429）、Cookie 接口来源校验、越权与登录失败独立落库审计、数据库控制台仅 dev 放行 |

**科研业务（第二阶段）**

| 模块 | 功能 |
| --- | --- |
| 实验室 | 管理员登记实验室、任命/撤销 PI；PI 管理本实验室成员；退出实验室后项目与附件权限即时收回 |
| 项目 | 草稿创建、编辑、删除（仅草稿可删）、提交立项、PI 审批/驳回（驳回必须填理由）、驳回后重新编辑再提交、申请结项、结项审批/退回、归档；成员增删；进度统计；审批轨迹查询；**当前用户能力查询**（`/permissions`，前端不自行推断 PI 关系） |
| 任务 | 项目内建任务并分派、编辑、删除（仅 `TODO` 可删）、受派人开始、提交交付、验收通过/退回、取消（必须填理由）、交付快照历史查询、「我的任务」聚合 |
| 周报 | 新建草稿、编辑、删除（仅草稿可删）、提交、审核通过/退回、关联本项目任务、同周唯一；归档后只读 |
| 成果与附件 | 成果草稿、提交、退回/重提和审核发布；成果与任务交付均支持私有附件，按项目与身份授权下载 |

**资源与预约（第三阶段）**

| 模块 | 功能 |
| --- | --- |
| 资源目录 | PI 登记/修改/启停本实验室资源；按实验室作用域浏览（看不到别的实验室）；同实验室资源名唯一；版本号乐观锁 |
| 资源预约 | 科研人员申请未来时段（左闭右开）、本人取消（待审批/已批准均可，取消即释放时段）、PI 审批/驳回（驳回必须填理由，不能自审）、重叠时段审批返回 409；列表按「本人预约 + 本人 PI 实验室」收敛 |
| 实时通知 | 实验室 PI 在线接收新申请和取消提醒，申请人在线接收审批结果。操作人的多个窗口及同实验室其他有审批权限的 PI 自动刷新预约列表，审批遇到 409 时也会重新查询。 |
| 并发一致性 | 审批与取消都先锁资源行再判定区间，同一资源的并发审批串行化；两个真实线程并发批准重叠时段只有一个成功（`BookingConcurrencyTest`） |

**四条状态机（领域层强制，非法迁移一律 409 `INVALID_STATE_TRANSITION`）**

```text
项目  DRAFT ──submit──> PENDING ──approve──> ACTIVE ──close-request──> CLOSING ──close-approve──> ARCHIVED
         ↑                  │                   │                          │
         └──reopen──────────┘（驳回 REJECTED）   └── 仅 ACTIVE/CLOSING 可维护成员
                                                └── 完成任务、成果发布并填写说明后才可申请结项

任务  TODO ──start──> IN_PROGRESS ──submit──> SUBMITTED ──approve──> DONE
        │                    ↑                     │
        │                    └──────start────── RETURNED（退回必须填理由）
        └──cancel──> CANCELED（取消不计入进度）

周报  DRAFT ──submit──> SUBMITTED ──approve──> APPROVED
                       ↑           │
                       └─submit── RETURNED（退回后可修改并重新提交）

预约  PENDING ──approve──> APPROVED ──cancel──> CANCELED
        │                      │
        └──reject──> REJECTED  └──cancel──> CANCELED（取消即释放时段）
```

### 7.2 已知未完成（如实列出）

- 知识库、AI 周报草稿尚未实现。实时通知目前只覆盖资源预约，支持单后端实例，重连后重新查询当前列表，离线期间的弹窗不补发。
- 浏览器自动化覆盖任务、资源和周报共 15 项，使用模拟接口。完整真实服务浏览器流程仍需单独联调。
- Redis 故障期间，登录失败次数由各后端实例单独记录，恢复后以 Redis 计数为准。故障期间的本地计数不会回填。
- 业务状态迁移用乐观锁（`version` 字段），高并发下的重试策略未实现，冲突直接返回 409 由前端提示刷新；资源预约的时段冲突除此之外还加了资源行悲观锁；
- 审计覆盖身份、授权、科研业务、实验室、成果与资源预约主要操作；知识类操作尚未实现。

## 8. 接口文档

启动后端后：

- Swagger UI：`http://localhost:8080/swagger-ui.html`
- OpenAPI JSON：`http://localhost:8080/v3/api-docs`
- 接口清单与错误码：[`docs/design/04-接口设计.md`](docs/design/04-接口设计.md)

控制器共定义 68 个不同的 REST 路径，按请求方法和路径组合计 93 项。下表列出常用接口。完整清单见[接口设计](docs/design/04-接口设计.md)，请求和返回字段见 Swagger。

**认证与自助（6）**

| 方法 | 路径 | 权限 |
| --- | --- | --- |
| POST | `/api/v1/auth/register` | 匿名 |
| POST | `/api/v1/auth/login` | 匿名 |
| POST | `/api/v1/auth/refresh` | 刷新 Cookie |
| POST | `/api/v1/auth/logout` | 已认证 |
| GET | `/api/v1/me` | 已认证 |
| PUT | `/api/v1/me/password` | 已认证（改密后全部会话失效） |

**用户与角色**

| 方法 | 路径 | 权限 |
| --- | --- | --- |
| GET/POST | `/api/v1/admin/users`（GET 支持 `keyword`、`sort`、`page`、`size`） | `user:manage` |
| GET/PATCH/DELETE | `/api/v1/admin/users/{id}` | `user:manage` |
| PATCH | `/api/v1/admin/users/{id}/enabled` | `user:manage` |
| PUT | `/api/v1/admin/users/{id}/roles` | `user:manage` |
| GET/POST | `/api/v1/admin/roles`（GET 支持 `keyword`、`sort`、`page`、`size`） | `role:manage` |
| GET/PATCH/DELETE | `/api/v1/admin/roles/{id}` | `role:manage` |
| PUT | `/api/v1/admin/roles/{id}/permissions` | `role:manage` |
| GET | `/api/v1/admin/permissions` | `role:manage` |
| GET | `/api/v1/admin/audit-events`（`action`、`actorId`、`page`、`size`） | `audit:read` |

**我的实验室**

| 方法 | 路径 | 权限 |
| --- | --- | --- |
| GET | `/api/v1/labs` | `lab:read`（只返回本人所属实验室） |

**项目**

| 方法 | 路径 | 权限 |
| --- | --- | --- |
| GET | `/api/v1/projects`（`labId`、`status`、`keyword`、`sort`、`page`、`size`） | `project:read` |
| POST | `/api/v1/projects` | `project:create` |
| GET | `/api/v1/projects/{id}` | `project:read` |
| PUT / DELETE | `/api/v1/projects/{id}` | `project:update` / `project:delete` |
| POST | `/api/v1/projects/{id}/submit` | `project:submit` |
| POST | `/api/v1/projects/{id}/approve` · `/reject` | `project:approve` |
| POST | `/api/v1/projects/{id}/reopen` | `project:update` |
| POST | `/api/v1/projects/{id}/close-request` | `project:close-request` |
| POST | `/api/v1/projects/{id}/close-approve` · `/close-reject` | `project:close-review` |
| GET / POST | `/api/v1/projects/{id}/members` | `project:read` / `project:member:manage` |
| DELETE | `/api/v1/projects/{id}/members/{userId}` | `project:member:manage` |
| GET | `/api/v1/projects/{id}/reviews` | `project:read` |
| GET | `/api/v1/projects/{id}/permissions` | `project:read` |

**任务（11）**

| 方法 | 路径 | 权限 |
| --- | --- | --- |
| GET | `/api/v1/tasks/mine` | `task:read` |
| GET / POST | `/api/v1/projects/{projectId}/tasks` | `task:read` / `task:create` |
| GET / PUT / DELETE | `/api/v1/tasks/{id}` | `task:read` / `task:update` / `task:delete` |
| POST | `/api/v1/tasks/{id}/start` | `task:start`（仅受派人本人） |
| POST | `/api/v1/tasks/{id}/submit` | `task:submit`（仅受派人本人） |
| POST | `/api/v1/tasks/{id}/review` | `task:review`（不得验收自己提交的任务） |
| POST | `/api/v1/tasks/{id}/cancel` | `task:update` |
| GET | `/api/v1/tasks/{id}/submissions` | `task:read` |

**周报（7）**

| 方法 | 路径 | 权限 |
| --- | --- | --- |
| GET / POST | `/api/v1/projects/{projectId}/reports` | `report:read` / `report:create` |
| GET / PUT / DELETE | `/api/v1/reports/{id}` | `report:read` / `report:update` / `report:delete` |
| POST | `/api/v1/reports/{id}/submit` | `report:submit` |
| POST | `/api/v1/reports/{id}/review` | `report:review`（不得审核自己的周报） |

**资源与预约（10，第三阶段）**

| 方法 | 路径 | 权限 |
| --- | --- | --- |
| GET | `/api/v1/resources`（`labId`、`enabled`、`keyword`、`sort`、`page`、`size`） | `resource:read`（按本人所属实验室收敛） |
| POST | `/api/v1/resources` | `resource:manage`（仅该实验室 PI） |
| GET / PUT | `/api/v1/resources/{id}` | `resource:read` / `resource:manage` |
| PATCH | `/api/v1/resources/{id}/enabled` | `resource:manage` |
| GET | `/api/v1/bookings`（`resourceId`、`labId`、`status`、`from`、`to`、`sort`、`page`、`size`） | `booking:read`（本人预约 + 本人 PI 实验室） |
| POST | `/api/v1/bookings` | `booking:create`（本实验室成员） |
| GET | `/api/v1/bookings/{id}` | `booking:read`（申请人或该实验室 PI） |
| POST | `/api/v1/bookings/{id}/review` | `booking:review`（PI，且不能自审） |
| POST | `/api/v1/bookings/{id}/cancel` | `booking:cancel`（仅申请人本人） |

项目、项目任务、我的任务和资源列表按指定字段排序，同值时按同方向的唯一 ID 排序。周报列表另返回 `archived` 和当前页可审批的 `reviewableIds`。项目负责人审核成员周报，实验室 PI 审核负责人周报，禁止自审。

预约列表默认按 `startAt` 升序排列。主排序字段相同时，按相同方向的 `id` 排序，确保翻页顺序稳定。
时间筛选返回与 `[from, to)` 相交的预约，两端均可省略。若同时传入两端，`from` 必须早于 `to`，否则返回 HTTP 400（`VALIDATION_FAILED`）。

**实验室、成果和附件**

- 实验室：`GET/POST /labs`、`GET /labs/administration`、`GET /labs/managed`、`PATCH /labs/{id}/pi`、`DELETE /labs/{id}/pi/{userId}`、`GET/PUT/DELETE /labs/{id}/members[/{userId}]`。按平台能力与实验室 PI 关系共同校验。
- 成果：`GET/POST /projects/{id}/artifacts`、`GET/PATCH/DELETE /artifacts/{id}`、`POST /artifacts/{id}/submit`、`POST /artifacts/{id}/review`。
- 成果附件：先 `POST /attachments` 登记，再 `PUT /attachments/{id}/content` 上传；`GET /attachments/{id}/content` 下载。任务交付附件通过 `/tasks/{id}/attachments` 暂存并在提交时绑定快照。
- 任务交付时，`attachmentIds` 应包含本次全部有效暂存附件。若其他窗口新增附件或仍在上传，提交返回 409。点击“刷新附件”会保留正文，核对文件后再提交。移除不需要的文件请使用“移除”按钮。校验或存储失败时系统释放上传名额，并排队清理可能残留的对象。进程中断遗留的预登记由定时任务在一小时到期后回收。

统一返回：`{code, message, data, traceId}`；分页：`{items, total, page, size}`；排序：`sort=field[,asc|desc]`（白名单字段，非法值 400）；登录失败过多或频繁请求返回 429；状态机非法迁移与乐观锁冲突均为 409，用 `code` 区分（`INVALID_STATE_TRANSITION` / `VERSION_CONFLICT`）。

> 权限码只解决"能不能做"，"在哪个范围内做"由应用服务判定：项目类接口按 `project_members` 校验成员关系，审批类接口按 `lab_members` 校验 PI 关系，任务/周报类接口先按 `taskId`/`reportId` 反查所属项目再校验，**避免只改 URL 里的 id 就能读到别人的数据**。

## 9. 本地运行

此前在 Windows 上从 `ccdd4d6` 的干净源码和空数据目录启动，约 67 秒后可用 Chrome 登录并查看资源。本次使用已缓存的 Maven 依赖、JDK 17 和 Node.js 24，前端执行 `npm ci --prefer-offline`。首次联网下载依赖所需时间取决于网络。

**Windows 快速启动**  安装下表中的 JDK 与 Node.js 后，双击根目录的 [start-labflow.cmd](start-labflow.cmd)。首次运行会安装前端依赖，后端就绪后自动打开 [登录页](http://localhost:5173)。保留两个窗口，用完后分别按 `Ctrl+C`。若 8080 或 5173 已被占用，先停止旧服务。

登录页展开「选择演示身份」，点选角色即可填入初始账号和密码。建议先选项目负责人，按[演示脚本](docs/演示脚本.md)切换角色。如已改密，请改填自己的密码。

开发模式默认将任务和成果附件保存在 `backend/data/attachments/`，使用原有授权下载接口。请将附件与 H2 数据库一起备份。填写 MinIO 连接参数后不会再使用本地目录，已有文件不会自动迁移。Compose 仍使用独立的 PostgreSQL 和 MinIO 数据卷。

### 9.1 环境要求

| 依赖 | 版本 | 说明 |
| --- | --- | --- |
| JDK | 17+ | `java -version` 确认 |
| Node.js | 20+ | `node -v` 确认 |
| 数据库 | **无需安装** | 默认使用 H2 文件库，数据落在 `backend/data/labflow.mv.db`；生产 PostgreSQL 已由集成测试验证 |

> 若使用 PostgreSQL：把 profile 切到 `prod` 并设置 `DB_URL/DB_USER/DB_PASSWORD`，Flyway 会自动按版本执行迁移脚本。

### 9.2 启动后端

```bash
cd backend
# Windows
mvnw.cmd spring-boot:run
# macOS / Linux
./mvnw spring-boot:run
```

首次启动会自动下载依赖并执行 Flyway 迁移，日志出现 `Started LabFlowApplication` 即成功。
默认端口 8080；如需修改：`--server.port=8081` 或设置环境变量 `SERVER_PORT`。

健康检查：`curl http://localhost:8080/actuator/health` → `{"status":"UP"}`

### 9.3 启动前端

```bash
cd frontend
npm ci
npm run dev
```

打开 `http://localhost:5173`，用下方演示账号登录。Vite 已将 `/api` 代理到 `http://127.0.0.1:8080`。

### 9.4 生产配置（密钥）

```bash
cp .env.example .env      # 按需填写
export JWT_SIGNING_KEY="$(openssl rand -base64 48)"   # 生产必须固定且保密
```

未设置 `JWT_SIGNING_KEY` 时后端会生成本次启动专用的随机密钥（重启后旧令牌失效），仅适用于本地开发。
数据库、Redis、MinIO 等配置项见 `.env.example`，**任何真实密钥都不得提交到仓库**。

### 9.5 Docker Compose 本地演示

首次启动时，Docker Compose 构建前后端镜像、启动 PostgreSQL 和 MinIO，并由后端执行数据库迁移。数据库和附件保存在命名卷中。服务清单见 [compose.yaml](compose.yaml)，映射的端口仅绑定本机。

```bash
# 首次使用：复制配置模板（已有 .env 时不要覆盖），自行生成并填入随机密钥与数据库密码
cp .env.example .env
docker compose up -d --build
# 浏览 http://localhost:8080，健康检查 http://localhost:8080/actuator/health
docker compose logs -f
docker compose down
```

Compose 默认把邮件投递到 [Mailpit 本地收件箱](http://127.0.0.1:8025)，直接启动后端时邮件默认关闭。使用演示账号申请预约后等待几秒，检查 PI 收件箱。审批后再检查申请人的结果邮件。[复验步骤和配置](docs/SMTP邮件通知.md)包括任务通知与停机重试。

`.env` 中至少设置 `DB_PASSWORD`、`JWT_SIGNING_KEY`、`MINIO_ACCESS_KEY` 和 `MINIO_SECRET_KEY`，不要使用模板中的占位值；可选设置 `LABFLOW_PORT`。`docker compose down` 不删除数据库或对象存储卷。MinIO 首次上传时自动创建私有桶；外接桶必须无 bucket policy 且凭据有读取策略及对象读写权限，否则上传与下载将拒绝。官方旧镜像目前无法匿名拉取，演示配置使用与原镜像摘要一致的备份并固定摘要。**这套配置只用于本地 HTTP 演示**：它关闭了 Cookie Secure，并会导入公开的演示账号；不能直接用于公网部署。公网环境需要先替换演示账号、配置 HTTPS、设置安全 Cookie 并限制访问。

#### Redis 配置与行为

Compose 默认启用内网 Redis 7.4，仅保存临时数据，不向宿主机开放端口。可选设置 `LABFLOW_REDIS_PASSWORD`。直接运行后端时默认关闭 Redis。连接本机实例时设置 `LABFLOW_REDIS_ENABLED=true`，默认地址为 `127.0.0.1:6379`。连接参数见 `.env.example`。同一数据库的多个实例共用 `LABFLOW_REDIS_PREFIX`，不同数据库分别设置。

- 资源目录每次先查实验室成员关系，再按可见实验室、筛选、排序和分页匹配缓存。有效期 60 秒，登记、修改和启停资源在事务提交后让旧缓存失效。预约冲突与审批始终查数据库。
- Redis 断开时目录直接查库。写入期间失效失败的实例会在下次读取时重试。其他实例可能在旧缓存过期前显示旧目录。
- 登录限流按规范化用户名与来源 IP 的摘要计数。默认窗口从首次失败起计算 10 分钟，累计失败 5 次后返回 HTTP 429，成功登录清零。可通过 `LABFLOW_LOGIN_MAX_FAILURES` 和 `LABFLOW_LOGIN_WINDOW` 调整。

### 9.6 重置本地数据

停止后端后删除 `backend/data/` 目录，再次启动即按迁移脚本重建。

### 9.7 期末交付脚本（任务书 4.4）

按 9.2 或 9.5 运行时，后端会自动执行 [Flyway 迁移](backend/src/main/resources/db/migration)，请跳过本节。单独验收 SQL 时，准备一个全新的 PostgreSQL 空库 `labflow_demo`，使用有建表权限的账号，从仓库根目录执行以下命令。

```sh
psql -X -v ON_ERROR_STOP=1 --single-transaction -d labflow_demo -f sql/schema.sql -f sql/data.sql
```

[`schema.sql`](sql/schema.sql) 创建 24 张表及约束和索引，含 V11 的用户软删除字段。[`data.sql`](sql/data.sql) 写入 4 个角色、49 个权限、5 个演示账号、2 个实验室和 1 台演示工作站。两个脚本按顺序仅执行一次，任一语句失败时上述命令回滚整个事务。

若需让后端连接这个手工初始化的演示库，设置 `SPRING_PROFILES_ACTIVE=prod`、`DB_URL=jdbc:postgresql://localhost:5432/labflow_demo`、`DB_USER` 和 `DB_PASSWORD`，按 9.4 配置密钥，并仅为本次后端进程设置 `SPRING_FLYWAY_ENABLED=false`。手工脚本不写 Flyway 版本历史，日常升级请使用由 Flyway 初始化的数据库。

维护者变更迁移后，运行 `python scripts/export_sql.py` 重新生成交付文件，运行 `python scripts/export_sql.py --check` 核对是否一致。新增版本需在脚本中指定其建表或数据部分。

## 10. 演示账号

旧版升级请重启后端。V9 为管理员、PI 和项目负责人的演示登录名去掉 `_demo` 后缀，保留用户 ID、密码、权限和业务关系。若同名账号已存在，唯一约束会阻止迁移。请先备份并由维护者处理重名，不要删除数据库或修改历史迁移。

| 用户名 | 密码 | 角色 | 用途 |
| --- | --- | --- | --- |
| `admin` | `Labflow@2026` | SYS_ADMIN | 用户/角色/权限管理、动态授权演示（无科研数据权限） |
| `pi` | `Labflow@2026` | PI | 实验室 A 负责人：立项/结项审批、周报审核 |
| `leader` | `Labflow@2026` | PROJECT_LEADER | 实验室 A 项目负责人：建项目、分派任务、验收 |
| `researcher_a` | `Labflow@2026` | RESEARCHER | 实验室 A 科研人员：承接任务、写周报 |
| `researcher_b` | `Labflow@2026` | RESEARCHER | 实验室 B，跨实验室越权负例对照 |

账号均为**虚构演示数据**，密码以 BCrypt 哈希存储于种子脚本，禁止用于生产环境。

> 演示时触发限流后请等待窗口过期。Redis 启用时，重启后端不会清除共享计数。

## 11. 测试说明

### 11.1 一键运行

```bash
cd backend
./mvnw clean verify  # Windows PowerShell 使用 .\mvnw.cmd clean verify
```

端到端冒烟会写入数据。请先用临时开发数据库启动后端，参见[隔离运行方法](docs/testing.md#资源预约真实-http-冒烟)。

```bash
python scripts/e2e_smoke.py  # 在仓库根目录的另一个终端运行
```

### 11.2 验收结果

从 [main 的 6b741df](https://github.com/1-Vast/Research-Laboratories/commit/6b741df11baea0b480561a6ed62dc2448ebacaf9) 导出源码，在 JDK 17 上复验。后端 **399 项全部通过**，含 11 项 PostgreSQL 集成测试，零跳过。覆盖注册重名、登录成功与失败、退出后旧凭证 401、无权限 403、跨项目数据隔离、非法状态跳转和并发写入。前端生产构建通过。独立运行的 166 项 HTTP 检查和 15 项模拟接口浏览器测试均通过。

| JaCoCo 行覆盖率 | 已覆盖行 | 总行数 | 比例 |
| --- | ---: | ---: | ---: |
| 全部计入统计的类 | 3748 | 3989 | **93.96%** |
| 两个 application 包中 11 个 Service 类 | 1045 | 1096 | **95.35%** |

下图为本次 JaCoCo 报告首页。总行数为 3989，未覆盖 241 行。按 Lines 列及其左侧的 Missed 列计算，行覆盖率为 (3989 − 241) ÷ 3989。复现后可打开 `backend/target/site/jacoco/index.html`。

![6b741df 的 JaCoCo 报告首页](docs/assets/jacoco-6b741df.png)

[测试清单、复验方法及日志说明](docs/testing.md) · [主分支三项 CI](https://github.com/1-Vast/Research-Laboratories/actions/runs/50238437952)

## 12. 附加分申请（如实说明）

核心要求达标后，可结合下表和实际演示申请附加分；未验证的项目暂不按已得分计。具体证据和待补材料见 [任务书与附加分核对](docs/任务书与附加分核对.md)。

| 附加项 | 当前状态 | 证据 / 说明 |
| --- | --- | --- |
| 架构升级（DDD）+2 | **已具备** | 两个业务模块均按 `interfaces → application → domain ← infrastructure` 分层；领域层零 Spring 依赖（`Project`/`Task`/`Report` 为纯 POJO，可脱离容器单测）；跨模块只读访问通过端口（`LabScopeRepository`、`UserDirectory`）而非直接依赖对方实体 |
| 安全增强 +1 | **已实现，申请** | ① 刷新令牌一次性轮换 + 重放检测吊销；② 登录失败限流 5 次/10 分钟 → 429；③ Cookie 接口来源校验；④ 退出登录服务端吊销会话，旧令牌立即 401；⑤ JWT 不携带权限，每次请求重载，改权限即时生效；⑥ **三层授权**（角色能力 + 实验室作用域 + 项目成员归属），任务/周报接口按 id 反查归属，防水平越权；⑦ 自审拦截（负责人不能批自己的项目、不能验收自己提交的任务、不能审核自己的周报）；⑧ 审计脱敏且按作用域收敛（PI 只看与自己相关的记录） |
| 自动化测试进阶 +1 | **部分申请** | CI 运行后端测试、前端构建和 Compose 启动冒烟。另有 166 项 HTTP 检查和 15 项模拟接口浏览器回归，浏览器全流程测试尚未接入 CI。 |
| WebSocket 实时通知（最多 +2） | 已实现预约通知 | `BookingSocket` 与 `frontend/src/stores/bookingEvents.ts`。验证申请、审批、取消和多 PI 同步，见[演示步骤](docs/演示脚本.md#预约实时通知)。 |
| 外部系统（MinIO/SMTP）+0.5～1.5 | 已实现，待评定 | MinIO 私有附件与授权下载、SMTP 预约和任务提醒、持久化重试、Mailpit 本地收件 |
| AI 集成 +1 | 未开始 | 第三阶段：后端适配器 + 授权数据 + 来源校验 |
| Redis +0.5 | 已实现两种用途，待评定 | 资源目录缓存与登录失败限流，见 `RedisIntegrationIT` |
| 部署 +0.5 | 已提供本地 Compose，验证结果以 CI 为准 | [服务配置](compose.yaml)与 [CI 构建和启动冒烟](https://github.com/1-Vast/Research-Laboratories/actions/workflows/ci.yml) |
| 无障碍 +0.5 | 部分（表单 label、焦点样式、状态用文字而非仅颜色区分） | 第三阶段：键盘全流程与读屏检查 |

> 未列出的项视为不申请；最终分值以教师评定为准。

## 13. 第三方代码声明

本项目**未使用** RuoYi、JeecgBoot、Pig 等全栈后台脚手架，权限、登录与业务代码均为自行实现。

使用到的开源库（均为依赖形式引入，未修改源码）：

| 库 | 版本 | 用途 | 许可证 |
| --- | --- | --- | --- |
| Spring Boot / Spring Security / Spring Data JPA | 3.4.13 | Web 框架、认证授权、持久化 | Apache-2.0 |
| JJWT | 0.12.6 | JWT 签发与校验 | Apache-2.0 |
| Flyway | 10.x | 数据库版本迁移 | Apache-2.0 |
| springdoc-openapi | 2.8.13 | 接口文档 | Apache-2.0 |
| H2 Database | 2.x | 本地开发数据库 | MPL-2.0 / EPL-1.0 |
| PostgreSQL JDBC | 42.x | 生产数据库驱动 | BSD-2-Clause |
| Vue / Vue Router / Vite / Axios | 见 package-lock.json | 前端框架与构建 | MIT |
| JUnit 5 / Mockito / AssertJ / JaCoCo | 见 pom.xml | 测试与覆盖率 | EPL-2.0 / MIT / Apache-2.0 |

参考设计（未复制代码）：项目书第 13–18 节的 DDD 分层与表结构设计。

## 14. AI 使用说明与核心 Prompt

- DeepSeek Harness（`deepseek-flash`）参与早期设计、认证、RBAC、科研流程、前端和测试。Codex 参与资源预约、实验室、附件、通知、缓存、邮件、验收修复、自动化验证及文档整理。
- [AI 使用记录](docs/prompts.md)区分了留存的原始指令、项目书模板和通过日志与代码差异核实的修正。项目、任务和周报初期的完整逐字对话及个人手工编辑明细未在仓库中找到。
- 每位成员需核对负责模块的权限、事务和测试结果，并能解释自己提交的代码。

---

## 目录结构

```text
.
├── backend/                 Spring Boot 后端（DDD 模块化单体）
│   ├── src/main/java/com/labflow/{shared,identity,research}
│   ├── src/main/resources/{application*.yml, db/migration/*.sql}
│   └── src/test/java/com/labflow/**          后端单元与集成测试
├── frontend/                Vue 3 + TypeScript 前端（11 个页面）
│   └── src/{api,views,components,router,stores,utils}
├── docs/
│   ├── design/              初步设计（总览、架构、数据库、权限、接口、计划）
│   ├── assets/              架构图、覆盖率摘要
│   ├── 演示脚本.md          答辩演示流程、负例与讲解要点
│   ├── testing.md           测试清单与结果
│   └── prompts.md           AI 使用记录与核心 prompt
├── log/                     项目进展日志（按日期归档、里程碑状态、决策与证据）
├── .github/workflows/       CI：后端 verify（含覆盖率门禁）+ 前端构建
├── scripts/                 文档配图生成 + e2e_smoke.py（真实 HTTP 端到端冒烟）
├── .env.example             环境变量模板（无真实密钥）
└── README.md
```

## 开发约定

- 分支：`main` 为稳定分支，功能开发使用 `feat/xxx`；2 人组通过 Pull Request 合并并互相 review。
- 提交信息：`feat(backend): ...`、`feat(rbac): ...`、`fix(auth): ...`、`test(...)`、`docs: ...`，禁止 `update`/`fix`/`111`。
- 禁止提交：`node_modules/`、`target/`、`dist/`、`data/`、`.env`、IDE 配置与任何真实密钥。
