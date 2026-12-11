package com.labflow.research.application;

import com.labflow.research.domain.Artifact;
import com.labflow.research.domain.ArtifactAttachment;
import com.labflow.research.domain.Project;
import com.labflow.research.domain.ProjectStatus;
import com.labflow.research.domain.repository.LabScopeRepository;
import com.labflow.research.domain.repository.ProjectMemberRepository;
import com.labflow.research.domain.repository.ProjectRepository;
import com.labflow.research.infrastructure.ArtifactStorage;
import com.labflow.research.infrastructure.persistence.ArtifactStore;
import com.labflow.shared.api.PageResult;
import com.labflow.shared.audit.AuditRecorder;
import com.labflow.shared.error.BusinessException;
import com.labflow.shared.error.ErrorCode;
import com.labflow.shared.security.AuthPrincipal;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class ArtifactService {
    static final Duration UPLOAD_TTL = Duration.ofHours(1);
    private static final int MAX_ATTACHMENTS = 20;

    public record Material(String title, Artifact.Type type, String description, String sourceUrl) {
        public Material {
            title = title.strip();
            sourceUrl = sourceUrl == null || sourceUrl.isBlank() ? null : sourceUrl.strip();
            if (sourceUrl != null) {
                try {
                    URI uri = URI.create(sourceUrl);
                    if (!("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                            || uri.getHost() == null || uri.getUserInfo() != null) {
                        throw new IllegalArgumentException();
                    }
                } catch (IllegalArgumentException invalid) {
                    throw new BusinessException(ErrorCode.VALIDATION_FAILED, "来源链接必须是有效的 HTTP 或 HTTPS 地址");
                }
            }
        }
    }

    public record Detail(Artifact artifact, List<ArtifactAttachment> attachments, boolean canEdit, boolean canReview) {}
    public record Download(ArtifactAttachment attachment, InputStream content) {}

    private record Scope(boolean member, boolean leader, boolean pi, boolean review) {
        boolean canReview(Project project, Artifact artifact, long actor) {
            return review && artifact.authorId() != actor
                    && (project.isLeader(artifact.authorId()) ? pi : leader);
        }
    }

    private final ArtifactStore store;
    private final ProjectRepository projects;
    private final ProjectMemberRepository members;
    private final LabScopeRepository labs;
    private final ArtifactStorage storage;
    private final AuditRecorder audit;
    private final Clock clock;

    public ArtifactService(ArtifactStore store, ProjectRepository projects, ProjectMemberRepository members,
                           LabScopeRepository labs, ArtifactStorage storage, AuditRecorder audit, Clock clock) {
        this.store = store;
        this.projects = projects;
        this.members = members;
        this.labs = labs;
        this.storage = storage;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public PageResult<Artifact> list(long projectId, Artifact.Status status, int page, int size, AuthPrincipal actor) {
        Project project = project(projectId, false);
        Scope scope = scope(project, actor);
        return store.list(projectId, actor.userId(), scope.member(),
                scope.review() && scope.pi() ? project.leaderId() : null, scope.review() && scope.leader(),
                project.leaderId(), status, page, size);
    }

    @Transactional(readOnly = true)
    public Detail detail(long id, AuthPrincipal actor) {
        Artifact artifact = require(id);
        Project project = project(artifact.projectId(), false);
        Scope scope = scope(project, actor);
        canRead(project, artifact, scope, actor.userId());
        boolean canEdit = project.status() == ProjectStatus.ACTIVE && artifact.editable()
                && scope.member() && artifact.authorId() == actor.userId();
        return new Detail(artifact, store.attachments(id, !canEdit), canEdit,
                reviewableProject(project) && artifact.status() == Artifact.Status.SUBMITTED
                        && scope.canReview(project, artifact, actor.userId()));
    }

    @Transactional
    public Artifact create(long projectId, Material material, long actor) {
        Project project = project(projectId, true);
        assertActive(project);
        assertMember(projectId, actor);
        long id = store.create(projectId, actor, material.title(), material.type(), material.description(),
                material.sourceUrl(), now());
        event(actor, "artifact.create", id, "projectId=" + projectId);
        return require(id);
    }

    @Transactional
    public Artifact update(long id, Material material, int version, long actor) {
        Artifact artifact = forAuthorEdit(id, actor);
        assertVersion(artifact, version);
        store.update(id, material.title(), material.type(), material.description(), material.sourceUrl(), now());
        event(actor, "artifact.update", id, null);
        return require(id);
    }

    @Transactional
    public void delete(long id, int version, long actor) {
        Artifact artifact = forAuthorEdit(id, actor);
        assertVersion(artifact, version);
        if (artifact.status() != Artifact.Status.DRAFT) {
            throw new BusinessException(ErrorCode.INVALID_STATE_TRANSITION, "只有草稿可以删除");
        }
        store.attachments(id, false).forEach(store::detach);
        store.delete(id);
        event(actor, "artifact.delete", id, null);
    }

    @Transactional
    public Artifact submit(long id, int version, long actor) {
        Artifact artifact = forAuthorEdit(id, actor);
        assertVersion(artifact, version);
        Instant now = now();
        List<ArtifactAttachment> attachments = store.attachments(id, false);
        if (attachments.stream().anyMatch(a -> !a.ready() && expiresAfter(a, now))) {
            throw new BusinessException(ErrorCode.INVALID_STATE_TRANSITION, "请先完成或取消正在上传的附件");
        }
        attachments.stream().filter(a -> !a.ready()).forEach(store::detach);
        store.transition(id, Artifact.Status.SUBMITTED, null, null, now);
        event(actor, "artifact.submit", id, null);
        return require(id);
    }

    @Transactional
    public Artifact review(long id, Artifact.Decision decision, String note, int version, AuthPrincipal actor) {
        Project project = project(require(id).projectId(), true);
        Artifact artifact = require(id);
        if (artifact.authorId() == actor.userId()) {
            throw new BusinessException(ErrorCode.SELF_REVIEW_FORBIDDEN);
        }
        if (!scope(project, actor).canReview(project, artifact, actor.userId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "只有该成果对应的审核人可以处理");
        }
        assertVersion(artifact, version);
        if (!reviewableProject(project) || artifact.status() != Artifact.Status.SUBMITTED) {
            throw new BusinessException(ErrorCode.INVALID_STATE_TRANSITION);
        }
        boolean returned = decision == Artifact.Decision.RETURN;
        if (returned && (note == null || note.isBlank())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "退回成果时请填写审核意见");
        }
        store.transition(id, returned ? Artifact.Status.RETURNED : Artifact.Status.PUBLISHED,
                actor.userId(), note, now());
        event(actor.userId(), "artifact.review", id, "decision=" + decision);
        return require(id);
    }

    @Transactional
    public ArtifactAttachment reserve(long id, String fileName, long size, long actor) {
        forAuthorEdit(id, actor);
        storage.requireConfigured();
        String type = ArtifactAttachment.allowedType(fileName);
        if (size < 1 || size > ArtifactAttachment.MAX_SIZE) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "附件大小必须在 1 字节到 20 MB 之间");
        }
        Instant now = now();
        List<ArtifactAttachment> attachments = store.attachments(id, false);
        if (attachments.stream().filter(a -> a.ready() || expiresAfter(a, now)).count() >= MAX_ATTACHMENTS) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "每条成果最多添加 20 个附件");
        }
        long attachmentId = store.reserve(id, actor, "artifacts/" + UUID.randomUUID(), fileName, type, size, now);
        // Pending uploads are durable across storage errors and application restarts.
        return requireAttachment(attachmentId, false);
    }

    @Transactional
    public ArtifactAttachment upload(long id, MultipartFile file, long actor) {
        ArtifactAttachment attachment = forAttachmentEdit(id, actor);
        if (attachment.ready()) return attachment;
        Instant now = now();
        if (!expiresAfter(attachment, now)) {
            throw new BusinessException(ErrorCode.INVALID_STATE_TRANSITION, "上传登记已过期，请重新添加附件");
        }
        try (BufferedInputStream input = new BufferedInputStream(file.getInputStream())) {
            input.mark(8);
            attachment.validateContent(file.getSize(), input.readNBytes(8));
            input.reset();
            storage.put(attachment.objectKey(), input, attachment.sizeBytes(), attachment.contentType());
        } catch (IOException exception) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "无法读取上传的附件");
        }
        Instant uploadedAt = now();
        store.complete(id, uploadedAt);
        store.touch(attachment.artifactId(), uploadedAt);
        event(actor, "artifact.attachment.upload", attachment.artifactId(), "attachmentId=" + id);
        return requireAttachment(id, false);
    }

    @Transactional
    public void detach(long id, long actor) {
        ArtifactAttachment attachment = forAttachmentEdit(id, actor);
        store.detach(attachment);
        if (attachment.ready()) store.touch(attachment.artifactId(), now());
        event(actor, "artifact.attachment.delete", attachment.artifactId(), "attachmentId=" + id);
    }

    @Transactional(readOnly = true)
    public Download download(long id, AuthPrincipal actor) {
        ArtifactAttachment attachment = requireAttachment(id, false);
        Artifact artifact = require(attachment.artifactId());
        Project project = project(artifact.projectId(), false);
        canRead(project, artifact, scope(project, actor), actor.userId());
        if (!attachment.ready()) throw new BusinessException(ErrorCode.NOT_FOUND, "附件尚未上传");
        return new Download(attachment, storage.open(attachment.objectKey()));
    }

    private ArtifactAttachment forAttachmentEdit(long id, long actor) {
        ArtifactAttachment initial = requireAttachment(id, false);
        forAuthorEdit(initial.artifactId(), actor);
        ArtifactAttachment attachment = requireAttachment(id, true);
        if (attachment.uploaderId() != actor) throw new BusinessException(ErrorCode.FORBIDDEN);
        return attachment;
    }

    private Artifact forAuthorEdit(long id, long actor) {
        Project project = project(require(id).projectId(), true);
        Artifact artifact = require(id);
        assertMember(project.id(), actor);
        if (artifact.authorId() != actor) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "只有作者本人可以操作该成果");
        }
        assertActive(project);
        if (!artifact.editable()) throw new BusinessException(ErrorCode.INVALID_STATE_TRANSITION);
        return artifact;
    }

    private Scope scope(Project project, AuthPrincipal actor) {
        boolean member = members.isActiveMember(project.id(), actor.userId());
        boolean pi = labs.isPi(project.labId(), actor.userId());
        if (!member && !pi) throw new BusinessException(ErrorCode.PROJECT_MEMBER_REQUIRED);
        return new Scope(member, member && project.isLeader(actor.userId()), pi,
                actor.hasAuthority("artifact:review"));
    }

    private void canRead(Project project, Artifact artifact, Scope scope, long actor) {
        if ((scope.member() && artifact.authorId() == actor) || artifact.status() == Artifact.Status.PUBLISHED
                || (artifact.status() == Artifact.Status.SUBMITTED && scope.canReview(project, artifact, actor))) {
            return;
        }
        throw new BusinessException(ErrorCode.FORBIDDEN, "无权查看该成果");
    }

    private Project project(long id, boolean lock) {
        return (lock ? projects.findByIdForUpdate(id) : projects.findById(id))
                .orElseThrow(() -> new BusinessException(ErrorCode.PROJECT_NOT_FOUND));
    }

    private Artifact require(long id) {
        return store.find(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "成果不存在"));
    }

    private ArtifactAttachment requireAttachment(long id, boolean lock) {
        return store.findAttachment(id, lock)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "成果附件不存在"));
    }

    private void assertMember(long projectId, long actor) {
        if (!members.isActiveMember(projectId, actor)) {
            throw new BusinessException(ErrorCode.PROJECT_MEMBER_REQUIRED);
        }
    }

    private void assertActive(Project project) {
        if (project.status() != ProjectStatus.ACTIVE) {
            throw new BusinessException(ErrorCode.INVALID_STATE_TRANSITION, "只有进行中的项目可以编辑或提交成果");
        }
    }

    private boolean reviewableProject(Project project) {
        return project.status() == ProjectStatus.ACTIVE || project.status() == ProjectStatus.CLOSING;
    }

    private void assertVersion(Artifact artifact, int version) {
        if (artifact.version() != version) throw new BusinessException(ErrorCode.VERSION_CONFLICT);
    }

    private boolean expiresAfter(ArtifactAttachment attachment, Instant instant) {
        return attachment.createdAt().plus(UPLOAD_TTL).isAfter(instant);
    }

    private void event(long actor, String action, long artifact, String metadata) {
        audit.record(actor, action, "artifact", artifact, AuditRecorder.RESULT_SUCCESS, metadata);
    }

    private Instant now() {
        return clock.instant();
    }
}
