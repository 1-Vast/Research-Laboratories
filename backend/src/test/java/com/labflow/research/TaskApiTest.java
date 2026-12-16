package com.labflow.research;

import com.jayway.jsonpath.JsonPath;
import com.labflow.research.application.ArtifactCleanup;
import com.labflow.research.application.TaskAttachmentCleanup;
import com.labflow.research.application.TaskService;
import com.labflow.research.application.command.SubmitTaskCommand;
import com.labflow.research.domain.TaskAttachment;
import com.labflow.research.infrastructure.ArtifactStorage;
import com.labflow.shared.error.BusinessException;
import com.labflow.shared.error.ErrorCode;
import com.labflow.support.ApiTestSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 任务工作流接口测试。
 *
 * <p>关注两类容易漏的规则：任务只能由受派人推进（否则任何人都能替别人交付），
 * 以及任务状态如何反向影响项目进度与结项资格。</p>
 */
class TaskApiTest extends ApiTestSupport {

    private static final String LEADER = "leader";
    private static final String PI = "pi";
    private static final String RESEARCHER_A = "researcher_a";
    private static final String RESEARCHER_B = "researcher_b";

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TaskService taskService;
    @Autowired
    private TaskAttachmentCleanup taskAttachmentCleanup;
    @Autowired
    private ArtifactCleanup artifactCleanup;
    @Autowired
    private PlatformTransactionManager transactionManager;

    @MockitoBean
    private ArtifactStorage storage;

    private long labId(String code) {
        return jdbc.queryForObject("select id from labs where code = ?", Long.class, code);
    }

    private long userId(String username) {
        return jdbc.queryForObject("select id from users where username = ?", Long.class, username);
    }

