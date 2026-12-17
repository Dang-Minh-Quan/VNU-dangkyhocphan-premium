package vn.edu.vnu.registration.registration.domain.model;

public record SavedResponse(
        String requestHash,
        String state,
        Integer responseStatus,
        Object responseBody
) {}
