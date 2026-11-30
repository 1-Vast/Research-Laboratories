package com.labflow.research.domain;

import com.labflow.shared.error.BusinessException;
import com.labflow.shared.error.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 预约时段（左闭右开）单元测试。
 *
 * <p>这组用例直接决定「相邻时段能不能连排」和「重叠能不能被拦」，
 * 是资源预约里最容易写错、也最容易在并发下出错的一段逻辑，因此脱离 Spring 单独测。</p>
 */
@DisplayName("预约时段半开区间")
class BookingWindowTest {

    private static final Instant T0800 = Instant.parse("2027-03-01T08:00:00Z");
    private static final Instant T1000 = Instant.parse("2027-03-01T10:00:00Z");
    private static final Instant T1200 = Instant.parse("2027-03-01T12:00:00Z");
    private static final Instant T1400 = Instant.parse("2027-03-01T14:00:00Z");

    @Test
    @DisplayName("端点相接不算冲突：10:00–12:00 与 12:00–14:00 可以连排")
    void adjacentWindowsDoNotOverlap() {
        BookingWindow morning = BookingWindow.of(T1000, T1200);
        BookingWindow afternoon = BookingWindow.of(T1200, T1400);
        assertThat(morning.overlaps(afternoon)).isFalse();
        assertThat(afternoon.overlaps(morning)).isFalse();
    }

    @Test
    @DisplayName("部分重叠判为冲突")
    void partiallyOverlapping() {
        assertThat(BookingWindow.of(T0800, T1200).overlaps(BookingWindow.of(T1000, T1400))).isTrue();
    }

    @Test
    @DisplayName("完全相同的区间互相冲突")
    void identicalWindowsOverlap() {
        assertThat(BookingWindow.of(T0800, T1000).overlaps(BookingWindow.of(T0800, T1000))).isTrue();
    }

    @Test
    @DisplayName("一个区间完全包含另一个也算冲突")
    void containedWindowOverlaps() {
        BookingWindow wide = BookingWindow.of(T0800, T1400);
        BookingWindow narrow = BookingWindow.of(T1000, T1200);
        assertThat(wide.overlaps(narrow)).isTrue();
        assertThat(narrow.overlaps(wide)).isTrue();
    }

    @Test
    @DisplayName("完全不相交的两个区间不冲突")
    void disjointWindows() {
        assertThat(BookingWindow.of(T0800, T1000).overlaps(BookingWindow.of(T1200, T1400))).isFalse();
    }

    @Test
    @DisplayName("结束时间不晚于开始时间：参数校验失败")
    void rejectsEmptyOrInvertedWindow() {
        assertThatThrownBy(() -> BookingWindow.of(T1200, T1200))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).code())
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThatThrownBy(() -> BookingWindow.of(T1200, T1000))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).code())
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    @DisplayName("单次预约超过 30 天被拒绝：防止把资源长期占死")
    void rejectsOverlongWindow() {
        assertThatThrownBy(() -> BookingWindow.of(T0800, T0800.plus(Duration.ofDays(31))))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).code())
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    @DisplayName("时长按真实间隔计算")
    void durationIsExact() {
        assertThat(BookingWindow.of(T0800, T1200).duration()).isEqualTo(Duration.ofHours(4));
    }
}
