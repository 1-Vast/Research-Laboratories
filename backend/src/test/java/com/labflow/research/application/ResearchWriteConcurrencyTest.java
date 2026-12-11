package com.labflow.research.application;

import com.labflow.research.application.command.CloseProjectCommand;
import com.labflow.research.application.command.CreateProjectCommand;
import com.labflow.research.application.command.CreateReportCommand;
import com.labflow.research.application.command.CreateTaskCommand;
import com.labflow.research.application.command.ReviewProjectCommand;
import com.labflow.research.application.command.UpdateProjectCommand;
import com.labflow.research.application.command.UpdateReportCommand;
import com.labflow.research.application.command.UpdateTaskCommand;
import com.labflow.research.domain.Project;
import com.labflow.research.domain.ProjectStatus;
import com.labflow.research.domain.ReviewDecision;
import com.labflow.research.infrastructure.persistence.ProjectRepositoryAdapter;
import com.labflow.research.infrastructure.persistence.TaskRepositoryAdapter;
import com.labflow.shared.error.BusinessException;
import com.labflow.shared.error.ErrorCode;
import org.junit.jupiter.api.Test;
import org.mockito.stubbing.Answer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;

@SpringBootTest
@ActiveProfiles("test")
class ResearchWriteConcurrencyTest {

    @Autowired
    private ProjectService projectService;
    @Autowired
    private TaskService taskService;
    @Autowired
    private ReportService reportService;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager transactionManager;

    @MockitoSpyBean
    private ProjectRepositoryAdapter projects;
    @MockitoSpyBean
    private TaskRepositoryAdapter tasks;
    @Test
    void competingProjectEditsRejectTheStaleVersion() throws Exception {
        long leader = userId("leader_demo");
        Project project = createProject(leader);
        synchronizeProjectWrites(project.id());

        assertThat(race(
                () -> projectService.update(project.id(), new UpdateProjectCommand("First", null, null, null, 0), leader),
                () -> projectService.update(project.id(), new UpdateProjectCommand("Second", null, null, null, 0), leader)))
                .containsExactlyInAnyOrder(null, ErrorCode.VERSION_CONFLICT);
        assertThat(version("projects", project.id())).isEqualTo(1);
    }

    @Test
    void competingTaskEditsRejectTheStaleVersion() throws Exception {
        long leader = userId("leader_demo");
        Project project = activateProject(leader);
        long id = taskService.create(project.id(), new CreateTaskCommand(leader, "Original", null, null, null), leader).id();
        CyclicBarrier barrier = new CyclicBarrier(2);
        doAnswer(afterRead(barrier)).when(tasks).findById(id);
        doAnswer(beforeRead(barrier)).when(tasks).findByIdForUpdate(id);

        assertThat(race(
                () -> taskService.update(id, new UpdateTaskCommand("First", null, null, null, 0), leader),
                () -> taskService.update(id, new UpdateTaskCommand("Second", null, null, null, 0), leader)))
                .containsExactlyInAnyOrder(null, ErrorCode.VERSION_CONFLICT);
        assertThat(version("tasks", id)).isEqualTo(1);
    }

    @Test
    void competingReportEditsRejectTheStaleVersion() throws Exception {
        long leader = userId("leader_demo");
        Project project = createProject(leader);
        long id = reportService.create(project.id(),
                new CreateReportCommand(LocalDate.of(2027, 6, 1), "Original work", null, "Next week", null), leader).id();
        synchronizeProjectWrites(project.id());

        assertThat(race(
                () -> reportService.update(id, new UpdateReportCommand("First", null, "Next week", null, 0), leader),
                () -> reportService.update(id, new UpdateReportCommand("Second", null, "Next week", null, 0), leader)))
                .containsExactlyInAnyOrder(null, ErrorCode.VERSION_CONFLICT);
        assertThat(version("reports", id)).isEqualTo(1);
    }

    @Test
    void taskCreationCannotRacePastTheOpenTaskCheckOnProjectClose() throws Exception {
        long leader = userId("leader_demo");
        Project project = activateProject(leader);
        publishDeliverable(project.id(), leader);
        synchronizeProjectWrites(project.id());

        ErrorCode[] results = race(
                () -> projectService.requestClose(project.id(), new CloseProjectCommand("Complete", project.version()), leader),
                () -> taskService.create(project.id(), new CreateTaskCommand(leader, "Late task", null, null, null), leader));
        String status = jdbc.queryForObject("select status from projects where id = ?", String.class, project.id());
        if (ProjectStatus.CLOSING.name().equals(status)) {
            assertThat(results).containsExactly(null, ErrorCode.INVALID_STATE_TRANSITION);
        } else {
            assertThat(status).isEqualTo(ProjectStatus.ACTIVE.name());
            assertThat(results).containsExactly(ErrorCode.OPEN_TASKS_EXIST, null);
        }
    }

