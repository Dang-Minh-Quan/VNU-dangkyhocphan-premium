package vn.edu.vnu.registration.api;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import vn.edu.vnu.registration.domain.enrollment.model.SectionQuery;

import java.time.Duration;
import java.util.Map;

/**
 * Cache cho hai endpoint đọc công khai: GET /sections và GET /registration.
 *
 * <p>Cả hai đều không chứa dữ liệu riêng của sinh viên nên dùng chung cho mọi người.
 * Số chỗ trống có thể trễ tối đa một TTL; điều này chấp nhận được vì API đã ghi rõ
 * "chỗ trống chỉ có giá trị tham khảo" và POST /enrollments luôn khóa lớp rồi kiểm tra
 * sĩ số trên DB. Ghi của ADMIN (lớp, đợt) xóa toàn bộ cache ngay.</p>
 */
@Component
public class ApiReadCache {
    /** JSON đã serialize sẵn cùng ETag để request trúng cache không phải serialize và băm lại. */
    public record CachedJson(byte[] json, String etag) {}

    /** Body của /registration (serverTime được thay mới ở mỗi request) cùng ETag của đợt. */
    public record CachedRegistration(Map<String, Object> body, String etag) {}

    private final ReadCache<SectionQuery, CachedJson> sections;
    private final ReadCache<String, CachedRegistration> registration;

    public ApiReadCache(
            @Value("${app.read-cache.ttl:1s}") Duration ttl,
            @Value("${app.read-cache.max-entries:10000}") int maxEntries
    ) {
        this.sections = new ReadCache<>(ttl.toNanos(), maxEntries, System::nanoTime);
        this.registration = new ReadCache<>(ttl.toNanos(), 1, System::nanoTime);
    }

    public ReadCache<SectionQuery, CachedJson> sections() {
        return sections;
    }

    public ReadCache<String, CachedRegistration> registration() {
        return registration;
    }

    public void invalidateAll() {
        sections.invalidateAll();
        registration.invalidateAll();
    }
}
