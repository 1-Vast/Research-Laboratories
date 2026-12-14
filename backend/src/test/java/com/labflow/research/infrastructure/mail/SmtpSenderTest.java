package com.labflow.research.infrastructure.mail;

import org.junit.jupiter.api.Test;

import java.net.URI;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class SmtpSenderTest {
    private static final URI LOGIN = URI.create("https://labflow.test/login");
    private static final String FROM = "notifications@labflow.test";

    @Test
    void rejectsMultipleAddressesAndHeadersBeforeConnecting() {
        var sender = new SmtpSender("127.0.0.1", 1025, "", "", false, FROM, LOGIN);
        for (String invalid : new String[]{null, "", "broken", "a@test,b@test", "Group:a@test;",
                "Alice <a@test>", "a@test\r\nBcc: other@test"}) {
            assertThat(sender.send(MailKind.BOOKING_PENDING, 42, invalid)).isFalse();
        }
    }

    @Test
    void rejectsUnsafeSettings() {
        assertThatIllegalArgumentException().isThrownBy(() ->
                new SmtpSender("localhost", 1025, "user", "test", false, FROM, LOGIN));
        assertThatIllegalArgumentException().isThrownBy(() ->
                new SmtpSender("localhost", 1025, "", "", false, FROM, URI.create("http://localhost/login?token=abc")));
        assertThatIllegalArgumentException().isThrownBy(() ->
                new SmtpSender("localhost", 1025, "", "", false, "invalid", LOGIN));
    }
}
