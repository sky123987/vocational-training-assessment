package com.skillproof.security;

import com.skillproof.domain.UserRole;

public class JwtUserPrincipal {

    private Long userId;
    private String username;
    private UserRole role;
    private Long studentId;
    private Long teacherId;
    /** JWT 版本 claim（tv）；旧 token 无该 claim 时按 0 处理。 */
    private int tokenVersion = 0;

    public JwtUserPrincipal() {
    }

    public JwtUserPrincipal(Long userId, String username, UserRole role, Long studentId, Long teacherId) {
        this.userId = userId;
        this.username = username;
        this.role = role;
        this.studentId = studentId;
        this.teacherId = teacherId;
    }

    public JwtUserPrincipal(Long userId, String username, UserRole role, Long studentId, Long teacherId,
                            int tokenVersion) {
        this(userId, username, role, studentId, teacherId);
        this.tokenVersion = tokenVersion;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public UserRole getRole() {
        return role;
    }

    public void setRole(UserRole role) {
        this.role = role;
    }

    public Long getStudentId() {
        return studentId;
    }

    public void setStudentId(Long studentId) {
        this.studentId = studentId;
    }

    public Long getTeacherId() {
        return teacherId;
    }

    public void setTeacherId(Long teacherId) {
        this.teacherId = teacherId;
    }

    public int getTokenVersion() {
        return tokenVersion;
    }

    public void setTokenVersion(int tokenVersion) {
        this.tokenVersion = tokenVersion;
    }

    public boolean isTeacher() {
        return role == UserRole.TEACHER || role == UserRole.ADMIN;
    }
}