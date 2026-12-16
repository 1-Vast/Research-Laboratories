package com.labflow.research.application;

import com.labflow.research.application.command.CreateTaskCommand;
import com.labflow.research.application.command.ReviewTaskCommand;
import com.labflow.research.application.command.SubmitTaskCommand;
import com.labflow.research.application.command.UpdateTaskCommand;
import com.labflow.research.domain.ArtifactAttachment;
import com.labflow.research.domain.Project;
import com.labflow.research.domain.ReviewDecision;
import com.labflow.research.domain.Task;
import com.labflow.research.domain.TaskAttachment;
import com.labflow.research.domain.TaskStatus;
import com.labflow.research.domain.TaskSubmission;
import com.labflow.research.domain.repository.ProjectMemberRepository;
import com.labflow.research.domain.repository.ProjectRepository;
import com.labflow.research.domain.repository.TaskAttachmentRepository;
import com.labflow.research.domain.repository.TaskRepository;
import com.labflow.research.infrastructure.TaskAttachmentFiles;
import com.labflow.shared.api.PageResult;
import com.labflow.shared.api.SortSpec;
import com.labflow.shared.audit.AuditRecorder;
import com.labflow.shared.error.BusinessException;
import com.labflow.shared.error.ErrorCode;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.time.Clock;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 任务工作流用例：分派、开始、提交、验收、退回、取消。
 *
 * <p>关键点：所有按 {@code taskId} 访问的接口，都必须先由任务反查所属项目，
 * 再用项目成员关系校验归属。只校验 URL 上的 projectId 是可以被绕过的
 * （改 taskId 就能读到别人项目的任务）。</p>
 */
@Service
public class TaskService {

    private static final Set<String> SORTABLE_FIELDS =
            Set.of("id", "title", "status", "priority", "dueAt", "createdAt", "updatedAt");

    private final TaskRepository tasks;
    private final TaskAttachmentRepository attachments;
    private final TaskAttachmentFiles files;
    private final ProjectRepository projects;
    private final ProjectMemberRepository members;
    private final ProjectScopeService scope;
    private final Clock clock;
    private final AuditRecorder audit;
    private final ApplicationEventPublisher events;

    public TaskService(TaskRepository tasks, ProjectRepository projects, ProjectMemberRepository members,
                       ProjectScopeService scope, Clock clock, AuditRecorder audit,
                       TaskAttachmentRepository attachments, TaskAttachmentFiles files,
                       ApplicationEventPublisher events) {
        this.tasks = tasks;
        this.projects = projects;
        this.members = members;
        this.scope = scope;
        this.clock = clock;
        this.audit = audit;
        this.attachments = attachments;
        this.files = files;
        this.events = events;
    }

    public record SubmissionHistory(TaskSubmission submission, List<TaskAttachment> attachments) {}

    public record AttachmentDownload(TaskAttachment attachment, InputStream content) {}

    @Transactional(readOnly = true)
    public PageResult<Task> list(Long projectId, TaskStatus status, Long assigneeId, String keyword,
                                 int page, int size, String sort, Long actorId) {
        Project project = requireProject(projectId);
        scope.assertCanRead(project, actorId);
        SortSpec sortSpec = SortSpec.parse(sort, SORTABLE_FIELDS, "createdAt");
        return tasks.search(projectId, status, assigneeId, keyword, page, size, sortSpec);
    }

    /** 「我的任务」：返回本人受派且当前仍有权访问项目的任务。 */
    @Transactional(readOnly = true)
    public PageResult<Task> mine(Long actorId, TaskStatus status, int page, int size, String sort) {
        SortSpec sortSpec = SortSpec.parse(sort, SORTABLE_FIELDS, "dueAt");
        return tasks.searchMine(actorId, scope.piLabIds(actorId), status, page, size, sortSpec);
    }

    @Transactional(readOnly = true)
    public Task get(Long taskId, Long actorId) {
        Task task = requireTask(taskId);
        scope.assertCanRead(requireProject(task.projectId()), actorId);
        return task;
    }

