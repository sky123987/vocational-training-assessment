package com.skillproof.service.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class OpenAiConfidenceTest {

    @Test
    void acceptsValidConfidence() {
        assertEquals(0.5, OpenAiCompatibleAiReviewClient.parseConfidenceStrict(0.5), 0.0001);
        assertEquals(0.0, OpenAiCompatibleAiReviewClient.parseConfidenceStrict(0), 0.0001);
        assertEquals(1.0, OpenAiCompatibleAiReviewClient.parseConfidenceStrict(1), 0.0001);
    }

    @Test
    void rejectsMissingOrNonNumericConfidence() {
        assertThrows(IllegalArgumentException.class,
                () -> OpenAiCompatibleAiReviewClient.parseConfidenceStrict(null));
        assertThrows(IllegalArgumentException.class,
                () -> OpenAiCompatibleAiReviewClient.parseConfidenceStrict("abc"));
    }

    @Test
    void rejectsOutOfRangeConfidence() {
        assertThrows(IllegalArgumentException.class,
                () -> OpenAiCompatibleAiReviewClient.parseConfidenceStrict(1.7));
        assertThrows(IllegalArgumentException.class,
                () -> OpenAiCompatibleAiReviewClient.parseConfidenceStrict(-0.1));
    }
}