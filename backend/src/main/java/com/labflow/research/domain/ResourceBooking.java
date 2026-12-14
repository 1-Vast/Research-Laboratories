package com.labflow.research.domain;

import com.labflow.shared.error.BusinessException;
import com.labflow.shared.error.ErrorCode;

import java.time.Instant;
import java.util.Objects;

/**
 * 资源预约聚合根。
 *
 * <p>状态机（非法迁移一律 {@link ErrorCode#INVALID_STATE_TRANSITION}，HTTP 409）：</p>
 * <pre>
 * PENDING --approve--> APPROVED --cancel--> CANCELED
 *    |                    |
 *    +--reject--> REJECTED+--cancel--> CANCELED
 * </pre>
 *
 * <p>两条业务不变量由聚合自己守住，任何调用方都绕不过去：</p>
 * <ul>
 *   <li>审批人不能是申请人本人（自审等于没审）；</li>
 *   <li>驳回必须写理由，取消只有申请人本人可以做。</li>
 * </ul>
 *
 * <p>时段冲突不在聚合内判定：它需要「同资源、全部已批准区间」的全局视图，
 * 由应用服务在事务内锁住资源行后查询，避免把跨聚合的规则塞进实体。</p>
 */
public class ResourceBooking {

    private Long id;
    private Long resourceId;
    private Long labId;
    private Long applicantId;
    private String purpose;
    private Instant startAt;
    private Instant endAt;
    private BookingStatus status;
    private Long reviewerId;
    private String reviewReason;
    private Instant reviewedAt;
    private int version;
    private Instant createdAt;
    private Instant updatedAt;

    private ResourceBooking() {
    }

    public static ResourceBooking create(LabResource resource, Long applicantId, BookingWindow window,
                                         String purpose, Instant now) {
        Objects.requireNonNull(resource, "resource");
        resource.assertBookable();
        if (!window.startAt().isAfter(now)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "预约开始时间必须晚于当前时间");
        }
        ResourceBooking booking = new ResourceBooking();
        booking.resourceId = resource.id();
        booking.labId = resource.labId();
        booking.applicantId = Objects.requireNonNull(applicantId, "applicantId");
        booking.purpose = purpose;
        booking.startAt = window.startAt();
        booking.endAt = window.endAt();
        booking.status = BookingStatus.PENDING;
        booking.version = 0;
        booking.createdAt = now;
        booking.updatedAt = now;
        return booking;
    }

    /** 由持久化适配器重建聚合，不做业务校验。 */
    public static ResourceBooking restore(Long id, Long resourceId, Long labId, Long applicantId, String purpose,
                                          Instant startAt, Instant endAt, BookingStatus status, Long reviewerId,
                                          String reviewReason, Instant reviewedAt, int version,
                                          Instant createdAt, Instant updatedAt) {
        ResourceBooking booking = new ResourceBooking();
        booking.id = id;
        booking.resourceId = resourceId;
        booking.labId = labId;
        booking.applicantId = applicantId;
        booking.purpose = purpose;
        booking.startAt = startAt;
        booking.endAt = endAt;
        booking.status = status;
        booking.reviewerId = reviewerId;
        booking.reviewReason = reviewReason;
        booking.reviewedAt = reviewedAt;
        booking.version = version;
        booking.createdAt = createdAt;
        booking.updatedAt = updatedAt;
        return booking;
    }

    /** PENDING → APPROVED。 */
    public void approve(Long reviewerId, Instant now) {
        requireStatus(BookingStatus.PENDING, "只有待审批的预约可以通过");
        assertNotSelf(reviewerId);
        this.status = BookingStatus.APPROVED;
        this.reviewerId = reviewerId;
        this.reviewedAt = now;
        touch(now);
    }

    /** PENDING → REJECTED，理由必填。 */
    public void reject(Long reviewerId, String reason, Instant now) {
        requireStatus(BookingStatus.PENDING, "只有待审批的预约可以驳回");
        assertNotSelf(reviewerId);
        if (reason == null || reason.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "驳回预约必须填写理由");
        }
        this.status = BookingStatus.REJECTED;
        this.reviewerId = reviewerId;
        this.reviewReason = reason.trim();
        this.reviewedAt = now;
        touch(now);
    }

    /** PENDING / APPROVED → CANCELED，只有申请人本人可以取消；已批准的取消即释放时段。 */
    public void cancel(Long actorId, Instant now) {
        if (!isApplicant(actorId)) {
            throw new BusinessException(ErrorCode.BOOKING_APPLICANT_REQUIRED);
        }
        if (status != BookingStatus.PENDING && status != BookingStatus.APPROVED) {
            throw new BusinessException(ErrorCode.INVALID_STATE_TRANSITION,
                    "只有待审批或已批准的预约可以取消（当前状态：" + status + "）");
        }
        this.status = BookingStatus.CANCELED;
        touch(now);
    }

    public boolean isApplicant(Long userId) {
        return applicantId != null && applicantId.equals(userId);
    }

    public boolean isApproved() {
        return status == BookingStatus.APPROVED;
    }

    /** 当前区间，供应用服务做冲突判定。 */
    public BookingWindow window() {
        return BookingWindow.of(startAt, endAt);
    }

    private void assertNotSelf(Long reviewerId) {
        if (isApplicant(reviewerId)) {
            throw new BusinessException(ErrorCode.SELF_REVIEW_FORBIDDEN, "不能审批自己提交的预约");
        }
    }

    private void requireStatus(BookingStatus expected, String message) {
        if (status != expected) {
            throw new BusinessException(ErrorCode.INVALID_STATE_TRANSITION,
                    message + "（当前状态：" + status + "）");
        }
    }

    private void touch(Instant now) {
        this.version++;
        this.updatedAt = now;
    }

    public Long id() {
        return id;
    }

    public Long resourceId() {
        return resourceId;
    }

    public Long labId() {
        return labId;
    }

    public Long applicantId() {
        return applicantId;
    }

    public String purpose() {
        return purpose;
    }

    public Instant startAt() {
        return startAt;
    }

    public Instant endAt() {
        return endAt;
    }

    public BookingStatus status() {
        return status;
    }

    public Long reviewerId() {
        return reviewerId;
    }

    public String reviewReason() {
        return reviewReason;
    }

    public Instant reviewedAt() {
        return reviewedAt;
    }

    public int version() {
        return version;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant updatedAt() {
        return updatedAt;
    }
}
