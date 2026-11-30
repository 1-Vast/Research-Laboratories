package com.labflow.research.interfaces.rest;

import com.labflow.research.application.ResourceService;
import com.labflow.research.application.command.CreateResourceCommand;
import com.labflow.research.application.command.UpdateResourceCommand;
import com.labflow.research.domain.LabResource;
import com.labflow.research.interfaces.rest.dto.CreateResourceRequest;
import com.labflow.research.interfaces.rest.dto.SetResourceEnabledRequest;
import com.labflow.research.interfaces.rest.dto.UpdateResourceRequest;
import com.labflow.research.interfaces.rest.vo.ResourceVo;
import com.labflow.shared.api.ApiResponse;
import com.labflow.shared.api.PageResult;
import com.labflow.shared.security.CurrentUser;
import com.labflow.shared.web.TraceContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * 实验室资源接口。
 *
 * <p>读写分权：浏览只需 {@code resource:read}（本实验室成员都有），登记与启停需要 {@code resource:manage}，
 * 后者只有 PI 拥有，且服务层再校验「是不是这个实验室的 PI」。</p>
 */
@RestController
@RequestMapping("/api/v1/resources")
@Validated
public class ResourceController {

    private final ResourceService resourceService;

    public ResourceController(ResourceService resourceService) {
        this.resourceService = resourceService;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('resource:read')")
    public ApiResponse<PageResult<ResourceVo>> list(
            @RequestParam(required = false) Long labId,
            @RequestParam(required = false) Boolean enabled,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String sort,
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "page 从 1 开始") int page,
            @RequestParam(defaultValue = "20") @Min(value = 1, message = "size 至少为 1")
            @Max(value = 100, message = "size 最大为 100") int size) {
        PageResult<LabResource> result = resourceService.list(CurrentUser.requireUserId(), labId, enabled,
                keyword, page, size, sort);
        return ApiResponse.ok(result.map(ResourceWebMapper::toResourceVo), TraceContext.currentTraceId());
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('resource:read')")
    public ApiResponse<ResourceVo> detail(@PathVariable Long id) {
        LabResource resource = resourceService.get(id, CurrentUser.requireUserId());
        return ApiResponse.ok(ResourceWebMapper.toResourceVo(resource), TraceContext.currentTraceId());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('resource:manage')")
    public ApiResponse<ResourceVo> create(@Valid @RequestBody CreateResourceRequest request) {
        LabResource saved = resourceService.create(new CreateResourceCommand(request.labId(), request.name(),
                request.category(), request.description()), CurrentUser.requireUserId());
        return ApiResponse.ok(ResourceWebMapper.toResourceVo(saved), TraceContext.currentTraceId());
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('resource:manage')")
    public ApiResponse<ResourceVo> update(@PathVariable Long id,
                                          @Valid @RequestBody UpdateResourceRequest request) {
        LabResource saved = resourceService.update(id, new UpdateResourceCommand(request.name(),
                request.category(), request.description(), request.version()), CurrentUser.requireUserId());
        return ApiResponse.ok(ResourceWebMapper.toResourceVo(saved), TraceContext.currentTraceId());
    }

    @PatchMapping("/{id}/enabled")
    @PreAuthorize("hasAuthority('resource:manage')")
    public ApiResponse<ResourceVo> changeEnabled(@PathVariable Long id,
                                                 @Valid @RequestBody SetResourceEnabledRequest request) {
        LabResource saved = resourceService.changeEnabled(id, request.enabled(), request.version(),
                CurrentUser.requireUserId());
        return ApiResponse.ok(ResourceWebMapper.toResourceVo(saved), TraceContext.currentTraceId());
    }
}
