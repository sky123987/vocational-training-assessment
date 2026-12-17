package com.skillproof.web.dto;

public record LoginResponse(
        String token,
        String tokenType,
        long expiresIn,
        AuthUserDto user
) {
}