package com.labflow.research;

import com.labflow.research.infrastructure.ArtifactStorage;
import com.labflow.support.ApiTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.io.ByteArrayInputStream;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class LabMembershipRevocationApiTest extends ApiTestSupport {
    private static final String API = "/api/v1";
    private static final byte[] FILE_BYTES = {1, 2, 3};
    private record ArchivedProject(long labId, String name, long projectId, long taskId, long reportId,
                                   long artifactId, long artifactAttachmentId, UUID taskAttachmentId) {
    }

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private ArtifactStorage storage;

    @Test
    void leavingLabRevokesArchivedAccessForLeaderAndMemberButRetainsHistory() throws Exception {
        long leaderId = userId("leader_demo");
        long memberId = userId(RESEARCHER_USERNAME);
        long piId = userId("pi_demo");
        String leader = login("leader_demo", DEMO_PASSWORD);
        String member = loginAsResearcher();
        String pi = login("pi_demo", DEMO_PASSWORD);
        ArchivedProject archive = archive(leaderId, memberId, piId);
        ArchivedProject other = archive(leaderId, memberId, piId);
        when(storage.open(anyString())).thenAnswer(invocation -> new ByteArrayInputStream(FILE_BYTES));

        getWithToken(API + "/projects/" + archive.projectId(), leader).andExpect(status().isOk());
        getWithToken(API + "/projects/" + archive.projectId(), member).andExpect(status().isOk());
        getWithToken(API + "/reports/" + archive.reportId(), leader).andExpect(status().isOk());
        getWithToken(API + "/attachments/" + archive.artifactAttachmentId() + "/content", member)
                .andExpect(status().isOk()).andExpect(content().bytes(FILE_BYTES));
        getWithToken(taskFilePath(archive), leader).andExpect(status().isOk()).andExpect(content().bytes(FILE_BYTES));

        removeLabMember(archive.labId(), leaderId, pi);
        removeLabMember(archive.labId(), memberId, pi);

        assertRevoked(archive, leader);
        assertRevoked(archive, member);
        getWithToken(API + "/tasks/mine?size=100", leader).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[?(@.id == " + other.taskId() + ")]").isNotEmpty());
        getWithToken(API + "/projects/" + other.projectId(), member).andExpect(status().isOk());
        getWithToken(API + "/projects/" + archive.projectId(), pi).andExpect(status().isOk());
        getWithToken(API + "/attachments/" + archive.artifactAttachmentId() + "/content", pi)
                .andExpect(status().isOk()).andExpect(content().bytes(FILE_BYTES));
        assertThat(jdbc.queryForList("""
                select user_id from project_members where project_id = ? and active = false
                """, Long.class, archive.projectId())).containsExactlyInAnyOrder(leaderId, memberId);
        assertThat(jdbc.queryForObject("select leader_id from projects where id = ?",
                Long.class, archive.projectId())).isEqualTo(leaderId);
    }

    @Test
    void legacyActiveProjectMembershipCannotBypassInactiveLabMembershipOrSurviveLabReentry() throws Exception {
        long leaderId = userId("leader_demo");
        long memberId = userId(RESEARCHER_USERNAME);
        String leader = login("leader_demo", DEMO_PASSWORD);
        String member = loginAsResearcher();
        String pi = login("pi_demo", DEMO_PASSWORD);
        ArchivedProject archive = archive(leaderId, memberId, userId("pi_demo"));

        // Simulate lab exits recorded by versions that left project memberships active.
        jdbc.update("update lab_members set active = false where lab_id = ? and user_id in (?, ?)",
                archive.labId(), leaderId, memberId);
        assertRevoked(archive, leader);
        assertRevoked(archive, member);

        mockMvc.perform(put(API + "/labs/" + archive.labId() + "/members/" + leaderId)
                        .header("Authorization", "Bearer " + pi))
                .andExpect(status().isOk());
        getWithToken(API + "/labs/" + archive.labId(), leader).andExpect(status().isOk());
        assertRevoked(archive, leader);
    }

    private void assertRevoked(ArchivedProject archive, String token) throws Exception {
        String projectPath = API + "/projects/" + archive.projectId();
        getWithToken(API + "/projects?keyword=" + archive.name(), token).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0));
        getWithToken(API + "/tasks/mine?size=100", token).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[?(@.id == " + archive.taskId() + ")]").isEmpty());
        for (String path : new String[] {
                projectPath, projectPath + "/tasks", projectPath + "/reports", projectPath + "/artifacts",
                API + "/tasks/" + archive.taskId(), API + "/tasks/" + archive.taskId() + "/submissions",
                API + "/reports/" + archive.reportId(), API + "/artifacts/" + archive.artifactId(),
                API + "/attachments/" + archive.artifactAttachmentId() + "/content", taskFilePath(archive)
        }) {
            getWithToken(path, token).andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("PROJECT_MEMBER_REQUIRED"));
        }
    }

    private ArchivedProject archive(long leaderId, long memberId, long piId) {
        String name = "VERIFY-EXIT-" + UUID.randomUUID().toString().substring(0, 12);
        jdbc.update("""
                insert into labs (code, name, created_at, updated_at)
                values (?, ?, current_timestamp, current_timestamp)
                """, name, name);
        long lab = jdbc.queryForObject("select id from labs where code = ?", Long.class, name);
        jdbc.update("""
                insert into lab_members (lab_id, user_id, member_type, joined_at)
                values (?, ?, 'MEMBER', current_timestamp), (?, ?, 'MEMBER', current_timestamp),
                       (?, ?, 'PI', current_timestamp)
                """, lab, leaderId, lab, memberId, lab, piId);
        jdbc.update("""
                insert into projects (lab_id, leader_id, name, status, created_at, updated_at)
                values (?, ?, ?, 'ARCHIVED', current_timestamp, current_timestamp)
                """, lab, leaderId, name);
        long project = jdbc.queryForObject("select id from projects where lab_id = ?", Long.class, lab);
        jdbc.update("""
                insert into project_members (project_id, user_id, member_type, joined_at)
                values (?, ?, 'LEADER', current_timestamp), (?, ?, 'MEMBER', current_timestamp)
                """, project, leaderId, project, memberId);
        jdbc.update("""
                insert into tasks (project_id, assignee_id, title, status, created_at, updated_at)
                values (?, ?, '任务', 'DONE', current_timestamp, current_timestamp)
                """, project, leaderId);
        long task = jdbc.queryForObject("select id from tasks where project_id = ?", Long.class, project);
        jdbc.update("""
                insert into task_submissions (task_id, author_id, submission_no, content, review_status, created_at)
                values (?, ?, 1, '交付记录', 'APPROVED', current_timestamp)
                """, task, leaderId);
        long submission = jdbc.queryForObject("select id from task_submissions where task_id = ?", Long.class, task);
        UUID taskFile = UUID.randomUUID();
        jdbc.update("""
                insert into task_attachments (id, task_id, uploader_id, submission_id, file_name, content_type,
                                              size_bytes, created_at, uploaded_at)
                values (?, ?, ?, ?, 'task.pdf', 'application/pdf', 3, current_timestamp, current_timestamp)
                """, taskFile, task, leaderId, submission);

        jdbc.update("""
                insert into reports (project_id, author_id, week_start, work, status, created_at, updated_at)
                values (?, ?, DATE '2026-12-07', '周报', 'APPROVED', current_timestamp, current_timestamp)
                """, project, leaderId);
        long report = jdbc.queryForObject("select id from reports where project_id = ?", Long.class, project);
        jdbc.update("""
                insert into artifacts (project_id, author_id, title, type, status, version, created_at, updated_at)
                values (?, ?, '成果', 'EXPERIMENT_REPORT', 'PUBLISHED', 0, current_timestamp, current_timestamp)
                """, project, leaderId);
        long artifact = jdbc.queryForObject("select id from artifacts where project_id = ?", Long.class, project);
        jdbc.update("""
                insert into artifact_attachments (artifact_id, uploader_id, object_key, file_name,
                                                  content_type, size_bytes, status, created_at, uploaded_at)
                values (?, ?, ?, 'result.pdf', 'application/pdf', 3, 'READY', current_timestamp, current_timestamp)
                """, artifact, leaderId, UUID.randomUUID().toString());
        long attachment = jdbc.queryForObject("select id from artifact_attachments where artifact_id = ?",
                Long.class, artifact);
        return new ArchivedProject(lab, name, project, task, report, artifact, attachment, taskFile);
    }

    private void removeLabMember(long lab, long userId, String pi) throws Exception {
        mockMvc.perform(delete(API + "/labs/" + lab + "/members/" + userId)
                        .header("Authorization", "Bearer " + pi))
                .andExpect(status().isNoContent());
    }

    private String taskFilePath(ArchivedProject archive) {
        return API + "/tasks/" + archive.taskId() + "/attachments/" + archive.taskAttachmentId() + "/content";
    }

    private long userId(String username) {
        return jdbc.queryForObject("select id from users where username = ?", Long.class, username);
    }
}
