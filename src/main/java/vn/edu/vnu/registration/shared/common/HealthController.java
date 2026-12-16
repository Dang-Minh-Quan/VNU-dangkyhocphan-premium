package vn.edu.vnu.registration.shared.common;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.edu.vnu.registration.shared.exception.ErrorBody;

import java.time.Clock;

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
public class HealthController {
    private final JdbcTemplate jdbc;
    private final QueryTimer timer;
    private final Clock clock;

    public HealthController(JdbcTemplate jdbc, QueryTimer timer, Clock clock) {
        this.jdbc = jdbc;
        this.timer = timer;
        this.clock = clock;
    }

    @GetMapping("/health")
    @Operation(summary = "SELECT 1, chỉ IP được phép; không cần JWT")
    @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = HealthResponse.class)))
    public HealthResponse health() {
        timer.measured(() -> jdbc.query("SELECT 1", (rs, row) -> 1));
        return new HealthResponse("ok", clock.instant());
    }
}
