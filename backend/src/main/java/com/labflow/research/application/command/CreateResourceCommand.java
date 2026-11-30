package com.labflow.research.application.command;

import com.labflow.research.domain.ResourceCategory;

/** 登记实验室资源。 */
public record CreateResourceCommand(Long labId, String name, ResourceCategory category, String description) {
}
