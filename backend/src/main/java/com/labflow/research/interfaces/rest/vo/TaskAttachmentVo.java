package com.labflow.research.interfaces.rest.vo;

import com.labflow.research.domain.TaskAttachment;

import java.util.UUID;

public record TaskAttachmentVo(UUID id, String fileName, String contentType, long sizeBytes) {
    public static TaskAttachmentVo of(TaskAttachment attachment) {
        return new TaskAttachmentVo(attachment.id(), attachment.fileName(), attachment.contentType(),
                attachment.sizeBytes());
    }
}
