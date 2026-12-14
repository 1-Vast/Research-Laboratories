package com.labflow.research;

import com.labflow.research.application.BookingService;
import com.labflow.research.application.command.CreateBookingCommand;
import com.labflow.research.application.command.ReviewBookingCommand;
import com.labflow.research.domain.ReviewDecision;
import com.labflow.shared.error.BusinessException;
import com.labflow.support.ApiTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.time.Duration;
import java.time.Instant;
import java.time.Year;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:booking_ws;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1")
class BookingSocketTest extends ApiTestSupport {
    private static final int NEXT_YEAR = Year.now().getValue() + 1;
    @LocalServerPort int port;
    @Autowired BookingService bookings;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate transactions;
    private final HttpClient client = HttpClient.newHttpClient();

    private class Inbox implements WebSocket.Listener, AutoCloseable {
        private final BlockingQueue<String> events = new LinkedBlockingQueue<>();
        private final WebSocket socket;

        Inbox(String... token) {
            socket = client.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(5))
                    .subprotocols("labflow.v1", token)
                    .buildAsync(URI.create("ws://127.0.0.1:" + port + "/api/v1/booking-events"), this).join();
        }

        @Override
        public CompletionStage<?> onText(WebSocket socket, CharSequence data, boolean last) {
            events.add(data.toString());
            return WebSocket.Listener.super.onText(socket, data, last);
        }

        @Override
        public CompletionStage<?> onClose(WebSocket socket, int code, String reason) {
            events.add("closed " + code);
            return null;
        }

        void expect(Long id, String status) throws Exception {
            String message = events.poll(5, TimeUnit.SECONDS);
            assertThat(message).isNotNull();
            var notice = objectMapper.readTree(message);
            assertThat(notice.size()).isEqualTo(3);
            assertThat(notice.path("id").asLong()).isEqualTo(id);
            assertThat(notice.path("status").asText()).isEqualTo(status);
        }

        void expectRefresh(Long id, int version) throws Exception {
            String message = events.poll(5, TimeUnit.SECONDS);
            assertThat(message).as("silent refresh for booking %s", id).isNotNull();
            var refresh = objectMapper.readTree(message);
            assertThat(refresh.size()).isEqualTo(3);
            assertThat(refresh.path("type").asText()).isEqualTo("REFRESH");
            assertThat(refresh.path("id").asLong()).isEqualTo(id);
            assertThat(refresh.path("version").asInt()).isEqualTo(version);
        }

