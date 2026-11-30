package com.labflow.research.domain;

import com.labflow.shared.error.BusinessException;
import com.labflow.shared.error.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 预约状态机与归属规则单元测试：不启动 Spring。
 * 覆盖「非法状态跳转」「不能自审」「只有申请人能取消」三条硬约束。
 */
@DisplayName("资源预约状态机")
class ResourceBookingTest {

    private static final Instant NOW = Instant.parse("2027-02-01T00:00:00Z");
    private static final Instant LATER = Instant.parse("2027-02-02T00:00:00Z");
    private static final Long APPLICANT = 30L;
    private static final Long PI = 20L;
    private static final Long OTHER = 40L;

    private static LabResource resource(boolean enabled) {
        return LabResource.restore(1L, 10L, "R1 逻辑工作站", ResourceCategory.WORKSTATION,
                "演示资源", enabled, PI, 0, NOW, NOW);
    }

    private static ResourceBooking pendingBooking() {
        return ResourceBooking.create(resource(true), APPLICANT,
                BookingWindow.of(Instant.parse("2027-03-01T09:00:00Z"),
                        Instant.parse("2027-03-01T11:00:00Z")),
                "训练小模型", NOW);
    }

    @Test
    @DisplayName("新预约默认待审批，继承资源所属实验室，版本从 0 开始")
    void newBookingIsPending() {
        ResourceBooking booking = pendingBooking();
        assertThat(booking.status()).isEqualTo(BookingStatus.PENDING);
        assertThat(booking.labId()).isEqualTo(10L);
        assertThat(booking.resourceId()).isEqualTo(1L);
        assertThat(booking.version()).isZero();
    }

    @Test
    @DisplayName("停用资源不能新建预约")
    void cannotBookDisabledResource() {
        assertThatThrownBy(() -> ResourceBooking.create(resource(false), APPLICANT,
                BookingWindow.of(NOW, LATER), "停用资源", NOW))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).code())
                .isEqualTo(ErrorCode.RESOURCE_DISABLED);
    }

    @Test
    @DisplayName("待审批 → 已批准：记录审批人与时间，版本递增")
    void approvePending() {
        ResourceBooking booking = pendingBooking();
        booking.approve(PI, LATER);
        assertThat(booking.status()).isEqualTo(BookingStatus.APPROVED);
        assertThat(booking.reviewerId()).isEqualTo(PI);
        assertThat(booking.reviewedAt()).isEqualTo(LATER);
        assertThat(booking.version()).isEqualTo(1);
    }

    @Test
    @DisplayName("不能审批自己提交的预约")
    void cannotSelfApprove() {
        ResourceBooking booking = pendingBooking();
        assertThatThrownBy(() -> booking.approve(APPLICANT, LATER))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).code())
                .isEqualTo(ErrorCode.SELF_REVIEW_FORBIDDEN);
    }

    @Test
    @DisplayName("驳回必须写理由")
    void rejectRequiresReason() {
        ResourceBooking booking = pendingBooking();
        assertThatThrownBy(() -> booking.reject(PI, "   ", LATER))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).code())
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    @DisplayName("驳回后写入理由并进入已驳回")
    void rejectWithReason() {
        ResourceBooking booking = pendingBooking();
        booking.reject(PI, "时段与教学安排冲突", LATER);
        assertThat(booking.status()).isEqualTo(BookingStatus.REJECTED);
        assertThat(booking.reviewReason()).isEqualTo("时段与教学安排冲突");
    }

    @Test
    @DisplayName("已驳回的预约不能再次审批：非法状态跳转")
    void cannotApproveRejected() {
        ResourceBooking booking = pendingBooking();
        booking.reject(PI, "冲突", LATER);
        assertThatThrownBy(() -> booking.approve(PI, LATER))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).code())
                .isEqualTo(ErrorCode.INVALID_STATE_TRANSITION);
    }

    @Test
    @DisplayName("非申请人不能取消他人预约")
    void cannotCancelOthersBooking() {
        ResourceBooking booking = pendingBooking();
        assertThatThrownBy(() -> booking.cancel(OTHER, LATER))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).code())
                .isEqualTo(ErrorCode.BOOKING_APPLICANT_REQUIRED);
    }

    @Test
    @DisplayName("已批准的预约可以由申请人取消，时段随之释放")
    void approvedBookingCanBeCanceledByApplicant() {
        ResourceBooking booking = pendingBooking();
        booking.approve(PI, LATER);
        booking.cancel(APPLICANT, LATER);
        assertThat(booking.status()).isEqualTo(BookingStatus.CANCELED);
        assertThat(booking.isApproved()).isFalse();
    }

    @Test
    @DisplayName("已取消的预约不能重复取消")
    void cannotCancelTwice() {
        ResourceBooking booking = pendingBooking();
        booking.cancel(APPLICANT, LATER);
        assertThatThrownBy(() -> booking.cancel(APPLICANT, LATER))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).code())
                .isEqualTo(ErrorCode.INVALID_STATE_TRANSITION);
    }

    @Test
    @DisplayName("聚合暴露的区间与创建时一致")
    void exposesWindow() {
        ResourceBooking booking = pendingBooking();
        assertThat(booking.window().startAt()).isEqualTo(Instant.parse("2027-03-01T09:00:00Z"));
        assertThat(booking.window().endAt()).isEqualTo(Instant.parse("2027-03-01T11:00:00Z"));
    }
}
