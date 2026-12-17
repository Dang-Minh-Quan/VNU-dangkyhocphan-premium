package vn.edu.vnu.registration.shared.exception;

public record ErrorBody(
        String code,
        String message,
        Object details
) {}
