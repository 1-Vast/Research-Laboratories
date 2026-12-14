package com.labflow.research.infrastructure.mail;

import com.icegreen.greenmail.util.GreenMail;
import com.icegreen.greenmail.util.ServerSetup;
import com.labflow.research.application.BookingChanged;
import com.labflow.research.application.BookingService;
import com.labflow.research.application.ProjectService;
import com.labflow.research.application.TaskService;
import com.labflow.research.application.command.*;
import com.labflow.research.domain.ResourceBooking;
import com.labflow.research.domain.ReviewDecision;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailSendException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:mail_delivery;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "labflow.mail.active=true", "labflow.mail.initial-delay-ms=3600000",
        "labflow.mail.host=127.0.0.1", "labflow.mail.username=", "labflow.mail.password=",
        "labflow.mail.from=notifications@labflow.test", "labflow.mail.starttls=false",
        "labflow.mail.login-url=http://localhost:5173/login"
})
@ActiveProfiles("test")
class MailDeliveryTest {
    private static final GreenMail SMTP = new GreenMail(new ServerSetup(0, "127.0.0.1", "smtp"));
    @Autowired JdbcTemplate jdbc;
    @Autowired BookingService bookings;
    @Autowired ProjectService projects;
    @Autowired TaskService tasks;
    @Autowired TransactionTemplate tx;
    @Autowired ApplicationEventPublisher events;
    @Autowired MailDispatcher worker;
    @Autowired MailRecipients recipients;
    @Autowired Clock clock;

    @DynamicPropertySource
    static void smtp(DynamicPropertyRegistry registry) {
        SMTP.start();
        registry.add("labflow.mail.port", () -> SMTP.getSmtp().getPort());
    }

    @AfterAll
    static void stop() {
        SMTP.stop();
    }

    @BeforeEach
    void reset() throws Exception {
        jdbc.update("delete from mail_outbox");
        SMTP.purgeEmailFromAllMailboxes();
    }

    private Long user(String name) {
        return jdbc.queryForObject("select id from users where username=?", Long.class, name);
    }

    private ResourceBooking apply() {
        Long resource = jdbc.queryForObject("select min(id) from lab_resources", Long.class);
        Instant start = clock.instant().plus(Duration.ofDays(5));
        return bookings.create(new CreateBookingCommand(resource, start, start.plusSeconds(3600), "私人预约用途"),
                user("researcher_a"));
    }

    private void assertMail(String recipient, String summary) throws Exception {
        MimeMessage[] messages = SMTP.getReceivedMessages();
        assertThat(messages).hasSize(1);
        MimeMessage message = messages[0];
        assertThat(message.getAllRecipients()).hasSize(1);
        assertThat(message.getAllRecipients()[0].toString()).isEqualTo(recipient + "@labflow.test");
        assertThat(message.getSubject()).contains(summary);
        assertThat(message.getContent().toString()).contains(summary, "http://localhost:5173/login")
                .doesNotContain("私人", "token", "password");
        SMTP.purgeEmailFromAllMailboxes();
    }

    @Test
    void committedBookingNotifiesOnlyTheRightMailboxOncePerVersion() throws Exception {
        var booking = apply();
        tx.executeWithoutResult(status -> events.publishEvent(new BookingChanged(booking)));
        worker.dispatch();
        worker.dispatch();
        assertMail("pi", "待审批");
        var approved = bookings.review(booking.id(),
                new ReviewBookingCommand(ReviewDecision.APPROVE, null, booking.version()), user("pi"));
        worker.dispatch();
        assertMail("researcher_a", "预约已通过");
        bookings.cancel(booking.id(), approved.version(), user("researcher_a"));
        worker.dispatch();
        assertMail("pi", "预约已取消");
        assertThat(jdbc.queryForList("select state from mail_outbox", String.class)).containsOnly("SENT").hasSize(3);
    }

    @Test
    void rollbackAndObsoleteEventsStaySilent() throws Exception {
        tx.executeWithoutResult(status -> {
            apply();
            status.setRollbackOnly();
        });
        assertThat(jdbc.queryForObject("select count(*) from mail_outbox", Integer.class)).isZero();
        var booking = apply();
        bookings.review(booking.id(),
                new ReviewBookingCommand(ReviewDecision.REJECT, "私人驳回理由", booking.version()), user("pi"));
        worker.dispatch();
        assertMail("researcher_a", "预约已驳回");
        assertThat(jdbc.queryForList("select state from mail_outbox", String.class))
                .containsExactlyInAnyOrder("SENT", "SKIPPED");
    }

