package com.labflow.research.application.command;

import com.labflow.research.domain.ReviewDecision;

/** 审批资源预约；驳回时 reason 必填。 */
public record ReviewBookingCommand(ReviewDecision decision, String reason, Integer version) {
}
