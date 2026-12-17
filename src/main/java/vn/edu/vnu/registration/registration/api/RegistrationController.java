package vn.edu.vnu.registration.registration.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.edu.vnu.registration.auth.domain.model.Identity;
import vn.edu.vnu.registration.registration.domain.EnrollmentService;
import vn.edu.vnu.registration.registration.domain.RegistrationPeriodService;
import vn.edu.vnu.registration.registration.domain.model.RegistrationPeriod;
import vn.edu.vnu.registration.shared.common.ApiReadCache;
import vn.edu.vnu.registration.shared.exception.ErrorBody;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import static vn.edu.vnu.registration.registration.api.RegistrationDtos.EnrollRequest;
import static vn.edu.vnu.registration.registration.api.RegistrationDtos.EnrollResponse;
import static vn.edu.vnu.registration.registration.api.RegistrationDtos.EnrollmentsResponse;
import static vn.edu.vnu.registration.registration.api.RegistrationDtos.PeriodRequest;
import static vn.edu.vnu.registration.registration.api.RegistrationDtos.PeriodResponse;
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
public class RegistrationController {
    private final EnrollmentService enrollmentService;
    private final RegistrationPeriodService periodService;
    private final ObjectMapper json;
    private final Clock clock;
    private final ApiReadCache cache;

    public RegistrationController(
            EnrollmentService enrollmentService,
            RegistrationPeriodService periodService,
            ObjectMapper json,
            Clock clock,
            ApiReadCache cache
    ) {
        this.enrollmentService = enrollmentService;
        this.periodService = periodService;
        this.json = json;
        this.clock = clock;
        this.cache = cache;
    }

    @GetMapping("/registration")
    @Operation(summary = "Đợt OPEN hiện tại và giờ máy chủ; công khai trong mạng Tailscale")
    @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = PeriodResponse.class)))
    @ApiResponse(responseCode = "304", description = "ETag khớp; giờ hiện tại ở X-Server-Time", content = @Content)
    public ResponseEntity<?> registration(HttpServletRequest request) {
        allowedQueries(request, Set.of());
        var cached = cache.registration().get("current", () -> {
            var body = periodService.registration();
            return new ApiReadCache.CachedRegistration(body, etag(toJson(json, body.get("registration"))));
        });
        Map<String, Object> body = new LinkedHashMap<>(cached.value().body());
        body.put("serverTime", clock.instant());
        return conditional(request, cached.value().etag(), body, cached.hit(), clock);
    }

    @GetMapping("/enrollments")
    @Operation(summary = "Lượt ENROLLED của sinh viên từ JWT", security = @SecurityRequirement(name = "bearerAuth"))
    @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = EnrollmentsResponse.class)))
    public Map<String, Object> enrollments(@Parameter(hidden = true) @AuthenticationPrincipal Identity identity,
                                           @RequestParam(required = false) @Size(min = 1, max = 10) String term, HttpServletRequest request) {
        allowedQueries(request, Set.of("term"));
        return enrollmentService.enrollments(identity.accountId(), term);
    }

    @PostMapping("/enrollments")
    @Operation(summary = "Đăng ký 1–100 lớp, tất cả hoặc không",
        description = "Idempotency-Key bắt buộc, phạm vi sinh viên, TTL 24 giờ. Hash theo sectionIds đã sắp xếp. Cùng key/hash phát lại status/body; khác hash 409. Lỗi nghiệp vụ được lưu; 5xx rollback toàn bộ.",
        security = @SecurityRequirement(name = "bearerAuth"))
    @ApiResponse(responseCode = "201", content = @Content(schema = @Schema(implementation = EnrollResponse.class)))
    @ApiResponse(responseCode = "404", description = "SECTION_NOT_FOUND", content = @Content(schema = @Schema(implementation = ErrorBody.class)))
    @ApiResponse(responseCode = "409", description = "SECTION_FULL / SECTION_ALREADY_ENROLLED / COURSE_ALREADY_ENROLLED / IDEMPOTENCY_KEY_REUSED", content = @Content(schema = @Schema(implementation = ErrorBody.class)))
    @ApiResponse(responseCode = "422", description = "SECTION_TERM_MISMATCH / SESSION_CONFLICT / CREDIT_LIMIT_EXCEEDED", content = @Content(schema = @Schema(implementation = ErrorBody.class)))
    public ResponseEntity<?> enroll(
            @Parameter(hidden = true) @AuthenticationPrincipal Identity identity,
            @RequestHeader("Idempotency-Key") @Size(min = 1, max = 128) String key,
            @Valid @RequestBody EnrollRequest request) {
        var result = enrollmentService.enroll(identity.accountId(), key, request.sectionIds());
        return ResponseEntity.status(result.status()).header("X-Idempotent-Replay", String.valueOf(result.replayed())).body(result.body());
    }

    @DeleteMapping("/enrollments/{enrollmentId}")
    @Operation(summary = "Hủy của chính mình trong đợt mở; hủy lặp trả 404", security = @SecurityRequirement(name = "bearerAuth"))
    @ApiResponse(responseCode = "204", description = "Đã hủy, hoàn chỗ đúng một lần", content = @Content)
    @ApiResponse(responseCode = "404", description = "ENROLLMENT_NOT_FOUND, gồm cả id của người khác", content = @Content(schema = @Schema(implementation = ErrorBody.class)))
    public ResponseEntity<Void> cancel(
            @Parameter(hidden = true) @AuthenticationPrincipal Identity identity,
            @PathVariable @Positive long enrollmentId
    ) {
        enrollmentService.cancel(identity.accountId(), enrollmentId);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/admin/registration")
    @Operation(summary = "ADMIN: upsert đợt theo term; tối đa một OPEN", security = @SecurityRequirement(name = "bearerAuth"))
    @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = RegistrationPeriod.class)))
    @ApiResponse(responseCode = "409", description = "OPEN_PERIOD_EXISTS", content = @Content(schema = @Schema(implementation = ErrorBody.class)))
    public RegistrationPeriod savePeriod(
            @Valid @RequestBody PeriodRequest request
    ) {
        var saved = periodService.savePeriod(request.toDomain());
        cache.invalidateAll();
        return saved;
    }
}
