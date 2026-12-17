package com.skillproof.web.dto;

import java.time.Instant;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateTaskRequest(
        @NotBlank(message = "任务编号不能为空")
        @Size(max = 32, message = "任务编号过长")
        String code,

        @NotBlank(message = "任务标题不能为空")
        @Size(max = 128, message = "任务标题过长")
        String title,

        String description,

        String track,

        String difficulty,

        Instant deadline,

        Double maxScore,

        String rubricTemplate,

        String rubricJson,

        String targetClasses,

        Boolean publishNow,

        Boolean lateSubmissionAllowed
) {
}