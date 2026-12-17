package com.skillproof.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

class EvaluationSummaryTest {

    private ItemResult item(String status) {
        return new ItemResult("d1", "维度", "code-" + status, "观测点", 100,
                0.0, 10.0, "证据", "评语", "RUNNER", 1.0, 0, status, null);
    }

    @Test
    void allManualMeansNoAvailableScore() {
        EvaluationSummary.Summary summary = EvaluationSummary.from(
                List.of(item("MANUAL_REQUIRED"), item("MANUAL_REQUIRED")));
        assertEquals(0, summary.autoScoredCount());
        assertEquals(2, summary.manualRequiredCount());
        assertFalse(summary.scoreAvailable());
    }

    @Test
    void oneAutoItemMakesScoreAvailable() {
        EvaluationSummary.Summary summary = EvaluationSummary.from(
                List.of(item("AUTO_EVALUATED"), item("MANUAL_REQUIRED")));
        assertEquals(1, summary.autoScoredCount());
        assertEquals(1, summary.manualRequiredCount());
        assertTrue(summary.scoreAvailable());
    }
}