package com.labflow;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.JsonPath;
import com.labflow.identity.application.UserAdminService;
import com.labflow.research.application.ProjectService;
import com.labflow.research.application.ReportService;
import com.labflow.research.application.TaskService;
import com.labflow.research.application.command.CreateProjectCommand;
import com.labflow.research.application.command.CreateReportCommand;
import com.labflow.research.application.command.CreateTaskCommand;
import com.labflow.research.application.command.ReviewProjectCommand;
import com.labflow.research.application.command.UpdateReportCommand;
import com.labflow.research.domain.Project;
import com.labflow.research.domain.ReviewDecision;
import com.labflow.shared.error.BusinessException;
import com.labflow.shared.error.ErrorCode;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 真实 PostgreSQL 集成测试：不依赖 Docker，测试启动时拉起一个临时 PostgreSQL 实例，
 * 由 Flyway 执行与生产完全相同的迁移脚本，再跑通认证、RBAC 与审计主链路。
 * <p>目的：证明生产 profile（PostgreSQL）不是"文档里写着"，而是真实可运行。</p>
 */
@SpringBootTest(properties = {
        "labflow.mail.active=true", "labflow.mail.initial-delay-ms=3600000",
        "labflow.mail.host=127.0.0.1", "labflow.mail.port=1025",
        "labflow.mail.from=notifications@labflow.test", "labflow.mail.login-url=http://localhost:5173/login",
        "labflow.mail.username=", "labflow.mail.password=", "labflow.mail.starttls=false"
})
@AutoConfigureMockMvc
@ActiveProfiles("pgtest")
@DisplayName("PostgreSQL 集成")
class PostgresApiTest {

    private static final String DEMO_PASSWORD = "Labflow@2026";
    private static EmbeddedPostgres postgres;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private ProjectService projectService;

    @Autowired
    private UserAdminService userAdmin;

    @Autowired
    private TaskService taskService;

    @Autowired
    private ReportService reportService;

    @DynamicPropertySource
    static void postgresProperties(DynamicPropertyRegistry registry) throws IOException {
        // 默认等待 10 秒，在 CI 或本机高负载时冷启动 initdb 会超时（Gave up waiting for server to start），
        // 这里放宽到 120 秒；启动失败仍会明确抛错，不会掩盖真实问题。
        postgres = EmbeddedPostgres.builder()
                .setPGStartupWait(java.time.Duration.ofSeconds(120))
                .start();
        registry.add("spring.datasource.url", () -> postgres.getJdbcUrl("postgres", "postgres"));
        registry.add("spring.datasource.username", () -> "postgres");
        registry.add("spring.datasource.password", () -> "postgres");
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
    }

    @AfterAll
    static void stopPostgres() throws IOException {
        if (postgres != null) {
            postgres.close();
        }
    }

    @Test
    @DisplayName("确认运行在真实 PostgreSQL 上")
    void runsOnRealPostgres() {
        String version = jdbcTemplate.queryForObject("select version()", String.class);
        assertThat(version).contains("PostgreSQL");
        String database = jdbcTemplate.queryForObject("select current_database()", String.class);
        assertThat(database).isEqualTo("postgres");
    }

