package com.labflow.research.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

public record TaskAttachment(UUID id, Long taskId, Long submissionId, String fileName,
                             String contentType, long sizeBytes, Instant createdAt, Instant uploadedAt) {
    public static final Duration UPLOAD_TTL = Duration.ofHours(1);
    public static final Duration STAGING_TTL = Duration.ofHours(24);

    public boolean ready() {
        return uploadedAt != null;
    }

    public boolean availableAt(Instant now) {
        return ready() && uploadedAt.plus(STAGING_TTL).isAfter(now);
    }

    public String objectKey() {
        return "tasks/" + id;
    }
}