    /** 建一个「进行中且 researcher_a 已是成员」的项目，任务相关用例都从它出发。 */
    private long activeProjectWithMember(String token, String name) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("labId", labId("LAB-A"));
        body.put("name", name);
        body.put("objective", "任务流测试");
        MvcResult created = mockMvc.perform(post("/api/v1/projects")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(body)))
                .andExpect(status().isCreated())
                .andReturn();
        long projectId = ((Number) JsonPath.read(created.getResponse().getContentAsString(), "$.data.id"))
                .longValue();

        mockMvc.perform(post("/api/v1/projects/" + projectId + "/submit")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("version", 0))))
                .andExpect(status().isOk());

        String pi = login(PI, DEMO_PASSWORD);
        mockMvc.perform(post("/api/v1/projects/" + projectId + "/approve")
                        .header("Authorization", "Bearer " + pi)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("decision", "APPROVE", "version", 1))))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/projects/" + projectId + "/members")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("userId", userId(RESEARCHER_A)))))
                .andExpect(status().isCreated());
        return projectId;
    }

    private Map<String, Object> taskBody(long assigneeId, String title) {
        Map<String, Object> body = new HashMap<>();
        body.put("assigneeId", assigneeId);
        body.put("title", title);
        body.put("description", "完成信号采集与标定");
        body.put("priority", "HIGH");
        return body;
    }

    private long createTask(String token, long projectId, long assigneeId, String title) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/projects/" + projectId + "/tasks")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(taskBody(assigneeId, title))))
                .andExpect(status().isCreated())
                .andReturn();
        return ((Number) JsonPath.read(result.getResponse().getContentAsString(), "$.data.id")).longValue();
    }

    @Test
    @DisplayName("负责人给项目成员分派任务，初始为未开始")
    void leaderAssignsTask() throws Exception {
        String leader = login(LEADER, DEMO_PASSWORD);
        long projectId = activeProjectWithMember(leader, "任务分派项目");

        mockMvc.perform(post("/api/v1/projects/" + projectId + "/tasks")
                        .header("Authorization", "Bearer " + leader)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(taskBody(userId(RESEARCHER_A), "传感器标定"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("TODO"))
                .andExpect(jsonPath("$.data.priority").value("HIGH"))
                .andExpect(jsonPath("$.data.version").value(0));
    }

    @Test
    @DisplayName("不能把任务分派给非项目成员")
    void cannotAssignToNonMember() throws Exception {
        String leader = login(LEADER, DEMO_PASSWORD);
        long projectId = activeProjectWithMember(leader, "非成员分派项目");

        mockMvc.perform(post("/api/v1/projects/" + projectId + "/tasks")
                        .header("Authorization", "Bearer " + leader)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(taskBody(userId(RESEARCHER_B), "越界分派"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    @DisplayName("草稿项目不能创建任务")
    void cannotCreateTaskInDraftProject() throws Exception {
        String leader = login(LEADER, DEMO_PASSWORD);
        Map<String, Object> body = new HashMap<>();
        body.put("labId", labId("LAB-A"));
        body.put("name", "草稿任务项目");
        MvcResult created = mockMvc.perform(post("/api/v1/projects")
                        .header("Authorization", "Bearer " + leader)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(body)))
                .andExpect(status().isCreated())
                .andReturn();
        long projectId = ((Number) JsonPath.read(created.getResponse().getContentAsString(), "$.data.id"))
                .longValue();

        mockMvc.perform(post("/api/v1/projects/" + projectId + "/tasks")
                        .header("Authorization", "Bearer " + leader)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(taskBody(userId(LEADER), "草稿任务"))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE_TRANSITION"));
    }

    @Test
    @DisplayName("受派人可以开始任务，其他人不行")
    void onlyAssigneeCanStart() throws Exception {
        String leader = login(LEADER, DEMO_PASSWORD);
        long projectId = activeProjectWithMember(leader, "任务开始项目");
        long taskId = createTask(leader, projectId, userId(RESEARCHER_A), "开始校验任务");

        String member = login(RESEARCHER_A, DEMO_PASSWORD);
        mockMvc.perform(post("/api/v1/tasks/" + taskId + "/start")
                        .header("Authorization", "Bearer " + member)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("version", 0))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("IN_PROGRESS"));

        long another = createTask(leader, projectId, userId(RESEARCHER_A), "他人代开始任务");
        mockMvc.perform(post("/api/v1/tasks/" + another + "/start")
                        .header("Authorization", "Bearer " + leader)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("version", 0))))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("提交交付生成快照，重复提交号递增且历史保留")
    void submitKeepsSnapshotHistory() throws Exception {
        String leader = login(LEADER, DEMO_PASSWORD);
        long projectId = activeProjectWithMember(leader, "交付快照项目");
        long taskId = createTask(leader, projectId, userId(RESEARCHER_A), "交付快照任务");

        String member = login(RESEARCHER_A, DEMO_PASSWORD);
        mockMvc.perform(post("/api/v1/tasks/" + taskId + "/start")
                        .header("Authorization", "Bearer " + member)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("version", 0))))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/tasks/" + taskId + "/submit")
                        .header("Authorization", "Bearer " + member)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("content", "第一次交付：完成标定", "version", 1))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SUBMITTED"));

        // 负责人退回，受派人重新提交，应产生第 2 条快照
        mockMvc.perform(post("/api/v1/tasks/" + taskId + "/review")
                        .header("Authorization", "Bearer " + leader)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("decision", "REJECT", "note", "缺少误差分析", "version", 2))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("RETURNED"));

        mockMvc.perform(post("/api/v1/tasks/" + taskId + "/start")
                        .header("Authorization", "Bearer " + member)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("version", 3))))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/tasks/" + taskId + "/submit")
                        .header("Authorization", "Bearer " + member)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("content", "第二次交付：补充误差分析", "version", 4))))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/tasks/" + taskId + "/submissions")
                        .header("Authorization", "Bearer " + member))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].submissionNo").value(1))
                .andExpect(jsonPath("$.data[0].reviewStatus").value("RETURNED"))
                .andExpect(jsonPath("$.data[1].submissionNo").value(2))
                .andExpect(jsonPath("$.data[1].reviewStatus").value("SUBMITTED"));
    }

    @Test
    @DisplayName("退回必须写原因")
    void returnRequiresNote() throws Exception {
        String leader = login(LEADER, DEMO_PASSWORD);
        long projectId = activeProjectWithMember(leader, "退回理由项目");
        long taskId = createTask(leader, projectId, userId(RESEARCHER_A), "退回理由任务");

        String member = login(RESEARCHER_A, DEMO_PASSWORD);
        mockMvc.perform(post("/api/v1/tasks/" + taskId + "/start")
                        .header("Authorization", "Bearer " + member)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("version", 0))))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/tasks/" + taskId + "/submit")
                        .header("Authorization", "Bearer " + member)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("content", "交付内容", "version", 1))))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/tasks/" + taskId + "/review")
                        .header("Authorization", "Bearer " + leader)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("decision", "REJECT", "version", 2))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    @DisplayName("过期清理可回收进程中断及存储错误后留下的预登记对象")
    void expiredReservationsAreReconciledAfterInterruptedAndFailedUploads() throws Exception {
        String leader = login(LEADER, DEMO_PASSWORD);
        String member = login(RESEARCHER_A, DEMO_PASSWORD);
        long actor = userId(RESEARCHER_A);
        long projectId = activeProjectWithMember(leader, "附件清理项目");
        long taskId = createTask(leader, projectId, actor, "暂存清理");
        String task = "/api/v1/tasks/" + taskId;
        postJsonWithToken(task + "/start", Map.of("version", 0), member).andExpect(status().isOk());
        var file = pdfAttachment();

        // 模拟对象已经写入，但进程在标记数据库记录前退出。
        var interrupted = taskService.reserveAttachment(taskId, file.getOriginalFilename(), file.getSize(), actor);
        storage.put(interrupted.objectKey(), file.getInputStream(), file.getSize(), "application/pdf");
        var failed = taskService.reserveAttachment(taskId, file.getOriginalFilename(), file.getSize(), actor);
        doThrow(new BusinessException(ErrorCode.INTERNAL_ERROR, "对象存储暂不可用"))
                .when(storage).put(eq(failed.objectKey()), any(), eq(file.getSize()), eq("application/pdf"));
        assertThatThrownBy(() -> taskService.completeAttachment(taskId, failed.id(), file, actor))
                .isInstanceOf(BusinessException.class);
        getWithToken(task + "/attachments/staged", member)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isEmpty());
        postJsonWithToken(task + "/submit", Map.of("version", 1, "attachmentIds", List.of(interrupted.id())), member)
                .andExpect(status().isBadRequest());

        Instant cleanupAt = failed.createdAt().plus(TaskAttachment.UPLOAD_TTL).plusSeconds(1);
        taskAttachmentCleanup.cleanExpired(cleanupAt);
        assertThat(jdbc.queryForObject("select count(*) from task_attachments where id in (?, ?)", Integer.class,
                interrupted.id(), failed.id())).isZero();
        assertThat(jdbc.queryForObject("select count(*) from artifact_object_deletions where object_key in (?, ?)",
                Integer.class, interrupted.objectKey(), failed.objectKey())).isEqualTo(2);
        artifactCleanup.clean();
        verify(storage).remove(interrupted.objectKey());
        verify(storage).remove(failed.objectKey());
    }

    @Test
    @DisplayName("过期清理等待进行中的上传，上传完成后保留可绑定的对象")
    void expirySerializesWithCompletingUpload() throws Exception {
        String leader = login(LEADER, DEMO_PASSWORD);
        String member = login(RESEARCHER_A, DEMO_PASSWORD);
        long actor = userId(RESEARCHER_A);
        long projectId = activeProjectWithMember(leader, "并发清理项目");
        long taskId = createTask(leader, projectId, actor, "并发清理");
        String task = "/api/v1/tasks/" + taskId;
        postJsonWithToken(task + "/start", Map.of("version", 0), member).andExpect(status().isOk());
        var file = pdfAttachment();
        var attachment = taskService.reserveAttachment(taskId, file.getOriginalFilename(), file.getSize(), actor);

        var putStarted = new CountDownLatch(1);
        var finishPut = new CountDownLatch(1);
        var cleanupStarted = new CountDownLatch(1);
        doAnswer(invocation -> {
            putStarted.countDown();
            assertThat(finishPut.await(5, TimeUnit.SECONDS)).isTrue();
            return null;
        }).when(storage).put(eq(attachment.objectKey()), any(), eq(file.getSize()), eq("application/pdf"));

        var executor = Executors.newFixedThreadPool(2);
        try {
            var upload = executor.submit(() -> taskService.completeAttachment(taskId, attachment.id(), file, actor));
            assertThat(putStarted.await(5, TimeUnit.SECONDS)).isTrue();
            var cleanup = executor.submit(() -> {
                cleanupStarted.countDown();
                taskAttachmentCleanup.cleanExpired(attachment.createdAt().plus(TaskAttachment.UPLOAD_TTL)
                        .plusSeconds(1));
            });
            assertThat(cleanupStarted.await(5, TimeUnit.SECONDS)).isTrue();
            assertThatThrownBy(() -> cleanup.get(350, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
            finishPut.countDown();
            upload.get(5, TimeUnit.SECONDS);
            cleanup.get(5, TimeUnit.SECONDS);
        } finally {
            finishPut.countDown();
            executor.shutdownNow();
            executor.awaitTermination(5, TimeUnit.SECONDS);
        }
        getWithToken(task + "/attachments/staged", member)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(attachment.id().toString()));
        postJsonWithToken(task + "/submit", Map.of("version", 1, "attachmentIds", List.of(attachment.id())), member)
                .andExpect(status().isOk());
        verify(storage, never()).remove(attachment.objectKey());
        assertThat(jdbc.queryForObject("select count(*) from artifact_object_deletions where object_key = ?",
                Integer.class, attachment.objectKey())).isZero();
    }

    @Test
    @DisplayName("已上传的暂存附件到期后回收，交付与回收并发时保留已绑定附件")
    void expiryReclaimsStagedUploadsWithoutRemovingBoundAttachments() throws Exception {
        String leader = login(LEADER, DEMO_PASSWORD);
        String member = login(RESEARCHER_A, DEMO_PASSWORD);
        long actor = userId(RESEARCHER_A);
        long projectId = activeProjectWithMember(leader, "暂存到期项目");
        long taskId = createTask(leader, projectId, actor, "附件到期与交付");
        String task = "/api/v1/tasks/" + taskId;
        postJsonWithToken(task + "/start", Map.of("version", 0), member).andExpect(status().isOk());
        var file = pdfAttachment();
        var expired = taskService.reserveAttachment(taskId, file.getOriginalFilename(), file.getSize(), actor);
        taskService.completeAttachment(taskId, expired.id(), file, actor);
        jdbc.update("update task_attachments set uploaded_at = ? where id = ?",
                OffsetDateTime.ofInstant(Instant.now().minus(TaskAttachment.STAGING_TTL).minusSeconds(60),
                        ZoneOffset.UTC), expired.id());

        getWithToken(task + "/attachments/staged", member)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isEmpty());
        postJsonWithToken(task + "/submit", Map.of("version", 1, "attachmentIds", List.of(expired.id())), member)
                .andExpect(status().isBadRequest());
        taskAttachmentCleanup.clean();
        assertThat(jdbc.queryForObject("select count(*) from task_attachments where id = ?", Integer.class,
                expired.id())).isZero();
        artifactCleanup.clean();
        verify(storage).remove(expired.objectKey());

        var current = taskService.reserveAttachment(taskId, file.getOriginalFilename(), file.getSize(), actor);
        taskService.completeAttachment(taskId, current.id(), file, actor);
        var executor = Executors.newSingleThreadExecutor();
        try {
            var cleanup = new TransactionTemplate(transactionManager).execute(tx -> {
                var command = new SubmitTaskCommand(null, 1, List.of(current.id()));
                taskService.submit(taskId, command, actor);
                var started = new CountDownLatch(1);
                var result = executor.submit(() -> {
                    started.countDown();
                    taskAttachmentCleanup.cleanExpired(Instant.now().plus(TaskAttachment.STAGING_TTL).plusSeconds(1));
                });
                assertThatCode(() -> assertThat(started.await(5, TimeUnit.SECONDS)).isTrue())
                        .doesNotThrowAnyException();
                assertThatThrownBy(() -> result.get(350, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
                return result;
            });
            cleanup.get(5, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
            executor.awaitTermination(5, TimeUnit.SECONDS);
        }
        artifactCleanup.clean();
        verify(storage, never()).remove(current.objectKey());
        getWithToken(task + "/submissions", member)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].attachments[0].id").value(current.id().toString()));
    }

    private long startedAttachmentTask(String name, String member) throws Exception {
        String leader = login(LEADER, DEMO_PASSWORD);
        long projectId = activeProjectWithMember(leader, name);
        long taskId = createTask(leader, projectId, userId(RESEARCHER_A), name);
        postJsonWithToken("/api/v1/tasks/" + taskId + "/start", Map.of("version", 0), member)
                .andExpect(status().isOk());
        return taskId;
    }

    @Test
    @DisplayName("旧窗口漏掉另一窗口新上传的附件时拒绝提交，刷新后能完整交付")
    void staleAttachmentListDoesNotDiscardOtherUploads() throws Exception {
        String member = login(RESEARCHER_A, DEMO_PASSWORD);
        long actor = userId(RESEARCHER_A);
        long id = startedAttachmentTask("多窗口交付", member);
        String task = "/api/v1/tasks/" + id;
        var file = pdfAttachment();
        var first = taskService.reserveAttachment(id, "a.pdf", file.getSize(), actor);
        taskService.completeAttachment(id, first.id(), file, actor);
        var second = taskService.reserveAttachment(id, "b.pdf", file.getSize(), actor);
        taskService.completeAttachment(id, second.id(), file, actor);

        postJsonWithToken(task + "/submit", Map.of("version", 1, "content", "只提交正文"), member)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));
        postJsonWithToken(task + "/submit", Map.of("version", 1, "attachmentIds", List.of(first.id())), member)
                .andExpect(status().isConflict());
        getWithToken(task + "/submissions", member).andExpect(jsonPath("$.data").isEmpty());
        getWithToken(task + "/attachments/staged", member).andExpect(jsonPath("$.data.length()").value(2));
        postJsonWithToken(task + "/submit", Map.of("version", 1,
                "attachmentIds", List.of(second.id(), first.id())), member).andExpect(status().isOk());
        getWithToken(task + "/submissions", member).andExpect(jsonPath("$.data[0].attachments.length()").value(2));
        assertThat(jdbc.queryForObject("select count(*) from artifact_object_deletions where object_key in (?, ?)",
                Integer.class, first.objectKey(), second.objectKey())).isZero();
    }

    @Test
    @DisplayName("预登记与上传完成之间，其他窗口不能提交并删除正在上传的附件")
    void pendingUploadSurvivesConcurrentSubmit() throws Exception {
        String member = login(RESEARCHER_A, DEMO_PASSWORD);
        long actor = userId(RESEARCHER_A);
        long id = startedAttachmentTask("上传中交付", member);
        String task = "/api/v1/tasks/" + id;
        var file = pdfAttachment();
        var pending = taskService.reserveAttachment(id, "pending.pdf", file.getSize(), actor);
        postJsonWithToken(task + "/submit", Map.of("version", 1, "content", "正文"), member)
                .andExpect(status().isConflict());
        taskService.completeAttachment(id, pending.id(), file, actor);
        getWithToken(task + "/attachments/staged", member)
                .andExpect(jsonPath("$.data[0].id").value(pending.id().toString()));
    }

    @Test
    @DisplayName("文件校验和存储失败立即释放最后一个名额，不影响先前的暂存附件")
    void failedUploadsReleaseCapacityImmediately() throws Exception {
        String member = login(RESEARCHER_A, DEMO_PASSWORD);
        long actor = userId(RESEARCHER_A);
        long id = startedAttachmentTask("失败释放名额", member);
        String task = "/api/v1/tasks/" + id;
        var file = pdfAttachment();
        for (int i = 1; i < SubmitTaskCommand.MAX_ATTACHMENTS; i++) {
            var reserved = taskService.reserveAttachment(id, i + ".pdf", file.getSize(), actor);
            taskService.completeAttachment(id, reserved.id(), file, actor);
        }
        var bad = new MockMultipartFile("file", "bad.pdf", "application/pdf", new byte[]{1, 2, 3});
        mockMvc.perform(multipart(task + "/attachments").file(bad).header("Authorization", "Bearer " + member))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        assertThat(jdbc.queryForObject("select count(*) from task_attachments where task_id = ?", Integer.class, id))
                .isEqualTo(SubmitTaskCommand.MAX_ATTACHMENTS - 1);
        List<String> failedKeys = new java.util.ArrayList<>();
        doAnswer(call -> {
            failedKeys.add(call.getArgument(0));
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "存储失败");
        }).doNothing().when(storage).put(any(), any(), eq(file.getSize()), eq("application/pdf"));
        mockMvc.perform(multipart(task + "/attachments").file(file).header("Authorization", "Bearer " + member))
                .andExpect(status().isInternalServerError());
        assertThat(failedKeys).hasSize(1);
        assertThat(jdbc.queryForObject("select count(*) from artifact_object_deletions where object_key = ?",
                Integer.class, failedKeys.get(0))).isOne();
        mockMvc.perform(multipart(task + "/attachments").file(file).header("Authorization", "Bearer " + member))
                .andExpect(status().isCreated());
        getWithToken(task + "/attachments/staged", member)
                .andExpect(jsonPath("$.data.length()").value(SubmitTaskCommand.MAX_ATTACHMENTS));
    }

    private MockMultipartFile pdfAttachment() {
        return new MockMultipartFile("file", "report.pdf", "application/pdf",
                "%PDF-1.7 attachment".getBytes(StandardCharsets.US_ASCII));
    }

    @Test
    @DisplayName("交付附件只绑定到本人受派任务的单次快照，重提后仍可下载历史附件")
    void taskSubmissionAttachmentsAreScopedAndImmutable() throws Exception {
        String leader = login(LEADER, DEMO_PASSWORD);
        String member = login(RESEARCHER_A, DEMO_PASSWORD);
        long projectId = activeProjectWithMember(leader, "附件交付项目");
        String first = "/api/v1/tasks/" + createTask(leader, projectId, userId(RESEARCHER_A), "任务一");
        String second = "/api/v1/tasks/" + createTask(leader, projectId, userId(RESEARCHER_A), "任务二");
        postJsonWithToken(first + "/start", Map.of("version", 0), member).andExpect(status().isOk());
        postJsonWithToken(second + "/start", Map.of("version", 0), member).andExpect(status().isOk());

        byte[] pdf = "%PDF-1.7 attachment".getBytes(StandardCharsets.US_ASCII);
        var file = new MockMultipartFile("file", "report.pdf", "application/pdf", pdf);
        mockMvc.perform(multipart(first + "/attachments").file(file).header("Authorization", "Bearer " + leader))
                .andExpect(status().isForbidden());
        MvcResult uploaded = mockMvc.perform(multipart(first + "/attachments").file(file)
                        .header("Authorization", "Bearer " + member))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.fileName").value("report.pdf"))
                .andReturn();
        String attachmentId = JsonPath.read(uploaded.getResponse().getContentAsString(), "$.data.id");
        String download = "/attachments/" + attachmentId + "/content";
        getWithToken(first + "/attachments/staged", member)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(attachmentId));
        getWithToken(first + download, member).andExpect(status().isNotFound());

        var delivery = Map.of("version", 1, "attachmentIds", List.of(attachmentId));
        postJsonWithToken(second + "/submit", delivery, member).andExpect(status().isBadRequest());
        getWithToken(second + "/submissions", member)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isEmpty());
        postJsonWithToken(first + "/submit", Map.of("version", 1, "attachmentIds",
                        List.of(attachmentId, attachmentId)), member)
                .andExpect(status().isBadRequest());
        postJsonWithToken(first + "/submit", delivery, member)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SUBMITTED"));

        postJsonWithToken(first + "/review", Map.of("version", 2, "decision", "REJECT", "note", "补充结论"), leader)
                .andExpect(status().isOk());
        postJsonWithToken(first + "/start", Map.of("version", 3), member).andExpect(status().isOk());
        postJsonWithToken(first + "/submit", Map.of("version", 4, "attachmentIds", List.of(attachmentId)), member)
                .andExpect(status().isBadRequest());
        mockMvc.perform(delete(first + "/attachments/" + attachmentId).header("Authorization", "Bearer " + member))
                .andExpect(status().isNotFound());
        postJsonWithToken(first + "/submit", Map.of("version", 4, "content", "补充结论"), member)
                .andExpect(status().isOk());
        getWithToken(first + "/submissions", leader)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].content").value(""))
                .andExpect(jsonPath("$.data[0].attachments[0].id").value(attachmentId))
                .andExpect(jsonPath("$.data[1].attachments").isEmpty());

        when(storage.open("tasks/" + attachmentId)).thenReturn(new ByteArrayInputStream(pdf));
        getWithToken(first + download, leader).andExpect(status().isOk()).andExpect(content().bytes(pdf));
        getWithToken(second + download, leader).andExpect(status().isNotFound());
        getWithToken(first + download, login(RESEARCHER_B, DEMO_PASSWORD)).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("只有同实验室 PI 可验收项目负责人交付，负责人不能自审")
    void labPiReviewsLeadersOwnTask() throws Exception {
        String leader = login(LEADER, DEMO_PASSWORD);
        long leaderId = userId(LEADER);
        long projectId = activeProjectWithMember(leader, "负责人交付项目");
        long taskId = createTask(leader, projectId, leaderId, "负责人交付任务");
        String taskPath = "/api/v1/tasks/" + taskId;

        postJsonWithToken(taskPath + "/start", Map.of("version", 0), leader)
                .andExpect(status().isOk());
        postJsonWithToken(taskPath + "/submit", Map.of("content", "负责人交付", "version", 1), leader)
                .andExpect(status().isOk());

        var review = Map.of("decision", "APPROVE", "version", 2);
        postJsonWithToken(taskPath + "/review", review, leader)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SELF_REVIEW_FORBIDDEN"));

        String otherPiUsername = uniqueUsername("otherpi");
        long otherPiId = registerUser(otherPiUsername);
        jdbc.update("insert into user_roles (user_id, role_id) select ?, id from roles where code = 'PI'",
                otherPiId);
        jdbc.update("""
                insert into lab_members (lab_id, user_id, member_type, active, joined_at)
                values (?, ?, 'PI', true, current_timestamp)
                """, labId("LAB-B"), otherPiId);
        try {
            String otherPi = login(otherPiUsername, "Passw0rd1");
            postJsonWithToken(taskPath + "/review", review, otherPi)
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("LAB_SCOPE_FORBIDDEN"));
        } finally {
            jdbc.update("delete from lab_members where lab_id = ? and user_id = ?", labId("LAB-B"), otherPiId);
        }

        String pi = login(PI, DEMO_PASSWORD);
        postJsonWithToken(taskPath + "/review", review, pi)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DONE"));
        getWithToken(taskPath + "/submissions", pi)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].reviewStatus").value("APPROVED"))
                .andExpect(jsonPath("$.data[0].reviewerId").value(userId(PI)));
    }

    @Test
    @DisplayName("验收通过后任务计入项目进度")
    void approvedTaskCountsInProgress() throws Exception {
        String leader = login(LEADER, DEMO_PASSWORD);
        long projectId = activeProjectWithMember(leader, "进度统计项目");
        long taskId = createTask(leader, projectId, userId(RESEARCHER_A), "进度统计任务");

        String member = login(RESEARCHER_A, DEMO_PASSWORD);
        mockMvc.perform(post("/api/v1/tasks/" + taskId + "/start")
                        .header("Authorization", "Bearer " + member)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("version", 0))))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/tasks/" + taskId + "/submit")
                        .header("Authorization", "Bearer " + member)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("content", "交付完成", "version", 1))))
                .andExpect(status().isOk());
        postJsonWithToken("/api/v1/tasks/" + taskId + "/review", Map.of("decision", "APPROVE", "version", 2),
                login(PI, DEMO_PASSWORD))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PROJECT_LEADER_REQUIRED"));
        mockMvc.perform(post("/api/v1/tasks/" + taskId + "/review")
                        .header("Authorization", "Bearer " + leader)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("decision", "APPROVE", "version", 2))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DONE"));

        mockMvc.perform(get("/api/v1/projects/" + projectId)
                        .header("Authorization", "Bearer " + leader))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.progress.total").value(1))
                .andExpect(jsonPath("$.data.progress.done").value(1))
                .andExpect(jsonPath("$.data.progress.percent").value(100));
    }

    @Test
    @DisplayName("仍有未验收任务时不能申请结项")
    void openTasksBlockCloseRequest() throws Exception {
        String leader = login(LEADER, DEMO_PASSWORD);
        long projectId = activeProjectWithMember(leader, "结项阻塞项目");
        createTask(leader, projectId, userId(RESEARCHER_A), "未完成任务");

        mockMvc.perform(post("/api/v1/projects/" + projectId + "/close-request")
                        .header("Authorization", "Bearer " + leader)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("closeNote", "准备结项", "version", 2))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("OPEN_TASKS_EXIST"));
    }

    @Test
    @DisplayName("取消的任务不计入进度分母")
    void canceledTaskExcludedFromProgress() throws Exception {
        String leader = login(LEADER, DEMO_PASSWORD);
        long projectId = activeProjectWithMember(leader, "取消任务项目");
        long taskId = createTask(leader, projectId, userId(RESEARCHER_A), "将被取消的任务");

        mockMvc.perform(post("/api/v1/tasks/" + taskId + "/cancel")
                        .header("Authorization", "Bearer " + leader)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("reason", "需求变更", "version", 0))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELED"));

        mockMvc.perform(get("/api/v1/projects/" + projectId)
                        .header("Authorization", "Bearer " + leader))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.progress.total").value(0))
                .andExpect(jsonPath("$.data.progress.percent").value(0));
    }

    @Test
    @DisplayName("取消任务必须写原因")
    void cancelRequiresReason() throws Exception {
        String leader = login(LEADER, DEMO_PASSWORD);
        long projectId = activeProjectWithMember(leader, "取消理由项目");
        long taskId = createTask(leader, projectId, userId(RESEARCHER_A), "取消理由任务");

        mockMvc.perform(post("/api/v1/tasks/" + taskId + "/cancel")
                        .header("Authorization", "Bearer " + leader)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("reason", " ", "version", 0))))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("非项目成员读取任务详情被拒，防止改 taskId 越权")
    void outsiderCannotReadTask() throws Exception {
        String leader = login(LEADER, DEMO_PASSWORD);
        long projectId = activeProjectWithMember(leader, "任务越权项目");
        long taskId = createTask(leader, projectId, userId(RESEARCHER_A), "越权读取任务");

        String outsider = login(RESEARCHER_B, DEMO_PASSWORD);
        mockMvc.perform(get("/api/v1/tasks/" + taskId)
                        .header("Authorization", "Bearer " + outsider))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PROJECT_MEMBER_REQUIRED"));
    }

    @Test
    @DisplayName("我的任务列表只返回指派给自己的任务")
    void mineOnlyReturnsOwnTasks() throws Exception {
        String leader = login(LEADER, DEMO_PASSWORD);
        long projectId = activeProjectWithMember(leader, "我的任务项目");
        createTask(leader, projectId, userId(RESEARCHER_A), "指派给A的任务");

        String member = login(RESEARCHER_A, DEMO_PASSWORD);
        MvcResult result = mockMvc.perform(get("/api/v1/tasks/mine")
                        .header("Authorization", "Bearer " + member))
                .andExpect(status().isOk())
                .andReturn();
        String body = result.getResponse().getContentAsString();
        Number total = JsonPath.read(body, "$.data.total");
        assertThat(total.longValue()).isGreaterThanOrEqualTo(1);
        java.util.List<Number> assignees = JsonPath.read(body, "$.data.items[*].assigneeId");
        assertThat(assignees).allMatch(id -> id.longValue() == userId(RESEARCHER_A));
    }

    @Test
    @DisplayName("移出项目后，我的任务不再返回该项目的任务")
    void mineExcludesTasksAfterProjectMembershipIsRemoved() throws Exception {
        String leader = login(LEADER, DEMO_PASSWORD);
        long projectId = activeProjectWithMember(leader, "权限收回项目");
        long memberId = userId(RESEARCHER_A);
        long taskId = createTask(leader, projectId, memberId, "权限收回测试任务");
        String member = login(RESEARCHER_A, DEMO_PASSWORD);

        MvcResult beforeRemoval = mockMvc.perform(get("/api/v1/tasks/mine")
                        .param("sort", "id,desc").param("size", "1")
                        .header("Authorization", "Bearer " + member))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].id").value(taskId))
                .andReturn();
        Number beforeTotal = JsonPath.read(beforeRemoval.getResponse().getContentAsString(), "$.data.total");

        mockMvc.perform(post("/api/v1/tasks/" + taskId + "/cancel")
                        .header("Authorization", "Bearer " + leader)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("reason", "无需继续", "version", 0))))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/api/v1/projects/" + projectId + "/members/" + memberId)
                        .header("Authorization", "Bearer " + leader))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/v1/tasks/" + taskId).header("Authorization", "Bearer " + member))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/tasks/mine")
                        .param("sort", "id,desc").param("size", "1")
                        .header("Authorization", "Bearer " + member))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(beforeTotal.longValue() - 1))
                .andExpect(jsonPath("$.data.items[?(@.id == " + taskId + ")]").isEmpty());
    }

    @Test
    @DisplayName("过期版本号操作任务返回 409")
    void staleTaskVersionRejected() throws Exception {
        String leader = login(LEADER, DEMO_PASSWORD);
        long projectId = activeProjectWithMember(leader, "任务版本项目");
        long taskId = createTask(leader, projectId, userId(RESEARCHER_A), "版本校验任务");

        String member = login(RESEARCHER_A, DEMO_PASSWORD);
        mockMvc.perform(post("/api/v1/tasks/" + taskId + "/start")
                        .header("Authorization", "Bearer " + member)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("version", 0))))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/tasks/" + taskId + "/submit")
                        .header("Authorization", "Bearer " + member)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("content", "交付", "version", 0))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));
    }
}
