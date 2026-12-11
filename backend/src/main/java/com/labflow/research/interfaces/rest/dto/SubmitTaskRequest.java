package com.labflow.research.interfaces.rest.dto;

import com.labflow.research.application.command.SubmitTaskCommand;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

/** 提交任务交付请求。 */
public record SubmitTaskRequest(
        @Size(max = 4000, message = "提交内容最多 4000 字") String content,
        @NotNull(message = "version 不能为空") Integer version,
        @Size(max = SubmitTaskCommand.MAX_ATTACHMENTS, message = "每次交付最多 20 个附件")
        List<@NotNull UUID> attachmentIds) {
}
