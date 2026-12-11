package com.labflow.research.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface ProjectMemberJpaRepository extends JpaRepository<ProjectMemberJpaEntity, ProjectMemberId> {

    List<ProjectMemberJpaEntity> findByProjectIdOrderByJoinedAtAsc(Long projectId);

    @Query("""
            select case when count(m.userId) > 0 then true else false end
            from ProjectMemberJpaEntity m, ProjectJpaEntity p, LabMembershipJpaEntity lm
            where m.projectId = :projectId and m.userId = :userId and m.active = true
              and p.id = m.projectId
              and lm.id.labId = p.labId and lm.id.userId = m.userId and lm.active = true
            """)
    boolean existsActiveMember(@Param("projectId") Long projectId, @Param("userId") Long userId);
}
