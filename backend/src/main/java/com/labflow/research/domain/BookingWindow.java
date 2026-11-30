package com.labflow.research.domain;

import com.labflow.shared.error.BusinessException;
import com.labflow.shared.error.ErrorCode;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * 预约时段（值对象），语义为左闭右开区间 {@code [startAt, endAt)}。
 *
 * <p>为什么是半开区间：相邻时段「前一段 10:00–12:00、后一段 12:00–14:00」在现实里是合法的
 * 排队使用，如果按闭区间判定就会误报冲突。冲突判定因此写成
 * {@code a.start < b.end && b.start < a.end}，两端相等不算重叠。</p>
 *
 * <p>把判定放进值对象而不是散落在 SQL 或 Service 里，才能脱离数据库、脱离 Spring 单独测试。</p>
 */
public record BookingWindow(Instant startAt, Instant endAt) {

    /** 单次预约时长上限：防止误填半年把资源长期占死。 */
    private static final Duration MAX_DURATION = Duration.ofDays(30);

    public BookingWindow {
        Objects.requireNonNull(startAt, "startAt");
        Objects.requireNonNull(endAt, "endAt");
        if (!endAt.isAfter(startAt)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "预约结束时间必须晚于开始时间");
        }
        if (Duration.between(startAt, endAt).compareTo(MAX_DURATION) > 0) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "单次预约不能超过 30 天");
        }
    }

    public static BookingWindow of(Instant startAt, Instant endAt) {
        return new BookingWindow(startAt, endAt);
    }

    /** 半开区间重叠判定：端点相接（前一段结束 = 后一段开始）不算冲突。 */
    public boolean overlaps(BookingWindow other) {
        return startAt.isBefore(other.endAt) && other.startAt.isBefore(endAt);
    }

    public Duration duration() {
        return Duration.between(startAt, endAt);
    }
}
