package com.oacloud.system.service;

import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Short-lived, single-use image captcha for the login endpoint. */
@Service
public class CaptchaService {

    private static final String CHARS = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";
    private static final long EXPIRES_IN_MILLIS = 5 * 60 * 1000L;

    private final SecureRandom random = new SecureRandom();
    private final Map<String, CaptchaEntry> captchas = new ConcurrentHashMap<>();

    public Map<String, String> create() {
        removeExpired();
        String code = randomCode();
        String captchaId = UUID.randomUUID().toString();
        captchas.put(captchaId, new CaptchaEntry(code, System.currentTimeMillis() + EXPIRES_IN_MILLIS));

        Map<String, String> result = new HashMap<>();
        result.put("captchaId", captchaId);
        result.put("image", "data:image/svg+xml;base64," + Base64.getEncoder()
                .encodeToString(svg(code).getBytes(StandardCharsets.UTF_8)));
        return result;
    }

    public boolean verify(String captchaId, String captchaCode) {
        if (captchaId == null || captchaCode == null) return false;
        CaptchaEntry entry = captchas.remove(captchaId);
        return entry != null
                && entry.expiresAt >= System.currentTimeMillis()
                && entry.code.equalsIgnoreCase(captchaCode.trim());
    }

    private String randomCode() {
        StringBuilder value = new StringBuilder(4);
        for (int i = 0; i < 4; i++) value.append(CHARS.charAt(random.nextInt(CHARS.length())));
        return value.toString();
    }

    private String svg(String code) {
        int first = 16 + random.nextInt(15);
        int second = 14 + random.nextInt(16);
        return "<svg xmlns='http://www.w3.org/2000/svg' width='126' height='48' viewBox='0 0 126 48'>"
                + "<rect width='126' height='48' rx='7' fill='#f7faff'/>"
                + "<path d='M4 " + first + " L122 " + second + "' stroke='#bdd6ff' stroke-width='1.5'/>"
                + "<path d='M8 " + second + " L118 " + first + "' stroke='#d5e7ff' stroke-width='1'/>"
                + "<text x='16' y='33' font-family='Arial,sans-serif' font-size='25' font-weight='700' letter-spacing='5' fill='#2878f0'>"
                + code + "</text></svg>";
    }

    private void removeExpired() {
        long now = System.currentTimeMillis();
        captchas.entrySet().removeIf(entry -> entry.getValue().expiresAt < now);
    }

    private static class CaptchaEntry {
        private final String code;
        private final long expiresAt;

        private CaptchaEntry(String code, long expiresAt) {
            this.code = code;
            this.expiresAt = expiresAt;
        }
    }
}
