package com.labflow.research.application;

import com.labflow.research.application.command.CreateBookingCommand;
import com.labflow.research.application.command.ReviewBookingCommand;
import com.labflow.research.domain.BookingStatus;
import com.labflow.research.domain.ResourceBooking;
import com.labflow.research.domain.ReviewDecision;
import com.labflow.research.infrastructure.persistence.LabScopeRepositoryAdapter;
import com.labflow.shared.error.BusinessException;
import com.labflow.shared.error.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.Year;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;

/**
 * 并发审批测试：两个线程同时批准同一资源的「重叠时段」，必须只有一个成功。
 *
 * <p>这条用例是资源预约里唯一无法用顺序测试证明的性质。它验证的是
 * 「事务内先锁资源行，再查已批准区间」这套顺序：去掉行锁后，两个事务都会查到
 * 「当前无冲突」，然后双双提交，同一时段出现两条 APPROVED——这正是任务书
 * 第 12 节要求的「并发预约不得出现双成功」的反面。</p>
 *
 * <p>用真实数据库（测试 profile 的 H2）而不是 mock，因为锁语义只有真库才有。</p>
 */
@SpringBootTest
@ActiveProfiles("test")
class BookingConcurrencyTest {
    private static final int NEXT_YEAR = Year.now().getValue() + 1;

    @Autowired
    private BookingService bookingService;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoSpyBean
    private LabScopeRepositoryAdapter labRows;

    @Autowired
    private LabManagementService labManagement;

    @Autowired
    private TransactionTemplate transactions;

    private long userId(String username) {
        return jdbc.queryForObject("select id from users where username = ?", Long.class, username);
    }

    private long labId(String code) {
        return jdbc.queryForObject("select id from labs where code = ?", Long.class, code);
    }

    @Test
    @DisplayName("并发批准重叠时段：恰好一个成功，另一个返回 BOOKING_OVERLAP")
    void concurrentOverlappingApprovalsYieldSingleWinner() throws Exception {
        long labA = labId("LAB-A");
        long piId = userId("pi");
        long applicantId = userId("researcher_a");
        long resourceId = createResource(labA, piId);

        ResourceBooking first = bookingService.create(new CreateBookingCommand(resourceId,
                Instant.parse(NEXT_YEAR + "-07-01T09:00:00Z"), Instant.parse(NEXT_YEAR + "-07-01T12:00:00Z"), "并发一号"), applicantId);
        ResourceBooking second = bookingService.create(new CreateBookingCommand(resourceId,
                Instant.parse(NEXT_YEAR + "-07-01T11:00:00Z"), Instant.parse(NEXT_YEAR + "-07-01T13:00:00Z"), "并发二号"), applicantId);

        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Throwable> firstResult = pool.submit(() -> approveAfter(start, first.id(), piId));
            Future<Throwable> secondResult = pool.submit(() -> approveAfter(start, second.id(), piId));
            start.countDown();

            Throwable firstError = firstResult.get(30, TimeUnit.SECONDS);
            Throwable secondError = secondResult.get(30, TimeUnit.SECONDS);
            int success = (firstError == null ? 1 : 0) + (secondError == null ? 1 : 0);
            int overlaps = (isOverlap(firstError) ? 1 : 0) + (isOverlap(secondError) ? 1 : 0);

            assertThat(success)
                    .as("同一资源的重叠时段只能批准一条，实际成功 %d 条（错误：%s / %s）",
                            success, firstError, secondError)
                    .isEqualTo(1);
            assertThat(overlaps)
                    .as("失败的一侧必须是 BOOKING_OVERLAP，而不是别的异常（错误：%s / %s）", firstError, secondError)
                    .isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }

