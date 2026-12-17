package vn.edu.vnu.registration.catalog.domain.model;

public record SectionQuery(
        String term,
        String courseCode,
        String q,
        Boolean hasSeats,
        Long cursor,
        int limit
) {}
