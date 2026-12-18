package com.labflow.research.application;

import com.labflow.identity.application.UserDeleted;
import com.labflow.identity.domain.Usernames;
import com.labflow.research.domain.repository.LabManagementRepository;
import com.labflow.research.domain.repository.LabManagementRepository.LabDetails;
import com.labflow.research.domain.repository.LabManagementRepository.LabMember;
import com.labflow.research.domain.repository.LabScopeRepository;
import com.labflow.research.domain.repository.UserDirectory;
import com.labflow.shared.audit.AuditRecorder;
import com.labflow.shared.error.BusinessException;
import com.labflow.shared.error.ErrorCode;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;

@Service
public class LabManagementService {
    private static final String PI = "PI";
    private static final String MEMBER = "MEMBER";

    private final LabManagementRepository labs;
    private final LabScopeRepository scope;
    private final UserDirectory users;
    private final AuditRecorder audit;
    private final Clock clock;

    public LabManagementService(LabManagementRepository labs, LabScopeRepository scope,
                                UserDirectory users, AuditRecorder audit, Clock clock) {
        this.labs = labs;
        this.scope = scope;
        this.users = users;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<LabDetails> listForAdministration() {
        return labs.findAll();
    }

    @Transactional(readOnly = true)
    public LabDetails getMemberLab(Long labId, Long actorId) {
        return labs.findMemberLab(labId, actorId)
                .orElseThrow(() -> new BusinessException(ErrorCode.LAB_NOT_FOUND));
    }

    @Transactional
    public LabDetails create(String rawCode, String rawName, String rawDescription, Long actorId) {
        String code = rawCode.trim().toUpperCase(Locale.ROOT);
        String name = rawName.trim();
        String description = rawDescription == null || rawDescription.isBlank() ? null : rawDescription.trim();
        Long id;
        try {
            id = labs.create(code, name, description, Instant.now(clock));
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(ErrorCode.CONFLICT, "实验室编码已存在");
        }
        record(actorId, "lab.create", id, null);
        return new LabDetails(id, code, name, description);
    }

    @Transactional(readOnly = true)
    public List<LabMember> listPis(Long labId) {
        if (!scope.existsEnabled(labId)) {
            throw new BusinessException(ErrorCode.LAB_NOT_FOUND);
        }
        return labs.findMembers(labId, true);
    }

    @Transactional
    public void appointPi(Long labId, Long userId, Long actorId) {
        requireLockedLab(labId);
        requireEnabledUser(userId);
        if (!labs.hasPiRole(userId)) {
            throw new BusinessException(ErrorCode.CONFLICT, "任命前请为该账号分配 PI 系统角色");
        }
        if (!PI.equals(labs.findActiveMemberType(labId, userId).orElse(null))) {
            labs.saveMember(labId, userId, PI, Instant.now(clock));
            record(actorId, "lab.appointPi", labId, userId);
        }
    }

    @Transactional
    public void revokePi(Long labId, Long userId, Long actorId) {
        requireLockedLab(labId);
        if (labs.revokePi(labId, userId)) {
            record(actorId, "lab.revokePi", labId, userId);
        }
    }

    @Transactional(readOnly = true)
    public List<LabMember> listMembers(Long labId, Long actorId) {
        requirePi(labId, actorId, "lab.member.list");
        return labs.findMembers(labId, false);
    }

    @Transactional(readOnly = true)
    public Long findCandidate(Long labId, String username, boolean forAppointment, Long actorId) {
        if (forAppointment) {
            if (!scope.existsEnabled(labId)) {
                throw new BusinessException(ErrorCode.LAB_NOT_FOUND);
            }
        } else {
            requirePi(labId, actorId, "lab.member.candidate");
        }
        return labs.findEnabledUserId(Usernames.normalize(username), forAppointment)
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND,
                        forAppointment ? "未找到持有 PI 系统角色的启用账号" : "未找到该启用账号"));
    }

    @Transactional
    public void addMember(Long labId, Long userId, Long actorId) {
        lockManagedLab(labId, actorId, "lab.member.add");
        requireEnabledUser(userId);
        if (labs.findActiveMemberType(labId, userId).isEmpty()) {
            labs.saveMember(labId, userId, MEMBER, Instant.now(clock));
            record(actorId, "lab.member.add", labId, userId);
        }
    }

    @Transactional
    public void removeMember(Long labId, Long userId, Long actorId) {
        lockManagedLab(labId, actorId, "lab.member.remove");
        String type = labs.findActiveMemberType(labId, userId).orElse(null);
        if (PI.equals(type)) {
            throw new BusinessException(ErrorCode.CONFLICT, "不能从成员名单移除实验室负责人");
        }
        if (type != null) {
            if (labs.hasCurrentProject(labId, userId)) {
                throw new BusinessException(ErrorCode.CONFLICT, "该成员仍参与未归档项目，请先完成项目内交接");
            }
            labs.deactivateMember(labId, userId);
            record(actorId, "lab.member.remove", labId, userId);
        }
    }

    // 同步参与删除事务。发布方已锁定用户行，职责冲突会回滚整个删除操作。
    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void onUserDeleted(UserDeleted event) {
        Long userId = event.userId();
        if (labs.leadsUnarchivedProject(userId)) {
            throw new BusinessException(ErrorCode.CONFLICT, "该用户仍负责未归档项目，请先完成项目交接或归档");
        }
        if (labs.hasActivePiAppointment(userId)) {
            throw new BusinessException(ErrorCode.CONFLICT, "该用户仍担任实验室 PI，请先完成交接并撤销所有 PI 任命");
        }
        labs.retireMemberships(userId);
    }

    private void lockManagedLab(Long labId, Long actorId, String action) {
        requirePi(labId, actorId, action);
        requireLockedLab(labId);
        requirePi(labId, actorId, action);
    }

    private void requireLockedLab(Long labId) {
        scope.lockLab(labId);
        if (!scope.existsEnabled(labId)) {
            throw new BusinessException(ErrorCode.LAB_NOT_FOUND);
        }
    }

    private void requirePi(Long labId, Long actorId, String action) {
        if (!scope.isPi(labId, actorId)) {
            audit.recordIndependent(actorId, action, "lab", labId, AuditRecorder.RESULT_DENIED, null);
            throw new BusinessException(ErrorCode.LAB_SCOPE_FORBIDDEN);
        }
    }

    private void requireEnabledUser(Long userId) {
        if (!users.lockEnabledUser(userId)) {
            throw new BusinessException(ErrorCode.USER_NOT_FOUND);
        }
    }

    private void record(Long actorId, String action, Long labId, Long userId) {
        audit.record(actorId, action, "lab", labId, AuditRecorder.RESULT_SUCCESS,
                userId == null ? null : "userId=" + userId);
    }
}
