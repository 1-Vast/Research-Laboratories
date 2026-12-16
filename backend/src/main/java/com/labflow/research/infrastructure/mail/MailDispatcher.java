package com.labflow.research.infrastructure.mail;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.task.TaskExecutor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Clock;
import java.util.concurrent.atomic.AtomicBoolean;

@Component
@ConditionalOnProperty(name = "labflow.mail.active", havingValue = "true")
public class MailDispatcher {
    private static final Logger log = LoggerFactory.getLogger(MailDispatcher.class);
    private static final int MAX_ATTEMPTS = 3;
    private final JdbcTemplate jdbc;
    private final MailRecipients recipients;
    private final SmtpSender sender;
    private final Clock clock;
    private final TaskExecutor executor;
    private final AtomicBoolean running = new AtomicBoolean();

    public MailDispatcher(JdbcTemplate jdbc, MailRecipients recipients, SmtpSender sender, Clock clock,
                          @Qualifier("applicationTaskExecutor") TaskExecutor executor) {
        this.jdbc = jdbc;
        this.recipients = recipients;
        this.sender = sender;
        this.clock = clock;
        this.executor = executor;
    }

    // Keep the shared timer free for heartbeat and attachment cleanup while SMTP is slow.
    @Scheduled(fixedDelay = 3000, initialDelayString = "${labflow.mail.initial-delay-ms:3000}")
    public void schedule() {
        if (!running.compareAndSet(false, true)) return;
        try {
            executor.execute(() -> {
                try {
                    dispatch();
                } finally {
                    running.set(false);
                }
            });
        } catch (RuntimeException rejected) {
            running.set(false);
            throw rejected;
        }
    }

    private record Job(long id, MailKind kind, long objectId, long recipientId, int attempts) {}

    /** Each update commits independently. Never hold a database transaction open during SMTP. */
    void dispatch() {
        var jobs = jdbc.query("""
                select id, kind, object_id, recipient_id, attempts from mail_outbox
                 where state in ('PENDING','SENDING') and available_at <= ?
                 order by available_at, id limit 20
                """, (rs, i) -> new Job(rs.getLong(1), MailKind.valueOf(rs.getString(2)),
                rs.getLong(3), rs.getLong(4), rs.getInt(5)), Timestamp.from(clock.instant()));
        for (Job job : jobs) {
            var now = clock.instant();
            if (job.attempts() >= MAX_ATTEMPTS) {
                finish(job.id(), job.attempts(), "FAILED", "DeliveryTimeout");
                continue;
            }
            // An expired lease can be claimed after a crash. The attempt number fences off the old worker.
            int claimed = jdbc.update("""
                    update mail_outbox set state='SENDING', attempts=attempts+1, available_at=?
                     where id=? and attempts=? and state in ('PENDING','SENDING') and available_at <= ?
                    """, Timestamp.from(now.plusSeconds(120)), job.id(), job.attempts(), Timestamp.from(now));
            if (claimed == 0) continue;
            int attempt = job.attempts() + 1;
            boolean sent;
            try {
                sent = recipients.address(job.kind(), job.objectId(), job.recipientId())
                        .map(to -> sender.send(job.kind(), job.objectId(), to)).orElse(false);
            } catch (RuntimeException failure) {
                // Provider errors may include recipients, credentials or message contents.
                String error = failure.getClass().getSimpleName();
                log.warn("Mail job {} attempt {} failed ({})", job.id(), attempt, error);
                if (attempt == MAX_ATTEMPTS) {
                    finish(job.id(), attempt, "FAILED", error);
                } else {
                    jdbc.update("""
                            update mail_outbox set state='PENDING', available_at=?, last_error=?
                             where id=? and state='SENDING' and attempts=?
                            """, Timestamp.from(clock.instant().plusSeconds(attempt == 1 ? 10 : 60)),
                            error, job.id(), attempt);
                }
                continue;
            }
            finish(job.id(), attempt, sent ? "SENT" : "SKIPPED", null);
        }
    }

    private void finish(long id, int attempt, String state, String error) {
        jdbc.update("""
                update mail_outbox set state=?, finished_at=?, last_error=?
                 where id=? and state='SENDING' and attempts=?
                """, state, Timestamp.from(clock.instant()), error, id, attempt);
    }
}
