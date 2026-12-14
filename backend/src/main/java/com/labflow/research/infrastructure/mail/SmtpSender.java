package com.labflow.research.infrastructure.mail;

import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Set;

@Component
@ConditionalOnProperty(name = "labflow.mail.active", havingValue = "true")
public class SmtpSender {
    private final JavaMailSenderImpl sender = new JavaMailSenderImpl();
    private final String from;
    private final URI login;

    public SmtpSender(@Value("${labflow.mail.host}") String host,
                      @Value("${labflow.mail.port}") int port,
                      @Value("${labflow.mail.username}") String username,
                      @Value("${labflow.mail.password}") String password,
                      @Value("${labflow.mail.starttls}") boolean startTls,
                      @Value("${labflow.mail.from}") String from,
                      @Value("${labflow.mail.login-url}") URI login) {
        if (host.isBlank() || port < 1 || port > 65535 || !singleAddress(from)
                || login.getHost() == null || !Set.of("https", "http").contains(login.getScheme())
                || login.getUserInfo() != null || login.getQuery() != null || login.getFragment() != null) {
            throw new IllegalArgumentException("Invalid SMTP server, sender or login URL");
        }
        this.from = from;
        this.login = login;
        sender.setHost(host);
        sender.setPort(port);
        sender.setDefaultEncoding(StandardCharsets.UTF_8.name());
        var properties = sender.getJavaMailProperties();
        properties.setProperty("mail.smtp.connectiontimeout", "3000");
        properties.setProperty("mail.smtp.timeout", "5000");
        properties.setProperty("mail.smtp.writetimeout", "5000");
        if (startTls) {
            properties.setProperty("mail.smtp.starttls.enable", "true");
            properties.setProperty("mail.smtp.starttls.required", "true");
            properties.setProperty("mail.smtp.ssl.checkserveridentity", "true");
        }
        if (!username.isBlank() || !password.isBlank()) {
            if (!startTls || username.isBlank() || password.isBlank()) {
                throw new IllegalArgumentException("SMTP authentication requires STARTTLS and both credentials");
            }
            properties.setProperty("mail.smtp.auth", "true");
            sender.setUsername(username);
            sender.setPassword(password);
        }
    }

    boolean send(MailKind kind, long objectId, String address) {
        if (!singleAddress(address)) return false;
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(address);
        message.setSubject("[LabFlow] " + kind.summary);
        message.setText("%s（%s #%d）。\n请登录 LabFlow 查看详情和最新状态。\n%s"
                .formatted(kind.summary, kind.category, objectId, login));
        sender.send(message);
        return true;
    }

    static boolean singleAddress(String value) {
        if (value == null || value.isBlank() || value.chars().anyMatch(Character::isISOControl)) return false;
        try {
            InternetAddress address = new InternetAddress(value, true);
            return !address.isGroup() && value.equals(address.getAddress());
        } catch (AddressException invalid) {
            return false;
        }
    }
}
