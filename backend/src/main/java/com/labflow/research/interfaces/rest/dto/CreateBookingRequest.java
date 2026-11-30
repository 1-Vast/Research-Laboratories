package com.labflow.research.interfaces.rest.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;

/** 发起资源预约请求；[startAt, endAt) 为左闭右开区间。 */
public record CreateBookingRequest(
        @NotNull(message = "resourceId 不能为空") Long resourceId,
        @NotNull(message = "开始时间不能为空") Instant startAt,
        @NotNull(message = "结束时间不能为空") Instant endAt,
        @Size(max = 500, message = "用途说明最多 500 字") String purpose) {
}
