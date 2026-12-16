package vn.edu.vnu.registration.registration.domain.model;

import vn.edu.vnu.registration.catalog.domain.model.Section;

import java.time.Instant;

public record Registered(
        Section section,
        long enrollmentId,
        Instant createdAt
) {}
