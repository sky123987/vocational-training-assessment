package com.skillproof.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateSubmissionRequest(
        @NotBlank(message = "仓库地址不能为空")
        @Size(max = 512, message = "仓库地址过长")
        String repoUrl,

        @Size(max = 128, message = "commit 过长")
        String commitId
) {
}