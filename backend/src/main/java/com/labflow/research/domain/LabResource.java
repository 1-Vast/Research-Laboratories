package com.labflow.research.domain;

import com.labflow.shared.error.BusinessException;
import com.labflow.shared.error.ErrorCode;

import java.time.Instant;
import java.util.Objects;

/**
 * 实验室资源聚合根。
 *
 * <p>资源只是「可被预约的逻辑对象」：工作站、GPU、服务器、设备。真实 SSH / 集群排队不在范围内，
 * 系统只负责时段占用的登记与审批，因此这里没有连接信息，也没有设备状态采集。</p>
 *
 * <p>停用（{@code enabled=false}）不删除历史：已批准的预约继续有效，但新的申请一律拒绝。
 * 版本号用于乐观锁，避免两个 PI 同时改同一资源互相覆盖。</p>
 */
public class LabResource {

    private Long id;
    private Long labId;
    private String name;
    private ResourceCategory category;
    private String description;
    private boolean enabled;
    private Long createdBy;
    private int version;
    private Instant createdAt;
    private Instant updatedAt;

    private LabResource() {
    }

    public static LabResource create(Long labId, Long createdBy, String name, ResourceCategory category,
                                     String description, Instant now) {
        LabResource resource = new LabResource();
        resource.labId = Objects.requireNonNull(labId, "labId");
        resource.createdBy = Objects.requireNonNull(createdBy, "createdBy");
        resource.name = requireText(name, "资源名称不能为空");
        resource.category = Objects.requireNonNull(category, "category");
        resource.description = description;
        resource.enabled = true;
        resource.version = 0;
        resource.createdAt = now;
        resource.updatedAt = now;
        return resource;
    }

    /** 由持久化适配器重建聚合，不做业务校验。 */
    public static LabResource restore(Long id, Long labId, String name, ResourceCategory category,
                                      String description, boolean enabled, Long createdBy, int version,
                                      Instant createdAt, Instant updatedAt) {
        LabResource resource = new LabResource();
        resource.id = id;
        resource.labId = labId;
        resource.name = name;
        resource.category = category;
        resource.description = description;
        resource.enabled = enabled;
        resource.createdBy = createdBy;
        resource.version = version;
        resource.createdAt = createdAt;
        resource.updatedAt = updatedAt;
        return resource;
    }

    public void update(String name, ResourceCategory category, String description, Instant now) {
        this.name = requireText(name, "资源名称不能为空");
        this.category = Objects.requireNonNull(category, "category");
        this.description = description;
        touch(now);
    }

    public void changeEnabled(boolean enabled, Instant now) {
        if (this.enabled == enabled) {
            return;
        }
        this.enabled = enabled;
        touch(now);
    }

    /** 新预约必须落在启用资源上；停用只影响新申请，不回滚历史预约。 */
    public void assertBookable() {
        if (!enabled) {
            throw new BusinessException(ErrorCode.RESOURCE_DISABLED);
        }
    }

    private void touch(Instant now) {
        this.version++;
        this.updatedAt = now;
    }

    private static String requireText(String value, String message) {
        if (value == null || value.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, message);
        }
        return value.trim();
    }

    public Long id() {
        return id;
    }

    public Long labId() {
        return labId;
    }

    public String name() {
        return name;
    }

    public ResourceCategory category() {
        return category;
    }

    public String description() {
        return description;
    }

    public boolean enabled() {
        return enabled;
    }

    public Long createdBy() {
        return createdBy;
    }

    public int version() {
        return version;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant updatedAt() {
        return updatedAt;
    }
}
