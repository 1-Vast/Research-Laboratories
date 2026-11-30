package com.labflow.research.application.command;

import com.labflow.research.domain.ResourceCategory;

/** 修改资源基本信息；version 用于乐观锁。 */
public record UpdateResourceCommand(String name, ResourceCategory category, String description, Integer version) {
}
