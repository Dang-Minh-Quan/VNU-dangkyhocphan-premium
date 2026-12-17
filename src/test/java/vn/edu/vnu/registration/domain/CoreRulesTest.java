package vn.edu.vnu.registration.domain;

import org.junit.jupiter.api.Test;
import vn.edu.vnu.registration.auth.config.AuthConfig;
import vn.edu.vnu.registration.auth.domain.model.Identity;
import vn.edu.vnu.registration.auth.domain.model.Role;
import vn.edu.vnu.registration.catalog.domain.model.Section;
import vn.edu.vnu.registration.registration.domain.EnrollmentUtil;
import vn.edu.vnu.registration.registration.domain.model.PeriodStatus;
import vn.edu.vnu.registration.registration.domain.model.RegistrationPeriod;
import vn.edu.vnu.registration.shared.common.GeneralUtil;
import vn.edu.vnu.registration.shared.common.MemoryRateLimiter;
import vn.edu.vnu.registration.shared.exception.BusinessException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import static org.assertj.core.api.Assertions.*;

class CoreRulesTest {
    @Test void openIntervalIncludesStartButExcludesEnd() {
        var start = Instant.parse("2026-10-25T00:00:00Z");
        var end = start.plusSeconds(60);
        assertThat(GeneralUtil.within(start, start, end)).isTrue();
        assertThat(GeneralUtil.within(start.minusNanos(1), start, end)).isFalse();
        assertThat(GeneralUtil.within(end, start, end)).isFalse();
    }

    @Test void sessionSupportsMultipleDaysAndDoesNotCheckPrerequisites() {
        var now = Instant.parse("2026-10-25T00:00:00Z");
        var period = new RegistrationPeriod("2026-1", now, now, now.plusSeconds(60), PeriodStatus.OPEN, 9);
        var mondayAndWednesday = new Section(
                1,
                "C1",
                "2026-1",
                "GV",
                10,
                0,
                1025,
                "A",
                3,
                "Chưa xác minh tiên quyết"
        );
        var wednesday = new Section(2, "C2", "2026-1", "GV", 10, 0, 1024, "B", 3, "");
        assertThatCode(() -> EnrollmentUtil.checkEnrollment(period, List.of(mondayAndWednesday), List.of())).doesNotThrowAnyException();
        assertThatThrownBy(() -> EnrollmentUtil.checkEnrollment(period, List.of(mondayAndWednesday, wednesday), List.of()))
            .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.body().code()).isEqualTo("SESSION_CONFLICT"));
    }

    @Test void rateLimitHasRetryAfterAndExpires() {
        var clock = new MutableClock();
        var limiter = new MemoryRateLimiter(clock, 2, 1, 1);
        limiter.ip("127.0.0.1"); limiter.ip("127.0.0.1");
        assertThatThrownBy(() -> limiter.ip("127.0.0.1")).isInstanceOfSatisfying(BusinessException.class, e -> {
            assertThat(e.status()).isEqualTo(429);
            assertThat(e.body().details()).isEqualTo(java.util.Map.of("retryAfter", 60));
        });
        limiter.account(1);
        assertThatThrownBy(() -> limiter.account(1)).isInstanceOf(BusinessException.class);
        limiter.login("SV1");
        assertThatThrownBy(() -> limiter.login("SV1")).isInstanceOf(BusinessException.class);
        clock.now = clock.now.plusSeconds(60);
        assertThatCode(() -> limiter.ip("127.0.0.1")).doesNotThrowAnyException();
    }

    @Test void rateLimiterKeyCapIsConfigurable() {
        var clock = new MutableClock();
        var small = new MemoryRateLimiter(clock, 100, 100, 100, 2);
        small.ip("127.0.0.1"); small.account(1);
        assertThatThrownBy(() -> small.login("SV00001")).isInstanceOfSatisfying(BusinessException.class, e -> {
            assertThat(e.status()).isEqualTo(429);
            assertThat(e.body().details()).isEqualTo(java.util.Map.of("retryAfter", 60));
        });
        assertThatCode(() -> small.ip("127.0.0.1")).doesNotThrowAnyException();

        // 10.000 SV từ một IP: 1 key IP + 10.000 key tài khoản + 10.000 key đăng nhập = 20.001 key
        var defaults = new MemoryRateLimiter(clock, 1_000_000, 100, 100);
        var raised = new MemoryRateLimiter(clock, 1_000_000, 100, 100, 50_000);
        for (int i = 1; i <= 10_000; i++) {
            defaults.ip("127.0.0.1"); raised.ip("127.0.0.1");
            defaults.login("SV" + i); raised.login("SV" + i);
            if (i < 10_000) { defaults.account(i); raised.account(i); }
        }
        assertThatThrownBy(() -> defaults.account(10_000)).isInstanceOf(BusinessException.class);
        assertThatCode(() -> raised.account(10_000)).doesNotThrowAnyException();
        assertThatThrownBy(() -> new MemoryRateLimiter(clock, 1, 1, 1, 0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test void missingJwtNeverAcceptsBearerOrIssuesToken() {
        var gateway = AuthConfig.missingTokenGateway();
        assertThatThrownBy(() -> gateway.verify("anything")).isInstanceOfSatisfying(BusinessException.class, e -> {
            assertThat(e.status()).isEqualTo(503); assertThat(e.body().code()).isEqualTo("AUTH_NOT_CONFIGURED");
        });
        assertThatThrownBy(() -> gateway.issue(new Identity(1, Role.STUDENT))).isInstanceOf(BusinessException.class);
    }

    static class MutableClock extends Clock {
        Instant now = Instant.parse("2026-10-25T00:00:00Z");
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }
}
