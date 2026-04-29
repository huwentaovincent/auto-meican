package com.github.automeican.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class MeicanBindingSessionService {

    private static final int TOKEN_BYTES = 32;
    private static final String PLATFORM_DINGTALK = "DINGTALK";

    private final SecureRandom secureRandom = new SecureRandom();
    private final Map<String, BindingSession> sessions = new ConcurrentHashMap<>();
    private final Duration ttl;

    public MeicanBindingSessionService(
            @Value("${meican.binding.token-ttl-minutes:10}") long tokenTtlMinutes) {
        this.ttl = Duration.ofMinutes(Math.max(1, tokenTtlMinutes));
    }

    public BindingSession createDingTalkSession(String externalUserId) {
        if (!StringUtils.hasText(externalUserId)) {
            throw new IllegalArgumentException("缺少 externalUserId");
        }
        cleanupExpired();
        String token = newToken();
        BindingSession session = new BindingSession(
                token,
                PLATFORM_DINGTALK,
                externalUserId.trim(),
                Instant.now().plus(ttl)
        );
        sessions.put(token, session);
        return session;
    }

    public Optional<BindingSession> findValid(String token) {
        if (!StringUtils.hasText(token)) {
            return Optional.empty();
        }
        BindingSession session = sessions.get(token);
        if (session == null || session.isExpired()) {
            sessions.remove(token);
            return Optional.empty();
        }
        return Optional.of(session);
    }

    public void consume(String token) {
        if (StringUtils.hasText(token)) {
            sessions.remove(token);
        }
    }

    private String newToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private void cleanupExpired() {
        sessions.entrySet().removeIf(entry -> entry.getValue().isExpired());
    }

    @lombok.Value
    public static class BindingSession {
        String token;
        String platform;
        String externalUserId;
        Instant expiresAt;

        public boolean isExpired() {
            return !expiresAt.isAfter(Instant.now());
        }
    }
}
