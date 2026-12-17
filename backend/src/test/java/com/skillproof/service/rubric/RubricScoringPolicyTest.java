package com.skillproof.service.rubric;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class RubricScoringPolicyTest {

    @Test
    void manualMetricIsManualRegardlessOfCode() {
        assertEquals("MANUAL_REQUIRED", RubricScoringPolicy.decideRunner("Manual", "readme").status());
        assertEquals("MANUAL_REQUIRED", RubricScoringPolicy.decideRunner("Manual", "desktop").status());
        assertEquals("MANUAL_REQUIRED", RubricScoringPolicy.decideRunner("Manual", "commit").status());
        assertEquals("MANUAL_REQUIRED", RubricScoringPolicy.decideRunner("Manual", "search").status());
    }

    @Test
    void unknownOrEmptyMetricIsManual() {
        assertEquals("MANUAL_REQUIRED", RubricScoringPolicy.decideRunner("", "x").status());
        assertEquals("MANUAL_REQUIRED", RubricScoringPolicy.decideRunner("SomeWeirdMetric", "y").status());
    }

    @Test
    void unimplementedAutoMetricsAreNotFakedAsAuto() {
        assertEquals("MANUAL_REQUIRED", RubricScoringPolicy.decideRunner("SSIM", "desktop").status());
        assertEquals("MANUAL_REQUIRED", RubricScoringPolicy.decideRunner("Playwright", "search").status());
        assertEquals("MANUAL_REQUIRED", RubricScoringPolicy.decideRunner("Static Analysis", "structure").status());
        assertEquals("MANUAL_REQUIRED", RubricScoringPolicy.decideRunner("Lighthouse", "lighthouse").status());
    }
}