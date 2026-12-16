package vn.edu.vnu.registration.catalog.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import vn.edu.vnu.registration.catalog.data.SectionRepositoryImpl;
import vn.edu.vnu.registration.catalog.domain.SectionService;
import vn.edu.vnu.registration.catalog.domain.port.SectionRepository;
import vn.edu.vnu.registration.shared.common.QueryTimer;
import vn.edu.vnu.registration.shared.common.TransactionRunner;

@Configuration
public class CatalogConfig {
    @Bean
    public SectionRepository sectionRepository(JdbcTemplate jdbc, QueryTimer timer) {
        return new SectionRepositoryImpl(jdbc, timer);
    }

    @Bean
    public SectionService sectionService(SectionRepository sectionRepo, TransactionRunner txRunner) {
        return new SectionService(sectionRepo, txRunner);
    }
}