    @Test
    @DisplayName("Flyway 在 PostgreSQL 上建出 24 张表与完整种子数据")
    void flywayMigratesSchemaOnPostgres() {
        Integer tables = jdbcTemplate.queryForObject("""
                select count(*) from information_schema.tables
                where table_schema = 'public' and table_type = 'BASE TABLE'
                  and table_name <> 'flyway_schema_history'
                """, Integer.class);
        assertThat(tables).isEqualTo(24);
        assertThat(count("mail_outbox")).isGreaterThanOrEqualTo(0);

        assertThat(count("roles")).isEqualTo(4);
        assertThat(count("permissions")).isEqualTo(49);
        Integer seededUsers = jdbcTemplate.queryForObject("""
                select count(*) from users
                where username in ('admin','pi','leader','researcher_a','researcher_b')
                """, Integer.class);
        assertThat(seededUsers).isEqualTo(5);
        assertThat(count("labs")).isEqualTo(2);
        assertThat(count("flyway_schema_history")).isGreaterThanOrEqualTo(3);

        // 第二阶段新增的 7 张业务表必须真实存在（空表也要建出来）
        for (String table : java.util.List.of("projects", "project_members", "project_reviews",
                "tasks", "task_submissions", "reports", "report_tasks")) {
            assertThat(count(table)).isZero();
        }

        // 第三阶段：预约表为空，资源表有 1 条种子数据（演示用逻辑工作站）
        assertThat(count("resource_bookings")).isZero();
        assertThat(count("lab_resources")).isEqualTo(1);
        for (String table : java.util.List.of("artifacts", "artifact_attachments", "artifact_object_deletions", "task_attachments")) {
            assertThat(count(table)).isGreaterThanOrEqualTo(0);
        }

        // 补授的 resource:read 必须对两个业务角色真实生效（动态权限来自数据库，不是硬编码）
        Integer granted = jdbcTemplate.queryForObject("""
                select count(*) from role_permissions rp
                join roles r on r.id = rp.role_id
                join permissions p on p.id = rp.permission_id
                where p.code = 'resource:read' and r.code in ('PI', 'PROJECT_LEADER', 'RESEARCHER')
                """, Integer.class);
        assertThat(granted).isEqualTo(3);
    }

    @Test
    @DisplayName("认证闭环在 PostgreSQL 上可用：登录 → 当前用户 → 退出后旧令牌 401")
    void authenticationWorksOnPostgres() throws Exception {
        MvcResult login = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("username", "researcher_a", "password", DEMO_PASSWORD))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user.username").value("researcher_a"))
                .andReturn();
        String token = JsonPath.read(login.getResponse().getContentAsString(), "$.data.accessToken");

        mockMvc.perform(get("/api/v1/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.roles[0].code").value("RESEARCHER"));

        mockMvc.perform(post("/api/v1/auth/logout").header("Authorization", "Bearer " + token))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SESSION_REVOKED"));

