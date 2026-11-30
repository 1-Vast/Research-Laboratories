package com.labflow.research.interfaces.rest;

import com.labflow.research.application.BookingService;
import com.labflow.research.application.command.CreateBookingCommand;
import com.labflow.research.application.command.ReviewBookingCommand;
import com.labflow.research.domain.BookingStatus;
import com.labflow.research.domain.ResourceBooking;
import com.labflow.research.interfaces.rest.dto.CreateBookingRequest;
import com.labflow.research.interfaces.rest.dto.ReviewBookingRequest;
import com.labflow.research.interfaces.rest.dto.VersionRequest;
import com.labflow.research.interfaces.rest.vo.BookingVo;
import com.labflow.shared.api.ApiResponse;
import com.labflow.shared.api.PageResult;
import com.labflow.shared.security.CurrentUser;
import com.labflow.shared.web.TraceContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

/**
 * 资源预约接口。
 *
 * <p>三类动作三种权限：{@code booking:create} 发起、{@code booking:cancel} 取消（仅本人）、
 * {@code booking:review} 审批（仅本实验室 PI，且不能自审）。
 * 列表按作用域收敛：本人只看自己的预约，PI 看本实验室全部。</p>
 */
@RestController
@RequestMapping("/api/v1/bookings")
@Validated
public class BookingController {

    private final BookingService bookingService;

    public BookingController(BookingService bookingService) {
        this.bookingService = bookingService;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('booking:read')")
    public ApiResponse<PageResult<BookingVo>> list(
            @RequestParam(required = false) Long resourceId,
            @RequestParam(required = false) Long labId,
            @RequestParam(required = false) BookingStatus status,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(required = false) String sort,
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "page 从 1 开始") int page,
            @RequestParam(defaultValue = "20") @Min(value = 1, message = "size 至少为 1")
            @Max(value = 100, message = "size 最大为 100") int size) {
        PageResult<ResourceBooking> result = bookingService.list(CurrentUser.requireUserId(), resourceId, labId,
                status, from, to, page, size, sort);
        return ApiResponse.ok(result.map(ResourceWebMapper::toBookingVo), TraceContext.currentTraceId());
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('booking:read')")
    public ApiResponse<BookingVo> detail(@PathVariable Long id) {
        ResourceBooking booking = bookingService.get(id, CurrentUser.requireUserId());
        return ApiResponse.ok(ResourceWebMapper.toBookingVo(booking), TraceContext.currentTraceId());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('booking:create')")
    public ApiResponse<BookingVo> create(@Valid @RequestBody CreateBookingRequest request) {
        ResourceBooking saved = bookingService.create(new CreateBookingCommand(request.resourceId(),
                request.startAt(), request.endAt(), request.purpose()), CurrentUser.requireUserId());
        return ApiResponse.ok(ResourceWebMapper.toBookingVo(saved), TraceContext.currentTraceId());
    }

    @PostMapping("/{id}/review")
    @PreAuthorize("hasAuthority('booking:review')")
    public ApiResponse<BookingVo> review(@PathVariable Long id,
                                         @Valid @RequestBody ReviewBookingRequest request) {
        ResourceBooking saved = bookingService.review(id, new ReviewBookingCommand(request.decision(),
                request.reason(), request.version()), CurrentUser.requireUserId());
        return ApiResponse.ok(ResourceWebMapper.toBookingVo(saved), TraceContext.currentTraceId());
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAuthority('booking:cancel')")
    public ApiResponse<BookingVo> cancel(@PathVariable Long id, @Valid @RequestBody VersionRequest request) {
        ResourceBooking saved = bookingService.cancel(id, request.version(), CurrentUser.requireUserId());
        return ApiResponse.ok(ResourceWebMapper.toBookingVo(saved), TraceContext.currentTraceId());
    }
}
