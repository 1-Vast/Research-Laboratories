package com.labflow.research.interfaces.rest;

import com.labflow.research.application.LabManagementService;
import com.labflow.research.domain.repository.LabDirectoryRepository;
import com.labflow.research.domain.repository.LabManagementRepository.LabDetails;
import com.labflow.research.domain.repository.LabManagementRepository.LabMember;
import com.labflow.research.interfaces.rest.vo.LabVo;
import com.labflow.shared.api.ApiResponse;
import com.labflow.shared.security.CurrentUser;
import com.labflow.shared.web.TraceContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 实验室目录、登记、PI 任命与成员维护。 */
@RestController
@RequestMapping("/api/v1/labs")
@Validated
public class LabController {

    private final LabDirectoryRepository labs;
    private final LabManagementService management;

    public LabController(LabDirectoryRepository labs, LabManagementService management) {
        this.labs = labs;
        this.management = management;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('lab:read')")
    public ApiResponse<List<LabVo>> myLabs() {
        List<LabVo> result = labs.findMyLabs(CurrentUser.requireUserId()).stream()
                .map(lab -> new LabVo(lab.id(), lab.code(), lab.name()))
                .toList();
        return ApiResponse.ok(result, TraceContext.currentTraceId());
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('lab:read')")
    public ApiResponse<LabDetails> detail(@PathVariable Long id) {
        return ApiResponse.ok(management.getMemberLab(id, CurrentUser.requireUserId()), TraceContext.currentTraceId());
    }

    @GetMapping("/managed")
    @PreAuthorize("hasAuthority('lab:member:manage')")
    public ApiResponse<List<LabVo>> managedLabs() {
        List<LabVo> result = labs.findManagedLabs(CurrentUser.requireUserId()).stream()
                .map(lab -> new LabVo(lab.id(), lab.code(), lab.name()))
                .toList();
        return ApiResponse.ok(result, TraceContext.currentTraceId());
    }

    @GetMapping("/administration")
    @PreAuthorize("hasAnyAuthority('lab:create', 'lab:appoint')")
    public ApiResponse<List<LabDetails>> listForAdministration() {
        return ApiResponse.ok(management.listForAdministration(), TraceContext.currentTraceId());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('lab:create')")
    public ApiResponse<LabDetails> create(@Valid @RequestBody CreateLabRequest request) {
        LabDetails lab = management.create(request.code(), request.name(), request.description(),
                CurrentUser.requireUserId());
        return ApiResponse.ok(lab, TraceContext.currentTraceId());
    }

    @GetMapping("/{id}/pis")
    @PreAuthorize("hasAuthority('lab:appoint')")
    public ApiResponse<List<LabMember>> listPis(@PathVariable Long id) {
        return ApiResponse.ok(management.listPis(id), TraceContext.currentTraceId());
    }

    @PatchMapping("/{id}/pi")
    @PreAuthorize("hasAuthority('lab:appoint')")
    public ApiResponse<Void> appointPi(@PathVariable Long id, @Valid @RequestBody AppointPiRequest request) {
        management.appointPi(id, request.userId(), CurrentUser.requireUserId());
        return ApiResponse.ok(TraceContext.currentTraceId());
    }

    @DeleteMapping("/{id}/pi/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('lab:appoint')")
    public void revokePi(@PathVariable Long id, @PathVariable @Positive Long userId) {
        management.revokePi(id, userId, CurrentUser.requireUserId());
    }

    @GetMapping("/{id}/member-candidates")
    @PreAuthorize("(#forAppointment and hasAuthority('lab:appoint')) "
            + "or (!#forAppointment and hasAuthority('lab:member:manage'))")
    public ApiResponse<Long> candidate(@PathVariable Long id,
                                       @RequestParam @NotBlank(message = "用户名不能为空")
                                       @Size(max = 64, message = "用户名不能超过 64 个字符") String username,
                                       @RequestParam(defaultValue = "false") boolean forAppointment) {
        Long userId = management.findCandidate(id, username, forAppointment, CurrentUser.requireUserId());
        return ApiResponse.ok(userId, TraceContext.currentTraceId());
    }

    @GetMapping("/{id}/members")
    @PreAuthorize("hasAuthority('lab:member:manage')")
    public ApiResponse<List<LabMember>> listMembers(@PathVariable Long id) {
        return ApiResponse.ok(management.listMembers(id, CurrentUser.requireUserId()), TraceContext.currentTraceId());
    }

    @PutMapping("/{id}/members/{userId}")
    @PreAuthorize("hasAuthority('lab:member:manage')")
    public ApiResponse<Void> addMember(@PathVariable Long id, @PathVariable Long userId) {
        management.addMember(id, userId, CurrentUser.requireUserId());
        return ApiResponse.ok(TraceContext.currentTraceId());
    }

    @DeleteMapping("/{id}/members/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('lab:member:manage')")
    public void removeMember(@PathVariable Long id, @PathVariable Long userId) {
        management.removeMember(id, userId, CurrentUser.requireUserId());
    }

    public record CreateLabRequest(
            @NotBlank(message = "实验室编码不能为空")
            @Pattern(regexp = "[A-Za-z0-9][A-Za-z0-9_-]{0,31}", message = "实验室编码应为 1–32 位字母、数字、连字符或下划线，以字母或数字开头")
            String code,
            @NotBlank(message = "实验室名称不能为空") @Size(max = 120, message = "实验室名称不能超过 120 个字符")
            String name,
            @Size(max = 1000, message = "实验室简介不能超过 1000 个字符") String description
    ) {
    }

    public record AppointPiRequest(@NotNull(message = "请选择 PI 用户")
                                   @Positive(message = "用户 ID 必须为正整数") Long userId) {
    }
}
