package com.labflow.research.infrastructure.mail;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/** 入队时只选用户 ID。每次投递前，在同一条查询中复核当前权限、业务归属和邮箱。 */
@Component
public class MailRecipients {
    private static final String ACTIVE_MEMBERS = """
            from users u
            join lab_members m on m.user_id = u.id
            join labs l on l.id = m.lab_id
            where u.enabled and m.active and l.enabled
            """;
    private static final String HAS_PERMISSION = """
            and exists (
                select 1 from user_roles ur
                join role_permissions rp on rp.role_id = ur.role_id
                join permissions p on p.id = rp.permission_id
                where ur.user_id = u.id and p.code = ?
            )
            """;
    private static final String REVIEWER = " and m.member_type = 'PI' " + HAS_PERMISSION + HAS_PERMISSION;
    private static final String ADDRESS = "select u.email " + ACTIVE_MEMBERS + " and u.id = ? ";

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public MailRecipients(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public List<Long> reviewers(long labId, long applicantId) {
        return jdbc.queryForList("select u.id " + ACTIVE_MEMBERS + REVIEWER
                        + " and m.lab_id = ? and u.id <> ? order by u.id",
                Long.class, "booking:read", "booking:review", labId, applicantId);
    }

    public Optional<String> address(MailKind kind, long objectId, long recipientId) {
        List<String> addresses = switch (kind) {
            case BOOKING_PENDING, BOOKING_CANCELED -> jdbc.queryForList(ADDRESS + REVIEWER + """
                    and exists (
                        select 1 from resource_bookings b
                        where b.id = ? and b.lab_id = m.lab_id and b.applicant_id <> u.id
                          and b.status = ? and (b.status <> 'PENDING' or b.start_at > ?)
                    )
                    """, String.class, recipientId, "booking:read", "booking:review", objectId,
                    kind == MailKind.BOOKING_PENDING ? "PENDING" : "CANCELED", OffsetDateTime.now(clock));
            case BOOKING_APPROVED, BOOKING_REJECTED -> jdbc.queryForList(ADDRESS + HAS_PERMISSION + """
                    and exists (
                        select 1 from resource_bookings b
                        where b.id = ? and b.lab_id = m.lab_id and b.applicant_id = u.id and b.status = ?
                    )
                    """, String.class, recipientId, "booking:read", objectId,
                    kind == MailKind.BOOKING_APPROVED ? "APPROVED" : "REJECTED");
            case TASK_ASSIGNED, TASK_APPROVED, TASK_RETURNED -> jdbc.queryForList(ADDRESS + HAS_PERMISSION + """
                    and exists (
                        select 1 from tasks t join projects pr on pr.id = t.project_id
                        where t.id = ? and pr.lab_id = m.lab_id and t.assignee_id = u.id and t.status <> 'CANCELED'
                          and (? = 'TASK_ASSIGNED' or (? = 'TASK_RETURNED' and t.status = 'RETURNED')
                               or (? = 'TASK_APPROVED' and t.status = 'DONE'))
                          and (m.member_type = 'PI' or exists (
                              select 1 from project_members pm
                              where pm.project_id = pr.id and pm.user_id = u.id and pm.active
                          ))
                    )
                    """, String.class, recipientId, "task:read", objectId, kind.name(), kind.name(), kind.name());
        };
        return addresses.stream().filter(email -> email != null && !email.isBlank()).findFirst();
    }
}
