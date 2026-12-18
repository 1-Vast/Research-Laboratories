package com.labflow.research.domain.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface LabManagementRepository {
    record LabDetails(Long id, String code, String name, String description) {
    }

    record LabMember(Long userId, String username, String displayName, String memberType,
                     boolean enabled, Instant joinedAt) {
    }

    Long create(String code, String name, String description, Instant now);

    List<LabDetails> findAll();

    Optional<LabDetails> findMemberLab(Long labId, Long userId);

    List<LabMember> findMembers(Long labId, boolean piOnly);

    Optional<Long> findEnabledUserId(String username, boolean piOnly);

    boolean hasPiRole(Long userId);

    Optional<String> findActiveMemberType(Long labId, Long userId);

    /** 新增或恢复组织成员关系时，清除该实验室遗留的有效项目成员资格。 */
    void saveMember(Long labId, Long userId, String type, Instant now);

    boolean revokePi(Long labId, Long userId);

    boolean hasCurrentProject(Long labId, Long userId);

    boolean leadsUnarchivedProject(Long userId);

    boolean hasActivePiAppointment(Long userId);

    void retireMemberships(Long userId);

    /** 保留关系行，撤销该实验室及其项目的成员资格。 */
    void deactivateMember(Long labId, Long userId);
}
