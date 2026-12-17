package com.skillproof.service.ai;

import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

class AiReviewNextStepsTest {

    private AiReviewDraft draftWithNextSteps(List<String> steps) {
        return new AiReviewDraft("summary", List.of(), List.of(), steps, 0.5, "MODEL");
    }

    @Test
    void tooManyNextStepsRejected() {
        List<String> steps = new ArrayList<>();
        for (int i = 0; i < 9; i++) {
            steps.add("step " + i);
        }
        assertThrows(IllegalArgumentException.class,
                () -> AiReviewOutputValidator.validate(draftWithNextSteps(steps), Set.of()));
    }

    @Test
    void blankNextStepRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> AiReviewOutputValidator.validate(draftWithNextSteps(List.of("ok", " ")), Set.of()));
    }

    @Test
    void oversizedNextStepRejected() {
        String huge = "x".repeat(301);
        assertThrows(IllegalArgumentException.class,
                () -> AiReviewOutputValidator.validate(draftWithNextSteps(List.of(huge)), Set.of()));
    }
}