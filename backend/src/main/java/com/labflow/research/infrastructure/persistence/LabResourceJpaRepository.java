package com.labflow.research.infrastructure.persistence;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface LabResourceJpaRepository extends JpaRepository<LabResourceJpaEntity, Long> {

    @Query("select r.labId from LabResourceJpaEntity r where r.id = :id")
    Optional<Long> findLabId(@Param("id") Long id);

    /**
     * 取资源并加悲观写锁。审批与取消都在同一把锁上排队，
     * 保证「查已批准区间 → 改状态」在事务内是串行的。
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from LabResourceJpaEntity r where r.id = :id")
    Optional<LabResourceJpaEntity> findByIdForUpdate(@Param("id") Long id);

    @Query("""
            select r from LabResourceJpaEntity r
            where r.labId in :labIds
              and (:labId is null or r.labId = :labId)
              and (:enabled is null or r.enabled = :enabled)
              and (:pattern is null or lower(r.name) like :pattern)
            """)
    Page<LabResourceJpaEntity> searchScoped(@Param("labIds") List<Long> labIds,
                                            @Param("labId") Long labId,
                                            @Param("enabled") Boolean enabled,
                                            @Param("pattern") String pattern,
                                            Pageable pageable);

    boolean existsByLabIdAndNameIgnoreCase(Long labId, String name);

    boolean existsByLabIdAndNameIgnoreCaseAndIdNot(Long labId, String name, Long id);
}
