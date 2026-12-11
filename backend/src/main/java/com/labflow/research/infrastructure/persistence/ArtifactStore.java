package com.labflow.research.infrastructure.persistence;

import com.labflow.research.domain.Artifact;
import com.labflow.research.domain.ArtifactAttachment;
import com.labflow.research.domain.repository.ArtifactProjectRepository;
import com.labflow.shared.api.PageResult;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Repository
public class ArtifactStore implements ArtifactProjectRepository {
    private static final RowMapper<Artifact> ARTIFACT = (rs, n) -> new Artifact(
            rs.getLong("id"), rs.getLong("project_id"), rs.getLong("author_id"), rs.getString("title"),
            Artifact.Type.valueOf(rs.getString("type")), rs.getString("description"), rs.getString("source_url"),
            Artifact.Status.valueOf(rs.getString("status")), rs.getObject("reviewer_id", Long.class),
            rs.getString("review_note"), rs.getInt("version"), rs.getTimestamp("created_at").toInstant(),
            rs.getTimestamp("updated_at").toInstant());

    private static final RowMapper<ArtifactAttachment> ATTACHMENT = (rs, n) -> {
        Timestamp uploaded = rs.getTimestamp("uploaded_at");
        return new ArtifactAttachment(rs.getLong("id"), rs.getLong("artifact_id"), rs.getLong("uploader_id"),
                rs.getString("object_key"), rs.getString("file_name"), rs.getString("content_type"),
                rs.getLong("size_bytes"), "READY".equals(rs.getString("status")),
                rs.getTimestamp("created_at").toInstant(), uploaded == null ? null : uploaded.toInstant());
    };

    private final JdbcTemplate jdbc;

    public ArtifactStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public PageResult<Artifact> list(long projectId, long actor, boolean member, Long reviewAuthor,
                                     boolean reviewOtherAuthors, long leaderId, Artifact.Status status,
                                     int page, int size) {
        List<String> visible = new ArrayList<>();
        List<Object> params = new ArrayList<>();
        params.add(projectId);
        if (member) {
            visible.add("author_id = ?");
            params.add(actor);
        }
        visible.add("status = 'PUBLISHED'");
        if (reviewAuthor != null) {
            visible.add("(status = 'SUBMITTED' AND author_id = ? AND author_id <> ?)");
            params.add(reviewAuthor);
            params.add(actor);
        }
        if (reviewOtherAuthors) {
            visible.add("(status = 'SUBMITTED' AND author_id <> ?)");
            params.add(leaderId);
        }
        String where = " FROM artifacts WHERE project_id = ? AND (" + String.join(" OR ", visible) + ")";
        if (status != null) {
            where += " AND status = ?";
            params.add(status.name());
        }
        Long total = jdbc.queryForObject("SELECT COUNT(*)" + where, Long.class, params.toArray());
        params.add(size);
        params.add(((long) page - 1) * size);
        List<Artifact> items = jdbc.query("SELECT *" + where + " ORDER BY id DESC LIMIT ? OFFSET ?",
                ARTIFACT, params.toArray());
        return PageResult.of(items, total, page, size);
    }

    public Optional<Artifact> find(long id) {
        return jdbc.query("SELECT * FROM artifacts WHERE id = ?", ARTIFACT, id).stream().findFirst();
    }