        Integer revoked = jdbcTemplate.queryForObject(
                "select count(*) from auth_sessions where revoked_at is not null", Integer.class);
        assertThat(revoked).isGreaterThanOrEqualTo(1);
    }

    @Test
    @DisplayName("唯一约束在 PostgreSQL 上生效：重复用户名返回 409")
    void uniqueConstraintEnforcedOnPostgres() throws Exception {
        String username = "pgdup" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        register(username);

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("username", username, "password", "Passw0rd1"))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_USERNAME"));

        Integer count = jdbcTemplate.queryForObject(
                "select count(*) from users where username = ?", Integer.class, username);
        assertThat(count).isEqualTo(1);
    }

    @Test
    @DisplayName("禁用账号在 PostgreSQL 上立即失效（auth_version + 会话吊销）")
    void disablingUserInvalidatesTokenOnPostgres() throws Exception {
        String adminToken = login("admin", DEMO_PASSWORD);
        String username = "pgdisable" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        long userId = register(username);
        String userToken = login(username, "Passw0rd1");

        mockMvc.perform(patch("/api/v1/admin/users/" + userId + "/enabled")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("enabled", false))))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/me").header("Authorization", "Bearer " + userToken))
                .andExpect(status().isUnauthorized());

        Integer version = jdbcTemplate.queryForObject(
                "select auth_version from users where id = ?", Integer.class, userId);
        assertThat(version).isGreaterThanOrEqualTo(1);
    }

    @Test
    @DisplayName("动态权限与审计在 PostgreSQL 上生效")
    void dynamicPermissionAndAuditWorkOnPostgres() throws Exception {
        String adminToken = login("admin", DEMO_PASSWORD);
        String roleCode = "PG_ROLE_" + UUID.randomUUID().toString().replace("-", "").substring(0, 6).toUpperCase();
        MvcResult createdRole = mockMvc.perform(post("/api/v1/admin/roles")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("code", roleCode, "name", "PG 测试角色"))))
                .andExpect(status().isCreated())
                .andReturn();
        long roleId = ((Number) JsonPath.read(createdRole.getResponse().getContentAsString(), "$.data.id")).longValue();

        String username = "pgrole" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        mockMvc.perform(post("/api/v1/admin/users")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("username", username, "password", "Passw0rd1",
                                "roles", List.of(roleCode)))))
                .andExpect(status().isCreated());
        String userToken = login(username, "Passw0rd1");

        mockMvc.perform(get("/api/v1/me").header("Authorization", "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.permissions.length()").value(0));

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .put("/api/v1/admin/roles/" + roleId + "/permissions")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("permissions", List.of("report:read")))))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/me").header("Authorization", "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.permissions[0]").value("report:read"));

        Integer auditRows = jdbcTemplate.queryForObject(
                "select count(*) from audit_events where action in ('auth.login', 'role.assignPermissions')",
                Integer.class);
        assertThat(auditRows).isGreaterThanOrEqualTo(1);
    }

    @Test
    @Transactional
    void bookingListSupportsOptionalTimeFiltersAndScopesOnPostgres() throws Exception {
        insertBooking("researcher_a", "First", "2027-07-01T09:00:00Z", "2027-07-01T10:00:00Z");
        insertBooking("leader", "Colleague", "2027-07-01T10:00:00Z", "2027-07-01T11:00:00Z");
        insertBooking("researcher_a", "Second", "2027-07-01T11:00:00Z", "2027-07-01T12:00:00Z");
        String applicant = login("researcher_a", DEMO_PASSWORD);
        String pi = login("pi", DEMO_PASSWORD);
        String outsider = login("researcher_b", DEMO_PASSWORD);

        mockMvc.perform(get("/api/v1/bookings").param("page", "1").param("size", "1")
                        .header("Authorization", "Bearer " + applicant))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.items[0].purpose").value("First"));

        mockMvc.perform(get("/api/v1/bookings").param("from", "2027-07-01T10:00:00Z")
                        .header("Authorization", "Bearer " + applicant))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.items[0].purpose").value("Second"));

        mockMvc.perform(get("/api/v1/bookings").param("to", "2027-07-01T11:00:00Z")
                        .header("Authorization", "Bearer " + applicant))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.items[0].purpose").value("First"));

        mockMvc.perform(get("/api/v1/bookings")
                        .param("from", "2027-07-01T10:30:00Z").param("to", "2027-07-01T11:30:00Z")
                        .header("Authorization", "Bearer " + pi))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.items[0].purpose").value("Colleague"))
                .andExpect(jsonPath("$.data.items[1].purpose").value("Second"));

        mockMvc.perform(get("/api/v1/bookings")
                        .param("from", "2027-07-01T10:30:00Z").param("to", "2027-07-01T11:30:00Z")
                        .header("Authorization", "Bearer " + outsider))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0));
    }

    private void insertBooking(String username, String purpose, String start, String end) {
        assertThat(jdbcTemplate.update("""
                insert into resource_bookings
                  (resource_id, lab_id, applicant_id, purpose, start_at, end_at, status, created_at, updated_at)
                select r.id, r.lab_id, u.id, ?, ?, ?, 'PENDING', current_timestamp, current_timestamp
                from lab_resources r cross join users u
                where u.username = ?
                """, purpose, OffsetDateTime.parse(start), OffsetDateTime.parse(end), username)).isEqualTo(1);
    }

    @Test
    @DisplayName("并发立项等待账号删除事务提交，不能留下失去负责人的项目")
    void concurrentProjectCreationWaitsForUserDeletion() throws Exception {
        long leader = register("lead" + UUID.randomUUID().toString().substring(0, 8));
        userAdmin.assignRoles(leader, List.of("PROJECT_LEADER"), null);
        Long lab = jdbcTemplate.queryForObject("select id from labs where code = 'LAB-A'", Long.class);
        jdbcTemplate.update("""
                insert into lab_members(lab_id, user_id, member_type, joined_at)
                values (?, ?, 'MEMBER', current_timestamp)
                """, lab, leader);
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        ExecutorService worker = Executors.newSingleThreadExecutor();
        CompletableFuture<Integer> creatorPid = new CompletableFuture<>();
        try {
            Future<?> creation = transaction.execute(ignored -> {
                userAdmin.delete(leader, null);
                Integer deleterPid = jdbcTemplate.queryForObject("select pg_backend_pid()", Integer.class);
                Future<?> pending = worker.submit(() -> transaction.executeWithoutResult(tx -> {
                    creatorPid.complete(jdbcTemplate.queryForObject("select pg_backend_pid()", Integer.class));
                    projectService.create(new CreateProjectCommand(lab, "Concurrent draft", null, null, null), leader);
                }));
                await().atMost(10, TimeUnit.SECONDS).until(() -> pending.isDone() || Boolean.TRUE.equals(
                        jdbcTemplate.queryForObject("select ? = any(pg_blocking_pids(?))", Boolean.class,
                                deleterPid, creatorPid.getNow(-1))));
                assertThat(pending).as("立项必须等待删除事务提交").isNotDone();
                return pending;
            });
            assertThatThrownBy(() -> creation.get(15, TimeUnit.SECONDS))
                    .hasCauseInstanceOf(BusinessException.class)
                    .satisfies(failure -> assertThat(((BusinessException) failure.getCause()).code())
                            .isEqualTo(ErrorCode.USER_NOT_FOUND));
            assertThat(jdbcTemplate.queryForObject("select count(*) from projects where leader_id = ?",
                    Integer.class, leader)).isZero();
        } finally {
            worker.shutdownNow();
            worker.awaitTermination(15, TimeUnit.SECONDS);
        }
    }

    @Test
    void reportUpdateAndTaskDeletionCannotDeadlockOnPostgres() throws Exception {
        Long leader = jdbcTemplate.queryForObject("select id from users where username = 'leader'", Long.class);
        Project project = createActiveProject(leader);
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            Long task = taskService.create(project.id(),
                    new CreateTaskCommand(leader, "Task to delete", null, null, null), leader).id();
            assertThat(jdbcTemplate.queryForObject("""
                    select count(*) from mail_outbox where kind='TASK_ASSIGNED' and state='PENDING'
                    and object_id=? and recipient_id=?
                    """, Integer.class, task, leader)).isEqualTo(1);
            Long report = reportService.create(project.id(),
                    new CreateReportCommand(LocalDate.of(2027, 6, 1), "Original", null, "Next", List.of(task)), leader).id();
            TransactionTemplate transaction = new TransactionTemplate(transactionManager);
            CompletableFuture<Integer> editorPid = new CompletableFuture<>();

            Future<?> editor = transaction.execute(ignored -> {
                jdbcTemplate.queryForObject("select id from tasks where id = ? for update", Long.class, task);
                Integer deleterPid = jdbcTemplate.queryForObject("select pg_backend_pid()", Integer.class);
                Future<?> pendingEdit = worker.submit(() -> transaction.executeWithoutResult(editorTransaction -> {
                    editorPid.complete(jdbcTemplate.queryForObject("select pg_backend_pid()", Integer.class));
                    reportService.update(report,
                            new UpdateReportCommand("Edited", null, "Next", List.of(task), 0), leader);
                }));

                await().atMost(10, TimeUnit.SECONDS).until(() -> Boolean.TRUE.equals(jdbcTemplate.queryForObject(
                        "select ? = any(pg_blocking_pids(?))", Boolean.class, deleterPid, editorPid.getNow(-1))));
                taskService.delete(task, leader);
                return pendingEdit;
            });

            assertThatThrownBy(() -> editor.get(15, TimeUnit.SECONDS))
                    .hasCauseInstanceOf(BusinessException.class)
                    .satisfies(failure -> assertThat(((BusinessException) failure.getCause()).code())
                            .isEqualTo(ErrorCode.TASK_NOT_FOUND));
            assertThat(reportService.get(report, leader).work()).isEqualTo("Original");
            assertThat(reportService.taskIds(report, leader)).isEmpty();
        } finally {
            worker.shutdownNow();
            worker.awaitTermination(15, TimeUnit.SECONDS);
            jdbcTemplate.update("delete from projects where id = ?", project.id());
        }
    }

    @Test
    void reportUpdateCanRetainReplaceAndClearTaskLinksOnPostgres() {
        Long leader = jdbcTemplate.queryForObject("select id from users where username = 'leader'", Long.class);
        Project project = createActiveProject(leader);
        try {
            Long first = taskService.create(project.id(), new CreateTaskCommand(leader, "First", null, null, null),
                    leader).id();
            Long second = taskService.create(project.id(), new CreateTaskCommand(leader, "Second", null, null, null),
                    leader).id();
            Long report = reportService.create(project.id(),
                    new CreateReportCommand(LocalDate.of(2027, 6, 1), "Original", null, "Next", List.of(first)), leader).id();

            reportService.update(report, new UpdateReportCommand("Retained", null, "Next", List.of(first), 0), leader);
            assertThat(reportService.taskIds(report, leader)).containsExactly(first);
            reportService.update(report, new UpdateReportCommand("Replaced", null, "Next", List.of(second), 1), leader);
            assertThat(reportService.taskIds(report, leader)).containsExactly(second);
            reportService.update(report, new UpdateReportCommand("Cleared", null, "Next", List.of(), 2), leader);
            assertThat(reportService.taskIds(report, leader)).isEmpty();
        } finally {
            jdbcTemplate.update("delete from projects where id = ?", project.id());
        }
    }

    @Test
    @Transactional
    void reportListSupportsOptionalWeekFilterOnPostgres() throws Exception {
        Long leader = jdbcTemplate.queryForObject("select id from users where username = 'leader'", Long.class);
        Project project = createActiveProject(leader);
        reportService.create(project.id(),
                new CreateReportCommand(LocalDate.of(2027, 6, 1), "First week", null, null, null), leader);
        reportService.create(project.id(),
                new CreateReportCommand(LocalDate.of(2027, 6, 8), "Second week", null, null, null), leader);
        String token = login("leader", DEMO_PASSWORD);
        String path = "/api/v1/projects/" + project.id() + "/reports";

        mockMvc.perform(get(path).param("size", "1").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(2));

        mockMvc.perform(get(path).param("size", "1").param("weekStart", "2027-06-13")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.items[0].work").value("Second week"))
                .andExpect(jsonPath("$.data.items[0].weekStart").value("2027-06-07"));
    }

    private Project createActiveProject(Long leader) {
        Long lab = jdbcTemplate.queryForObject("select id from labs where code = 'LAB-A'", Long.class);
        Long pi = jdbcTemplate.queryForObject("select id from users where username = 'pi'", Long.class);
        Project project = projectService.create(new CreateProjectCommand(lab, "Report task links", null, null, null), leader);
        Project pending = projectService.submit(project.id(), project.version(), leader);
        return projectService.approve(project.id(), new ReviewProjectCommand(ReviewDecision.APPROVE, null,
                pending.version()), pi);
    }

    private int count(String table) {
        Integer value = jdbcTemplate.queryForObject("select count(*) from " + table, Integer.class);
        return value == null ? -1 : value;
    }

    private String json(Object body) throws Exception {
        return objectMapper.writeValueAsString(body);
    }

    private long register(String username) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("username", username, "password", "Passw0rd1",
                                "displayName", "PG 测试用户"))))
                .andExpect(status().isCreated())
                .andReturn();
        return ((Number) JsonPath.read(result.getResponse().getContentAsString(), "$.data.id")).longValue();
    }

    private String login(String username, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("username", username, "password", password))))
                .andExpect(status().isOk())
                .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.data.accessToken");
    }
}