    @Test
    void reportEditWaitingForProjectArchivalCannotWriteAfterCommit() throws Exception {
        long leader = userId("leader_demo");
        long pi = userId("pi_demo");
        Project project = activateProject(leader);
        publishDeliverable(project.id(), leader);
        long reportId = reportService.create(project.id(),
                new CreateReportCommand(LocalDate.of(2027, 6, 1), "Before archival", null, null, null), leader).id();
        Project closing = projectService.requestClose(project.id(),
                new CloseProjectCommand("Complete", project.version()), leader);

        CountDownLatch archivedInTransaction = new CountDownLatch(1);
        CountDownLatch editorReachedProjectLock = new CountDownLatch(1);
        doAnswer(call -> {
            if (archivedInTransaction.getCount() == 0) {
                editorReachedProjectLock.countDown();
            }
            return call.callRealMethod();
        }).when(projects).findByIdForUpdate(project.id());

        ExecutorService workers = Executors.newFixedThreadPool(2);
        try {
            Future<?> archival = workers.submit(() -> new TransactionTemplate(transactionManager)
                    .executeWithoutResult(transaction -> {
                        projectService.approveClose(project.id(),
                                new ReviewProjectCommand(ReviewDecision.APPROVE, null, closing.version()), pi);
                        archivedInTransaction.countDown();
                        try {
                            assertThat(editorReachedProjectLock.await(10, TimeUnit.SECONDS)).isTrue();
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                            throw new IllegalStateException(interrupted);
                        }
                    }));
            assertThat(archivedInTransaction.await(10, TimeUnit.SECONDS)).isTrue();
            Future<ErrorCode> edit = workers.submit(() -> execute(() -> reportService.update(reportId,
                    new UpdateReportCommand("After archival", null, null, null, 0), leader)));
            archival.get(15, TimeUnit.SECONDS);
            assertThat(edit.get(15, TimeUnit.SECONDS)).isEqualTo(ErrorCode.INVALID_STATE_TRANSITION);
            assertThat(reportService.get(reportId, leader).work()).isEqualTo("Before archival");
            assertThat(version("reports", reportId)).isZero();
        } finally {
            workers.shutdownNow();
        }
    }

    private void publishDeliverable(long projectId, long leader) {
        jdbc.update("""
                INSERT INTO artifacts (project_id, author_id, title, type, status, reviewer_id,
                                       version, created_at, updated_at)
                VALUES (?, ?, 'Deliverable', 'EXPERIMENT_REPORT', 'PUBLISHED', ?,
                        2, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """, projectId, leader, userId("pi_demo"));
    }

    private Project createProject(long leader) {
        Long lab = jdbc.queryForObject("select id from labs where code = 'LAB-A'", Long.class);
        return projectService.create(new CreateProjectCommand(lab, "Concurrent edits", "Objective", null, null), leader);
    }

    private Project activateProject(long leader) {
        Project project = createProject(leader);
        Project pending = projectService.submit(project.id(), project.version(), leader);
        return projectService.approve(project.id(),
                new ReviewProjectCommand(ReviewDecision.APPROVE, null, pending.version()), userId("pi_demo"));
    }

    private void synchronizeProjectWrites(long id) {
        CyclicBarrier barrier = new CyclicBarrier(2);
        doAnswer(afterRead(barrier)).when(projects).findById(id);
        doAnswer(beforeRead(barrier)).when(projects).findByIdForUpdate(id);
    }

    // A plain load waits after the read, allowing both transactions to hold the stale snapshot.
    private Answer<Object> afterRead(CyclicBarrier barrier) {
        return call -> {
            Object loaded = call.callRealMethod();
            barrier.await(10, TimeUnit.SECONDS);
            return loaded;
        };
    }

    // A locking load waits before reading so neither worker holds the lock at the barrier.
    private Answer<Object> beforeRead(CyclicBarrier barrier) {
        return call -> {
            barrier.await(10, TimeUnit.SECONDS);
            return call.callRealMethod();
        };
    }

    private ErrorCode[] race(Runnable first, Runnable second) throws Exception {
        ExecutorService workers = Executors.newFixedThreadPool(2);
        try {
            Future<ErrorCode> firstResult = workers.submit(() -> execute(first));
            Future<ErrorCode> secondResult = workers.submit(() -> execute(second));
            return new ErrorCode[] {firstResult.get(30, TimeUnit.SECONDS), secondResult.get(30, TimeUnit.SECONDS)};
        } finally {
            workers.shutdownNow();
        }
    }

    private ErrorCode execute(Runnable action) {
        try {
            action.run();
            return null;
        } catch (BusinessException failure) {
            return failure.code();
        }
    }

    private long userId(String name) {
        return jdbc.queryForObject("select id from users where username = ?", Long.class, name);
    }

    private int version(String table, long id) {
        return jdbc.queryForObject("select version from " + table + " where id = ?", Integer.class, id);
    }
}
