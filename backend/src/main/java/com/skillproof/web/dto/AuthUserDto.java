package com.skillproof.web.dto;

public record AuthUserDto(
        Long id,
        String username,
        String name,
        String role,
        Long studentId,
        Long teacherId,
        String studentNo,
        String className,
        String teacherTitle,
        String avatarColor
) {
}