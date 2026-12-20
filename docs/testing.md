# 测试说明

## 1. 一键运行

```bash
cd backend
# Windows
mvnw.cmd verify
# macOS / Linux
./mvnw verify
```

`verify` 会依次执行测试、生成 JaCoCo 报告并执行**覆盖率门禁**（整体行覆盖率 ≥ 85%，`identity.application` 包 ≥ 80%，不达标即失败）。
报告位置：`target/site/jacoco/index.html`。

> 本机验证使用 JDK 17 + Maven 3.9.11；CI 使用 GitHub Actions（Ubuntu + Temurin 17），每次推送自动执行同一命令。
> 测试使用 H2 内存库并执行**真实 Flyway 迁移脚本**，因此同时验证了 DDL 与种子数据的可用性。

## 交付版本 6b741df

从主分支合并提交 `6b741df` 直接导出源码，在 Windows、JDK 17 和已缓存依赖的环境运行 `mvnw.cmd -o -ntp -B clean verify`。耗时 4 分 55 秒，399 项全部通过，其中 11 项使用 PostgreSQL。失败、错误、跳过均为 0。

| JaCoCo 行覆盖率 | 已覆盖 | 总行数 | 比例 |
| --- | ---: | ---: | ---: |
| 全部纳入统计的类 | 3748 | 3989 | 93.96% |
| 11 个 Service 类 | 1045 | 1096 | 95.35% |

[查看 JaCoCo 首页](assets/jacoco-6b741df.png)时，使用 Lines 和它左侧的 Missed 列计算。首页显示未覆盖 241 行。全部数字以 `jacoco.xml` 的 LINE 计数器为准。

### PR #23 用户删除回归

