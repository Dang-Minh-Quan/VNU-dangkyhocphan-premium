package vn.edu.vnu.registration.catalog.api;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import vn.edu.vnu.registration.catalog.domain.model.SectionInput;

import java.util.List;

public final class CatalogDtos {
    private CatalogDtos() {}

    public record SectionRequest(
            @NotBlank @Size(max = 12) String courseCode,
            @NotBlank @Size(max = 10) String term,
            @NotBlank @Size(max = 100) String lecturer,
            @NotNull @Min(1) @Max(32767) Integer capacity,
            @NotNull @Min(1) @Max(268435455) Integer session
    ) {
        public SectionInput toDomain() {
            return new SectionInput(courseCode, term, lecturer, capacity, session);
        }
    }

    public record SectionResponse(
            long id,
            String courseCode,
            String term,
            String lecturer,
            int capacity,
            int enrolledCount,
            int session,
            String courseName,
            int credits,
            String prerequisite,
            int availableSeats
    ) {}

    public record SectionsResponse(
            List<SectionResponse> items,
            @Schema(nullable = true) Long nextCursor
    ) {}
}
