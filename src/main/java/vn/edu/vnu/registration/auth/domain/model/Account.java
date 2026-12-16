package vn.edu.vnu.registration.auth.domain.model;

public record Account(
        long id,
        String code,
        String fullName,
        String passwordHash,
        Role role
) {}
