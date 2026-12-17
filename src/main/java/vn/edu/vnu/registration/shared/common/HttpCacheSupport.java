package vn.edu.vnu.registration.shared.common;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;

import static vn.edu.vnu.registration.shared.exception.BusinessException.error;

public final class HttpCacheSupport {
    private HttpCacheSupport() {}

    public static void allowedQueries(HttpServletRequest request, Set<String> allowed) {
        if (!allowed.containsAll(request.getParameterMap().keySet()) || request.getParameterMap().values().stream().anyMatch(v -> v.length != 1)) {
            throw error(400, "VALIDATION_ERROR", "Tham số truy vấn không được hỗ trợ hoặc bị lặp.");
        }
    }

    public static ResponseEntity<?> conditional(HttpServletRequest request, String etag, Object body, boolean hit, Clock clock) {
        var headers = new HttpHeaders();
        headers.setETag(etag);
        headers.setCacheControl("private, max-age=0, must-revalidate");
        headers.setVary(List.of("Authorization"));
        headers.set("X-Server-Time", clock.instant().toString());
        headers.set("X-Cache", hit ? "HIT" : "MISS");
        String condition = request.getHeader("If-None-Match");
        boolean matches = condition != null && Arrays.stream(condition.split(",")).map(String::trim)
                .anyMatch(v -> v.equals("*") || v.replaceFirst("^W/", "").equals(etag));
        if (matches) return new ResponseEntity<>(headers, HttpStatus.NOT_MODIFIED);
        if (body instanceof byte[]) headers.setContentType(MediaType.APPLICATION_JSON);
        return new ResponseEntity<>(body, headers, HttpStatus.OK);
    }

    public static byte[] toJson(ObjectMapper json, Object value) {
        try {
            return json.writeValueAsBytes(value);
        } catch (JsonProcessingException e) { throw new IllegalStateException(e); }
    }

    public static String etag(byte[] content) {
        try {
            return "\"" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content)) + "\"";
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
