package com.labflow.research.interfaces.rest.vo;

import com.labflow.research.domain.ResourceCategory;

import java.time.Instant;

/** 实验室资源返回体。 */
public record ResourceVo(Long id, Long labId, String name, ResourceCategory category, String description,
                         boolean enabled, int version, Instant createdAt, Instant updatedAt) {
}
