package vn.edu.vnu.registration.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import vn.edu.vnu.registration.auth.api.ApiSecurityFilter;
import vn.edu.vnu.registration.auth.config.AuthConfig;
import vn.edu.vnu.registration.auth.security.BulkheadPasswordVerifier;
import vn.edu.vnu.registration.shared.common.MemoryRateLimiter;
import vn.edu.vnu.registration.shared.common.QueryTimer;
import vn.edu.vnu.registration.shared.exception.ApiExceptionHandler;
import vn.edu.vnu.registration.shared.exception.BusinessException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.mock;

/** 503 LOGIN_BUSY từ bulkhead phải tới client kèm Retry-After, qua cả hai đường trả lỗi. */
class LoginBusyResponseTest {
    private final ObjectMapper json = new ObjectMapper();

    /** Lấy đúng exception mà bulkhead thật ném ra: lượt bcrypt duy nhất đang bận nên lượt lồng bên trong bị từ chối. */
    private static BusinessException busy() {
        var ref = new BulkheadPasswordVerifier[1];
        ref[0] = new BulkheadPasswordVerifier((raw, hash) -> ref[0].matches(raw, hash), 1, 0, 2);
        return catchThrowableOfType(BusinessException.class, () -> ref[0].matches("x", "h"));
    }

    @Test
    void controllerAdviceAddsRetryAfterFor503() {
        var response = new ApiExceptionHandler().business(busy());
        assertThat(response.getStatusCode().value()).isEqualTo(503);
        assertThat(response.getHeaders().getFirst("Retry-After")).isEqualTo("2");
        assertThat(response.getBody().code()).isEqualTo("LOGIN_BUSY");
    }

    @Test
    void controllerAdviceSkipsRetryAfterFor503WithoutHint() {
        var response = new ApiExceptionHandler().business(new BusinessException(503, "AUTH_NOT_CONFIGURED", "x"));
        assertThat(response.getStatusCode().value()).isEqualTo(503);
        assertThat(response.getHeaders().containsKey("Retry-After")).isFalse();
    }

    @Test
    void filterErrorPathAddsRetryAfterFor503() throws Exception {
        var clock = Clock.fixed(Instant.parse("2026-10-25T00:00:00Z"), ZoneOffset.UTC);
        var filter = new ApiSecurityFilter(AuthConfig.missingTokenGateway(), new MemoryRateLimiter(clock, 100, 100, 100), json, "127.0.0.1", mock(QueryTimer.class));
        var req = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        req.setRemoteAddr("127.0.0.1");
        var res = new MockHttpServletResponse();
        filter.doFilter(req, res, (rq, rs) -> { throw busy(); });
        assertThat(res.getStatus()).isEqualTo(503);
        assertThat(res.getHeader("Retry-After")).isEqualTo("2");
        assertThat(json.readTree(res.getContentAsString()).path("code").asText()).isEqualTo("LOGIN_BUSY");
    }
}
