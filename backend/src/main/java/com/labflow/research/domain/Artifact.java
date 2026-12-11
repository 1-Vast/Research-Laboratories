package com.labflow.research.domain;

import java.time.Instant;

public record Artifact(long id, long projectId, long authorId, String title, Type type, String description,
                       String sourceUrl, Status status, Long reviewerId, String reviewNote, int version,
                       Instant createdAt, Instant updatedAt) {
    public enum Type { EXPERIMENT_REPORT, CODE_LINK, PAPER_METADATA, DATASET_DESCRIPTION }
    public enum Status { DRAFT, SUBMITTED, PUBLISHED, RETURNED }
    public enum Decision { APPROVE, RETURN }

    public boolean editable() {
        return status == Status.DRAFT || status == Status.RETURNED;
    }
}
