package vn.edu.vnu.registration.shared.common;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Cache đọc trong tiến trình, TTL ngắn (mặc định 1 s).
 *
 * <ul>
 *   <li>Single-flight: khi một khóa hết hạn, chỉ một request được chạy loader; các request
 *   cùng khóa đến lúc đó chờ kết quả đó thay vì cùng đập vào DB.</li>
 *   <li>Lỗi của loader không được cache; request chờ nhận cùng lỗi.</li>
 *   <li>{@link #invalidateAll()} tăng generation nên kết quả của loader bắt đầu trước khi
 *   invalidate sẽ không được giữ lại trong cache.</li>
 *   <li>Giới hạn số khóa: khi đầy, request với khóa mới đi thẳng xuống DB, không cache.</li>
 *   <li>TTL ≤ 0 tắt cache hoàn toàn (dùng để đo A/B).</li>
 * </ul>
 */
public final class ReadCache<K, V> {
    public record Result<V>(V value, boolean hit) {}

    private record Entry<V>(V value, long expiresAt) {}

    private final Object admissionLock = new Object();

    private final long ttlNanos;
    private final int maxEntries;
    private final LongSupplier nanoTime;
    private final ConcurrentHashMap<K, CompletableFuture<Entry<V>>> entries = new ConcurrentHashMap<>();
    private final AtomicLong generation = new AtomicLong();
    private final LongAdder hits = new LongAdder();
    private final LongAdder misses = new LongAdder();

    public ReadCache(long ttlNanos, int maxEntries, LongSupplier nanoTime) {
        this.ttlNanos = ttlNanos;
        this.maxEntries = Math.max(1, maxEntries);
        this.nanoTime = nanoTime;
    }

    public boolean enabled() {
        return ttlNanos > 0;
    }

    public Result<V> get(K key, Supplier<V> loader) {
        if (!enabled()) {
            misses.increment();
            return new Result<>(loader.get(), false);
        }

        while (true) {
            var current = entries.get(key);

            if (current != null && !current.isDone()) {
                hits.increment();
                return new Result<>(await(current).value(), true);
            }

            if (current != null && !current.isCompletedExceptionally()) {
                var entry = current.join();

                if (nanoTime.getAsLong() - entry.expiresAt() < 0) {
                    hits.increment();
                    return new Result<>(entry.value(), true);
                }
            }

            var mine = new CompletableFuture<Entry<V>>();

            if (current == null) {
                boolean bypass = false;

                synchronized (admissionLock) {
                    current = entries.get(key);

                    if (current != null) {
                        continue;
                    }

                    entries.entrySet().removeIf(e -> expired(e.getValue()));

                    if (entries.size() >= maxEntries) {
                        bypass = true;
                    } else if (entries.putIfAbsent(key, mine) != null) {
                        continue;
                    }
                }

                if (bypass) {
                    misses.increment();
                    return new Result<>(loader.get(), false);
                }
            } else if (!entries.replace(key, current, mine)) {
                // Mục cũ đã hết hạn hoặc lỗi: thay bằng mục mới; luồng khác thay trước thì đọc lại.
                continue;
            }
            misses.increment();
            long startedAt = generation.get();

            try {
                V value = loader.get();

                mine.complete(new Entry<>(
                    value,
                    nanoTime.getAsLong() + ttlNanos
                ));

                if (generation.get() != startedAt) {
                    entries.remove(key, mine);
                }

                return new Result<>(value, false);

            } catch (RuntimeException | Error e) {
                entries.remove(key, mine);
                mine.completeExceptionally(e);
                throw e;
            }
        }
    }

    public void invalidateAll() {
        generation.incrementAndGet();
        entries.clear();
    }

    public long hits() {
        return hits.sum();
    }

    public long misses() {
        return misses.sum();
    }

    public int size() {
        return entries.size();
    }

    private boolean expired(CompletableFuture<Entry<V>> future) {
        if (!future.isDone()) return false;
        if (future.isCompletedExceptionally()) return true;
        return nanoTime.getAsLong() - future.join().expiresAt() >= 0;
    }

    private static <T> T await(CompletableFuture<T> future) {
        try {
            return future.join();
        } catch (CompletionException e) {
            if (e.getCause() instanceof RuntimeException r) throw r;
            if (e.getCause() instanceof Error err) throw err;
            throw e;
        }
    }
}
