package vn.edu.vnu.registration.auth.domain.model;

import java.time.Instant;

public record RegistrationWindow(
        Instant loginOpensAt,
        Instant opensAt,
        Instant closesAt,
        int creditLimit
) {}
