package vn.edu.vnu.registration.auth.api;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.edu.vnu.registration.auth.domain.AuthService;
import vn.edu.vnu.registration.auth.domain.model.Identity;
import vn.edu.vnu.registration.auth.domain.model.Token;
import vn.edu.vnu.registration.shared.common.MemoryRateLimiter;
import vn.edu.vnu.registration.shared.exception.ErrorBody;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static vn.edu.vnu.registration.auth.api.AuthDtos.LoginRequest;
import static vn.edu.vnu.registration.auth.api.AuthDtos.MeResponse;
import static vn.edu.vnu.registration.shared.exception.BusinessException.error;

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
public class AuthController {
    private final AuthService authService;
    private final MemoryRateLimiter limiter;

    public AuthController(AuthService authService, MemoryRateLimiter limiter) {
        this.authService = authService;
        this.limiter = limiter;
    }

    @PostMapping("/auth/login")
    @Operation(summary = "Đăng nhập và nhận JWT")
    @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = Token.class)))
    public Token login(
            @Valid
            @RequestBody
            LoginRequest request
    ) {
        limiter.login(request.code());
        if (request.password().getBytes(StandardCharsets.UTF_8).length > 72) throw error(400, "VALIDATION_ERROR", "Mật khẩu không được dài hơn 72 byte UTF-8.");
        return authService.login(request.code(), request.password());
    }

    @GetMapping("/me")
    @Operation(summary = "Tài khoản hiện tại", security = @SecurityRequirement(name = "bearerAuth"))
    @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = MeResponse.class)))
    public Map<String, Object> me(
            @Parameter(hidden = true)
            @AuthenticationPrincipal
            Identity identity
    ) {
        return authService.me(identity);
    }
}
