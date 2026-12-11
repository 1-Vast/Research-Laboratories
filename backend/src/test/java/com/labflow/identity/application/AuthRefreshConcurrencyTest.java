package com.labflow.identity.application;

import com.labflow.identity.application.command.LoginCommand;
import com.labflow.identity.infrastructure.persistence.RefreshTokenRepositoryAdapter;
import com.labflow.shared.error.BusinessException;
import com.labflow.shared.error.ErrorCode;
import com.labflow.shared.security.TokenHashing;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doAnswer;

@SpringBootTest
@ActiveProfiles("test")
class AuthRefreshConcurrencyTest {

    @Autowired
    private AuthService auth;

    @Autowired
    private AccessTokenAuthenticator accessTokens;

    @MockitoSpyBean
    private RefreshTokenRepositoryAdapter tokens;

    @Test
    void concurrentRefreshCanConsumeTheTokenOnlyOnce() throws Exception {
        AuthResult login = auth.login(new LoginCommand("researcher_a", "Labflow@2026", "127.0.0.1", "test"));
        String rawToken = login.refreshToken();
        String tokenHash = TokenHashing.sha256Hex(rawToken);
        CyclicBarrier beforeRotation = new CyclicBarrier(2);
        doAnswer(call -> {
            Object sessionId = call.callRealMethod();
            beforeRotation.await(10, TimeUnit.SECONDS);
            return sessionId;
        }).when(tokens).findSessionIdByTokenHash(tokenHash);

        var workers = Executors.newFixedThreadPool(2);
        try {
            var first = workers.submit(() -> refresh(rawToken));
            var second = workers.submit(() -> refresh(rawToken));
            Object firstResult = first.get(30, TimeUnit.SECONDS);
            Object secondResult = second.get(30, TimeUnit.SECONDS);
            Object rejected = firstResult instanceof AuthResult ? secondResult : firstResult;
            Object accepted = firstResult instanceof AuthResult ? firstResult : secondResult;
            assertThat(rejected).isEqualTo(ErrorCode.SESSION_REVOKED);
            assertThat(accepted).isInstanceOf(AuthResult.class);
            AuthResult rotated = (AuthResult) accepted;
            assertThatThrownBy(() -> accessTokens.authenticate(rotated.accessToken()))
                    .isInstanceOfSatisfying(BusinessException.class,
                            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.SESSION_REVOKED));
            assertThatThrownBy(() -> auth.refresh(rotated.refreshToken()))
                    .isInstanceOfSatisfying(BusinessException.class,
                            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.SESSION_REVOKED));
        } finally {
            workers.shutdownNow();
        }
    }

    @Test
    void refreshQueuedBeforeLogoutCannotReopenRevokedSession() throws Exception {
        AuthResult login = auth.login(new LoginCommand("researcher_a", "Labflow@2026", "127.0.0.1", "test"));
        var principal = accessTokens.authenticate(login.accessToken());
        String tokenHash = TokenHashing.sha256Hex(login.refreshToken());
        CountDownLatch refreshResolvedSessionId = new CountDownLatch(1);
        CountDownLatch loggedOut = new CountDownLatch(1);
        doAnswer(call -> {
            Object sessionId = call.callRealMethod();
            refreshResolvedSessionId.countDown();
            if (!loggedOut.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Logout did not finish while refresh was queued");
            }
            return sessionId;
        }).when(tokens).findSessionIdByTokenHash(tokenHash);

        var worker = Executors.newSingleThreadExecutor();
        try {
            var queued = worker.submit(() -> refresh(login.refreshToken()));
            assertThat(refreshResolvedSessionId.await(10, TimeUnit.SECONDS)).isTrue();
            auth.logout(principal.sessionId(), principal.userId());
            loggedOut.countDown();
            assertThat(queued.get(30, TimeUnit.SECONDS)).isEqualTo(ErrorCode.SESSION_REVOKED);
            assertThatThrownBy(() -> accessTokens.authenticate(login.accessToken()))
                    .isInstanceOfSatisfying(BusinessException.class,
                            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.SESSION_REVOKED));
        } finally {
            loggedOut.countDown();
            worker.shutdownNow();
        }
    }

    private Object refresh(String rawToken) {
        try {
            return auth.refresh(rawToken);
        } catch (BusinessException error) {
            return error.code();
        }
    }
}
