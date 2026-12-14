package com.labflow.research.application;

import com.labflow.research.domain.BookingStatus;
import com.labflow.research.domain.ResourceBooking;

/** Capture the committed operation without retaining a mutable booking or its private text. */
public record BookingChanged(Long id, Long labId, Long applicantId, Long reviewerId,
                             BookingStatus status, int version) {
    public BookingChanged(ResourceBooking booking) {
        this(booking.id(), booking.labId(), booking.applicantId(), booking.reviewerId(),
                booking.status(), booking.version());
    }

    public boolean isDecision() {
        return status == BookingStatus.APPROVED || status == BookingStatus.REJECTED;
    }
}
