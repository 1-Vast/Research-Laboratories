package com.labflow.research.interfaces.rest.dto;

import jakarta.validation.constraints.NotNull;

/** 启用 / 停用资源请求。 */
public record SetResourceEnabledRequest(
        @NotNull(message = "enabled 不能为空") Boolean enabled,
        @NotNull(message = "version 不能为空") Integer version) {
}