        @Override
        public void close() {
            socket.abort();
        }
    }

    private Long user(String name) {
        return jdbc.queryForObject("select id from users where username = ?", Long.class, name);
    }

    private Long apply(int hour) {
        Long resource = jdbc.queryForObject("select min(id) from lab_resources", Long.class);
        Instant start = Instant.parse(NEXT_YEAR + "-02-01T00:00:00Z").plus(Duration.ofHours(hour));
        return bookings.create(new CreateBookingCommand(resource, start, start.plusSeconds(3600), "测试用途"),
                user("researcher_a")).id();
    }

    @Test
    void refusesAnonymousAndUnauthorizedHandshakes() throws Exception {
        assertHandshakeStatus(401);
        assertHandshakeStatus(401, "invalid-token");
        String admin = loginAsAdmin();
        assertHandshakeStatus(403, admin);
    }

    private void assertHandshakeStatus(int expected, String... token) {
        CompletionException failure = assertThrows(CompletionException.class, () -> new Inbox(token));
        assertThat(failure.getCause()).isInstanceOf(WebSocketHandshakeException.class);
        var handshake = (WebSocketHandshakeException) failure.getCause();
        assertThat(handshake.getResponse().statusCode()).isEqualTo(expected);
    }

    @Test
    void committedEventsAreScopedAndFailedApprovalsAreSilent() throws Exception {
        String piToken = login("pi", DEMO_PASSWORD);
        try (Inbox pi = new Inbox(piToken);
             Inbox secondTab = new Inbox(piToken);
             Inbox applicant = new Inbox(loginAsResearcher());
             Inbox other = new Inbox(login("researcher_b", DEMO_PASSWORD))) {
            transactions.executeWithoutResult(tx -> {
                apply(8);
                tx.setRollbackOnly();
            });
            Long id = apply(9);
            pi.expect(id, "PENDING");
            applicant.expectRefresh(id, 0);
            secondTab.expect(id, "PENDING");
            var approve = new ReviewBookingCommand(ReviewDecision.APPROVE, null, 0);
            bookings.review(id, approve, user("pi"));
            applicant.expect(id, "APPROVED");
            pi.expectRefresh(id, 1);
            secondTab.expectRefresh(id, 1);
            Long duplicate = apply(9);
            pi.expect(duplicate, "PENDING");
            applicant.expectRefresh(duplicate, 0);
            secondTab.expect(duplicate, "PENDING");
            assertThatThrownBy(() -> bookings.review(duplicate, approve, user("pi")))
                    .isInstanceOf(BusinessException.class);
            bookings.review(duplicate, new ReviewBookingCommand(ReviewDecision.REJECT, "冲突", 0), user("pi"));
            applicant.expect(duplicate, "REJECTED");
            pi.expectRefresh(duplicate, 1);
            secondTab.expectRefresh(duplicate, 1);
            bookings.cancel(id, 1, user("researcher_a"));
            pi.expect(id, "CANCELED");
            secondTab.expect(id, "CANCELED");
            applicant.expectRefresh(id, 2);
            assertThat(other.events.poll(300, TimeUnit.MILLISECONDS)).isNull();
            assertThat(applicant.events).isEmpty();
        }
    }

    @Test
    void decisionsRefreshOnlyActivePisInTheSameLab() throws Exception {
        String peerName = registerPi("LAB-A");
        String outsideName = registerPi("LAB-B");
        try (Inbox peer = new Inbox(login(peerName, "Passw0rd1"));
             Inbox outside = new Inbox(login(outsideName, "Passw0rd1"));
             Inbox member = new Inbox(login("leader", DEMO_PASSWORD));
             Inbox applicant = new Inbox(loginAsResearcher())) {
            Long first = apply(14);
            peer.expect(first, "PENDING");
            applicant.expectRefresh(first, 0);
            bookings.review(first, new ReviewBookingCommand(ReviewDecision.APPROVE, null, 0), user("pi"));
            applicant.expect(first, "APPROVED");
            peer.expectRefresh(first, 1);

            Long second = apply(15);
            peer.expect(second, "PENDING");
            applicant.expectRefresh(second, 0);
            var reject = new ReviewBookingCommand(ReviewDecision.REJECT, "维护", 0);
            bookings.review(second, reject, user("pi"));
            applicant.expect(second, "REJECTED");
            peer.expectRefresh(second, 1);

            Long third = apply(16);
            peer.expect(third, "PENDING");
            applicant.expectRefresh(third, 0);
            jdbc.update("update lab_members set member_type = 'MEMBER' where user_id = ?", user(peerName));
            bookings.review(third, reject, user("pi"));
            applicant.expect(third, "REJECTED");
            assertThat(peer.events.poll(300, TimeUnit.MILLISECONDS)).isNull();
            assertThat(outside.events).isEmpty();
            assertThat(member.events).isEmpty();
        }
    }

    private String registerPi(String lab) throws Exception {
        String name = uniqueUsername("pi");
        long id = registerUser(name);
        jdbc.update("insert into user_roles(user_id, role_id) select ?, id from roles where code = 'PI'", id);
        jdbc.update("""
                insert into lab_members(lab_id, user_id, member_type, active, joined_at)
                select id, ?, 'PI', true, current_timestamp from labs where code = ?
                """, id, lab);
        return name;
    }

    @Test
    void loggedOutConnectionCannotReceiveDecision() throws Exception {
        String token = loginAsResearcher();
        Long id = apply(12);
        try (Inbox applicant = new Inbox(token)) {
            postJsonWithToken("/api/v1/auth/logout", null, token).andExpect(status().isNoContent());
            bookings.review(id, new ReviewBookingCommand(ReviewDecision.APPROVE, null, 0), user("pi"));
            assertThat(applicant.events.poll(5, TimeUnit.SECONDS)).isEqualTo("closed 1008");
        }
    }
}
