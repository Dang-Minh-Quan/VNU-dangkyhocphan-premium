package vn.edu.vnu.registration;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

// Opt in with -Dtest=EnrollmentBenchmark#hotSection. Uses the isolated integration fixture.
@org.springframework.context.annotation.Import(BackendIntegrationTest.AuthTestConfig.class)
class EnrollmentBenchmark extends BackendIntegrationTest {
    @Autowired JdbcTemplate jdbc;

    @Test
    void hotSection() throws Exception {
        var workers = Executors.newFixedThreadPool(8);
        try {
            for (int round = 0; round <= 3; round++) {
                List<Callable<List<Long>>> tasks = new ArrayList<>();
                for (int id = 1; id <= 8; id++) {
                    int student = id;
                    String prefix = "round-" + round + "-";
                    tasks.add(() -> {
                        List<Long> times = new ArrayList<>();
                        for (int i = 0; i < 30; i++) {
                            long start = System.nanoTime();
                            var response = service.enroll(student, prefix + i, List.of(1L));
                            times.add(System.nanoTime() - start);
                            assertThat(response.status()).isEqualTo(201);
                            assertThat(response.replayed()).isFalse();
                            long enrollmentId = json.valueToTree(response.body())
                                    .at("/items/0/enrollmentId").asLong();
                            service.cancel(student, enrollmentId);
                        }
                        return times;
                    });
                }
                long start = System.nanoTime();
                var results = workers.invokeAll(tasks);
                long elapsed = System.nanoTime() - start;
                List<Long> times = new ArrayList<>();
                for (var result : results) times.addAll(result.get());
                Collections.sort(times);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM enrollment", Integer.class)).isZero();
                String sql = Files.readString(Path.of("docker/verify/invariants.sql"))
                        .replaceAll("(?m)^--.*|^\\\\echo.*", "");
                int checks = 0;
                for (String query : sql.split(";")) {
                    if (query.isBlank()) continue;
                    assertThat(jdbc.queryForList(query)).as(query).isEmpty();
                    checks++;
                }
                assertThat(checks).isEqualTo(7);
                System.out.printf(java.util.Locale.ROOT,
                        "BENCH round=%d cycles=%d cycles_s=%.2f p50_ms=%.3f p95_ms=%.3f p99_ms=%.3f invariants=7/7%n",
                        round, times.size(), times.size() * 1e9 / elapsed,
                        percentile(times, 50), percentile(times, 95), percentile(times, 99));
            }
        } finally {
            workers.shutdownNow();
        }
    }

    private double percentile(List<Long> sorted, int p) {
        return sorted.get((int) Math.ceil(sorted.size() * p / 100.0) - 1) / 1e6;
    }
}

