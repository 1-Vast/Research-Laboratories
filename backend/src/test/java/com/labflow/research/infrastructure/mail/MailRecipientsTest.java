package com.labflow.research.infrastructure.mail;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.jdbc.JdbcTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static com.labflow.research.infrastructure.mail.MailKind.*;
import static org.assertj.core.api.Assertions.assertThat;

@JdbcTest(properties = "spring.datasource.url=jdbc:h2:mem:mail_recipients;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("test")
class MailRecipientsTest {
    @Autowired private JdbcTemplate jdbc;
    private MailRecipients recipients;
    private long lab;
    private long pi;
    private long applicant;
    private long leader;

    @BeforeEach
    void setUp() {
        recipients = new MailRecipients(jdbc, Clock.fixed(Instant.parse("2030-01-01T00:00:00Z"), ZoneOffset.UTC));
        lab = jdbc.queryForObject("select id from labs where code='LAB-A'", Long.class);
        pi = user("pi");
        applicant = user("researcher_a");
        leader = user("leader");
        jdbc.update("""
                insert into resource_bookings (id, resource_id, lab_id, applicant_id, status, start_at, end_at, created_at, updated_at)
                select 42, min(id), ?, ?, 'PENDING', '2030-01-02 09:00:00+00', '2030-01-02 10:00:00+00',
                       current_timestamp, current_timestamp from lab_resources where lab_id=?
                """, lab, applicant, lab);
    }

    private long user(String name) {
        return jdbc.queryForObject("select id from users where username=?", Long.class, name);
    }

    @Test
    void reviewersMustHaveBothPermissionsAndCurrentLabAppointment() {
        jdbc.update("update lab_members set member_type='PI' where user_id in (?, ?, ?)", leader, applicant, user("researcher_b"));
        assertThat(recipients.reviewers(lab, applicant)).containsExactly(pi);
        jdbc.update("""
                insert into user_roles (user_id, role_id)
                select u.id, r.id from users u cross join roles r
                where r.code='PI' and u.username in ('leader','researcher_a','researcher_b')
                """);
        assertThat(recipients.reviewers(lab, applicant)).containsExactlyInAnyOrder(pi, leader);
        assertThat(recipients.address(BOOKING_PENDING, 42, leader)).contains("leader@labflow.test");
        assertThat(recipients.address(BOOKING_PENDING, 42, applicant)).isEmpty();
        assertThat(recipients.address(BOOKING_PENDING, 42, user("researcher_b"))).isEmpty();
        jdbc.update("update lab_members set member_type='MEMBER' where user_id=?", leader);
        assertThat(recipients.address(BOOKING_PENDING, 42, leader)).isEmpty();
        jdbc.update("delete from role_permissions where permission_id=(select id from permissions where code='booking:read')");
        assertThat(recipients.reviewers(lab, applicant)).isEmpty();
        assertThat(recipients.address(BOOKING_PENDING, 42, pi)).isEmpty();
    }

    @Test
    void obsoleteRequestsAreSkippedAndOnlyTheApplicantReceivesDecisions() {
        jdbc.update("update resource_bookings set start_at='2029-12-31 23:59:00+00' where id=42");
        assertThat(recipients.address(BOOKING_PENDING, 42, pi)).isEmpty();
        jdbc.update("update resource_bookings set status='APPROVED' where id=42");
        assertThat(recipients.address(BOOKING_APPROVED, 42, applicant)).contains("researcher_a@labflow.test");
        assertThat(recipients.address(BOOKING_APPROVED, 42, leader)).isEmpty();
        jdbc.update("update resource_bookings set status='CANCELED' where id=42");
        assertThat(recipients.address(BOOKING_APPROVED, 42, applicant)).isEmpty();
        assertThat(recipients.address(BOOKING_CANCELED, 42, pi)).contains("pi@labflow.test");
    }

    @Test
    void deliveryUsesTheCurrentAddressAndRequiresActiveMembershipAndAccount() {
        jdbc.update("update resource_bookings set status='REJECTED', review_reason='test' where id=42");
        jdbc.update("update users set email=null where id=?", applicant);
        assertThat(recipients.address(BOOKING_REJECTED, 42, applicant)).isEmpty();
        jdbc.update("update users set email='   ' where id=?", applicant);
        assertThat(recipients.address(BOOKING_REJECTED, 42, applicant)).isEmpty();
        jdbc.update("update users set email='new@labflow.test' where id=?", applicant);
        assertThat(recipients.address(BOOKING_REJECTED, 42, applicant)).contains("new@labflow.test");
        jdbc.update("update users set enabled=false where id=?", applicant);
        assertThat(recipients.address(BOOKING_REJECTED, 42, applicant)).isEmpty();
        jdbc.update("update users set enabled=true where id=?", applicant);
        jdbc.update("update lab_members set active=false where user_id=?", applicant);
        assertThat(recipients.address(BOOKING_REJECTED, 42, applicant)).isEmpty();
    }

    @Test
    void taskMailRequiresTheCurrentAssigneeAndProjectAccessEvenOnRetry() {
        jdbc.update("""
                insert into projects (id, lab_id, leader_id, name, status, created_at, updated_at)
                values (40, ?, ?, 'test', 'ACTIVE', current_timestamp, current_timestamp)
                """, lab, leader);
        jdbc.update("""
                insert into tasks (id, project_id, assignee_id, title, status, created_at, updated_at)
                values (41, 40, ?, 'test', 'IN_PROGRESS', current_timestamp, current_timestamp)
                """, applicant);
        assertThat(recipients.address(TASK_ASSIGNED, 41, applicant)).isEmpty();
        jdbc.update("insert into project_members (project_id,user_id,member_type,joined_at) values (40,?,'MEMBER',current_timestamp)", applicant);
        assertThat(recipients.address(TASK_ASSIGNED, 41, applicant)).contains("researcher_a@labflow.test");
        assertThat(recipients.address(TASK_RETURNED, 41, pi)).isEmpty();
        jdbc.update("update tasks set status='CANCELED' where id=41");
        assertThat(recipients.address(TASK_ASSIGNED, 41, applicant)).isEmpty();
        jdbc.update("update tasks set status='DONE' where id=41");
        assertThat(recipients.address(TASK_APPROVED, 41, applicant)).contains("researcher_a@labflow.test");
        assertThat(recipients.address(TASK_RETURNED, 41, applicant)).isEmpty();
        jdbc.update("update project_members set active=false where project_id=40");
        assertThat(recipients.address(TASK_APPROVED, 41, applicant)).isEmpty();
    }
}
