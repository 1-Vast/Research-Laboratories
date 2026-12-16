package com.labflow.research.infrastructure.mail;

import com.labflow.research.application.BookingChanged;
import com.labflow.research.application.TaskChanged;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.temporal.ChronoUnit;

/** Enqueue in the business transaction. Only committed rows can be picked up by the SMTP worker. */
@Component
@ConditionalOnProperty(name = "labflow.mail.active", havingValue = "true")
public class MailOutbox {
    private final JdbcTemplate jdbc;
    private final MailRecipients recipients;
    private final Clock clock;

    public MailOutbox(JdbcTemplate jdbc, MailRecipients recipients, Clock clock) {
        this.jdbc = jdbc;
        this.recipients = recipients;
        this.clock = clock;
    }

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    public void booking(BookingChanged event) {
        MailKind kind = switch (event.status()) {
            case PENDING -> MailKind.BOOKING_PENDING;
            case CANCELED -> MailKind.BOOKING_CANCELED;
            case APPROVED -> MailKind.BOOKING_APPROVED;
            case REJECTED -> MailKind.BOOKING_REJECTED;
        };
        if (event.isDecision()) {
            enqueue(kind, event.id(), event.version(), event.applicantId());
        } else {
            for (long reviewer : recipients.reviewers(event.labId(), event.applicantId())) {
                enqueue(kind, event.id(), event.version(), reviewer);
            }
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    public void task(TaskChanged event) {
        MailKind kind = switch (event.status()) {
            case TODO -> MailKind.TASK_ASSIGNED;
            case DONE -> MailKind.TASK_APPROVED;
            case RETURNED -> MailKind.TASK_RETURNED;
            default -> null;
        };
        if (kind != null) enqueue(kind, event.id(), event.version(), event.assigneeId());
    }

    private void enqueue(MailKind kind, long objectId, int version, long recipientId) {
        Timestamp now = Timestamp.from(clock.instant().truncatedTo(ChronoUnit.MILLIS));
        jdbc.update("""
                insert into mail_outbox (kind, object_id, event_version, recipient_id, available_at, created_at)
                select ?, ?, ?, ?, ?, ? where not exists (
                    select 1 from mail_outbox where kind=? and object_id=? and event_version=? and recipient_id=?
                )
                """, kind.name(), objectId, version, recipientId, now, now, kind.name(), objectId, version, recipientId);
    }
}
