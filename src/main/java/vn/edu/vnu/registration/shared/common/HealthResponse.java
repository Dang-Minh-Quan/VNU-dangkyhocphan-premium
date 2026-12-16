package vn.edu.vnu.registration.shared.common;

import java.time.Instant;

public record HealthResponse(
        String status,
        Instant serverTime
) {}
