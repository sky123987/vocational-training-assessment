package com.skillproof.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record RegisterRequest(
        @NotBlank(message = "用户名不能为空")
        @Size(min = 3, max = 32, message = "用户名长度需在 3-32 位之间")
        String username,

        @NotBlank(message = "密码不能为空")
        @Size(min = 8, max = 64, message = "密码至少 8 位")
        String password,

        @NotBlank(message = "姓名不能为空")
        @Size(max = 64, message = "姓名过长")
        String name,

        @NotBlank(message = "学号不能为空")
        @Pattern(regexp = "^[A-Za-z0-9]{4,20}$", message = "学号需为 4-20 位字母或数字")
        String studentNo,

        @Size(max = 64, message = "班级名称过长")
        String className
) {
}