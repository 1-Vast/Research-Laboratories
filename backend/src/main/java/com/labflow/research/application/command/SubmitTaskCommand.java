package com.labflow.research.application.command;

import java.util.List;
import java.util.UUID;

/** 提交任务交付内容。 */
public record SubmitTaskCommand(String content, Integer version, List<UUID> attachmentIds) {
    public static final int MAX_ATTACHMENTS = 20;

    public SubmitTaskCommand(String content, Integer version) {
        this(content, version, List.of());
    }
}
