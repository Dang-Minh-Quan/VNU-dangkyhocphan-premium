package vn.edu.vnu.registration.registration.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import vn.edu.vnu.registration.auth.domain.AuthService;
import vn.edu.vnu.registration.auth.domain.model.RegistrationWindow;
import vn.edu.vnu.registration.auth.domain.port.RegistrationWindowProvider;
import vn.edu.vnu.registration.catalog.domain.SectionService;
import vn.edu.vnu.registration.registration.data.EnrollmentRepositoryImpl;
import vn.edu.vnu.registration.registration.data.IdempotencyRepositoryImpl;
import vn.edu.vnu.registration.registration.data.RegistrationPeriodRepositoryImpl;
import vn.edu.vnu.registration.registration.domain.EnrollmentService;
import vn.edu.vnu.registration.registration.domain.IdempotencyService;
import vn.edu.vnu.registration.registration.domain.RegistrationPeriodService;
import vn.edu.vnu.registration.registration.domain.port.EnrollmentRepository;
import vn.edu.vnu.registration.registration.domain.port.IdempotencyRepository;
import vn.edu.vnu.registration.registration.domain.port.RegistrationPeriodRepository;
import vn.edu.vnu.registration.shared.common.QueryTimer;
import vn.edu.vnu.registration.shared.common.TransactionRunner;

import java.time.Clock;

@Configuration
public class RegistrationConfig {
    @Bean
    public RegistrationPeriodRepository registrationPeriodRepository(JdbcTemplate jdbc, QueryTimer timer) {
        return new RegistrationPeriodRepositoryImpl(jdbc, timer);
    }

    @Bean
    public EnrollmentRepository enrollmentRepository(JdbcTemplate jdbc, QueryTimer timer) {
        return new EnrollmentRepositoryImpl(jdbc, timer);
    }

    @Bean
    public IdempotencyRepository idempotencyRepository(JdbcTemplate jdbc, QueryTimer timer, ObjectMapper json) {
        return new IdempotencyRepositoryImpl(jdbc, timer, json);
    }

    @Bean
    public IdempotencyService idempotencyService(IdempotencyRepository repo, TransactionRunner txRunner) {
        return new IdempotencyService(repo, txRunner);
    }

    @Bean
    public RegistrationPeriodService registrationPeriodService(RegistrationPeriodRepository periodRepo, TransactionRunner txRunner, Clock clock) {
        return new RegistrationPeriodService(periodRepo, txRunner, clock);
    }

    @Bean
    public RegistrationWindowProvider registrationWindowProvider(RegistrationPeriodService periodService) {
        return () -> periodService.currentPeriod()
                .map(p -> new RegistrationWindow(p.loginOpensAt(), p.opensAt(), p.closesAt(), p.creditLimit()));
    }

    @Bean
    public EnrollmentService enrollmentService(
            EnrollmentRepository enrollmentRepo,
            SectionService sectionService,
            RegistrationPeriodRepository periodRepo,
            AuthService authService,
            TransactionRunner txRunner,
            IdempotencyService idempotencyService,
            Clock clock
    ) {
        return new EnrollmentService(enrollmentRepo, sectionService, periodRepo, authService, txRunner, idempotencyService, clock);
    }
}
