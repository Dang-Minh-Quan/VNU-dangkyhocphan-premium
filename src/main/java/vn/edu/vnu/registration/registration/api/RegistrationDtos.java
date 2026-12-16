package vn.edu.vnu.registration.registration.api;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import vn.edu.vnu.registration.registration.domain.model.PeriodStatus;
import vn.edu.vnu.registration.registration.domain.model.RegistrationPeriod;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public final class RegistrationDtos {
    private RegistrationDtos() {}

    public record EnrollRequest(
            @NotNull @Size(min = 1, max = 100) List<@NotNull @Positive Long> sectionIds
    ) {}

    public record PeriodRequest(
            @NotBlank @Size(max = 10) String term,
            @NotNull Instant loginOpensAt,
            @NotNull Instant opensAt,
            @NotNull Instant closesAt,
            @NotNull PeriodStatus status,
            @NotNull @Min(1) @Max(32767) Integer creditLimit
    ) {
        public RegistrationPeriod toDomain() {
            return new RegistrationPeriod(term, loginOpensAt, opensAt, closesAt, status, creditLimit);
        }
    }

    public record PeriodResponse(
            @Schema(nullable = true) RegistrationPeriod registration,
            Instant serverTime
    ) {}

    public record EnrollmentResponse(
            long enrollmentId,
            long sectionId,
            Instant createdAt
    ) {}

    public record EnrollResponse(
            List<EnrollmentResponse> items
    ) {}

    public record RegisteredResponse(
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
            int availableSeats,
            long enrollmentId,
            Instant createdAt
    ) {}

    public record EnrollmentsResponse(
            List<RegisteredResponse> items,
            Map<String, Integer> creditsByTerm
    ) {}
}
