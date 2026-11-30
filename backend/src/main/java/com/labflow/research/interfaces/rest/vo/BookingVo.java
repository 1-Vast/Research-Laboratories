package com.labflow.research.interfaces.rest.vo;

import com.labflow.research.domain.BookingStatus;

import java.time.Instant;

/** 资源预约返回体。 */
public record BookingVo(Long id, Long resourceId, Long labId, Long applicantId, String purpose,
                        Instant startAt, Instant endAt, BookingStatus status, Long reviewerId,
                        String reviewReason, Instant reviewedAt, int version,
                        Instant createdAt, Instant updatedAt) {
}
