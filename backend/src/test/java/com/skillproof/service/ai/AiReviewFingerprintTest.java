package com.skillproof.service.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.skillproof.domain.ScoreItem;

class AiReviewFingerprintTest {

    private ScoreItem item(String dim, String code, Double score) {
        ScoreItem si = new ScoreItem();
        si.setDimensionCode(dim);
        si.setItemCode(code);
        si.setScore(score);
        return si;
    }

    @Test
    void sameScoresProduceSameFingerprint() {
        String f1 = AiReviewFingerprint.compute(1, 80.0, List.of(item("d1", "x", 10.0), item("d1", "y", 70.0)));
        String f2 = AiReviewFingerprint.compute(1, 80.0, List.of(item("d1", "y", 70.0), item("d1", "x", 10.0)));
        assertEquals(f1, f2);
    }

    @Test
    void changedScoreProducesDifferentFingerprint() {
        String before = AiReviewFingerprint.compute(1, 80.0, List.of(item("d1", "x", 10.0)));
        String after = AiReviewFingerprint.compute(1, 80.0, List.of(item("d1", "x", 6.0)));
        assertNotEquals(before, after);
    }

    @Test
    void handlesNullsGracefully() {
        assertNotNull(AiReviewFingerprint.compute(null, null, null));
    }
}