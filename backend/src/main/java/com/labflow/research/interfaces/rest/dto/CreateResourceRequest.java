package com.labflow.research.interfaces.rest.dto;

import com.labflow.research.domain.ResourceCategory;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 登记实验室资源请求。 */
public record CreateResourceRequest(
        @NotNull(message = "labId 不能为空") Long labId,
        @NotBlank(message = "资源名称不能为空") @Size(max = 120, message = "资源名称最多 120 字") String name,
        @NotNull(message = "资源类别不能为空") ResourceCategory category,
        @Size(max = 500, message = "资源说明最多 500 字") String description) {
}