    @Override
    public boolean hasPublished(long projectId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM artifacts WHERE project_id = ? AND status = 'PUBLISHED')
                """, Boolean.class, projectId));
    }

    @Override
    public boolean hasPendingReview(long projectId, long authorId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM artifacts
                              WHERE project_id = ? AND status = 'SUBMITTED' AND author_id = ?)
                """, Boolean.class, projectId, authorId));
    }

    @Override
    public boolean hasPendingReview(long projectId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM artifacts WHERE project_id = ? AND status = 'SUBMITTED')
                """, Boolean.class, projectId));
    }

    public long create(long projectId, long author, String title, Artifact.Type type, String description,
                       String sourceUrl, Instant now) {
        return insert("""
                INSERT INTO artifacts(project_id, author_id, title, type, description, source_url, status,
                                      version, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, 'DRAFT', 0, ?, ?)
                """, projectId, author, title, type.name(), description, sourceUrl,
                Timestamp.from(now), Timestamp.from(now));
    }

    public void update(long id, String title, Artifact.Type type, String description, String sourceUrl, Instant now) {
        jdbc.update("""
                UPDATE artifacts SET title = ?, type = ?, description = ?, source_url = ?,
                                     updated_at = ?, version = version + 1 WHERE id = ?
                """, title, type.name(), description, sourceUrl, Timestamp.from(now), id);
    }

    public void transition(long id, Artifact.Status status, Long reviewer, String note, Instant now) {
        jdbc.update("""
                UPDATE artifacts SET status = ?, reviewer_id = ?, review_note = ?,
                                     updated_at = ?, version = version + 1 WHERE id = ?
                """, status.name(), reviewer, note, Timestamp.from(now), id);
    }

    public void touch(long id, Instant now) {
        jdbc.update("UPDATE artifacts SET updated_at = ?, version = version + 1 WHERE id = ?",
                Timestamp.from(now), id);
    }

    public void delete(long id) {
        jdbc.update("DELETE FROM artifacts WHERE id = ?", id);
    }

    public Optional<ArtifactAttachment> findAttachment(long id, boolean lock) {
        return jdbc.query("SELECT * FROM artifact_attachments WHERE id = ?" + (lock ? " FOR UPDATE" : ""),
                ATTACHMENT, id).stream().findFirst();
    }

    public List<ArtifactAttachment> attachments(long artifactId, boolean readyOnly) {
        return jdbc.query("SELECT * FROM artifact_attachments WHERE artifact_id = ?"
                + (readyOnly ? " AND status = 'READY'" : "") + " ORDER BY id", ATTACHMENT, artifactId);
    }

    public long reserve(long artifactId, long uploader, String key, String name, String type, long size, Instant now) {
        return insert("""
                INSERT INTO artifact_attachments (artifact_id, uploader_id, object_key, file_name, content_type,
                                                  size_bytes, status, created_at)
                VALUES (?, ?, ?, ?, ?, ?, 'PENDING', ?)
                """, artifactId, uploader, key, name, type, size, Timestamp.from(now));
    }

    public void complete(long id, Instant now) {
        jdbc.update("UPDATE artifact_attachments SET status = 'READY', uploaded_at = ? WHERE id = ?",
                Timestamp.from(now), id);
    }

    public void detach(ArtifactAttachment attachment) {
        int removed = jdbc.update("DELETE FROM artifact_attachments WHERE id = ?", attachment.id());
        if (removed == 1) {
            enqueueDeletion(attachment.objectKey());
        }
    }

    public void enqueueDeletion(String key) {
        jdbc.update("INSERT INTO artifact_object_deletions (object_key) VALUES (?)", key);
    }

    public List<Long> expiredUploads(Instant threshold) {
        return jdbc.queryForList("""
                SELECT id FROM artifact_attachments
                WHERE status = 'PENDING' AND created_at <= ? ORDER BY id LIMIT 50
                """, Long.class, Timestamp.from(threshold));
    }

    public List<String> deletionQueue() {
        return jdbc.queryForList("SELECT object_key FROM artifact_object_deletions ORDER BY object_key LIMIT 50",
                String.class);
    }

    public void finishDeletion(String key) {
        jdbc.update("DELETE FROM artifact_object_deletions WHERE object_key = ?", key);
    }

    private long insert(String sql, Object... args) {
        GeneratedKeyHolder key = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var statement = connection.prepareStatement(sql, new String[]{"id"});
            for (int i = 0; i < args.length; i++) statement.setObject(i + 1, args[i]);
            return statement;
        }, key);
        return key.getKey().longValue();
    }
}
