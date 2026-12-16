package com.labflow.research.infrastructure.mail;

/** Fixed summaries only. Never include free text from a task or booking in outgoing mail. */
public enum MailKind {
    BOOKING_PENDING("预约", "有新的预约待审批"),
    BOOKING_CANCELED("预约", "预约已取消"),
    BOOKING_APPROVED("预约", "你的预约已通过"),
    BOOKING_REJECTED("预约", "你的预约已驳回"),
    TASK_ASSIGNED("任务", "你收到一项新任务"),
    TASK_APPROVED("任务", "你的任务已验收通过"),
    TASK_RETURNED("任务", "你的任务已退回");

    final String category;
    final String summary;

    MailKind(String category, String summary) {
        this.category = category;
        this.summary = summary;
    }
}
