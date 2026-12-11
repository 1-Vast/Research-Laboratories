package com.labflow.research.interfaces.rest;

import com.labflow.research.application.ArtifactService;
import com.labflow.research.domain.Artifact;
import com.labflow.research.domain.ArtifactAttachment;
import com.labflow.shared.api.ApiResponse;
import com.labflow.shared.api.PageResult;
import com.labflow.shared.security.CurrentUser;
import com.labflow.shared.web.TraceContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;

@RestController
@Validated
@RequestMapping("/api/v1")
public class ArtifactController {
    public record MaterialRequest(@NotBlank @Size(max = 150) String title, @NotNull Artifact.Type type,
                                  @Size(max = 4000) String description, @Size(max = 2048) String sourceUrl) {
        ArtifactService.Material material() {
            return new ArtifactService.Material(title, type, description, sourceUrl);
        }
    }

    public record UpdateRequest(@NotNull @Valid MaterialRequest material, @NotNull @Min(0) Integer version) {}
    public record ReviewRequest(@NotNull Artifact.Decision decision, @Size(max = 1000) String note,
                                @NotNull @Min(0) Integer version) {}
    public record UploadRequest(@NotNull @Min(1) Long artifactId, @NotBlank @Size(max = 200) String fileName,
                                @NotNull @Min(1) @Max(ArtifactAttachment.MAX_SIZE) Long sizeBytes) {}
    public record AttachmentView(long id, String fileName, String contentType, long sizeBytes,
                                 boolean ready, Instant uploadedAt) {
        static AttachmentView of(ArtifactAttachment attachment) {
            return new AttachmentView(attachment.id(), attachment.fileName(), attachment.contentType(),
                    attachment.sizeBytes(), attachment.ready(), attachment.uploadedAt());
        }
    }
    public record DetailView(Artifact artifact, List<AttachmentView> attachments, boolean canEdit, boolean canReview) {}

    private final ArtifactService artifacts;

    public ArtifactController(ArtifactService artifacts) {
        this.artifacts = artifacts;
    }

    @GetMapping("/projects/{id}/artifacts")
    @PreAuthorize("hasAuthority('artifact:read')")
    public ApiResponse<PageResult<Artifact>> list(@PathVariable long id,
                                                  @RequestParam(required = false) Artifact.Status status,
                                                  @RequestParam(defaultValue = "1") @Min(1) int page,
                                                  @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ok(artifacts.list(id, status, page, size, CurrentUser.require()));
    }

    @PostMapping("/projects/{id}/artifacts")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('artifact:create')")
    public ApiResponse<Artifact> create(@PathVariable long id, @Valid @RequestBody MaterialRequest request) {
        return ok(artifacts.create(id, request.material(), CurrentUser.requireUserId()));
    }

    @GetMapping("/artifacts/{id}")
    @PreAuthorize("hasAuthority('artifact:read')")
    public ApiResponse<DetailView> detail(@PathVariable long id) {
        var detail = artifacts.detail(id, CurrentUser.require());
        return ok(new DetailView(detail.artifact(), detail.attachments().stream().map(AttachmentView::of).toList(),
                detail.canEdit(), detail.canReview()));
    }

    @PatchMapping("/artifacts/{id}")
    @PreAuthorize("hasAuthority('artifact:update')")
    public ApiResponse<Artifact> update(@PathVariable long id, @Valid @RequestBody UpdateRequest request) {
        return ok(artifacts.update(id, request.material().material(), request.version(), CurrentUser.requireUserId()));
    }

    @DeleteMapping("/artifacts/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('artifact:delete')")
    public void delete(@PathVariable long id, @RequestParam @Min(0) int version) {
        artifacts.delete(id, version, CurrentUser.requireUserId());
    }

    @PostMapping("/artifacts/{id}/submit")
    @PreAuthorize("hasAuthority('artifact:submit')")
    public ApiResponse<Artifact> submit(@PathVariable long id, @Valid @RequestBody SubmitRequest request) {
        return ok(artifacts.submit(id, request.version(), CurrentUser.requireUserId()));
    }

    public record SubmitRequest(@NotNull @Min(0) Integer version) {}

    @PostMapping("/artifacts/{id}/review")
    @PreAuthorize("hasAuthority('artifact:review')")
    public ApiResponse<Artifact> review(@PathVariable long id, @Valid @RequestBody ReviewRequest request) {
        return ok(artifacts.review(id, request.decision(), request.note(), request.version(), CurrentUser.require()));
    }

    @PostMapping("/attachments")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('artifact:update')")
    public ApiResponse<AttachmentView> reserve(@Valid @RequestBody UploadRequest request) {
        return ok(AttachmentView.of(artifacts.reserve(request.artifactId(), request.fileName(), request.sizeBytes(),
                CurrentUser.requireUserId())));
    }

    @PutMapping(path = "/attachments/{id}/content", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority('artifact:update')")
    public ApiResponse<AttachmentView> upload(@PathVariable long id, @RequestPart("file") MultipartFile file) {
        return ok(AttachmentView.of(artifacts.upload(id, file, CurrentUser.requireUserId())));
    }

    @DeleteMapping("/attachments/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('artifact:update')")
    public void detach(@PathVariable long id) {
        artifacts.detach(id, CurrentUser.requireUserId());
    }

    @GetMapping("/attachments/{id}/content")
    @PreAuthorize("hasAuthority('artifact:read')")
    public ResponseEntity<InputStreamResource> download(@PathVariable long id) {
        var download = artifacts.download(id, CurrentUser.require());
        var attachment = download.attachment();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(attachment.fileName(), StandardCharsets.UTF_8).build().toString())
                .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .header("X-Content-Type-Options", "nosniff")
                .contentLength(attachment.sizeBytes())
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(new InputStreamResource(download.content()));
    }

    private <T> ApiResponse<T> ok(T data) {
        return ApiResponse.ok(data, TraceContext.currentTraceId());
    }
}
