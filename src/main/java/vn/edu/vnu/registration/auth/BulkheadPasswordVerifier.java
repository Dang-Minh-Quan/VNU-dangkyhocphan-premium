package vn.edu.vnu.registration.auth;

import vn.edu.vnu.registration.domain.exception.BusinessException;
import vn.edu.vnu.registration.domain.port.PasswordVerifier;

import java.util.Map;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.LongAdder;

/**
 * Bulkhead cho bcrypt: giới hạn số lượt kiểm tra mật khẩu chạy cùng lúc.
 *
 * bcrypt cost 10 tốn CPU cố định cho mỗi lượt. Nếu cho mọi request login chạy cùng lúc,
 * chúng chia nhau số lõi có hạn, lượt nào cũng chậm và kéo chậm cả các API khác.
 * Khi đã đủ {@code maxConcurrent} lượt đang chạy, request mới chờ tối đa {@code maxWaitMillis}
 * rồi bị từ chối bằng 503 LOGIN_BUSY kèm Retry-After, thay vì xếp hàng hàng chục giây.
 */
public class BulkheadPasswordVerifier implements PasswordVerifier {
    public static final String BUSY_CODE = "LOGIN_BUSY";

    private final PasswordVerifier delegate;
    private final Semaphore permits;
    private final int maxConcurrent;
    private final long maxWaitMillis;
    private final int retryAfterSeconds;
    private final LongAdder rejected = new LongAdder();

    public BulkheadPasswordVerifier(PasswordVerifier delegate, int maxConcurrent, long maxWaitMillis, int retryAfterSeconds) {
        if (maxConcurrent < 1) throw new IllegalArgumentException("maxConcurrent phải >= 1");
        if (maxWaitMillis < 0) throw new IllegalArgumentException("maxWaitMillis phải >= 0");
        if (retryAfterSeconds < 1) throw new IllegalArgumentException("retryAfterSeconds phải >= 1");
        this.delegate = delegate;
        this.maxConcurrent = maxConcurrent;
        this.maxWaitMillis = maxWaitMillis;
        this.retryAfterSeconds = retryAfterSeconds;
        this.permits = new Semaphore(maxConcurrent);
    }

    /** 0 hoặc số âm nghĩa là dùng số lõi CPU mà JVM thấy. */
    public static int resolveConcurrency(int configured) {
        return configured > 0 ? configured : Runtime.getRuntime().availableProcessors();
    }

    @Override
    public boolean matches(String raw, String hash) {
        if (!acquire()) {
            rejected.increment();
            throw new BusinessException(503, BUSY_CODE, "Hệ thống đang nhận quá nhiều lượt đăng nhập, vui lòng thử lại sau.",
                    Map.of("retryAfter", retryAfterSeconds));
        }
        try {
            return delegate.matches(raw, hash);
        } finally {
            permits.release();
        }
    }

    private boolean acquire() {
        if (maxWaitMillis == 0) return permits.tryAcquire();
        try {
            return permits.tryAcquire(maxWaitMillis, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    public int maxConcurrent() { return maxConcurrent; }

    public int inFlight() { return maxConcurrent - permits.availablePermits(); }

    public long rejectedCount() { return rejected.sum(); }
}
