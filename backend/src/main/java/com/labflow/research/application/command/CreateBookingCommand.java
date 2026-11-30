package com.labflow.research.application.command;

import java.time.Instant;

/** 发起资源预约；时段语义为左闭右开 [startAt, endAt)。 */
public record CreateBookingCommand(Long resourceId, Instant startAt, Instant endAt, String purpose) {
}