    @Transactional(readOnly = true)
    public List<SubmissionHistory> submissions(Long taskId, Long actorId) {
        get(taskId, actorId);
        List<TaskSubmission> history = tasks.findSubmissions(taskId);
        var bySubmission = attachments.findSubmitted(taskId).stream()
                .collect(Collectors.groupingBy(TaskAttachment::submissionId));
        return history.stream()
                .map(submission -> new SubmissionHistory(submission,
                        bySubmission.getOrDefault(submission.id(), List.of())))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<TaskAttachment> stagedAttachments(Long taskId, Long actorId) {
        Task task = get(taskId, actorId);
        task.assertCanSubmit(actorId);
        Instant now = clock.instant();
        return attachments.findUnbound(taskId, actorId).stream().filter(attachment -> attachment.availableAt(now))
                .toList();
    }

    @Transactional
    public TaskAttachment reserveAttachment(Long taskId, String fileName, long size, Long actorId) {
        requireSubmittableTaskForUpdate(taskId, actorId, null);
        if (attachments.findUnbound(taskId, actorId).size() >= SubmitTaskCommand.MAX_ATTACHMENTS) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "每个任务最多暂存 20 个附件");
        }
        if (fileName == null || fileName.length() > 255) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "附件文件名不合法");
        }
        String contentType = ArtifactAttachment.allowedType(fileName);
        if (size < 1 || size > ArtifactAttachment.MAX_SIZE) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "附件大小必须在 1 字节到 20 MB 之间");
        }
        files.requireConfigured();
        TaskAttachment attachment = new TaskAttachment(UUID.randomUUID(), taskId, null, fileName, contentType,
                size, Instant.now(clock), null);
        attachments.reserve(attachment, actorId);
        return attachment;
    }

    @Transactional
    public void completeAttachment(Long taskId, UUID id, MultipartFile file, Long actorId) {
        // 与提交、取消和过期清理共用任务行锁，避免在删除预登记后仍写入对象。
        requireSubmittableTaskForUpdate(taskId, actorId, null);
        TaskAttachment attachment = requireUnboundAttachment(taskId, id, actorId);
        if (attachment.ready()) {
            return;
        }
        if (!attachment.createdAt().plus(TaskAttachment.UPLOAD_TTL).isAfter(clock.instant())) {
            throw new BusinessException(ErrorCode.INVALID_STATE_TRANSITION, "上传登记已过期，请重新添加附件");
        }
        files.upload(attachment, file);
        attachments.markUploaded(id, Instant.now(clock));
    }

    @Transactional
    void releaseFailedReservation(Long taskId, UUID id, Long actorId) {
        requireTaskForUpdate(taskId);
        attachments.findUnbound(taskId, actorId).stream()
                .filter(item -> item.id().equals(id) && !item.ready())
                .findFirst().ifPresent(item -> discardStagedAttachment(item, actorId));
    }

    @Transactional
    public void discardAttachment(Long taskId, UUID id, Long actorId) {
        requireSubmittableTaskForUpdate(taskId, actorId, null);
        discardStagedAttachment(requireUnboundAttachment(taskId, id, actorId), actorId);
    }

    private TaskAttachment requireUnboundAttachment(Long taskId, UUID id, Long actorId) {
        return attachments.findUnbound(taskId, actorId).stream()
                .filter(staged -> staged.id().equals(id)).findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "暂存附件不存在"));
    }

    @Transactional(readOnly = true)
    public AttachmentDownload downloadAttachment(Long taskId, UUID id, Long actorId) {
        get(taskId, actorId);
        TaskAttachment attachment = attachments.findSubmitted(taskId, id)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "交付附件不存在"));
        return new AttachmentDownload(attachment, files.open(attachment));
    }

    @Transactional
    public Task create(Long projectId, CreateTaskCommand command, Long actorId) {
        // Share the project lock with requestClose, which checks for open tasks.
        Project project = projects.findByIdForUpdate(projectId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PROJECT_NOT_FOUND));
        scope.assertLeader(project, actorId);
        project.assertActiveForTask();
        if (!members.isActiveMember(projectId, command.assigneeId())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "受派人必须是该项目成员");
        }
        Task saved = tasks.save(Task.create(projectId, command.assigneeId(), command.title(),
                command.description(), command.priority(), command.dueAt(), Instant.now(clock)));
        audit.record(actorId, "task.create", "task", saved.id(), AuditRecorder.RESULT_SUCCESS,
                "projectId=" + projectId + ",assigneeId=" + command.assigneeId());
        events.publishEvent(new TaskChanged(saved));
        return saved;
    }

    @Transactional
    public Task update(Long taskId, UpdateTaskCommand command, Long actorId) {
        Task task = loadManageable(taskId, actorId);
        assertVersion(task, command.version());
        task.update(command.title(), command.description(), command.priority(), command.dueAt(),
                Instant.now(clock));
        Task saved = tasks.save(task);
        audit.record(actorId, "task.update", "task", taskId, AuditRecorder.RESULT_SUCCESS, null);
        return saved;
    }

    @Transactional
    public void delete(Long taskId, Long actorId) {
        Task task = loadManageable(taskId, actorId);
        task.assertDeletable();
        tasks.delete(task);
        audit.record(actorId, "task.delete", "task", taskId, AuditRecorder.RESULT_SUCCESS, null);
    }

    /** 开始任务：只有受派人本人可以操作，领域层再校验一次状态。 */
    @Transactional
    public Task start(Long taskId, Integer version, Long actorId) {
        Task task = requireTaskForUpdate(taskId);
        Project project = requireProject(task.projectId());
        scope.assertCanRead(project, actorId);
        project.assertActiveForTask();
        assertVersion(task, version);
        task.start(actorId, Instant.now(clock));
        Task saved = tasks.save(task);
        audit.record(actorId, "task.start", "task", taskId, AuditRecorder.RESULT_SUCCESS, null);
        return saved;
    }

    @Transactional
    public Task submit(Long taskId, SubmitTaskCommand command, Long actorId) {
        Task task = requireSubmittableTaskForUpdate(taskId, actorId, command.version());
        List<UUID> ids = command.attachmentIds() == null ? List.of() : command.attachmentIds();
        if (ids.size() > SubmitTaskCommand.MAX_ATTACHMENTS || ids.stream().anyMatch(Objects::isNull)
                || new HashSet<>(ids).size() != ids.size()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "附件列表包含无效或重复的附件编号");
        }
        Instant now = Instant.now(clock);
        checkStagedAttachments(taskId, actorId, ids, now);
        int submissionNo = tasks.nextSubmissionNo(taskId);
        TaskSubmission submission = task.submit(actorId, command.content(), !ids.isEmpty(), submissionNo, now);
        Task saved = tasks.save(task);
        TaskSubmission snapshot = tasks.saveSubmission(submission);
        for (UUID id : ids) {
            if (!attachments.bind(id, taskId, actorId, snapshot.id(), now.minus(TaskAttachment.STAGING_TTL))) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "附件不属于本次交付、已绑定或已过期");
            }
        }
        audit.record(actorId, "task.submit", "task", taskId, AuditRecorder.RESULT_SUCCESS,
                "submissionNo=" + submissionNo);
        return saved;
    }

    // 在任务行锁内比较快照。暂存区由同一受派人的多个窗口共享，未选择的附件不能视作删除请求。
    private void checkStagedAttachments(Long taskId, Long actorId, List<UUID> ids, Instant now) {
        List<TaskAttachment> staged = attachments.findUnbound(taskId, actorId);
        Set<UUID> available = staged.stream().filter(item -> item.availableAt(now))
                .map(TaskAttachment::id).collect(Collectors.toSet());
        if (!available.containsAll(ids)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "附件不属于本次交付、已移除或已过期，请刷新附件");
        }
        if (available.size() != ids.size()) {
            throw new BusinessException(ErrorCode.VERSION_CONFLICT, "暂存附件已变化，请刷新附件并确认后重新提交");
        }
        if (staged.stream().anyMatch(item -> !item.ready()
                && item.createdAt().plus(TaskAttachment.UPLOAD_TTL).isAfter(now))) {
            throw new BusinessException(ErrorCode.VERSION_CONFLICT, "还有附件正在上传，请等待完成后刷新附件");
        }
    }

    /** 一般由负责人验收，负责人的交付由本实验室 PI 验收。领域层禁止自审。 */
    @Transactional
    public Task review(Long taskId, ReviewTaskCommand command, Long actorId) {
        Task task = requireTaskForUpdate(taskId);
        Project project = requireProject(task.projectId());
        if (project.isLeader(task.assigneeId()) && !project.isLeader(actorId)) {
            scope.assertLabPi(project, actorId);
        } else {
            scope.assertLeader(project, actorId);
        }
        assertVersion(task, command.version());
        Instant now = Instant.now(clock);
        task.review(actorId, command.decision(), command.note(), now);
        Task saved = tasks.save(task);
        markLatestSubmissionReviewed(taskId, command, actorId, now);
        audit.record(actorId, "task.review", "task", taskId, AuditRecorder.RESULT_SUCCESS,
                "decision=" + command.decision());
        events.publishEvent(new TaskChanged(saved));
        return saved;
    }

    @Transactional
    public Task cancel(Long taskId, String reason, Integer version, Long actorId) {
        Task task = loadManageable(taskId, actorId);
        assertVersion(task, version);
        task.cancel(reason, Instant.now(clock));
        Task saved = tasks.save(task);
        discardStagedAttachments(taskId, task.assigneeId());
        audit.record(actorId, "task.cancel", "task", taskId, AuditRecorder.RESULT_SUCCESS, null);
        return saved;
    }

    private Task requireSubmittableTaskForUpdate(Long taskId, Long actorId, Integer expectedVersion) {
        Task task = requireTaskForUpdate(taskId);
        Project project = requireProject(task.projectId());
        scope.assertCanRead(project, actorId);
        project.assertActiveForTask();
        assertVersion(task, expectedVersion);
        task.assertCanSubmit(actorId);
        return task;
    }

    private void discardStagedAttachment(TaskAttachment attachment, Long actorId) {
        if (attachments.discard(attachment.id(), attachment.taskId(), actorId)) {
            files.discard(attachment);
        }
    }

    private void discardStagedAttachments(Long taskId, Long actorId) {
        attachments.findUnbound(taskId, actorId).forEach(attachment -> discardStagedAttachment(attachment, actorId));
    }

    private void markLatestSubmissionReviewed(Long taskId, ReviewTaskCommand command, Long actorId, Instant now) {
        List<TaskSubmission> submissions = tasks.findSubmissions(taskId);
        for (int i = submissions.size() - 1; i >= 0; i--) {
            TaskSubmission submission = submissions.get(i);
            if (submission.reviewStatus() == TaskSubmission.Status.SUBMITTED) {
                submission.markReviewed(command.decision() == ReviewDecision.APPROVE, actorId,
                        command.note(), now);
                tasks.saveSubmission(submission);
                return;
            }
        }
    }

    /** 修改 / 删除 / 取消：必须是项目负责人。 */
    private Task loadManageable(Long taskId, Long actorId) {
        Task task = requireTaskForUpdate(taskId);
        scope.assertLeader(requireProject(task.projectId()), actorId);
        return task;
    }

    private void assertVersion(Task task, Integer expected) {
        if (expected != null && expected != task.version()) {
            throw new BusinessException(ErrorCode.VERSION_CONFLICT,
                    "任务已被他人修改（当前版本 " + task.version() + "），请刷新后重试");
        }
    }

    private Task requireTaskForUpdate(Long taskId) {
        return tasks.findByIdForUpdate(taskId)
                .orElseThrow(() -> new BusinessException(ErrorCode.TASK_NOT_FOUND));
    }

    private Task requireTask(Long taskId) {
        return tasks.findById(taskId).orElseThrow(() -> new BusinessException(ErrorCode.TASK_NOT_FOUND));
    }

    private Project requireProject(Long projectId) {
        return projects.findById(projectId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PROJECT_NOT_FOUND));
    }
}
