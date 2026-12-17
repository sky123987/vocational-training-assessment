package com.skillproof.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.skillproof.domain.UserRole;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * 轻量自研 JWT（HS256）实现，避免引入额外第三方依赖，签发与校验均由服务端完成。
 */
@Component
public class JwtService {

    private final byte[] secret;
    private final long expireSeconds;
    private final ObjectMapper mapper = JsonMapper.builder().build();

    public JwtService(@Value("${skillproof.jwt.secret}") String secret,
                      @Value("${skillproof.jwt.expire-hours:8}") long expireHours) {
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
        this.expireSeconds = expireHours * 3600L;
    }

    public long getExpireSeconds() {
        return expireSeconds;
    }

    public String generate(JwtUserPrincipal p) {
        long now = System.currentTimeMillis() / 1000L;

        Map<String, Object> header = new LinkedHashMap<>();
        header.put("alg", "HS256");
        header.put("typ", "JWT");

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("sub", p.getUsername());
        payload.put("uid", p.getUserId());
        payload.put("role", p.getRole().name());
        payload.put("tv", p.getTokenVersion());
        if (p.getStudentId() != null) {
            payload.put("sid", p.getStudentId());
        }
        if (p.getTeacherId() != null) {
            payload.put("tid", p.getTeacherId());
        }
        payload.put("iat", now);
        payload.put("exp", now + expireSeconds);

        String h = base64Url(json(header));
        String b = base64Url(json(payload));
        String content = h + "." + b;
        String signature = base64Url(hmac(content));
        return content + "." + signature;
    }

    public JwtUserPrincipal parse(String token) {
        if (token == null || token.isBlank()) {
            throw new IllegalArgumentException("empty token");
        }
        String[] parts = token.split("\\.");
        if (parts.length != 3) {
            throw new IllegalArgumentException("malformed token");
        }
        String content = parts[0] + "." + parts[1];
        byte[] expected = hmac(content);
        byte[] actual;
        try {
            actual = Base64.getUrlDecoder().decode(parts[2]);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("bad signature encoding");
        }
        if (!MessageDigest.isEqual(expected, actual)) {
            throw new IllegalArgumentException("signature mismatch");
        }
        Map<?, ?> payload;
        try {
            payload = mapper.readValue(Base64.getUrlDecoder().decode(parts[1]), Map.class);
        } catch (Exception e) {
            throw new IllegalArgumentException("bad payload");
        }
        Number exp = (Number) payload.get("exp");
        if (exp == null || System.currentTimeMillis() / 1000L > exp.longValue()) {
            throw new IllegalArgumentException("token expired");
        }
        JwtUserPrincipal p = new JwtUserPrincipal();
        Number uid = (Number) payload.get("uid");
        p.setUserId(uid == null ? null : uid.longValue());
        p.setUsername((String) payload.get("sub"));
        p.setRole(UserRole.valueOf(String.valueOf(payload.get("role"))));
        Number sid = (Number) payload.get("sid");
        if (sid != null) {
            p.setStudentId(sid.longValue());
        }
        Number tid = (Number) payload.get("tid");
        if (tid != null) {
            p.setTeacherId(tid.longValue());
        }
        Number tv = (Number) payload.get("tv");
        p.setTokenVersion(tv == null ? 0 : tv.intValue());
        return p;
    }

    private byte[] json(Object value) {
        try {
            return mapper.writeValueAsBytes(value);
        } catch (Exception e) {
            throw new IllegalStateException("json serialize failed", e);
        }
    }

    private byte[] hmac(String content) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            return mac.doFinal(content.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException("hmac failed", e);
        }
    }

    private String base64Url(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}