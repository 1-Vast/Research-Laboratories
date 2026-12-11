package com.labflow.research.infrastructure.persistence;

import com.labflow.research.domain.TaskAttachment;
import com.labflow.research.domain.repository.TaskAttachmentRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class TaskAttachmentRepositoryAdapter implements TaskAttachmentRepository {
    private static final RowMapper<TaskAttachment> MAPPER = (row, index) -> {
        OffsetDateTime uploadedAt = row.getObject("uploaded_at", OffsetDateTime.class);
        return new TaskAttachment(row.getObject("id", UUID.class), row.getLong("task_id"),
                row.getObject("submission_id", Long.class), row.getString("file_name"),
                row.getString("content_type"), row.getLong("size_bytes"),
                row.getObject("created_at", OffsetDateTime.class).toInstant(),
                uploadedAt == null ? null : uploadedAt.toInstant());
    };
    private static final String EXPIRED_UNBOUND = """
            submission_id is null and ((uploaded_at is null and created_at <= ?) or uploaded_at <= ?)
            """;

    private final JdbcTemplate jdbc;

    public TaskAttachmentRepositoryAdapter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void reserve(TaskAttachment attachment, Long uploaderId) {
        jdbc.update("""
                insert into task_attachments (id, task_id, uploader_id, file_name, content_type, size_bytes, created_at)
                values (?, ?, ?, ?, ?, ?, ?)
                """, attachment.id(), attachment.taskId(), uploaderId, attachment.fileName(),
                attachment.contentType(), attachment.sizeBytes(),
                OffsetDateTime.ofInstant(attachment.createdAt(), ZoneOffset.UTC));
    }

    @Override
    public void markUploaded(UUID id, Instant now) {
        jdbc.update("update task_attachments set uploaded_at = ? where id = ?",
                OffsetDateTime.ofInstant(now, ZoneOffset.UTC), id);
    }

    @Override
    public boolean bind(UUID id, Long taskId, Long uploaderId, Long submissionId, Instant readyCutoff) {
        return jdbc.update("""
                update task_attachments set submission_id = ?
                where id = ? and task_id = ? and uploader_id = ? and submission_id is null and uploaded_at > ?
                """, submissionId, id, taskId, uploaderId, OffsetDateTime.ofInstant(readyCutoff, ZoneOffset.UTC)) == 1;
    }

    @Override
    public List<TaskAttachment> findSubmitted(Long taskId) {
        return jdbc.query("""
                select * from task_attachments where task_id = ? and submission_id is not null order by created_at, id
                """, MAPPER, taskId);
    }

    @Override
    public List<TaskAttachment> findUnbound(Long taskId, Long uploaderId) {
        return jdbc.query("""
                select * from task_attachments where task_id = ? and uploader_id = ? and submission_id is null
                order by created_at, id
                """, MAPPER, taskId, uploaderId);
    }

    @Override
    public Optional<TaskAttachment> findSubmitted(Long taskId, UUID id) {
        return jdbc.query("""
                select * from task_attachments where task_id = ? and id = ? and submission_id is not null
                """, MAPPER, taskId, id).stream().findFirst();
    }

    @Override
    public boolean discard(UUID id, Long taskId, Long uploaderId) {
        return jdbc.update("""
                delete from task_attachments where id = ? and task_id = ? and uploader_id = ? and submission_id is null
                """, id, taskId, uploaderId) == 1;
    }

    @Override
    public List<TaskAttachment> expiredUnbound(Instant pendingCutoff, Instant readyCutoff) {
        return jdbc.query("select * from task_attachments where " + EXPIRED_UNBOUND + " order by created_at, id limit 50",
                MAPPER, OffsetDateTime.ofInstant(pendingCutoff, ZoneOffset.UTC),
                OffsetDateTime.ofInstant(readyCutoff, ZoneOffset.UTC));
    }

    @Override
    public boolean discardExpiredUnbound(UUID id, Instant pendingCutoff, Instant readyCutoff) {
        return jdbc.update("delete from task_attachments where id = ? and " + EXPIRED_UNBOUND,
                id, OffsetDateTime.ofInstant(pendingCutoff, ZoneOffset.UTC),
                OffsetDateTime.ofInstant(readyCutoff, ZoneOffset.UTC)) == 1;
    }
}
