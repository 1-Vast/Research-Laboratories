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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Set;

/**
 * 资源预约用例：申请、审批、取消、查询。
 *
 * <p>并发一致性是本类的核心：审批和取消都会先 {@code SELECT ... FOR UPDATE} 锁住资源行，
 * 再读该资源已批准的区间。同一资源的并发审批因此在数据库层排队，
 * 「两个请求各自查到无冲突 → 双双通过」不可能发生；两个不同资源的审批互不阻塞。</p>
 *
 * <p>锁顺序固定为「资源行 → 预约行」，审批与取消都遵守，避免反向加锁造成死锁。</p>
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

    public BookingService(BookingRepository bookings, ResourceRepository resources,
                          LabScopeRepository labScope, Clock clock, AuditRecorder audit) {
        this.bookings = bookings;
        this.resources = resources;
        this.labScope = labScope;
        this.clock = clock;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public PageResult<ResourceBooking> list(Long actorId, Long resourceId, Long labId, BookingStatus status,
                                            Instant from, Instant to, int page, int size, String sort) {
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
        LabResource resource = lockResource(command.resourceId());
        if (!labScope.isMember(resource.labId(), actorId)) {
            throw new BusinessException(ErrorCode.LAB_SCOPE_FORBIDDEN, "只能预约自己所属实验室的资源");
        }
        BookingWindow window = BookingWindow.of(command.startAt(), command.endAt());
        ResourceBooking saved = bookings.save(ResourceBooking.create(resource, actorId, window,
                command.purpose(), Instant.now(clock)));
        audit.record(actorId, "booking.create", "resource_booking", saved.id(), AuditRecorder.RESULT_SUCCESS,
                "resourceId=" + saved.resourceId());
        return saved;
    }

    /**
     * 取消预约。已批准的预约取消后时段立刻释放，因此这里同样先锁资源行，
     * 让「释放」与「审批占用」在同一把锁上排队，不会出现「刚取消的时段被并发判成仍占用」。
     */
    @Transactional
    public ResourceBooking cancel(Long id, Integer version, Long actorId) {
        ResourceBooking booking = requireAfterLockingResource(id);
        if (!booking.isApplicant(actorId)) {
            throw new BusinessException(ErrorCode.BOOKING_APPLICANT_REQUIRED);
        }
        assertVersion(booking.version(), version);
        booking.cancel(actorId, Instant.now(clock));
        ResourceBooking saved = bookings.save(booking);
        audit.record(actorId, "booking.cancel", "resource_booking", id, AuditRecorder.RESULT_SUCCESS,
                "status=" + saved.status());
        return saved;
    }

    @Transactional
    public ResourceBooking review(Long id, ReviewBookingCommand command, Long actorId) {
        ResourceBooking booking = requireAfterLockingResource(id);
        if (!labScope.isPi(booking.labId(), actorId)) {
            throw new BusinessException(ErrorCode.LAB_SCOPE_FORBIDDEN, "只有该实验室的 PI 可以审批预约");
        }
        assertVersion(booking.version(), command.version());
        Instant now = Instant.now(clock);
        if (command.decision() == ReviewDecision.APPROVE) {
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
        return saved;
    }

    private ResourceBooking requireAfterLockingResource(Long bookingId) {
        // Resolve the resource without caching booking state before acquiring its lock.
        Long resourceId = bookings.findResourceId(bookingId)
                .orElseThrow(() -> new BusinessException(ErrorCode.BOOKING_NOT_FOUND));
        lockResource(resourceId);
        return require(bookingId);
    }

    private LabResource lockResource(Long resourceId) {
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
