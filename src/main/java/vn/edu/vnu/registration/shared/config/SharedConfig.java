package vn.edu.vnu.registration.shared.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.edu.vnu.registration.shared.common.QueryTimer;
import vn.edu.vnu.registration.shared.common.TransactionRunner;
import vn.edu.vnu.registration.shared.common.TransactionRunnerImpl;

import javax.sql.DataSource;
import java.time.Clock;

@Configuration
public class SharedConfig {
    @Bean
    @ConditionalOnMissingBean
    public Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    @ConditionalOnMissingBean
    public QueryTimer queryTimer() {
        return new QueryTimer();
    }

    @Bean
    public TransactionRunner transactionRunner(JdbcTemplate jdbc, DataSource ds, QueryTimer timer) {
        return new TransactionRunnerImpl(jdbc, timer, new TransactionTemplate(new DataSourceTransactionManager(ds)));
    }

    @Bean
    public OpenAPI openAPI() {
        return new OpenAPI().info(new Info().title("VNU Đăng ký học phần").version("1.0")
            .description("JSON camelCase; thời gian ISO 8601 UTC. Lỗi có dạng {code, message, details}. Bearer JWT HS256, hết hạn sau 60 phút. Chỗ trống chỉ có giá trị tham khảo."))
            .components(new Components().addSecuritySchemes("bearerAuth", new SecurityScheme()
                .type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")));
    }
}
