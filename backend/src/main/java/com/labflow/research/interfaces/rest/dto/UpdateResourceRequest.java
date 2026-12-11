package com.labflow.research.interfaces.rest.dto;

import com.labflow.research.domain.ResourceCategory;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 修改资源基本信息请求；version 用于乐观锁。 */
public record UpdateResourceRequest(
        @NotBlank(message = "资源名称不能为空") @Size(max = 120, message = "资源名称最多 120 字") String name,
        @NotNull(message = "资源类别不能为空") ResourceCategory category,
        @Size(max = 500, message = "资源说明最多 500 字") String description,
        @NotNull(message = "version 不能为空") Integer version) {
}
