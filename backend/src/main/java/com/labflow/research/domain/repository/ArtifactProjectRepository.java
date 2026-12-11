package com.labflow.research.domain.repository;

/** 成果流程向项目流程提供的状态检查。 */
public interface ArtifactProjectRepository {
    boolean hasPublished(long projectId);

    boolean hasPendingReview(long projectId, long authorId);

    boolean hasPendingReview(long projectId);
}
