package com.skillproof.service.ai;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

class AiReviewOutputValidatorTest {

    private static final Set<String> ALLOWED = Set.of("search", "build.log");

    @Test
    void validDraftPasses() {
        AiReviewDraft draft = new AiReviewDraft(
                "总体复盘",
                List.of(new AiReviewDraft.Point("表现良好", "search")),
                List.of(new AiReviewDraft.Point("证据不足", "build.log")),
                List.of("继续完善"), 0.6, "MODEL");
        assertDoesNotThrow(() -> AiReviewOutputValidator.validate(draft, ALLOWED));
    }

    @Test
    void fabricatedRefRejected() {
        AiReviewDraft draft = new AiReviewDraft(
                "总体复盘",
                List.of(new AiReviewDraft.Point("编造证据", "ghost-file.png")),
                List.of(), List.of(), 0.6, "MODEL");
        assertThrows(IllegalArgumentException.class, () -> AiReviewOutputValidator.validate(draft, ALLOWED));
    }

    @Test
    void missingRefRejected() {
        AiReviewDraft draft = new AiReviewDraft(
                "总体复盘",
                List.of(new AiReviewDraft.Point("无引用", "")),
                List.of(), List.of(), 0.6, "MODEL");
        assertThrows(IllegalArgumentException.class, () -> AiReviewOutputValidator.validate(draft, ALLOWED));
    }

    @Test
    void emptySummaryRejected() {
        AiReviewDraft draft = new AiReviewDraft("  ", List.of(), List.of(), List.of(), 0.5, "MODEL");
        assertThrows(IllegalArgumentException.class, () -> AiReviewOutputValidator.validate(draft, ALLOWED));
    }

    @Test
    void illegalConfidenceRejected() {
        AiReviewDraft draft = new AiReviewDraft("总体复盘", List.of(), List.of(), List.of(), 1.7, "MODEL");
        assertThrows(IllegalArgumentException.class, () -> AiReviewOutputValidator.validate(draft, ALLOWED));
    }
}