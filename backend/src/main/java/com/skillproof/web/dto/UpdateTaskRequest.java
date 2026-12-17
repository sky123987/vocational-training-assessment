package com.skillproof.web.dto;

import java.time.Instant;

public record UpdateTaskRequest(
        String title,
        String description,
        String track,
        String difficulty,
        Instant deadline,
        Double maxScore,
        String rubricTemplate,
        String rubricJson,
        String targetClasses,
        Boolean lateSubmissionAllowed
) {
}