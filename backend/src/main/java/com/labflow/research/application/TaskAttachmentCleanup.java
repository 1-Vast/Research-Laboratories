package com.labflow.research.application;

import com.labflow.research.domain.TaskAttachment;
import com.labflow.research.domain.repository.TaskAttachmentRepository;
import com.labflow.research.domain.repository.TaskRepository;
import com.labflow.research.infrastructure.TaskAttachmentFiles;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;

@Component
public class TaskAttachmentCleanup {
    private final TaskRepository tasks;
    private final TaskAttachmentRepository attachments;
    private final TaskAttachmentFiles files;
    private final TransactionTemplate transactions;
    private final Clock clock;

    public TaskAttachmentCleanup(TaskRepository tasks, TaskAttachmentRepository attachments, TaskAttachmentFiles files,
                                 PlatformTransactionManager transactionManager, Clock clock) {
        this.tasks = tasks;
        this.attachments = attachments;
        this.files = files;
        this.transactions = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 60_000)
    public void clean() {
        cleanExpired(clock.instant());
    }

    public void cleanExpired(Instant now) {
        Instant pendingCutoff = now.minus(TaskAttachment.UPLOAD_TTL);
        Instant readyCutoff = now.minus(TaskAttachment.STAGING_TTL);
        for (TaskAttachment attachment : attachments.expiredUnbound(pendingCutoff, readyCutoff)) {
            transactions.executeWithoutResult(transaction -> {
                tasks.findByIdForUpdate(attachment.taskId());
                if (attachments.discardExpiredUnbound(attachment.id(), pendingCutoff, readyCutoff)) {
                    files.discard(attachment);
                }
            });
        }
    }
}
