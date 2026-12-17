package com.labflow.research.application;

import com.labflow.research.application.command.CreateReportCommand;
import com.labflow.research.application.command.ReviewReportCommand;
import com.labflow.research.application.command.UpdateReportCommand;
import com.labflow.research.domain.Project;
import com.labflow.research.domain.ProjectStatus;
import com.labflow.research.domain.Report;
import com.labflow.research.domain.ReportStatus;
import com.labflow.research.domain.Task;
import com.labflow.research.domain.repository.LabScopeRepository;
import com.labflow.research.domain.repository.ProjectMemberRepository;
import com.labflow.research.domain.repository.ProjectRepository;
import com.labflow.research.domain.repository.ReportRepository;
import com.labflow.research.domain.repository.TaskRepository;
import com.labflow.shared.api.PageResult;
import com.labflow.shared.api.SortSpec;
import com.labflow.shared.audit.AuditRecorder;
import com.labflow.shared.error.BusinessException;
import com.labflow.shared.error.ErrorCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 周报工作流用例：编写、提交、审核、退回重提。
 *
 * <p>三条不变量：同项目 + 同作者 + 同一周唯一；提交后正文只读；作者不能审核自己的周报。
 * 唯一性既有服务层预检（给出可读提示），也有数据库 `uq_reports_week` 兜底（防并发）。</p>
 */
@Service
public class ReportService {

    private static final Set<String> SORTABLE_FIELDS = Set.of("id", "weekStart", "status", "createdAt", "updatedAt");

    private final ReportRepository reports;
    private final ProjectRepository projects;
    private final ProjectMemberRepository members;
    private final TaskRepository tasks;
    private final LabScopeRepository labScope;
    private final Clock clock;
    private final AuditRecorder audit;

    public ReportService(ReportRepository reports, ProjectRepository projects,
                         ProjectMemberRepository members, TaskRepository tasks,
                         LabScopeRepository labScope, Clock clock, AuditRecorder audit) {
        this.reports = reports;
        this.projects = projects;
        this.members = members;
        this.tasks = tasks;
        this.labScope = labScope;
        this.clock = clock;
        this.audit = audit;
    }

    public record ReportPage(PageResult<Report> page, boolean archived, List<Long> reviewableIds) {}

    @Transactional(readOnly = true)
    public ReportPage list(Long projectId, Long authorId, ReportStatus status, LocalDate weekStart,
                           int page, int size, String sort, Long actorId) {
        Project project = requireProject(projectId);
        ReviewScope scope = assertCanReadProject(project, actorId);
        SortSpec sortSpec = SortSpec.parse(sort, SORTABLE_FIELDS, "weekStart");
        LocalDate monday = weekStart == null ? null : Report.normalizeWeekStart(weekStart);
        PageResult<Report> result = reports.search(projectId, actorId, scope.reviewer(), authorId, status,
                monday, page, size, sortSpec);
        boolean archived = project.status() == ProjectStatus.ARCHIVED;
        List<Long> reviewableIds = archived ? List.of() : result.items().stream()
                .filter(report -> report.status() == ReportStatus.SUBMITTED && !report.isAuthor(actorId))
                .filter(report -> scope.responsibleFor(project, report))
                .map(Report::id).toList();
        return new ReportPage(result, archived, reviewableIds);
    }