[复审提交 e8fff1e](https://github.com/1-Vast/Research-Laboratories/pull/23#pullrequestreview-6405624269) 与合并提交的文件树一致。复审人额外运行了一个临时复现用例，其本机共 400 项。仓库自带的测试共 399 项。

- `ProjectApiTest` 覆盖五种未归档状态下删除负责人返回 409。草稿负责人原会话、实验室和项目成员资格仍有效，重新登录后可以提交草稿。仅负责归档项目的用户和普通成员可以删除，保留历史关联。
- `LabManagementApiTest` 覆盖唯一 PI、多 PI 和跨实验室任命。撤销全部任命后可删除账号。
- `PostgresApiTest` 验证并发立项会等待删除事务。删除提交后，立项失败且不留下项目记录。

### 独立检查

以下检查单独执行，不计入后端 399 项。本轮在干净导出的 `6b741df` 上运行前端 `npm ci --prefer-offline`、`npm run build`、浏览器回归和临时 H2 上的四组 HTTP 检查。使用 `python scripts/export_sql.py --check` 核对交付 SQL。表中其他轮次单独标明。

| 独立验证 | 结果 | 证据 |
| --- | --- | --- |
| 真实 HTTP 与临时 H2 | 166 项通过 | `scripts/` 下 `e2e_smoke.py` 76 项、`resource_e2e_smoke.py` 28 项、`lab_e2e_smoke.py` 31 项、`artifact_e2e_smoke.py` 31 项。只在隔离数据和存储上运行 |
| 手工建库 | PostgreSQL 主流程 76 项通过 | 在同一文件树的 `e8fff1e` 上按顺序执行 `sql/schema.sql`、`sql/data.sql` 后启动后端，验证草稿负责人和 PI 删除返回 409、普通成员删除成功，再运行 `e2e_smoke.py`。此前在 `ccdd4d6` 上还对照了 H2 与 PostgreSQL 的 Flyway 初始化结果 |
| 分页（`ccdd4d6`） | 每组 60 个不同 ID | H2 和 PostgreSQL 各测试我的任务、项目任务、资源、项目，固定数据后以 10 条为一页读取 6 页，与一次取全的结果比较 |
| Chrome 模拟接口 | 15 项通过 | 前端生产构建，覆盖任务、资源、自审、归档、退回意见及审批按钮 |
| Chrome 连接真实后端（`ccdd4d6`） | 定向联调通过 | 受限角色可读授权资源。项目负责人审批成员周报，PI 审批负责人周报。PI 直接审批成员周报返回 403 |

浏览器回归需先启动前端，安装 Python Playwright 及 Chromium，然后在仓库根目录执行 `python -m unittest discover -s scripts -p "*browser_test.py" -v`。可通过 `LABFLOW_UI_URL` 指定前端地址，使用本机 Chrome 时设置 `PLAYWRIGHT_CHANNEL=chrome`。

### 本轮后端测试明细与日志

本地测试日志保留了 4 条临时 PostgreSQL 关闭后的定时清理连接错误，涉及 `ArtifactCleanup` 与 `TaskAttachmentCleanup`。这组日志在修复前也出现过，未触发断言失败，测试环境的任务关闭顺序仍需单独排查。

<details>
<summary>展开查看 11 个 Service 类的行覆盖率</summary>

统计来源为 `backend/target/site/jacoco/jacoco.xml`。选取 `identity/application` 和 `research/application` 包下类名以 `Service` 结尾的类，按覆盖行数和总行数汇总。

| 类 | 覆盖行 | 总行数 | 行覆盖率 |
| --- | ---: | ---: | ---: |
| `ArtifactService` | 136 | 150 | 90.67% |
| `AuthService` | 96 | 101 | 95.05% |
| `BookingService` | 69 | 72 | 95.83% |
| `LabManagementService` | 79 | 84 | 94.05% |
| `ProjectScopeService` | 21 | 22 | 95.45% |
| `ProjectService` | 158 | 158 | 100.00% |
| `ReportService` | 122 | 123 | 99.19% |
| `ResourceService` | 58 | 61 | 95.08% |
| `RoleAdminService` | 40 | 45 | 88.89% |
| `TaskService` | 179 | 187 | 95.72% |
| `UserAdminService` | 87 | 93 | 93.55% |
| **合计** | **1045** | **1096** | **95.35%** |

</details>

<details>
<summary>展开查看本次 Surefire 各测试类的用例数</summary>

| 测试类 | 用例数 |
| --- | ---: |
| `AccessTokenAuthenticatorTest` | 5 |
| `AdminApiTest` | 12 |
| `ArtifactApiTest` | 3 |
| `ArtifactStorageTest` | 7 |
| `AuthApiTest` | 15 |
| `AuthRefreshConcurrencyTest` | 2 |
| `AuthServiceTest` | 8 |
| `BookingApiTest` | 16 |
| `BookingConcurrencyTest` | 3 |
| `BookingSocketTest` | 4 |
| `BookingWindowTest` | 8 |
| `CompositeKeyTest` | 2 |
| `JwtServiceTest` | 6 |
| `LabManagementApiTest` | 5 |
| `LabMembershipRevocationApiTest` | 2 |
| `LocalArtifactStorageTest` | 3 |
| `LoginThrottleTest` | 8 |
| `MailDeliveryTest` | 7 |
| `MailRecipientsTest` | 4 |
| `PasswordChangeApiTest` | 8 |
| `PasswordPolicyTest` | 6 |
| `PostgresApiTest` | 11 |
| `ProjectApiTest` | 22 |
| `ProjectServiceTest` | 34 |
| `ProjectTest` | 13 |
| `RbacApiTest` | 14 |
| `RedisConfigTest` | 3 |
| `ReportApiTest` | 15 |
| `ReportServiceTest` | 23 |
| `ReportTest` | 11 |
| `ResearchWebMapperTest` | 3 |
| `ResearchWriteConcurrencyTest` | 5 |
| `ResourceApiTest` | 7 |
| `ResourceBookingTest` | 11 |
| `ResourcePageCacheTest` | 7 |
| `SecurityHardeningApiTest` | 10 |
| `SmtpSenderTest` | 2 |
| `SortSpecTest` | 5 |
| `StablePaginationTest` | 1 |
| `TaskApiTest` | 22 |
| `TaskServiceTest` | 26 |
| `TaskTest` | 12 |
| `UserDomainTest` | 8 |
| **合计** | **399** |

</details>

### 历史记录 · ccdd4d6 干净启动与重启计时

使用 `git archive ccdd4d6` 导出源码，初始无构建目录、node_modules 或 H2 数据文件。Windows 本机已有 JDK 17、Node.js 24 和 Maven 依赖缓存。前端执行 `npm ci --prefer-offline`、`npm run dev`，后端执行 `mvnw.cmd -o spring-boot:run`。服务仅监听本机。

| 从导出开始计时 | 检查结果 |
| ---: | --- |
| 12.1 秒 | Vite 就绪 |
| 60.9 秒 | 后端健康检查通过 |
| 62.7 秒 | Swagger UI 可访问，OpenAPI 返回 68 条路径、93 项操作 |
| 67.2 秒 | Chrome 以 PI 登录并看到实验室 A 工作站 |
| 68.2 秒 | 注册 201、重复注册 409、无权限 403、退出后旧凭证 401 |
| 97.6 秒 | 后端重启后仍可登录新注册的账号，权限及退出验证再次通过 |

本次按手动启动路线验证，未测试首次下载全部依赖的耗时。认证请求通过 Vite 代理发往真实后端。演示文档中的 PowerShell 代码块另做了静态语法检查。

## SMTP 邮件验证

在 SMTP 分支使用 JDK 17 运行 `mvnw.cmd -B -ntp clean verify`，368 项通过，零跳过，行覆盖率 93.18%（3550/3810）。身份及科研模块 `application` 包的 `*Service` 类合计 93.93%（990/1054）。测试使用本机回环地址的 GreenMail，覆盖预约、任务、事务回滚、幂等、并发领取、旧事件、权限撤销和失败重试。另用 Mailpit 1.35.1 验证断连后重启应用再收件，详见 [SMTP 邮件通知](SMTP邮件通知.md)。

## 2. 测试结果（第二阶段历史基线）

2026-12-14 使用 JDK 17 执行 `mvnw.cmd -B -ntp clean verify`，352 个用例通过，零跳过。整体行覆盖率 93.17%（3409/3659），身份与科研 `application` 包中 11 个 `*Service` 类合计 93.82%（986/1051），覆盖率门禁通过。

资源预约回归已在隔离库的 Edge 桌面窗口和 390 × 844 视口验证。复验时用同时属于两个实验室的账号，打开预约表单后切换实验室，再延迟返回旧实验室的资源和预约请求，确认旧表单关闭、旧结果不覆盖当前列表。先尝试已过去的时间，再在已有 12 条预约的第二页提交一条开始时间更早的未来预约，确认页面定位到首页对应编号，且审批后状态实时更新。接口另验证开始时间已过、结束时间仍在未来的请求返回 400。

`BookingSocketTest` 在随机端口打开真实 WebSocket，验证匿名及无权握手、跨实验室隔离、审批结果与取消提醒、事务回滚以及退出后的会话吊销。用例验证同一账号的两个连接以及同实验室其他 PI 收到刷新消息，撤销 PI 任命后不再收到消息。

在独立 H2 库使用四个 Edge 会话复验。实验室 A 的两位 PI 分别批准和驳回，另一端自动更新列表并移除审批按钮，只有申请人收到结果提示。刻意丢弃一次刷新消息后，重复审批返回 409，页面重新加载最新记录。取消预约时两位 PI 均收到提醒，实验室 B 的 PI 全程没有收到消息。复验步骤见[演示脚本](演示脚本.md#预约实时通知)。

下表保留第二阶段 258 个用例的历史基线。

| 指标 | 数值 |
| --- | --- |
| 有效用例数 | **258** |
| 失败 / 错误 | 0 |
| 接口级（MockMvc + 真实过滤器链）用例 | 93（身份 54 + 科研 39） |
| 真实 PostgreSQL 集成用例 | 6（临时拉起的 PostgreSQL 16，执行与生产相同的 Flyway 迁移） |
| 领域 / 服务 / 工具单元用例 | 159（身份 42 + 科研领域 36 + 科研服务 76 + 复合主键/映射 5） |
| 整体行覆盖率 | **92.8%**（2154/2321 行） |
| 覆盖率门禁 | JaCoCo `check`：整体 ≥ 85% —— 满足 |
| 端到端冒烟 | 真实 HTTP + 真实 PostgreSQL，19 组 72 项断言全通过 |

**用例分布**

| 测试类 | 用例数 | 层次 |
| --- | --- | --- |
| `AuthApiTest` / `RbacApiTest` / `SecurityHardeningApiTest` / `AdminApiTest` / `PasswordChangeApiTest` | 14 / 14 / 10 / 9 / 7 | 身份接口 |
| `ProjectApiTest` / `TaskApiTest` / `ReportApiTest` | 15 / 13 / 11 | 科研接口 |
| `PostgresApiTest` | 6 | 真实 PostgreSQL |
| `ProjectServiceTest` / `TaskServiceTest` / `ReportServiceTest` | 31 / 23 / 22 | 科研应用服务 |
| `ProjectTest` / `TaskTest` / `ReportTest` | 13 / 12 / 11 | 科研领域状态机 |
| `AuthServiceTest` / `AccessTokenAuthenticatorTest` / `LoginThrottleTest` / `JwtServiceTest` / `PasswordPolicyTest` / `UserDomainTest` / `SortSpecTest` | 8 / 5 / 5 / 6 / 6 / 7 / 5 | 身份与共享工具 |
| `CompositeKeyTest` / `ResearchWebMapperTest` | 2 / 3 | 复合主键与 VO 映射 |

![覆盖率摘要](assets/coverage-summary.png)

## 3. 第二阶段用例明细（历史记录）

### 3.1 认证接口 `AuthApiTest`（14）

| # | 场景 | 关键断言 |
| --- | --- | --- |
| 1 | 注册成功 | 201；默认 `RESEARCHER`；响应无 `password`/`passwordHash`；traceId 非空 |
| 2 | 注册重名 | 409 `DUPLICATE_USERNAME` |
| 3 | 用户名大小写归一化 | 大写重名同样 409 |
| 4 | 弱密码（长度不足） | 400 `VALIDATION_FAILED` |
| 5 | 弱密码（无数字） | 400，提示「密码必须同时包含字母和数字」 |
| 6 | 非法用户名 | 400 且返回字段级错误 |
| 7 | 登录成功 | 200；access token；HttpOnly `labflow_refresh`；权限含 `report:create` |
| 8 | 密码错误 | 401 `INVALID_CREDENTIALS`，提示统一 |
| 9 | 用户不存在 | 与密码错误完全一致 |
| 10 | 未携带令牌 | 401 `UNAUTHENTICATED` |
| 11 | 伪造令牌 | 401 `TOKEN_INVALID` |
| 12 | 当前用户 | 200，返回角色、权限、授权版本 |
| 13 | **退出后旧令牌** | 204；同一令牌再访问 `/me` → 401 `SESSION_REVOKED` |
| 14 | **刷新轮换与重放** | 刷新成功；旧刷新令牌重放 → 401 且会话吊销 |

### 3.2 RBAC 接口 `RbacApiTest`（14）

| # | 场景 | 关键断言 |
| --- | --- | --- |
| 1 | 普通用户调用 `/admin/**` | 403（users / roles / permissions） |
| 2 | 管理员分页 + 关键字筛选 | total 正确、page/size 回显 |
| 3 | 管理员创建用户并分配角色 | 201；新用户可登录且角色为 `PI` |
| 4 | 替换用户角色集合 | 200，角色数为 2 |
| 5 | 分配未知角色 | 400 `VALIDATION_FAILED` |
| 6 | **禁用账号** | 已有令牌立即 401；再登录统一失败提示 |
| 7 | **最后一个管理员** | 禁用自己 → 409 `LAST_ADMIN_PROTECTED` |
| 8 | **动态权限生效** | 新角色 0 权限 → 授予 → 同一令牌下一次请求可见 |
| 9 | 内置角色删除 | 409 `PROTECTED_ROLE` |
| 10 | 被引用角色删除 | 409 `ROLE_IN_USE` |
| 11 | 角色编码重复 | 409 `DUPLICATE_ROLE_CODE` |
| 12 | 权限目录 | ≥ 40 条，含 `project:approve`、`task:review` |
| 13 | 参数校验 | 400 且字段级错误 |
| 14 | 未知路径 | 404 `NOT_FOUND`（不是 500） |

### 3.3 安全加固 `SecurityHardeningApiTest`（10）

| # | 场景 | 关键断言 |
| --- | --- | --- |
| 1 | 连续失败达到阈值 | 第 6 次返回 429 `RATE_LIMITED`；此后正确口令也先拒绝 |
| 2 | 成功登录清零 | 4 次失败 + 成功 + 1 次失败仍为 401（未触发 429） |
| 3 | 刷新接口来源校验 | 跨站 `Origin` 被 CORS 拒绝；伪造 `Referer` 返回 403 `FORBIDDEN`；令牌未被消耗 |
| 4 | 退出接口来源校验 | 恶意来源 403，令牌仍然有效 |
| 5 | 数据库控制台 | 非 dev profile 下 `/h2-console` 返回 401 |
| 6 | **越权留痕** | 403 后审计含 `security.access.denied`，actorId 为越权用户 |
| 7 | **登录失败留痕** | 审计含 `auth.login.failed`，metadata 指向尝试的用户名 |
| 8 | 审计作用域 | PI 只能看到本人记录（actorId 全为自己） |
| 9 | 审计权限 | 无 `audit:read` 的用户访问审计 → 403 |
| 10 | 缺 Cookie 刷新 | 来源合法但仍返回 401 `TOKEN_INVALID` |

### 3.4 管理接口维护 `AdminApiTest`（9）

| # | 场景 | 关键断言 |
| --- | --- | --- |
| 1 | 用户列表降序排序 | 结果按用户名降序 |
| 2 | 角色列表升序排序 | 结果按角色码升序 |
| 3 | 非白名单排序字段 | 400 `VALIDATION_FAILED`（拒绝 `passwordHash`） |
| 4 | 非法排序方向 | 400 |
| 5 | 分页边界 | `page=0`、`size=101` 均 400 |
| 6 | 修改用户资料 | 200，昵称与邮箱更新 |
| 7 | 逻辑删除用户 | 204；旧令牌 401；无法再登录 |
| 8 | 角色改名规则 | 自定义角色可改名；内置角色 409 `PROTECTED_ROLE` |
| 9 | 管理员角色权限保护 | 移除 `user:manage`/`role:manage` → 409 |

### 3.5 自助改密 `PasswordChangeApiTest`（7）

| # | 场景 | 关键断言 |
| --- | --- | --- |
| 1 | 改密成功 | 204；旧 access token 立即 401；旧密码登录 401；新密码登录 200 |
| 2 | 旧密码错误 | 400「当前密码不正确」；原密码仍可登录 |
| 3 | 新密码过弱 | 400「密码必须同时包含字母和数字」；密码未变 |
| 4 | 新旧密码相同 | 400「新密码不能与当前密码相同」 |
| 5 | 字段缺失/过短 | 400 且返回字段级错误 |
| 6 | 未认证调用 | 401 |
| 7 | 审计留痕 | `auth.password.change` 可按动作检索到，actorId 为本人 |

### 3.6 PostgreSQL 集成 `PostgresApiTest`（6）

| # | 场景 | 关键断言 |
| --- | --- | --- |
| 1 | 运行环境确认 | `select version()` 含 PostgreSQL，当前库为 postgres |
| 2 | Flyway 建表 | **17 张业务表** + `flyway_schema_history`（≥3 条迁移记录）；4 角色 / 49 权限 / 5 演示账号 / 2 实验室；7 张科研表初始为空 |
| 3 | 认证闭环 | 登录 → `/me` → 退出 204 → 旧令牌 401；会话 `revoked_at` 落库 |
| 4 | 唯一约束 | 重复用户名 409，数据库中只有一条记录 |
| 5 | 禁用账号 | 令牌立即 401，`auth_version` 递增 |
| 6 | 动态权限与审计 | 新角色 0 权限 → 授权 → 同一令牌可见；审计表有对应记录 |

### 3.7 领域与服务单元测试（42）

| 测试类 | 数量 | 覆盖点 |
| --- | --- | --- |
| `AuthServiceTest` | 8 | 注册哈希与默认角色、重名不落库、登录建会话与双令牌、三类失败统一、退出吊销、刷新重放吊销会话族、改密吊销会话、旧密码错误不落库 |
| `AccessTokenAuthenticatorTest` | 5 | 有效令牌、会话吊销、未知会话、授权版本不一致、账号禁用 |
| `LoginThrottleTest` | 5 | 阈值拦截、用户名/IP 隔离、成功清零、窗口过期、过期清理 |
| `JwtServiceTest` | 6 | 签发/解析、过期、篡改、异源签名、短密钥拒绝、随机密钥生成 |
| `PasswordPolicyTest` | 6 | 合法、过短、纯字母/纯数字、空白、下限、超长 |
| `UserDomainTest` | 7 | 注册初始状态、禁用/改密递增版本、多角色并集、只读集合、受保护角色、权限替换 |
| `SortSpecTest` | 5 | 默认升序、字段+方向解析、非法字段、非法方向、多余参数 |

## 3.8 科研业务接口（39）

**`ProjectApiTest`（15）**

| # | 场景 | 关键断言 |
| --- | --- | --- |
| 1 | 创建草稿 | 201；`DRAFT`；`version=0`；负责人自动写入 `project_members` |
| 2 | 跨实验室创建 | 403 `LAB_SCOPE_FORBIDDEN` |
| 3 | 非成员读详情 | 403 `PROJECT_MEMBER_REQUIRED` |
| 4 | 提交立项 | `PENDING`，`version=1` |
| 5 | 过期版本提交 | 409 `VERSION_CONFLICT` |
| 6 | 负责人自批 | 403（无 `project:approve` 权限码） |
| 7 | PI 审批 | `ACTIVE`；审批轨迹 +1 |
| 8 | 驳回无理由 | 400 `VALIDATION_FAILED` |
| 9 | 驳回后重开再提交 | `REJECTED` → `DRAFT` → `PENDING` |
| 10 | 草稿态加成员 | 409（成员维护只在进行中开放） |
| 11 | 加非同实验室成员 | 400 |
| 12 | 删除非草稿项目 | 409 `PROJECT_NOT_DELETABLE` |
| 13 | PI 可见性 | 本实验室 PI 能读详情，跨实验室 PI 403 |
| 14 | 结项存在未完成任务 | 409 `OPEN_TASKS_EXIST` |
| 15 | `GET /labs` 作用域 | 只返回本人所属实验室 |

**`TaskApiTest`（13）**

| # | 场景 | 关键断言 |
| --- | --- | --- |
| 1 | 草稿项目建任务 | 409 `INVALID_STATE_TRANSITION` |
| 2 | 非负责人建任务 | 403 `PROJECT_LEADER_REQUIRED` |
| 3 | 受派人非项目成员 | 400 |
| 4 | 受派人开始 | `IN_PROGRESS` |
| 5 | 非受派人开始 | 403 |
| 6 | 提交生成快照 | `SUBMITTED`；`/submissions` 1 条 |
| 7 | 退回后重提 | 2 条快照，旧内容未被覆盖 |
| 8 | 退回态直接提交 | 409 |
| 9 | 验收通过 | `DONE`；快照 `APPROVED` |
| 10 | 自己验收自己 | 403 `SELF_REVIEW_FORBIDDEN` |
| 11 | 取消任务 | `CANCELED`；不计入进度 |
| 12 | 进度统计 | `done/total` 与 `percent` 正确 |
| 13 | 越权读取他项目任务 | 403 |

**`ReportApiTest`（11）**

| # | 场景 | 关键断言 |
| --- | --- | --- |
| 1 | 建周报 | 201；`weekStart` 归一到周一 |
| 2 | 同周重复 | 409 `DUPLICATE_REPORT_WEEK` |
| 3 | 提交后改正文 | 409 |
| 4 | 提交周报 | `SUBMITTED` |
| 5 | 审核通过 | `APPROVED` |
| 6 | 审核退回无意见 | 400 |
| 7 | 退回后修改重提 | `RETURNED` → `DRAFT` → `SUBMITTED` |
| 8 | 审核自己的周报 | 403 `SELF_REVIEW_FORBIDDEN` |
| 9 | 关联跨项目任务 | 400 `VALIDATION_FAILED` |
| 10 | 删除已提交周报 | 409 `REPORT_NOT_DELETABLE` |
| 11 | 非成员读取 | 403 |

## 3.9 科研领域状态机（36）

| 测试类 | 数量 | 覆盖点 |
| --- | --- | --- |
| `ProjectTest` | 13 | 五态迁移合法性、驳回理由必填、自审拦截、结项退回、归档后不可再改、`version` 递增、删除限制 |
| `TaskTest` | 12 | `TODO`/`RETURNED` 两个开始入口、非 `IN_PROGRESS` 不可提交、受派人边界、退回必填理由、取消规则、`countsForProgress` |
| `ReportTest` | 11 | 周起始归一（周三→周一、周一保持）、提交后只读、退回重开、自审拦截、删除限制 |

## 3.10 科研应用服务（76）

| 测试类 | 数量 | 覆盖点 |
| --- | --- | --- |
| `ProjectServiceTest` | 31 | 创建/查询/修改/删除分支、作用域拒绝、版本冲突、审批轨迹写入、成员增删边界、审计记录 |
| `TaskServiceTest` | 23 | 越权读取、负责人边界、快照编号递增、审核回写快照、进度与结项联动 |
| `ReportServiceTest` | 22 | 作者边界、自审拦截、同周唯一（服务层预检）、关联任务同项目校验、审核意见落库 |

## 3.11 复合主键与 VO 映射（5）

| 测试类 | 数量 | 覆盖点 |
| --- | --- | --- |
| `CompositeKeyTest` | 2 | `ProjectMemberId` / `ReportTaskId` 的 `equals`/`hashCode` —— JPA 一级缓存按主键判等，写错会导致实体"消失"或重复插入 |
| `ResearchWebMapperTest` | 3 | VO 字段逐个映射，防止前端静默拿到 `null` |

## 4. 端到端冒烟（真实 HTTP + 真实数据库）

脚本 `scripts/e2e_smoke.py` 使用 Python 标准库。请使用隔离的测试库和存储。先启动后端，再在第二个终端从仓库根目录执行脚本。

```bash
cd backend && ./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
# 第二个终端
python scripts/e2e_smoke.py
```

本次通过 76 项断言，覆盖五账号登录、实验室作用域、项目全生命周期（含负责人自批 403、PI 审批、结项归档）、任务全链路（含退回重提快照历史）、周报（周归一/同周唯一/提交后只读/列表回显关联任务）、越权负例、审批轨迹与审计。

```text
通过 76 项，失败 0 项
```

首次执行有 4 项失败，均为脚本对状态机的假设错误而非代码缺陷：任务退回后是独立 `RETURNED` 态（不是回到 `IN_PROGRESS`）、退回后须重新 `start` 才能提交、详情接口返回 `{project, progress, members}` 聚合体、`TaskVo` 无 `latestSubmissionNo` 字段。修正后全通过——这正是加这层冒烟的价值：只靠 MockMvc 单测，这些接口形态差异不会被发现，直到前端拿到 `undefined`。

## 5. CI 证据

[主分支 6b741df](https://github.com/1-Vast/Research-Laboratories/actions/runs/50238437952) 和 [PR #23 复审版本 e8fff1e](https://github.com/1-Vast/Research-Laboratories/actions/runs/50237928643) 均通过后端测试与覆盖率、前端构建和 Compose 启动冒烟。

- [工作流](../.github/workflows/ci.yml) 在向 main 推送、提交或更新 PR 时运行，也可手动触发。包含后端测试与覆盖率、前端构建和 Compose 启动冒烟。
- 后端使用 `./mvnw -B verify`，并上传 Surefire 与 JaCoCo 报告。前端运行 `npm ci` 和 `npm run build`。

- 下表的运行记录对应**第一阶段**提交（当时 102 用例）。
- 第二阶段的 258 用例已推送到六个链式 PR 分支，**GitHub Actions 逐分支复验通过**（见下表 2），与本地 `mvn verify` 结果一致。

**表 1：第一阶段（`main` push）**

| 运行编号 | 触发提交 | 结果 |
| --- | --- | --- |
| 45565099683 | docs: 补充演示时限流提示… | 前后端均成功 |
| 45566994267 | test(postgres) + feat(auth/observability/frontend) | 后端 102 用例（含 PostgreSQL 集成 5.3s）、前端构建均成功 |

**表 2：第二阶段（六个 PR，`pull_request` 事件）**

| 运行编号 | 分支 | 提交 | 后端测试与覆盖率 | 前端构建 |
| --- | --- | --- | --- | --- |
| 46113713201 | `chore-toolchain` | `3e652e5` | success | success |
| 46113725631 | `feat-research-schema` | `49fa8b9` | success | success |
| 46113741531 | `feat-project-workflow` | `295bac1` | success | success |
| 46113753000 | `feat-task-workflow` | `42f6b1a` | success | success |
| 46113767706 | `feat-report-workflow` | `d7f417f` | success | success |
| 46113955926 | `feat-frontend-research` | `ad012fc` | success | success |

第二阶段 CI 中，后端 job 单次耗时约 67 s（含临时 PostgreSQL 实例启动与 Flyway 迁移），前端 job 约 15 s，均在免费额度内完成。

文档同步提交 `ee8ea41` 的复验运行 [46114834523](https://github.com/1-Vast/Research-Laboratories/actions/runs/46114834523) 同样双 job 成功：后端 `运行测试并校验覆盖率`、`上传测试与覆盖率报告` 全部通过，前端 `安装依赖并构建` 通过。

## 6. 验证范围与限制

- 已有并发测试覆盖预约审批和科研业务写入。测试入口包括 `BookingConcurrencyTest`、`ResearchWriteConcurrencyTest`。
- 浏览器回归和真实后端定向联调独立执行。当前 CI 未执行完整浏览器业务流程。

- 尚未验证持续高负载或多节点 Redis 故障切换。Redis 断连时，各后端实例分别限流，恢复后不会把本机记录合并到 Redis。
- 访问日志只记录方法、路径、状态、耗时与用户名，不记录请求体、查询串和令牌。

## 7. 覆盖率口径

JaCoCo 统计 `LINE_COVERED / (LINE_COVERED + LINE_MISSED)`，排除启动类、DTO/VO 与 JPA 实体，配置见 `backend/pom.xml`。
门禁规则两条：`BUNDLE` 行覆盖率 ≥ 0.85；包 `com/labflow/identity/application` 行覆盖率 ≥ 0.80（身份模块是安全核心，单独加严）。

> 覆盖率是门禁不是目标。第二阶段每加一个模块都先掉覆盖率（B1 后 69%、B2 后 81%），靠补测试拉回 92.8%——这个波动本身说明门禁在起作用，而不是数字好看。


## Redis 集成与故障回退

Redis 分支使用 JDK 17 执行 `mvnw.cmd -B -ntp clean verify`，365 个常规用例通过，零跳过。整体行覆盖率 93.58%（3526/3768），身份与科研 `application` 包中 11 个 `*Service` 类合计 94.42%（999/1058），覆盖率门禁通过。另有两项独立的真实 Redis 集成测试。

常规测试无需 Redis。现有 CI 使用 Compose 启动 Redis 7.4 并运行资源目录 HTTP 冒烟。验证缓存命中与共享计数需单独运行 `RedisIntegrationIT`。进入 `backend` 后执行以下命令，Windows 将 `./mvnw` 换为 `.\mvnw.cmd`。临时容器无需密码，请确保当前终端没有设置 `LABFLOW_REDIS_PASSWORD`。

```bash
docker run --rm -d --name labflow-redis-test -p 127.0.0.1:16379:6379 redis:7.4-alpine
./mvnw "-Dredis.test.port=16379" -Dtest=RedisIntegrationIT test
docker stop labflow-redis-test
```

测试使用独立 H2 内存库与随机 Redis 前缀，仅清理该前缀下的键。两次相同目录查询只调用一次资源仓储，验证缓存有效期、回滚保留缓存、提交后刷新以及成员移出后的拒绝访问。两个限流器交替记录失败，验证共享计数、过期时间和成功清零。

本地使用 Redis 5.0.14.1 验证上述两项，并用下节的 HTTP 脚本复验断连。启动独立内存库后端前设置 `LABFLOW_REDIS_ENABLED=true` 和对应的 `LABFLOW_REDIS_PORT`。保持后端运行，在 Redis 在线、停止、重新启动后三次执行脚本，每轮 28 项断言均通过。后端日志依次出现 `Redis unavailable` 和 `Redis connection restored`。单元测试 `LoginThrottleTest` 另验证断连时的本地限流窗口。

## 资源预约真实 HTTP 冒烟

`scripts/resource_e2e_smoke.py` 覆盖登记、申请、权限与数据归属、重叠审批、版本冲突、取消释放时段和分页。脚本会创建数据，只对一次性测试数据库运行。先按下例启动独立的 H2 内存数据库后端（Windows PowerShell），再在另一个终端运行脚本；演示口令见 README，按需设置环境变量。

```powershell
cd backend
$env:SPRING_DATASOURCE_URL = 'jdbc:h2:mem:resource_e2e;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1'
java -jar target/labflow-backend-0.1.0-SNAPSHOT.jar
# 新终端，从仓库根目录运行：
$env:LABFLOW_DEMO_PASSWORD = '<演示账号口令>'
python scripts/resource_e2e_smoke.py
```

2026-12-11 使用临时数据库连续运行两轮，各 26 项断言通过。浏览器另验证了资源登记、申请、审批、取消及跨资源目录分页的名称显示。
