package com.labflow.research.interfaces.websocket;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.labflow.identity.application.AccessTokenAuthenticator;
import com.labflow.research.application.BookingChanged;
import com.labflow.research.domain.repository.LabScopeRepository;
import com.labflow.shared.error.BusinessException;
import com.labflow.shared.security.AuthPrincipal;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.PingMessage;
import org.springframework.web.socket.SubProtocolCapable;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Server-selected recipients only. The REST API remains authoritative after reconnects. */
@Component
public class BookingSocket extends TextWebSocketHandler implements SubProtocolCapable {
    private static final Logger log = LoggerFactory.getLogger(BookingSocket.class);
    private final Map<String, WebSocketSession> connections = new ConcurrentHashMap<>();
    private final AccessTokenAuthenticator authenticator;
    private final LabScopeRepository labs;
    private final ObjectMapper json;
    private final TaskExecutor executor;

    public BookingSocket(AccessTokenAuthenticator authenticator, LabScopeRepository labs, ObjectMapper json,
                         @Qualifier("applicationTaskExecutor") TaskExecutor executor) {
        this.authenticator = authenticator;
        this.labs = labs;
        this.json = json;
        this.executor = executor;
    }

    @Override
    public List<String> getSubProtocols() {
        return List.of("labflow.v1");
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws IOException {
        if (!(session.getPrincipal() instanceof Authentication auth)
                || !(auth.getPrincipal() instanceof AuthPrincipal user)
                || !user.hasAuthority("booking:read") || !(auth.getCredentials() instanceof String)) {
            session.close(CloseStatus.POLICY_VIOLATION);
            return;
        }
        connections.put(session.getId(), new ConcurrentWebSocketSessionDecorator(session, 5000, 65536));
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        connections.remove(session.getId());
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws IOException {
        session.close(CloseStatus.POLICY_VIOLATION);
    }

    @TransactionalEventListener
    public void onChange(BookingChanged event) {
        if (connections.isEmpty()) return;
        executor.execute(() -> connections.values().forEach(session -> deliver(session, event)));
    }

    @Scheduled(fixedDelay = 25000)
    public void heartbeat() {
        connections.values().forEach(session -> deliver(session, null));
    }

    private void deliver(WebSocketSession session, BookingChanged event) {
        try {
            Authentication auth = (Authentication) session.getPrincipal();
            // The actor already reloads after a successful request. Cancellation is by the applicant,
            // even when the booking still carries its previous reviewer.
            AuthPrincipal connected = (AuthPrincipal) auth.getPrincipal();
            if (event != null && connected.userId().equals(
                    event.isDecision() ? event.reviewerId() : event.applicantId())) return;
            AuthPrincipal user = authenticator.authenticate((String) auth.getCredentials());
            if (!user.hasAuthority("booking:read")) {
                disconnect(session, CloseStatus.POLICY_VIOLATION);
            } else if (event == null) {
                session.sendMessage(new PingMessage());
            } else {
                boolean applicant = user.userId().equals(event.applicantId());
                if (!applicant && (!user.hasAuthority("booking:review") || !labs.isPi(event.labId(), user.userId()))) {
                    return;
                }
                var notice = event.isDecision() && !applicant
                        ? Map.of("id", event.id(), "type", "REFRESH", "version", event.version())
                        : Map.of("id", event.id(), "status", event.status(), "version", event.version());
                session.sendMessage(new TextMessage(json.writeValueAsString(notice)));
            }
        } catch (BusinessException expiredOrRevoked) {
            disconnect(session, CloseStatus.POLICY_VIOLATION);
        } catch (IOException | RuntimeException failure) {
            log.warn("Booking notification failed for socket {}", session.getId(), failure);
            disconnect(session, CloseStatus.SERVER_ERROR);
        }
    }

    private void disconnect(WebSocketSession session, CloseStatus status) {
        connections.remove(session.getId());
        try {
            session.close(status);
        } catch (IOException ignored) {
            // The peer may have closed the transport first.
        }
    }
}