    @Transactional(readOnly = true)
    public Report get(Long id, Long actorId) {
        Report report = require(id);
        boolean reviewer = assertCanReadProject(requireProject(report.projectId()), actorId).reviewer();
        if (!report.isAuthor(actorId) && !(reviewer && report.isLocked())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "无权查看该周报");
        }
        return report;
    }

    @Transactional(readOnly = true)
    public List<Long> taskIds(Long id, Long actorId) {
        Report report = get(id, actorId);
        return reports.findTaskIds(report.id());
    }

    /**
     * 批量取整页周报的关联任务，供列表接口一次性填充 {@code taskIds}。
     * <p>列表接口若直接返回空集合，前端编辑草稿周报时会把已有任务关联清空——这是静默丢数据。</p>
     */
    @Transactional(readOnly = true)
    public Map<Long, List<Long>> taskIdsOf(List<Long> reportIds) {
        return reports.findTaskIdsByReports(reportIds);
    }

    @Transactional
    public Report create(Long projectId, CreateReportCommand command, Long actorId) {
        Project project = lockProject(projectId);
        if (!members.isActiveMember(projectId, actorId)) {
            throw new BusinessException(ErrorCode.PROJECT_MEMBER_REQUIRED, "只有项目成员可以提交周报");
        }
        assertWritableProject(project);
        Instant now = Instant.now(clock);
        Report draft = Report.create(projectId, actorId, command.weekStart(), command.work(),
                command.blockers(), command.nextPlan(), now);
        if (reports.existsWeek(projectId, actorId, draft.weekStart())) {
            throw new BusinessException(ErrorCode.DUPLICATE_REPORT_WEEK);
        }
        Report saved = reports.save(draft);
        linkTasks(projectId, saved.id(), command.taskIds());
        audit.record(actorId, "report.create", "report", saved.id(), AuditRecorder.RESULT_SUCCESS,
                "projectId=" + projectId);
        return saved;
    }

    @Transactional
    public Report update(Long id, UpdateReportCommand command, Long actorId) {
        Project project = lockReportProject(id);
        Report report = requireForUpdate(id);
        assertAuthor(report, actorId);
        assertWritableProject(project);
        assertVersion(report, command.version());
        report.update(command.work(), command.blockers(), command.nextPlan(), Instant.now(clock));
        Report saved = reports.save(report);
        linkTasks(report.projectId(), id, command.taskIds());
        audit.record(actorId, "report.update", "report", id, AuditRecorder.RESULT_SUCCESS, null);
        return saved;
    }

    @Transactional
    public void delete(Long id, Long actorId) {
        Project project = lockReportProject(id);
        Report report = requireForUpdate(id);
        assertAuthor(report, actorId);
        assertWritableProject(project);
        report.assertDeletable();
        reports.delete(report);
        audit.record(actorId, "report.delete", "report", id, AuditRecorder.RESULT_SUCCESS, null);
    }

    @Transactional
    public Report submit(Long id, Integer version, Long actorId) {
        Project project = lockReportProject(id);
        Report report = requireForUpdate(id);
        assertAuthor(report, actorId);
        if (project.status() != ProjectStatus.ACTIVE) {
            throw new BusinessException(ErrorCode.INVALID_STATE_TRANSITION, "只有进行中的项目可以提交周报");
        }
        assertVersion(report, version);
        report.submit(Instant.now(clock));
        Report saved = reports.save(report);
        audit.record(actorId, "report.submit", "report", id, AuditRecorder.RESULT_SUCCESS, null);
        return saved;
    }

    /** 负责人审核项目成员；负责人的周报由本实验室 PI 审核。 */
    @Transactional
    public Report review(Long id, ReviewReportCommand command, Long actorId) {
        Project project = lockReportProject(id);
        Report report = requireForUpdate(id);
        if (report.isAuthor(actorId)) {
            throw new BusinessException(ErrorCode.SELF_REVIEW_FORBIDDEN, "不能审核自己提交的周报");
        }
        if (!reviewScope(project, actorId).responsibleFor(project, report)) {
            throw new BusinessException(ErrorCode.PROJECT_LEADER_REQUIRED, "只有该周报对应的负责人可以审核");
        }
        assertWritableProject(project);
        assertVersion(report, command.version());
        report.review(actorId, command.decision(), command.note(), Instant.now(clock));
        Report saved = reports.save(report);
        audit.record(actorId, "report.review", "report", id, AuditRecorder.RESULT_SUCCESS,
                "decision=" + command.decision());
        return saved;
    }

    /** 关联任务必须属于同一项目，否则周报会混入别的项目进度。 */
    private void linkTasks(Long projectId, Long reportId, List<Long> taskIds) {
        if (taskIds == null) {
            return;
        }
        // Lock tasks before touching report_tasks, matching task deletion's cascade order.
        List<Long> distinct = taskIds.stream().filter(Objects::nonNull).distinct().sorted().toList();
        for (Long taskId : distinct) {
            Task task = tasks.findByIdForUpdate(taskId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.TASK_NOT_FOUND, "关联任务不存在：" + taskId));
            if (!projectId.equals(task.projectId())) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "只能关联同一项目下的任务");
            }
        }
        reports.linkTasks(reportId, distinct);
    }

    /** 每页只查一次成员与 PI 身份，列表与审核写入共用同一条作者归属规则。 */
    private record ReviewScope(boolean member, boolean leader, boolean pi) {
        boolean reviewer() {
            return leader || pi;
        }

        boolean responsibleFor(Project project, Report report) {
            return project.isLeader(report.authorId()) ? pi : leader;
        }
    }

    private ReviewScope reviewScope(Project project, Long actorId) {
        boolean member = members.isActiveMember(project.id(), actorId);
        boolean leader = project.isLeader(actorId) && member;
        // 负责人提交的周报不能自审，负责人无需再查 PI 身份。
        return new ReviewScope(member, leader, !leader && labScope.isPi(project.labId(), actorId));
    }

    private ReviewScope assertCanReadProject(Project project, Long actorId) {
        ReviewScope scope = reviewScope(project, actorId);
        if (!scope.reviewer() && !scope.member()) {
            throw new BusinessException(ErrorCode.PROJECT_MEMBER_REQUIRED);
        }
        return scope;
    }

    private void assertAuthor(Report report, Long actorId) {
        if (!report.isAuthor(actorId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "只有作者本人可以操作该周报");
        }
        if (!members.isActiveMember(report.projectId(), actorId)) {
            throw new BusinessException(ErrorCode.PROJECT_MEMBER_REQUIRED);
        }
    }

    private void assertVersion(Report report, Integer expected) {
        if (expected != null && expected != report.version()) {
            throw new BusinessException(ErrorCode.VERSION_CONFLICT,
                    "周报已被他人修改（当前版本 " + report.version() + "），请刷新后重试");
        }
    }

    private void assertWritableProject(Project project) {
        if (project.status() == ProjectStatus.ARCHIVED) {
            throw new BusinessException(ErrorCode.INVALID_STATE_TRANSITION, "归档项目的周报只读");
        }
    }

    private Project lockReportProject(Long reportId) {
        // Read only the foreign key before locking the project, then the report and its tasks.
        Long projectId = reports.findProjectId(reportId)
                .orElseThrow(() -> new BusinessException(ErrorCode.REPORT_NOT_FOUND));
        return lockProject(projectId);
    }

    private Project lockProject(Long projectId) {
        return projects.findByIdForUpdate(projectId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PROJECT_NOT_FOUND));
    }

    private Report requireForUpdate(Long id) {
        return reports.findByIdForUpdate(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.REPORT_NOT_FOUND));
    }

    private Report require(Long id) {
        return reports.findById(id).orElseThrow(() -> new BusinessException(ErrorCode.REPORT_NOT_FOUND));
    }

    private Project requireProject(Long projectId) {
        return projects.findById(projectId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PROJECT_NOT_FOUND));
    }
}
