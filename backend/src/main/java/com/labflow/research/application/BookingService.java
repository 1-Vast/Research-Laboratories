package com.labflow.research.application;

import com.labflow.research.application.command.CreateBookingCommand;
import com.labflow.research.application.command.ReviewBookingCommand;
import com.labflow.research.domain.BookingStatus;
import com.labflow.research.domain.BookingWindow;
import com.labflow.research.domain.LabResource;
import com.labflow.research.domain.ResourceBooking;
import com.labflow.research.domain.ReviewDecision;
import com.labflow.research.domain.repository.BookingRepository;
import com.labflow.research.domain.repository.LabScopeRepository;
import com.labflow.research.domain.repository.ResourceRepository;
import com.labflow.shared.api.PageResult;
import com.labflow.shared.api.SortSpec;
import com.labflow.shared.audit.AuditRecorder;
import com.labflow.shared.error.BusinessException;
import com.labflow.shared.error.ErrorCode;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Set;

/**
 * 资源预约用例：申请、审批、取消、查询。
 *
 * <p>预约写入统一按「实验室行 → 资源行 → 预约写入」的顺序加锁。
 * 实验室行锁与实验室成员维护共用，资源行锁保护时段查重及释放。</p>
 */
@Service
public class BookingService {

    private static final Set<String> SORTABLE_FIELDS =
            Set.of("id", "resourceId", "labId", "status", "startAt", "endAt", "createdAt", "updatedAt");

    private final BookingRepository bookings;
    private final ResourceRepository resources;
    private final LabScopeRepository labScope;
    private final Clock clock;
    private final AuditRecorder audit;
    private final ApplicationEventPublisher events;

    public BookingService(BookingRepository bookings, ResourceRepository resources,
                          LabScopeRepository labScope, Clock clock, AuditRecorder audit,
                          ApplicationEventPublisher events) {
        this.bookings = bookings;
        this.resources = resources;
        this.labScope = labScope;
        this.clock = clock;
        this.audit = audit;
        this.events = events;
    }

    @Transactional(readOnly = true)
    public PageResult<ResourceBooking> list(Long actorId, Long resourceId, Long labId, BookingStatus status,
                                            Instant from, Instant to, int page, int size, String sort) {
        if (from != null && to != null && !from.isBefore(to)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "预约查询的开始时间必须早于结束时间");
        }
        SortSpec sortSpec = SortSpec.parse(sort, SORTABLE_FIELDS, "startAt");
        return bookings.search(actorId, labScope.findPiLabIds(actorId), resourceId, labId, status,
                from, to, page, size, sortSpec);
    }

    @Transactional(readOnly = true)
    public ResourceBooking get(Long id, Long actorId) {
        ResourceBooking booking = require(id);
        if (!booking.isApplicant(actorId) && !labScope.isPi(booking.labId(), actorId)) {
            throw new BusinessException(ErrorCode.LAB_SCOPE_FORBIDDEN);
        }
        return booking;
    }

    @Transactional
    public ResourceBooking create(CreateBookingCommand command, Long actorId) {
        LabResource resource = lockLabAndResource(command.resourceId());
        if (!labScope.isMember(resource.labId(), actorId)) {
            throw new BusinessException(ErrorCode.LAB_SCOPE_FORBIDDEN, "只能预约自己所属实验室的资源");
        }
        BookingWindow window = BookingWindow.of(command.startAt(), command.endAt());
        ResourceBooking saved = bookings.save(ResourceBooking.create(resource, actorId, window,
                command.purpose(), Instant.now(clock)));
        audit.record(actorId, "booking.create", "resource_booking", saved.id(), AuditRecorder.RESULT_SUCCESS,
                "resourceId=" + saved.resourceId());
        events.publishEvent(new BookingChanged(saved));
        return saved;
    }

    /**
     * 取消预约。已批准的预约取消后时段立刻释放，因此这里同样锁定资源行，
     * 让「释放」与「审批占用」在同一把锁上排队，不会出现「刚取消的时段被并发判成仍占用」。
     */
    @Transactional
    public ResourceBooking cancel(Long id, Integer version, Long actorId) {
        ResourceBooking booking = requireAfterLockingLabAndResource(id);
        if (!booking.isApplicant(actorId)) {
            throw new BusinessException(ErrorCode.BOOKING_APPLICANT_REQUIRED);
        }
        assertVersion(booking.version(), version);
        booking.cancel(actorId, Instant.now(clock));
        ResourceBooking saved = bookings.save(booking);
        audit.record(actorId, "booking.cancel", "resource_booking", id, AuditRecorder.RESULT_SUCCESS,
                "status=" + saved.status());
        events.publishEvent(new BookingChanged(saved));
        return saved;
    }

    @Transactional
    public ResourceBooking review(Long id, ReviewBookingCommand command, Long actorId) {
        ResourceBooking booking = requireAfterLockingLabAndResource(id);
        if (!labScope.isPi(booking.labId(), actorId)) {
            throw new BusinessException(ErrorCode.LAB_SCOPE_FORBIDDEN, "只有该实验室的 PI 可以审批预约");
        }
        assertVersion(booking.version(), command.version());
        Instant now = Instant.now(clock);
        if (command.decision() == ReviewDecision.APPROVE) {
            if (booking.status() == BookingStatus.PENDING && !labScope.isMember(booking.labId(), booking.applicantId())) {
                throw new BusinessException(ErrorCode.LAB_SCOPE_FORBIDDEN, "申请人已不属于该实验室，无法批准预约");
            }
            BookingWindow window = booking.window();
            if (bookings.existsApprovedOverlap(booking.resourceId(), window.startAt(), window.endAt(),
                    booking.id())) {
                throw new BusinessException(ErrorCode.BOOKING_OVERLAP);
            }
            booking.approve(actorId, now);
        } else if (command.decision() == ReviewDecision.REJECT) {
            booking.reject(actorId, command.reason(), now);
        } else {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "审批结论只能是 APPROVE 或 REJECT");
        }
        ResourceBooking saved = bookings.save(booking);
        audit.record(actorId, "booking.review", "resource_booking", id, AuditRecorder.RESULT_SUCCESS,
                "decision=" + command.decision());
        events.publishEvent(new BookingChanged(saved));
        return saved;
    }

    private ResourceBooking requireAfterLockingLabAndResource(Long bookingId) {
        // Resolve immutable parent IDs without caching resource or booking state before acquiring locks.
        Long resourceId = bookings.findResourceId(bookingId)
                .orElseThrow(() -> new BusinessException(ErrorCode.BOOKING_NOT_FOUND));
        lockLabAndResource(resourceId);
        return require(bookingId);
    }

    private LabResource lockLabAndResource(Long resourceId) {
        Long labId = resources.findLabId(resourceId)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));
        labScope.lockLab(labId);
        return resources.findByIdForUpdate(resourceId)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));
    }

    private void assertVersion(int actual, Integer expected) {
        if (expected != null && expected != actual) {
            throw new BusinessException(ErrorCode.VERSION_CONFLICT,
                    "预约已被他人修改（当前版本 " + actual + "），请刷新后重试");
        }
    }

    private ResourceBooking require(Long id) {
        return bookings.findById(id).orElseThrow(() -> new BusinessException(ErrorCode.BOOKING_NOT_FOUND));
    }
}
