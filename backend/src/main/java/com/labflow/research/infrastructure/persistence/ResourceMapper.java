package com.labflow.research.infrastructure.persistence;

import com.labflow.research.domain.LabResource;
import com.labflow.research.domain.ResourceBooking;

/** 资源与预约的领域对象 ↔ JPA 实体映射；两边都不暴露对方类型。 */
final class ResourceMapper {

    private ResourceMapper() {
    }

    static LabResource toDomain(LabResourceJpaEntity entity) {
        return LabResource.restore(entity.getId(), entity.getLabId(), entity.getName(), entity.getCategory(),
                entity.getDescription(), entity.isEnabled(), entity.getCreatedBy(), entity.getVersion(),
                entity.getCreatedAt(), entity.getUpdatedAt());
    }

    static void copyToEntity(LabResource resource, LabResourceJpaEntity entity) {
        entity.setLabId(resource.labId());
        entity.setName(resource.name());
        entity.setCategory(resource.category());
        entity.setDescription(resource.description());
        entity.setEnabled(resource.enabled());
        entity.setVersion(resource.version());
        entity.setCreatedBy(resource.createdBy());
        entity.setCreatedAt(resource.createdAt());
        entity.setUpdatedAt(resource.updatedAt());
    }

    static ResourceBooking toDomain(ResourceBookingJpaEntity entity) {
        return ResourceBooking.restore(entity.getId(), entity.getResourceId(), entity.getLabId(),
                entity.getApplicantId(), entity.getPurpose(), entity.getStartAt(), entity.getEndAt(),
                entity.getStatus(), entity.getReviewerId(), entity.getReviewReason(), entity.getReviewedAt(),
                entity.getVersion(), entity.getCreatedAt(), entity.getUpdatedAt());
    }

    static void copyToEntity(ResourceBooking booking, ResourceBookingJpaEntity entity) {
        entity.setResourceId(booking.resourceId());
        entity.setLabId(booking.labId());
        entity.setApplicantId(booking.applicantId());
        entity.setPurpose(booking.purpose());
        entity.setStartAt(booking.startAt());
        entity.setEndAt(booking.endAt());
        entity.setStatus(booking.status());
        entity.setReviewerId(booking.reviewerId());
        entity.setReviewReason(booking.reviewReason());
        entity.setReviewedAt(booking.reviewedAt());
        entity.setVersion(booking.version());
        entity.setCreatedAt(booking.createdAt());
        entity.setUpdatedAt(booking.updatedAt());
    }
}
