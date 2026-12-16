package com.labflow.research.application;

import com.labflow.research.application.command.CreateResourceCommand;
import com.labflow.research.application.command.UpdateResourceCommand;
import com.labflow.research.domain.LabResource;
import com.labflow.research.domain.repository.BookingRepository;
import com.labflow.research.domain.repository.LabScopeRepository;
import com.labflow.research.domain.repository.ResourceRepository;
import com.labflow.research.infrastructure.ResourcePageCache;
import com.labflow.shared.api.PageResult;
import com.labflow.shared.api.SortSpec;
import com.labflow.shared.audit.AuditRecorder;
import com.labflow.shared.error.BusinessException;
import com.labflow.shared.error.ErrorCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Set;

/**
 * 实验室资源用例：登记、修改、启停、浏览。
 *
 * <p>权限模型与项目模块一致：接口层用 {@code resource:manage} 判断「有没有这个能力」，
 * 本类再用实验室 PI 关系判断「是不是这个实验室的管理者」。只有 PI 能登记本实验室资源，
 * 科研人员只能浏览自己所属实验室的资源目录。</p>
 */
@Service
public class ResourceService {

    private static final Set<String> SORTABLE_FIELDS =
            Set.of("id", "labId", "name", "category", "enabled", "createdAt", "updatedAt");

    private final ResourceRepository resources;
    private final BookingRepository bookings;
    private final LabScopeRepository labScope;
    private final Clock clock;
    private final AuditRecorder audit;
    private final ResourcePageCache cache;

    public ResourceService(ResourceRepository resources, BookingRepository bookings,
                           LabScopeRepository labScope, Clock clock, AuditRecorder audit,
                           ResourcePageCache cache) {
        this.resources = resources;
        this.bookings = bookings;
        this.labScope = labScope;
        this.clock = clock;
        this.audit = audit;
        this.cache = cache;
    }

    @Transactional(readOnly = true)
    public PageResult<LabResource> list(Long actorId, Long labId, Boolean enabled, String keyword,
                                        int page, int size, String sort) {
        List<Long> memberLabIds = labScope.findMemberLabIds(actorId);
        if (labId != null && !memberLabIds.contains(labId)) {
            throw new BusinessException(ErrorCode.LAB_SCOPE_FORBIDDEN);
        }
        SortSpec sortSpec = SortSpec.parse(sort, SORTABLE_FIELDS, "name");
        if (memberLabIds.isEmpty()) {
            return PageResult.of(List.of(), 0, page, size);
        }
        return cache.read(memberLabIds, labId, enabled, keyword, page, size, sortSpec,
                () -> resources.search(memberLabIds, labId, enabled, keyword, page, size, sortSpec));
    }

    @Transactional(readOnly = true)
    public LabResource get(Long id, Long actorId) {
        LabResource resource = require(id);
        if (!labScope.isMember(resource.labId(), actorId)) {
            throw new BusinessException(ErrorCode.LAB_SCOPE_FORBIDDEN);
        }
        return resource;
    }

    @Transactional
    public LabResource create(CreateResourceCommand command, Long actorId) {
        if (!labScope.existsEnabled(command.labId())) {
            throw new BusinessException(ErrorCode.LAB_NOT_FOUND);
        }
        assertLabPi(command.labId(), actorId);
        if (resources.existsNameInLab(command.labId(), command.name(), null)) {
            throw new BusinessException(ErrorCode.DUPLICATE_RESOURCE_NAME);
        }
        LabResource saved = resources.save(LabResource.create(command.labId(), actorId, command.name(),
                command.category(), command.description(), Instant.now(clock)));
        audit.record(actorId, "resource.create", "lab_resource", saved.id(), AuditRecorder.RESULT_SUCCESS,
                "labId=" + saved.labId());
        cache.invalidateAfterCommit();
        return saved;
    }

    @Transactional
    public LabResource update(Long id, UpdateResourceCommand command, Long actorId) {
        LabResource resource = requireForUpdate(id);
        assertLabPi(resource.labId(), actorId);
        assertVersion(resource.version(), command.version());
        if (resources.existsNameInLab(resource.labId(), command.name(), id)) {
            throw new BusinessException(ErrorCode.DUPLICATE_RESOURCE_NAME);
        }
        resource.update(command.name(), command.category(), command.description(), Instant.now(clock));
        LabResource saved = resources.save(resource);
        audit.record(actorId, "resource.update", "lab_resource", id, AuditRecorder.RESULT_SUCCESS, null);
        cache.invalidateAfterCommit();
        return saved;
    }

    /**
     * 启用 / 停用资源。
     *
     * <p>停用不阻断已有预约（历史不能回溯改变），只拒绝新的申请；因此这里不因存在活跃预约而失败，
     * 但在审计里记录当前活跃预约数，便于事后核对。</p>
     */
    @Transactional
    public LabResource changeEnabled(Long id, boolean enabled, Integer version, Long actorId) {
        LabResource resource = requireForUpdate(id);
        assertLabPi(resource.labId(), actorId);
        assertVersion(resource.version(), version);
        resource.changeEnabled(enabled, Instant.now(clock));
        LabResource saved = resources.save(resource);
        audit.record(actorId, enabled ? "resource.enable" : "resource.disable", "lab_resource", id,
                AuditRecorder.RESULT_SUCCESS, "activeBookings=" + bookings.countActiveByResource(id));
        cache.invalidateAfterCommit();
        return saved;
    }

    private void assertLabPi(Long labId, Long actorId) {
        if (!labScope.isPi(labId, actorId)) {
            throw new BusinessException(ErrorCode.LAB_SCOPE_FORBIDDEN, "只有该实验室的 PI 可以管理资源");
        }
    }

    private void assertVersion(int actual, Integer expected) {
        if (expected != null && expected != actual) {
            throw new BusinessException(ErrorCode.VERSION_CONFLICT,
                    "资源已被他人修改（当前版本 " + actual + "），请刷新后重试");
        }
    }

    private LabResource requireForUpdate(Long id) {
        return resources.findByIdForUpdate(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));
    }

    private LabResource require(Long id) {
        return resources.findById(id).orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));
    }
}
