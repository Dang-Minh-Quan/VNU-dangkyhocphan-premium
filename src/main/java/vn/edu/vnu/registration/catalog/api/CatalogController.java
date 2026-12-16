package vn.edu.vnu.registration.catalog.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.edu.vnu.registration.catalog.domain.SectionService;
import vn.edu.vnu.registration.catalog.domain.model.SectionQuery;
import vn.edu.vnu.registration.shared.common.ApiReadCache;
import vn.edu.vnu.registration.shared.exception.ErrorBody;

import java.time.Clock;
import java.util.Set;

import static vn.edu.vnu.registration.catalog.api.CatalogDtos.SectionRequest;
import static vn.edu.vnu.registration.catalog.api.CatalogDtos.SectionResponse;
import static vn.edu.vnu.registration.catalog.api.CatalogDtos.SectionsResponse;
import static vn.edu.vnu.registration.shared.common.HttpCacheSupport.allowedQueries;
import static vn.edu.vnu.registration.shared.common.HttpCacheSupport.conditional;
import static vn.edu.vnu.registration.shared.common.HttpCacheSupport.etag;
import static vn.edu.vnu.registration.shared.common.HttpCacheSupport.toJson;

@RestController
@RequestMapping(value = "/api/v1", produces = "application/json")
@ApiResponses({
    @ApiResponse(responseCode = "400", description = "VALIDATION_ERROR", content = @Content(schema = @Schema(implementation = ErrorBody.class))),
    @ApiResponse(responseCode = "401", description = "UNAUTHORIZED / INVALID_CREDENTIALS", content = @Content(schema = @Schema(implementation = ErrorBody.class))),
    @ApiResponse(responseCode = "403", description = "FORBIDDEN / LOGIN_NOT_OPEN / ADMIN_LOGIN_LOCKED / REGISTRATION_NOT_OPEN", content = @Content(schema = @Schema(implementation = ErrorBody.class))),
    @ApiResponse(responseCode = "429", description = "RATE_LIMITED; header Retry-After tính bằng giây", content = @Content(schema = @Schema(implementation = ErrorBody.class))),
    @ApiResponse(responseCode = "500", description = "INTERNAL_ERROR; transaction rollback", content = @Content(schema = @Schema(implementation = ErrorBody.class))),
    @ApiResponse(responseCode = "503", description = "AUTH_NOT_CONFIGURED / SERVICE_UNAVAILABLE; có thể gửi lại", content = @Content(schema = @Schema(implementation = ErrorBody.class)))
})
public class CatalogController {
    private final SectionService sectionService;
    private final ObjectMapper json;
    private final Clock clock;
    private final ApiReadCache cache;

    public CatalogController(SectionService sectionService, ObjectMapper json, Clock clock, ApiReadCache cache) {
        this.sectionService = sectionService;
        this.json = json;
        this.clock = clock;
        this.cache = cache;
    }

    @GetMapping("/sections")
    @Operation(summary = "Tra cứu lớp công khai trong mạng Tailscale; cursor là id cuối trang trước, limit mặc định 20")
    @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = SectionsResponse.class)))
    @ApiResponse(responseCode = "304", description = "ETag khớp", content = @Content)
    public ResponseEntity<?> sections(
            @RequestParam(required = false) @Size(min = 1, max = 10) String term,
            @RequestParam(required = false) @Size(min = 1, max = 12) String courseCode,
            @RequestParam(required = false) @Size(min = 1, max = 150) String q,
            @RequestParam(required = false) Boolean hasSeats,
            @RequestParam(required = false) @Positive Long cursor,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int limit,
            HttpServletRequest request
    ) {
        allowedQueries(request, Set.of("term", "courseCode", "q", "hasSeats", "cursor", "limit"));
        var query = new SectionQuery(term, courseCode, q, hasSeats, cursor, limit);
        var cached = cache.sections().get(query, () -> {
            byte[] body = toJson(json, sectionService.sections(query));
            return new ApiReadCache.CachedJson(body, etag(body));
        });
        return conditional(request, cached.value().etag(), cached.value().json(), cached.hit(), clock);
    }

    @PutMapping("/admin/sections/{sectionId}")
    @Operation(summary = "ADMIN: tạo/cập nhật lớp; không thay identity hoặc lịch của lớp đã có đăng ký", security = @SecurityRequirement(name = "bearerAuth"))
    @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = SectionResponse.class)))
    @ApiResponse(responseCode = "201", content = @Content(schema = @Schema(implementation = SectionResponse.class)))
    @ApiResponse(responseCode = "422", description = "CAPACITY_BELOW_ENROLLED / SECTION_HAS_ENROLLMENTS / COURSE_NOT_FOUND / REGISTRATION_NOT_FOUND", content = @Content(schema = @Schema(implementation = ErrorBody.class)))
    public ResponseEntity<?> saveSection(
            @PathVariable @Positive long sectionId,
            @Valid @RequestBody SectionRequest request
    ) {
        var outcome = sectionService.saveSection(sectionId, request.toDomain());
        cache.invalidateAll();
        return ResponseEntity.status(outcome.status()).body(outcome.body());
    }
}
