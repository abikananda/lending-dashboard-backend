package com.techconsulting.lending.service;

import com.techconsulting.lending.domain.PasswordResetToken;
import com.techconsulting.lending.domain.User;
import com.techconsulting.lending.repository.PasswordResetTokenRepository;
import com.techconsulting.lending.repository.UserRepository;
import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HexFormat;

@Service
@RequiredArgsConstructor
public class PasswordResetService {
    private static final Logger log = LoggerFactory.getLogger(PasswordResetService.class);
    private final UserRepository users;
    private final PasswordResetTokenRepository tokens;
    private final PasswordEncoder passwordEncoder;
    private final JavaMailSender mailSender;
    private static final SecureRandom RANDOM = new SecureRandom();

    @Value("${app.password-reset-url:http://localhost:4200/reset-password}")
    private String resetUrl;
    @Value("${spring.mail.username:}")
    private String fromAddress;

    @Transactional
    public void requestReset(String email) {
        users.findByEmailIgnoreCase(email.trim()).ifPresent(user -> {
            byte[] bytes = new byte[32];
            RANDOM.nextBytes(bytes);
            String rawToken = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
            tokens.deleteByUser(user);
            PasswordResetToken token = new PasswordResetToken();
            token.setTokenHash(hash(rawToken));
            token.setUser(user);
            token.setExpiresAt(Instant.now().plus(30, ChronoUnit.MINUTES));
            tokens.save(token);
            sendResetEmail(user.getEmail(), rawToken);
        });
    }

    @Transactional
    public void resetPassword(String rawToken, String newPassword) {
        PasswordResetToken token = tokens.findByTokenHash(hash(rawToken))
                .orElseThrow(() -> new IllegalArgumentException("The reset link is invalid or has expired."));
        if (token.getUsedAt() != null || token.getExpiresAt().isBefore(Instant.now())) {
            throw new IllegalArgumentException("The reset link is invalid or has expired.");
        }
        User user = token.getUser();
        user.setPasswordHash(passwordEncoder.encode(newPassword));
        token.setUsedAt(Instant.now());
        tokens.save(token);
        users.save(user);
    }

    private void sendResetEmail(String email, String rawToken) {
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, StandardCharsets.UTF_8.name());
            helper.setTo(email);
            if (fromAddress != null && !fromAddress.isBlank()) helper.setFrom(fromAddress);
            helper.setSubject("Reset your LendWise password");
            String link = resetUrl + (resetUrl.contains("?") ? "&" : "?") + "token=" + rawToken;
            helper.setText("We received a request to reset your LendWise password. "
                    + "This link expires in 30 minutes and can be used once: " + link
                    + "\n\nIf you did not request this, you can ignore this email.", false);
            mailSender.send(message);
        } catch (Exception ex) {
            // Keep the response identical for known and unknown email addresses.
            log.warn("Unable to deliver password reset email.", ex);
        }
    }

    private String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException("Unable to process reset token.", ex);
        }
    }
}