    @Test
    void assignmentAndReviewNeverIncludeTaskContent() throws Exception {
        Long lab = jdbc.queryForObject("select id from labs where code='LAB-A'", Long.class);
        Long leader = user("leader");
        Long pi = user("pi");
        var project = projects.create(new CreateProjectCommand(lab, "私人项目", null, null, null), leader);
        var pending = projects.submit(project.id(), project.version(), leader);
        projects.approve(project.id(), new ReviewProjectCommand(ReviewDecision.APPROVE, null, pending.version()), pi);
        var task = tasks.create(project.id(), new CreateTaskCommand(leader, "私人标题", "私人描述", null, null), leader);
        worker.dispatch();
        assertMail("leader", "新任务");
        var started = tasks.start(task.id(), task.version(), leader);
        var submitted = tasks.submit(task.id(), new SubmitTaskCommand("私人交付", started.version()), leader);
        var returned = tasks.review(task.id(),
                new ReviewTaskCommand(ReviewDecision.REJECT, "私人意见", submitted.version()), pi);
        worker.dispatch();
        assertMail("leader", "已退回");
        var resumed = tasks.start(task.id(), returned.version(), leader);
        var resubmitted = tasks.submit(task.id(), new SubmitTaskCommand("私人交付二", resumed.version()), leader);
        tasks.review(task.id(), new ReviewTaskCommand(ReviewDecision.APPROVE, null, resubmitted.version()), pi);
        worker.dispatch();
        assertMail("leader", "验收通过");
    }

    @Test
    void temporaryFailureBacksOffAndAnotherWorkerCanRecover() throws Exception {
        apply();
        var sender = mock(SmtpSender.class);
        when(sender.send(any(), anyLong(), anyString())).thenThrow(new MailSendException("private@labflow.test"));
        var failing = new MailDispatcher(jdbc, recipients, sender, clock, Runnable::run);
        failing.schedule();
        worker.dispatch();
        assertThat(SMTP.getReceivedMessages()).isEmpty();
        assertThat(jdbc.queryForObject("select last_error from mail_outbox", String.class)).isEqualTo("MailSendException");
        jdbc.update("update mail_outbox set available_at=created_at");
        worker.dispatch();
        assertThat(jdbc.queryForObject("select attempts from mail_outbox where state='SENT'", Integer.class)).isEqualTo(2);
        assertMail("pi", "待审批");
    }

    @Test
    void evictsStaleLeasesAndStopsAfterThreeAttempts() {
        apply();
        var sender = mock(SmtpSender.class);
        when(sender.send(any(), anyLong(), anyString())).thenThrow(new MailSendException("offline"));
        var failing = new MailDispatcher(jdbc, recipients, sender, clock, Runnable::run);
        jdbc.update("update mail_outbox set state='SENDING', attempts=1, available_at=created_at");
        for (int i = 0; i < 3; i++) {
            failing.dispatch();
            jdbc.update("update mail_outbox set available_at=created_at");
        }
        verify(sender, times(2)).send(any(), anyLong(), anyString());
        assertThat(jdbc.queryForObject("select attempts from mail_outbox where state='FAILED'", Integer.class)).isEqualTo(3);
    }

    @Test
    void twoDispatchersCannotClaimTheSameRow() throws Exception {
        apply();
        CompletableFuture.allOf(CompletableFuture.runAsync(worker::dispatch),
                CompletableFuture.runAsync(worker::dispatch)).join();
        assertMail("pi", "待审批");
        assertThat(jdbc.queryForObject("select attempts from mail_outbox", Integer.class)).isEqualTo(1);
    }

    @Test
    void revocationBetweenCommitAndDeliverySkipsMail() {
        apply();
        Long pi = user("pi");
        jdbc.update("update users set enabled=false where id=?", pi);
        try {
            worker.dispatch();
            assertThat(jdbc.queryForObject("select state from mail_outbox", String.class)).isEqualTo("SKIPPED");
            assertThat(SMTP.getReceivedMessages()).isEmpty();
        } finally {
            jdbc.update("update users set enabled=true where id=?", pi);
        }
    }
}
