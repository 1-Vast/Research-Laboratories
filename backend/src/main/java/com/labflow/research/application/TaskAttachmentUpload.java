package com.labflow.research.application;

import com.labflow.research.domain.TaskAttachment;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
public class TaskAttachmentUpload {
    private final TaskService tasks;

    public TaskAttachmentUpload(TaskService tasks) {
        this.tasks = tasks;
    }

    // 分别提交预登记和上传事务。上传回滚后再释放名额，进程中断仍由过期清理兜底。
    public TaskAttachment stage(Long taskId, MultipartFile file, Long actorId) {
        TaskAttachment item = tasks.reserveAttachment(taskId, file.getOriginalFilename(), file.getSize(), actorId);
        try {
            tasks.completeAttachment(taskId, item.id(), file, actorId);
            return item;
        } catch (RuntimeException failure) {
            try {
                tasks.releaseFailedReservation(taskId, item.id(), actorId);
            } catch (RuntimeException cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
    }
}
