package com.labflow.research.domain.repository;

import com.labflow.research.domain.TaskAttachment;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TaskAttachmentRepository {
    void reserve(TaskAttachment attachment, Long uploaderId);

    void markUploaded(UUID id, Instant now);

    boolean bind(UUID id, Long taskId, Long uploaderId, Long submissionId, Instant readyCutoff);

    List<TaskAttachment> findSubmitted(Long taskId);

    List<TaskAttachment> findUnbound(Long taskId, Long uploaderId);

    Optional<TaskAttachment> findSubmitted(Long taskId, UUID id);

    boolean discard(UUID id, Long taskId, Long uploaderId);

    List<TaskAttachment> expiredUnbound(Instant pendingCutoff, Instant readyCutoff);

    boolean discardExpiredUnbound(UUID id, Instant pendingCutoff, Instant readyCutoff);
}
