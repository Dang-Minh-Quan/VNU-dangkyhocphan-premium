package vn.edu.vnu.registration.api;

import org.junit.jupiter.api.Test;
import vn.edu.vnu.registration.shared.common.ReadCache;

import java.util.ArrayList;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.*;

class ReadCacheTest {
    private static final long SECOND = 1_000_000_000L;
    private final AtomicLong now = new AtomicLong(42);

    private ReadCache<String, Integer> cache(long ttlNanos, int maxEntries) {
        return new ReadCache<>(ttlNanos, maxEntries, now::get);
    }

    @Test
    void servesCachedValueUntilTtlThenReloads() {
        var cache = cache(SECOND, 10);
        var loads = new AtomicInteger();
        assertThat(cache.get("k", loads::incrementAndGet)).isEqualTo(new ReadCache.Result<>(1, false));
        now.addAndGet(SECOND - 1);
        assertThat(cache.get("k", loads::incrementAndGet)).isEqualTo(new ReadCache.Result<>(1, true));
        now.addAndGet(1);
        assertThat(cache.get("k", loads::incrementAndGet)).isEqualTo(new ReadCache.Result<>(2, false));
        assertThat(cache.hits()).isEqualTo(1);
        assertThat(cache.misses()).isEqualTo(2);
    }

    @Test
    void zeroTtlDisablesCache() {
        var cache = cache(0, 10);
        var loads = new AtomicInteger();
        cache.get("k", loads::incrementAndGet);
        cache.get("k", loads::incrementAndGet);
        assertThat(loads).hasValue(2);
        assertThat(cache.size()).isZero();
    }

    @Test
    void concurrentMissesShareOneLoad() throws Exception {
        var cache = cache(SECOND, 10);
        var loads = new AtomicInteger();
        var release = new CountDownLatch(1);
        var started = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(16);
        try {
            var futures = new ArrayList<Future<ReadCache.Result<Integer>>>();
            futures.add(pool.submit(() -> cache.get("k", () -> {
                started.countDown();
                await(release);
                return loads.incrementAndGet();
            })));
            started.await(5, TimeUnit.SECONDS);
            for (int i = 0; i < 15; i++) futures.add(pool.submit(() -> cache.get("k", loads::incrementAndGet)));
            Thread.sleep(50);
            release.countDown();
            for (var f : futures) assertThat(f.get(5, TimeUnit.SECONDS).value()).isEqualTo(1);
            assertThat(loads).hasValue(1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void failuresAreNotCachedAndReachWaiters() throws Exception {
        var cache = cache(SECOND, 10);
        var release = new CountDownLatch(1);
        var started = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var loader = pool.submit(() -> cache.get("k", () -> {
                started.countDown();
                await(release);
                throw new IllegalStateException("db down");
            }));
            started.await(5, TimeUnit.SECONDS);
            var waiter = pool.submit(() -> cache.get("k", () -> 99));
            Thread.sleep(50);
            release.countDown();
            assertThatThrownBy(() -> loader.get(5, TimeUnit.SECONDS)).hasCauseInstanceOf(IllegalStateException.class);
            // Waiter nhận cùng lỗi nếu đã chờ load đó, hoặc tự load được nếu đến sau khi lỗi đã bị gỡ.
            try {
                assertThat(waiter.get(5, TimeUnit.SECONDS).value()).isEqualTo(99);
            } catch (ExecutionException e) {
                assertThat(e.getCause()).isInstanceOf(IllegalStateException.class).hasMessage("db down");
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(cache.get("k", () -> 7).value()).isIn(7, 99);
    }

    @Test
    void invalidateAllDropsEntriesAndResultsOfLoadsStartedBefore() {
        var cache = cache(SECOND, 10);
        cache.get("a", () -> 1);
        cache.invalidateAll();
        assertThat(cache.get("a", () -> 2)).isEqualTo(new ReadCache.Result<>(2, false));

        // Load bắt đầu trước khi ADMIN ghi xong: trả kết quả cho request đó nhưng không giữ lại.
        var value = cache.get("b", () -> {
            cache.invalidateAll();
            return 10;
        });
        assertThat(value.value()).isEqualTo(10);
        assertThat(cache.get("b", () -> 11)).isEqualTo(new ReadCache.Result<>(11, false));
    }

    @Test
    void fullCacheBypassesNewKeysAndEvictsExpiredOnes() {
        var cache = cache(SECOND, 2);
        cache.get("a", () -> 1);
        cache.get("b", () -> 2);
        assertThat(cache.get("c", () -> 3)).isEqualTo(new ReadCache.Result<>(3, false));
        assertThat(cache.size()).isEqualTo(2);
        assertThat(cache.get("a", () -> -1)).isEqualTo(new ReadCache.Result<>(1, true));
        now.addAndGet(SECOND);
        cache.get("c", () -> 3);
        assertThat(cache.size()).isEqualTo(1);
        assertThat(cache.get("c", () -> -1)).isEqualTo(new ReadCache.Result<>(3, true));
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Test
    void concurrentDistinctKeysNeverExceedMaxEntries() throws Exception {
      int maxEntries = 3;
      int workers = 64;

      var cache = cache(SECOND, maxEntries);
      var pool = Executors.newFixedThreadPool(workers);
      var ready = new CountDownLatch(workers);
      var start = new CountDownLatch(1);
      var loadersStarted = new CountDownLatch(workers);
      var release = new CountDownLatch(1);

      try {
        var futures = new ArrayList<Future<ReadCache.Result<Integer>>>();

        for (int i = 0; i < workers; i++) {
          final int key = i;

          futures.add(pool.submit(() -> {
            ready.countDown();
            start.await();

            return cache.get("key-" + key, () -> {
              loadersStarted.countDown();
              await(release);
              return key;
            });
          }));
        }

        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        start.countDown();

        assertThat(loadersStarted.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(cache.size()).isLessThanOrEqualTo(maxEntries);

        release.countDown();

        for (var future : futures) {
          assertThat(future.get(5, TimeUnit.SECONDS)).isNotNull();
        }

        assertThat(cache.size()).isLessThanOrEqualTo(maxEntries);
      } finally {
        release.countDown();
        pool.shutdownNow();
      }
    }
}
