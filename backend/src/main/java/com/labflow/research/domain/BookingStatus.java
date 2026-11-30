package com.labflow.research.domain;

/** 预约状态。合法迁移集中在 {@link ResourceBooking}，Controller 不得直接改。 */
public enum BookingStatus {
    PENDING,
    APPROVED,
    REJECTED,
    CANCELED
}
