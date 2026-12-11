ALTER TABLE task_submissions
    ADD CONSTRAINT uq_task_submission_identity UNIQUE (id, task_id, author_id);

CREATE TABLE task_attachments (
    id            UUID PRIMARY KEY,
    task_id       BIGINT NOT NULL REFERENCES tasks (id) ON DELETE RESTRICT,
    uploader_id   BIGINT NOT NULL REFERENCES users (id) ON DELETE RESTRICT,
    submission_id BIGINT,
    file_name     VARCHAR(255) NOT NULL,
    content_type  VARCHAR(100) NOT NULL,
    size_bytes    BIGINT NOT NULL CHECK (size_bytes > 0),
    created_at    TIMESTAMP WITH TIME ZONE NOT NULL,
    uploaded_at   TIMESTAMP WITH TIME ZONE,
    CONSTRAINT ck_task_attachment_uploaded CHECK (submission_id IS NULL OR uploaded_at IS NOT NULL),
    CONSTRAINT fk_task_attachment_submission FOREIGN KEY (submission_id, task_id, uploader_id)
        REFERENCES task_submissions (id, task_id, author_id) ON DELETE RESTRICT
);

CREATE INDEX idx_task_attachments_task ON task_attachments (task_id, submission_id);
CREATE INDEX idx_task_attachments_expiry ON task_attachments (submission_id, uploaded_at, created_at);
