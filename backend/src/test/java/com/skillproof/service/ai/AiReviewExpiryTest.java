package com.skillproof.service.ai;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class AiReviewExpiryTest {

    @Test
    void nullStoredFingerprintWithNonNullCurrentIsExpired() {
        assertTrue(AiReviewFingerprint.isExpired(null, "current-fingerprint"));
    }

    @Test
    void mismatchedFingerprintIsExpired() {
        assertTrue(AiReviewFingerprint.isExpired("old", "new"));
    }

    @Test
    void equalFingerprintIsNotExpired() {
        assertFalse(AiReviewFingerprint.isExpired("same", "same"));
    }

    @Test
    void nullCurrentFingerprintIsNotExpired() {
        assertFalse(AiReviewFingerprint.isExpired("stored", null));
    }
}