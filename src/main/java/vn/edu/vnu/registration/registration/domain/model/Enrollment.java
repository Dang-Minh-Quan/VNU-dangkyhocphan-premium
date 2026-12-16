package vn.edu.vnu.registration.registration.domain.model;

import java.time.Instant;

public record Enrollment(
        long enrollmentId,
        long sectionId,
        Instant createdAt
) {}
