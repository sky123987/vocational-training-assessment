package com.skillproof.service;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Service;

/**
 * 登录防暴力破解：同一用户名连续失败 5 次，锁定 5 分钟（内存实现，单实例足够 MVP）。
 */
@Service
public class LoginAttemptService {

    private static final int MAX_ATTEMPTS = 5;
    private static final long LOCK_SECONDS = 300;

    private record Attempt(int count, Instant lockedUntil) {
    }

    private final Map<String, Attempt> attempts = new ConcurrentHashMap<>();

    public boolean isLocked(String username) {
        Attempt a = attempts.get(key(username));
        if (a == null || a.lockedUntil() == null) {
            return false;
        }
        if (Instant.now().isAfter(a.lockedUntil())) {
            attempts.remove(key(username));
            return false;
        }
        return true;
    }

    public long remainingLockSeconds(String username) {
        Attempt a = attempts.get(key(username));
        if (a == null || a.lockedUntil() == null) {
            return 0;
        }
        long remain = a.lockedUntil().getEpochSecond() - Instant.now().getEpochSecond();
        return Math.max(remain, 0);
    }

    public void onFailure(String username) {
        attempts.compute(key(username), (k, v) -> {
            int count = (v == null ? 0 : v.count()) + 1;
            if (count >= MAX_ATTEMPTS) {
                return new Attempt(count, Instant.now().plusSeconds(LOCK_SECONDS));
            }
            return new Attempt(count, null);
        });
    }

    public void onSuccess(String username) {
        attempts.remove(key(username));
    }

    private String key(String username) {
        return username == null ? "" : username.trim().toLowerCase();
    }
}