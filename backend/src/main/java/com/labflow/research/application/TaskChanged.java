package com.labflow.research.application;

import com.labflow.research.domain.Task;
import com.labflow.research.domain.TaskStatus;

/** 只记录分派和验收结果所需的字段，不携带任务正文、交付内容或审核意见。 */
public record TaskChanged(Long id, Long assigneeId, TaskStatus status, int version) {
    public TaskChanged(Task task) {
        this(task.id(), task.assigneeId(), task.status(), task.version());
    }
}
