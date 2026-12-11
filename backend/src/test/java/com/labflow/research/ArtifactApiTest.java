package com.labflow.research;

import com.jayway.jsonpath.JsonPath;
import com.labflow.research.application.ArtifactCleanup;
import com.labflow.research.infrastructure.ArtifactStorage;
import com.labflow.shared.error.BusinessException;
import com.labflow.shared.error.ErrorCode;
import com.labflow.support.ApiTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MvcResult;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ArtifactApiTest extends ApiTestSupport {
    private static final byte[] PDF = "%PDF-1.7\nexample\n%%EOF\n".getBytes(StandardCharsets.US_ASCII);

    @Autowired JdbcTemplate jdbc;
    @Autowired ArtifactCleanup cleanup;
    @MockitoBean ArtifactStorage storage;

    @Test
    void approvalsFollowAuthorAndProjectScope() throws Exception {
        long project = activeProject();
        String member = loginAsResearcher();
        String leader = login("leader_demo", DEMO_PASSWORD);
        String pi = login("pi_demo", DEMO_PASSWORD);
        String outsider = login("researcher_b", DEMO_PASSWORD);
        long artifact = create(project, member);

        getWithToken("/api/v1/projects/" + project + "/artifacts", leader)
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(0));
        getWithToken(path(artifact), leader).andExpect(status().isForbidden());
        postJsonWithToken(path(artifact) + "/submit", Map.of("version", 0), member)
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("SUBMITTED"));
        mockMvc.perform(delete("/api/v1/projects/" + project + "/members/" + userId("researcher_a"))
                        .header("Authorization", "Bearer " + leader))
                .andExpect(status().isConflict());
        getWithToken(path(artifact), leader).andExpect(status().isOk());
        postJsonWithToken(path(artifact) + "/review", Map.of("decision", "APPROVE", "version", 1), pi)
                .andExpect(status().isForbidden());
        postJsonWithToken(path(artifact) + "/review", Map.of("decision", "RETURN", "version", 1), leader)
                .andExpect(status().isBadRequest());
        postJsonWithToken(path(artifact) + "/review",
                Map.of("decision", "RETURN", "note", "补充结果", "version", 1), leader)
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("RETURNED"));
        mockMvc.perform(patch(path(artifact)).header("Authorization", "Bearer " + member)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("material", material("https://example.org/test"), "version", 1))))
                .andExpect(status().isConflict());
        mockMvc.perform(patch(path(artifact)).header("Authorization", "Bearer " + member)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("material", material("https://example.org/test"), "version", 2))))
                .andExpect(status().isOk());
        postJsonWithToken(path(artifact) + "/submit", Map.of("version", 3), member)
                .andExpect(status().isOk());
        postJsonWithToken(path(artifact) + "/review", Map.of("decision", "APPROVE", "version", 4), leader)
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("PUBLISHED"));
        getWithToken(path(artifact), outsider).andExpect(status().isForbidden());
        getWithToken(path(artifact), pi).andExpect(status().isOk());

        long leaderDraft = create(project, leader);
        postJsonWithToken(path(leaderDraft) + "/submit", Map.of("version", 0), leader)
                .andExpect(status().isOk());
        postJsonWithToken(path(leaderDraft) + "/review", Map.of("decision", "APPROVE", "version", 1), leader)
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("SELF_REVIEW_FORBIDDEN"));
        postJsonWithToken(path(leaderDraft) + "/review", Map.of("decision", "APPROVE", "version", 1), pi)
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("PUBLISHED"));
    }

    @Test
    void rejectsUnsafeUrlsAndChecksFileContentAndDownloadScope() throws Exception {
        long project = activeProject();
        String member = loginAsResearcher();
        String outsider = login("researcher_b", DEMO_PASSWORD);
        for (String unsafe : new String[]{"javascript:alert(1)", "data:text/html,hi", "//example.org/x",
                "https://person@example.org/x"}) {
            postJsonWithToken("/api/v1/projects/" + project + "/artifacts", material(unsafe), member)
                    .andExpect(status().isBadRequest());
        }
        long artifact = create(project, member);
        reserve(artifact, "../x.pdf", PDF.length, member).andExpect(status().isBadRequest());
        reserve(artifact, "x.exe", PDF.length, member).andExpect(status().isBadRequest());
        reserve(artifact, "x.pdf", 20 * 1024 * 1024 + 1, member).andExpect(status().isBadRequest());
        long attachment = id(reserve(artifact, "report.pdf", PDF.length, member)
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.objectKey").doesNotExist()).andReturn());
        upload(attachment, new byte[PDF.length], member).andExpect(status().isBadRequest());
        upload(attachment, java.util.Arrays.copyOf(PDF, PDF.length + 1), member)
                .andExpect(status().isBadRequest());
        upload(attachment, PDF, outsider).andExpect(status().isForbidden());
        getWithToken(contentPath(attachment), member).andExpect(status().isNotFound());
        upload(attachment, PDF, member).andExpect(status().isOk()).andExpect(jsonPath("$.data.ready").value(true));
        String key = objectKey(attachment);
        verify(storage).put(eq(key), any(), eq((long) PDF.length), eq("application/pdf"));
        when(storage.open(key)).thenReturn(new ByteArrayInputStream(PDF));
        getWithToken(contentPath(attachment), member).andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Cache-Control", "private, no-store"))
                .andExpect(content().bytes(PDF));
        getWithToken(contentPath(attachment), outsider).andExpect(status().isForbidden());

        mockMvc.perform(delete(path(artifact) + "?version=1").header("Authorization", "Bearer " + member))
                .andExpect(status().isNoContent());
        getWithToken(contentPath(attachment), member).andExpect(status().isNotFound());
        cleanup.clean();
        verify(storage).remove(key);
    }

    @Test
    void storageFailureLeavesUploadPendingAndCleanupRetriesAfterFailure() throws Exception {
        String member = loginAsResearcher();
        long artifact = create(activeProject(), member);
        long attachment = id(reserve(artifact, "failure.pdf", PDF.length, member)
                .andExpect(status().isCreated()).andReturn());
        String key = objectKey(attachment);
        doThrow(new BusinessException(ErrorCode.INTERNAL_ERROR)).when(storage).put(eq(key), any(), anyLong(), any());
        upload(attachment, PDF, member).andExpect(status().isInternalServerError());
        getWithToken(path(artifact), member).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.attachments[0].ready").value(false))
                .andExpect(jsonPath("$.data.artifact.version").value(0));
        postJsonWithToken(path(artifact) + "/submit", Map.of("version", 0), member)
                .andExpect(status().isConflict());
        jdbc.update("UPDATE artifact_attachments SET created_at = ? WHERE id = ?",
                java.sql.Timestamp.from(java.time.Instant.now().minusSeconds(7200)), attachment);
        doThrow(new BusinessException(ErrorCode.INTERNAL_ERROR)).doNothing().when(storage).remove(key);
        cleanup.clean();
        assertThat(jdbc.queryForList("SELECT object_key FROM artifact_object_deletions WHERE object_key = ?",
                String.class, key)).containsExactly(key);
        cleanup.clean();
        assertThat(jdbc.queryForList("SELECT object_key FROM artifact_object_deletions WHERE object_key = ?",
                String.class, key)).isEmpty();
        getWithToken(contentPath(attachment), member).andExpect(status().isNotFound());
    }

    private long activeProject() {
        long leader = userId("leader_demo");
        String name = "Artifact test " + UUID.randomUUID();
        jdbc.update("""
                INSERT INTO projects (lab_id, leader_id, name, status, created_at, updated_at)
                SELECT id, ?, ?, 'ACTIVE', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP FROM labs WHERE code = 'LAB-A'
                """, leader, name);
        long project = jdbc.queryForObject("SELECT id FROM projects WHERE name = ?", Long.class, name);
        jdbc.update("""
                INSERT INTO project_members (project_id, user_id, member_type, joined_at)
                VALUES (?, ?, 'LEADER', CURRENT_TIMESTAMP), (?, ?, 'MEMBER', CURRENT_TIMESTAMP)
                """, project, leader, project, userId("researcher_a"));
        return project;
    }

    private long userId(String username) {
        return jdbc.queryForObject("SELECT id FROM users WHERE username = ?", Long.class, username);
    }

    private long create(long project, String token) throws Exception {
        return id(postJsonWithToken("/api/v1/projects/" + project + "/artifacts",
                material("https://example.org"), token).andExpect(status().isCreated()).andReturn());
    }

    private Map<String, Object> material(String url) {
        return Map.of("title", "实验结果", "type", "EXPERIMENT_REPORT", "description", "摘要", "sourceUrl", url);
    }

    private org.springframework.test.web.servlet.ResultActions reserve(long artifact, String name, long size,
                                                                       String token) throws Exception {
        return postJsonWithToken("/api/v1/attachments", Map.of("artifactId", artifact, "fileName", name,
                "sizeBytes", size), token);
    }

    private org.springframework.test.web.servlet.ResultActions upload(long attachment, byte[] bytes, String token)
            throws Exception {
        return mockMvc.perform(multipart(HttpMethod.PUT, contentPath(attachment))
                .file(new MockMultipartFile("file", "report.pdf", "application/pdf", bytes))
                .header("Authorization", "Bearer " + token));
    }

    private long id(MvcResult result) throws Exception {
        return ((Number) JsonPath.read(result.getResponse().getContentAsString(), "$.data.id")).longValue();
    }

    private String objectKey(long attachment) {
        return jdbc.queryForObject("SELECT object_key FROM artifact_attachments WHERE id = ?", String.class, attachment);
    }

    private String path(long artifact) {
        return "/api/v1/artifacts/" + artifact;
    }

    private String contentPath(long attachment) {
        return "/api/v1/attachments/" + attachment + "/content";
    }
}
