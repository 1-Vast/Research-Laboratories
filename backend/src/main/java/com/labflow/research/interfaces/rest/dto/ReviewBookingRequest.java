package com.labflow.research.interfaces.rest.dto;

import com.labflow.research.domain.ReviewDecision;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 审批资源预约请求；驳回时 reason 必填（服务层校验）。 */
public record ReviewBookingRequest(
        @NotNull(message = "审批结论不能为空") ReviewDecision decision,
        @Size(max = 500, message = "理由最多 500 字") String reason,
        @NotNull(message = "version 不能为空") Integer version) {
}
