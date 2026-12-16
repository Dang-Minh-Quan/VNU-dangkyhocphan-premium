package vn.edu.vnu.registration.auth.domain.model;

public record Token(
        String accessToken,
        String tokenType,
        long expiresIn
) {}