        Integer approved = jdbc.queryForObject(
                "select count(*) from resource_bookings where resource_id = ? and status = 'APPROVED'",
                Integer.class, resourceId);
        assertThat(approved).as("数据库里该资源只能有一条已批准预约").isEqualTo(1);
        assertThat(bookingService.get(second.id(), applicantId).status())
                .isIn(BookingStatus.PENDING, BookingStatus.APPROVED);
    }

    @Test
    void concurrentApprovalsOfOneBookingRejectTheStaleVersion() throws Exception {
        long piId = userId("pi");
        long applicantId = userId("researcher_a");
        long labId = labId("LAB-A");
        long resourceId = createResource(labId, piId);
        ResourceBooking booking = bookingService.create(new CreateBookingCommand(resourceId,
                Instant.parse(NEXT_YEAR + "-07-02T09:00:00Z"), Instant.parse(NEXT_YEAR + "-07-02T12:00:00Z"), "same booking"), applicantId);

        // Both transactions reach the lab lock before either can take it.
        CyclicBarrier beforeLabLock = new CyclicBarrier(2);
        doAnswer(call -> {
            beforeLabLock.await(10, TimeUnit.SECONDS);
            return call.callRealMethod();
        }).when(labRows).lockLab(labId);

        CountDownLatch start = new CountDownLatch(0);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Throwable> first = pool.submit(() -> approveAfter(start, booking.id(), piId));
            Future<Throwable> second = pool.submit(() -> approveAfter(start, booking.id(), piId));
            Throwable firstError = first.get(30, TimeUnit.SECONDS);
            Throwable secondError = second.get(30, TimeUnit.SECONDS);
            assertThat(new Throwable[] {firstError, secondError}).containsNull();
            assertThat(firstError == null ? secondError : firstError)
                    .isInstanceOfSatisfying(BusinessException.class,
                            failure -> assertThat(failure.code()).isEqualTo(ErrorCode.VERSION_CONFLICT));
        } finally {
            pool.shutdownNow();
        }

        assertThat(bookingService.get(booking.id(), applicantId).version()).isEqualTo(1);
    }

    @Test
    void approvalWaitingForMemberRemovalSeesCommittedMembershipChange() throws Exception {
        long piId = userId("pi");
        long applicantId = userId("researcher_a");
        String code = "VERIFY-BOOK-" + UUID.randomUUID().toString().substring(0, 8);
        long labId = labManagement.create(code, code, null, piId).id();
        labManagement.appointPi(labId, piId, piId);
        labManagement.addMember(labId, applicantId, piId);
        long resourceId = createResource(labId, piId);
        ResourceBooking booking = bookingService.create(new CreateBookingCommand(resourceId,
                Instant.parse(NEXT_YEAR + "-07-03T09:00:00Z"), Instant.parse(NEXT_YEAR + "-07-03T12:00:00Z"), "exit race"), applicantId);

        CountDownLatch reviewReachedLabLock = new CountDownLatch(1);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        Thread remover = Thread.currentThread();
        doAnswer(call -> {
            if (Thread.currentThread() != remover) {
                reviewReachedLabLock.countDown();
            }
            return call.callRealMethod();
        }).when(labRows).lockLab(labId);

        try {
            Future<Throwable> result = transactions.execute(status -> {
                labManagement.removeMember(labId, applicantId, piId);
                Future<Throwable> review = pool.submit(() -> approveAfter(new CountDownLatch(0), booking.id(), piId));
                try {
                    assertThat(reviewReachedLabLock.await(10, TimeUnit.SECONDS)).isTrue();
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(exception);
                }
                return review;
            });
            assertThat(result.get(30, TimeUnit.SECONDS))
                    .isInstanceOfSatisfying(BusinessException.class,
                            failure -> assertThat(failure.code()).isEqualTo(ErrorCode.LAB_SCOPE_FORBIDDEN));
        } finally {
            pool.shutdownNow();
        }

        ResourceBooking current = bookingService.get(booking.id(), applicantId);
        assertThat(current.status()).isEqualTo(BookingStatus.PENDING);
        assertThat(current.version()).isZero();
    }

    private long createResource(long labA, long piId) {
        String name = "并发资源-" + UUID.randomUUID().toString().substring(0, 8);
        jdbc.update("insert into lab_resources (lab_id, name, category, description, enabled, version, created_by,"
                        + " created_at, updated_at) values (?, ?, 'GPU', '并发测试资源', TRUE, 0, ?,"
                        + " CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                labA, name, piId);
        return jdbc.queryForObject("select id from lab_resources where name = ?", Long.class, name);
    }

    private Throwable approveAfter(CountDownLatch start, long bookingId, long piId) {
        try {
            start.await(10, TimeUnit.SECONDS);
            bookingService.review(bookingId, new ReviewBookingCommand(ReviewDecision.APPROVE, null, 0), piId);
            return null;
        } catch (Throwable error) {
            return error;
        }
    }

    private boolean isOverlap(Throwable error) {
        return error instanceof BusinessException business && business.code() == ErrorCode.BOOKING_OVERLAP;
    }
}
