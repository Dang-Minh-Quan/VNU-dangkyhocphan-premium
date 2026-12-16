package vn.edu.vnu.registration.catalog.domain.model;

public record SectionInput(
        String courseCode,
        String term,
        String lecturer,
        int capacity,
        int session
) {}
