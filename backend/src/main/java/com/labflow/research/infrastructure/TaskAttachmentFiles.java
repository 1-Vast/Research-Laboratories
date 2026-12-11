package com.labflow.research.infrastructure;

import com.labflow.research.domain.ArtifactAttachment;
import com.labflow.research.domain.TaskAttachment;
import com.labflow.research.infrastructure.persistence.ArtifactStore;
import com.labflow.shared.error.BusinessException;
import com.labflow.shared.error.ErrorCode;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;

@Component
public class TaskAttachmentFiles {
    private final ArtifactStorage storage;
    private final ArtifactStore store;

    public TaskAttachmentFiles(ArtifactStorage storage, ArtifactStore store) {
        this.storage = storage;
        this.store = store;
    }

    public void requireConfigured() {
        storage.requireConfigured();
    }

    public void upload(TaskAttachment attachment, MultipartFile file) {
        try (BufferedInputStream input = new BufferedInputStream(file.getInputStream())) {
            input.mark(8);
            ArtifactAttachment.validateContent(attachment.contentType(), attachment.sizeBytes(), file.getSize(),
                    input.readNBytes(8));
            input.reset();
            storage.put(attachment.objectKey(), input, attachment.sizeBytes(), attachment.contentType());
        } catch (IOException exception) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "无法读取上传的附件");
        }
    }

    public InputStream open(TaskAttachment attachment) {
        return storage.open(attachment.objectKey());
    }

    public void discard(TaskAttachment attachment) {
        store.enqueueDeletion(attachment.objectKey());
    }
}
