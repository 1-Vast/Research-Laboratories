package com.labflow.research.infrastructure.persistence;

import com.labflow.research.domain.TaskStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface TaskJpaRepository extends JpaRepository<TaskJpaEntity, Long> {

    long countByProjectIdAndAssigneeIdAndStatusNotIn(Long projectId, Long assigneeId,
                                                     Collection<TaskStatus> statuses);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from TaskJpaEntity t where t.id = :id")
    Optional<TaskJpaEntity> findByIdForUpdate(@Param("id") Long id);

    @Query("""
            select t from TaskJpaEntity t
            where (:projectId is null or t.projectId = :projectId)
              and (:status is null or t.status = :status)
              and (:assigneeId is null or t.assigneeId = :assigneeId)
              and (:pattern is null or lower(t.title) like :pattern)
            """)
    Page<TaskJpaEntity> search(@Param("projectId") Long projectId,
                               @Param("status") TaskStatus status,
                               @Param("assigneeId") Long assigneeId,
                               @Param("pattern") String pattern,
                               Pageable pageable);

    @Query("""
            select t from TaskJpaEntity t
            where t.assigneeId = :assigneeId
              and (:status is null or t.status = :status)
              and exists (
                  select 1 from ProjectJpaEntity p where p.id = t.projectId
                    and (p.labId in :piLabIds or exists (
                        select 1 from ProjectMemberJpaEntity m, LabMembershipJpaEntity lm
                        where m.projectId = p.id and m.userId = :assigneeId and m.active = true
                          and lm.id.labId = p.labId and lm.id.userId = m.userId and lm.active = true
                    ))
              )
            """)
    Page<TaskJpaEntity> searchMine(@Param("assigneeId") Long assigneeId, @Param("piLabIds") List<Long> piLabIds,
                                   @Param("status") TaskStatus status, Pageable pageable);

    @Query("select count(t) from TaskJpaEntity t where t.projectId = :projectId and t.status <> :excluded")
    long countExcluding(@Param("projectId") Long projectId, @Param("excluded") TaskStatus excluded);

    @Query("select count(t) from TaskJpaEntity t where t.projectId = :projectId and t.status = :status")
    long countByStatus(@Param("projectId") Long projectId, @Param("status") TaskStatus status);

    @Query("select count(t) from TaskJpaEntity t where t.projectId = :projectId and t.status not in (:done, :canceled)")
    long countOpen(@Param("projectId") Long projectId, @Param("done") TaskStatus done,
                   @Param("canceled") TaskStatus canceled);
}
