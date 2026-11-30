package com.labflow.research.interfaces.rest;

import com.labflow.research.domain.LabResource;
import com.labflow.research.domain.ResourceBooking;
import com.labflow.research.interfaces.rest.vo.BookingVo;
import com.labflow.research.interfaces.rest.vo.ResourceVo;

/** 资源与预约的领域对象 → 返回体映射。 */
final class ResourceWebMapper {

    private ResourceWebMapper() {
    }

    static ResourceVo toResourceVo(LabResource resource) {
        return new ResourceVo(resource.id(), resource.labId(), resource.name(), resource.category(),
                resource.description(), resource.enabled(), resource.version(),
                resource.createdAt(), resource.updatedAt());
    }

    static BookingVo toBookingVo(ResourceBooking booking) {
        return new BookingVo(booking.id(), booking.resourceId(), booking.labId(), booking.applicantId(),
                booking.purpose(), booking.startAt(), booking.endAt(), booking.status(),
                booking.reviewerId(), booking.reviewReason(), booking.reviewedAt(), booking.version(),
                booking.createdAt(), booking.updatedAt());
    }
}
