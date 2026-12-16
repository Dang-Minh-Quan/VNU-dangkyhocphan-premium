package vn.edu.vnu.registration.auth.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import vn.edu.vnu.registration.auth.data.AccountRepositoryImpl;
import vn.edu.vnu.registration.auth.domain.AuthService;
import vn.edu.vnu.registration.auth.domain.model.Identity;
import vn.edu.vnu.registration.auth.domain.model.Token;
import vn.edu.vnu.registration.auth.domain.port.AccountRepository;
import vn.edu.vnu.registration.auth.domain.port.RegistrationWindowProvider;
import vn.edu.vnu.registration.auth.domain.port.TokenGateway;
import vn.edu.vnu.registration.auth.security.BulkheadPasswordVerifier;
import vn.edu.vnu.registration.shared.common.QueryTimer;
import vn.edu.vnu.registration.shared.exception.BusinessException;

import java.time.Clock;
import java.util.UUID;

import static vn.edu.vnu.registration.shared.exception.BusinessException.error;

@Configuration
public class AuthConfig {
    private static final Logger LOG = LoggerFactory.getLogger(AuthConfig.class);
    private static final int BCRYPT_COST = 10;

    @Bean
    public AccountRepository accountRepository(JdbcTemplate jdbc, QueryTimer timer) {
        return new AccountRepositoryImpl(jdbc, timer);
    }

    @Bean
    public BCryptPasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(BCRYPT_COST);
    }

    @Bean
    public BulkheadPasswordVerifier loginBulkhead(
            BCryptPasswordEncoder encoder,
            @Value("${app.login.bcrypt-concurrency:0}") int concurrency,
            @Value("${app.login.bcrypt-max-wait-ms:0}") long maxWaitMillis,
            @Value("${app.login.bcrypt-max-queue:64}") int maxQueue,
            @Value("${app.login.retry-after-seconds:1}") int retryAfterSeconds
    ) {
        int permits = BulkheadPasswordVerifier.resolveConcurrency(concurrency);
        LOG.info("loginBulkhead bcryptCost={} maxConcurrent={} maxWaitMs={} maxQueue={} retryAfterS={}", BCRYPT_COST, permits, maxWaitMillis, maxQueue, retryAfterSeconds);
        return new BulkheadPasswordVerifier(encoder::matches, permits, maxWaitMillis, maxQueue, retryAfterSeconds);
    }

    @Bean
    public AuthService authService(
            AccountRepository aRepo,
            RegistrationWindowProvider windowProvider,
            ObjectProvider<TokenGateway> tokens,
            BCryptPasswordEncoder encoder,
            BulkheadPasswordVerifier loginBulkhead,
            Clock clock
    ) {
        return new AuthService(aRepo, windowProvider, tokens.getIfAvailable(AuthConfig::missingTokenGateway), loginBulkhead, encoder.encode(UUID.randomUUID().toString()), clock);
    }

    public static TokenGateway missingTokenGateway() {
        return new TokenGateway() {
            private BusinessException unavailable() {
                return error(503, "AUTH_NOT_CONFIGURED", "Chưa cấu hình JWT_SECRET.");
            }

            @Override
            public Token issue(Identity identity) { throw unavailable(); }

            @Override
            public Identity verify(String token) { throw unavailable(); }
        };
    }
}
