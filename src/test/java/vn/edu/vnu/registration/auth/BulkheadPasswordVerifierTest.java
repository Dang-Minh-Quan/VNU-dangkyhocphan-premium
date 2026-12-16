package vn.edu.vnu.registration.auth;

import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import vn.edu.vnu.registration.auth.domain.port.PasswordVerifier;
import vn.edu.vnu.registration.auth.security.BulkheadPasswordVerifier;
import vn.edu.vnu.registration.shared.exception.BusinessException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.Map;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.*;

class BulkheadPasswordVerifierTest {

    @Test
    void delegatesToRealBcrypt() {
        var encoder = new BCryptPasswordEncoder(4);
        var hash = encoder.encode("secret");
        var verifier = new BulkheadPasswordVerifier(encoder::matches, 2, 0, 1);
        assertThat(verifier.matches("secret", hash)).isTrue();
        assertThat(verifier.matches("wrong", hash)).isFalse();
        assertThat(verifier.inFlight()).isZero();
        assertThat(verifier.rejectedCount()).isZero();
    }

    @Test
    void rejectsImmediatelyWith503WhenAllPermitsBusyAndRecoversAfterwards() throws Exception {
        var gate = new BlockingDelegate();
        var verifier = new BulkheadPasswordVerifier(gate, 2, 0, 3);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var a = pool.submit(() -> verifier.matches("x", "h"));
            var b = pool.submit(() -> verifier.matches("x", "h"));
            assertThat(gate.entered.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(verifier.inFlight()).isEqualTo(2);

            long start = System.nanoTime();
            var busy = catchThrowableOfType(BusinessException.class, () -> verifier.matches("x", "h"));
            long elapsedMs = (System.nanoTime() - start) / 1_000_000;

            assertThat(busy.status()).isEqualTo(503);
            assertThat(busy.body().code()).isEqualTo("LOGIN_BUSY");
            assertThat(busy.body().details()).isEqualTo(Map.of("retryAfter", 3));
            assertThat(elapsedMs).as("must not queue when wait is 0").isLessThan(500);
            assertThat(verifier.rejectedCount()).isEqualTo(1);
            assertThat(gate.calls.get()).as("rejected call must not run bcrypt").isEqualTo(2);

            gate.release.countDown();
            assertThat(a.get(5, TimeUnit.SECONDS)).isTrue();
            assertThat(b.get(5, TimeUnit.SECONDS)).isTrue();
            assertThat(verifier.inFlight()).isZero();
            assertThat(verifier.matches("x", "h")).isTrue();
        } finally {
            gate.release.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    void waitsUpToMaxWaitForAFreePermit() throws Exception {
        var gate = new BlockingDelegate(1);
        var verifier = new BulkheadPasswordVerifier(gate, 1, 5_000, 1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var holder = pool.submit(() -> verifier.matches("x", "h"));
            assertThat(gate.entered.await(5, TimeUnit.SECONDS)).isTrue();
            var waiter = pool.submit(() -> verifier.matches("x", "h"));
            Thread.sleep(100);
            assertThat(waiter.isDone()).as("second call should be waiting, not rejected").isFalse();
            gate.release.countDown();
            assertThat(holder.get(5, TimeUnit.SECONDS)).isTrue();
            assertThat(waiter.get(5, TimeUnit.SECONDS)).isTrue();
            assertThat(verifier.rejectedCount()).isZero();
        } finally {
            gate.release.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    void rejectsAfterMaxWaitExpires() throws Exception {
        var gate = new BlockingDelegate(1);
        var verifier = new BulkheadPasswordVerifier(gate, 1, 50, 1);
        var pool = Executors.newSingleThreadExecutor();
        try {
            pool.submit(() -> verifier.matches("x", "h"));
            assertThat(gate.entered.await(5, TimeUnit.SECONDS)).isTrue();
            assertThatThrownBy(() -> verifier.matches("x", "h"))
                    .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.status()).isEqualTo(503));
        } finally {
            gate.release.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    void rejectsImmediatelyWhenWaitQueueIsFull() throws Exception {
        var gate = new BlockingDelegate(1);
        var verifier = new BulkheadPasswordVerifier(gate, 1, 5_000, 1, 2);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var holder = pool.submit(() -> verifier.matches("x", "h"));
            assertThat(gate.entered.await(5, TimeUnit.SECONDS)).isTrue();
            var waiter = pool.submit(() -> verifier.matches("x", "h"));
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (verifier.waiting() < 1 && System.nanoTime() < deadline) Thread.sleep(5);
            assertThat(verifier.waiting()).isEqualTo(1);

            long start = System.nanoTime();
            var busy = catchThrowableOfType(BusinessException.class, () -> verifier.matches("x", "h"));
            long elapsedMs = (System.nanoTime() - start) / 1_000_000;
            assertThat(busy.status()).isEqualTo(503);
            assertThat(busy.body().details()).isEqualTo(Map.of("retryAfter", 2));
            assertThat(elapsedMs).as("full queue must reject without waiting").isLessThan(500);
            assertThat(verifier.rejectedCount()).isEqualTo(1);

            gate.release.countDown();
            assertThat(holder.get(5, TimeUnit.SECONDS)).isTrue();
            assertThat(waiter.get(5, TimeUnit.SECONDS)).isTrue();
            assertThat(verifier.waiting()).isZero();
            assertThat(verifier.inFlight()).isZero();
        } finally {
            gate.release.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    void boundedQueueNeverExceedsLimitsUnderLoad() throws Exception {
        var current = new AtomicInteger();
        var peak = new AtomicInteger();
        var peakWaiting = new AtomicInteger();
        var holder = new BulkheadPasswordVerifier[1];
        PasswordVerifier slow = (raw, hash) -> {
            int now = current.incrementAndGet();
            peak.accumulateAndGet(now, Math::max);
            peakWaiting.accumulateAndGet(holder[0].waiting(), Math::max);
            try { Thread.sleep(5); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            current.decrementAndGet();
            return true;
        };
        var verifier = new BulkheadPasswordVerifier(slow, 2, 2_000, 4, 1);
        holder[0] = verifier;
        var pool = Executors.newFixedThreadPool(32);
        var ok = new AtomicInteger();
        var busy = new AtomicInteger();
        try {
            var tasks = new java.util.ArrayList<Future<?>>();
            for (int i = 0; i < 400; i++) {
                tasks.add(pool.submit(() -> {
                    try { verifier.matches("x", "h"); ok.incrementAndGet(); }
                    catch (BusinessException e) { busy.incrementAndGet(); }
                }));
            }
            for (var t : tasks) t.get(60, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
        assertThat(peak.get()).isLessThanOrEqualTo(2);
        assertThat(peakWaiting.get()).isLessThanOrEqualTo(4);
        assertThat(ok.get() + busy.get()).isEqualTo(400);
        assertThat(busy.get()).as("32 threads vs 2 permits + 4 waiters must shed load").isPositive();
        assertThat(busy.get()).isEqualTo((int) verifier.rejectedCount());
        assertThat(verifier.waiting()).isZero();
        assertThat(verifier.inFlight()).isZero();
    }

    @Test
    void releasesPermitWhenDelegateThrows() {
        PasswordVerifier broken = (raw, hash) -> { throw new IllegalArgumentException("bad hash"); };
        var verifier = new BulkheadPasswordVerifier(broken, 1, 0, 1);
        assertThatThrownBy(() -> verifier.matches("x", "h")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> verifier.matches("x", "h")).isInstanceOf(IllegalArgumentException.class);
        assertThat(verifier.inFlight()).isZero();
        assertThat(verifier.rejectedCount()).isZero();
    }

    @Test
    void neverRunsMoreThanMaxConcurrentUnderLoad() throws Exception {
        var current = new AtomicInteger();
        var peak = new AtomicInteger();
        PasswordVerifier slow = (raw, hash) -> {
            int now = current.incrementAndGet();
            peak.accumulateAndGet(now, Math::max);
            try { Thread.sleep(5); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            current.decrementAndGet();
            return true;
        };
        var verifier = new BulkheadPasswordVerifier(slow, 3, 0, 1);
        var pool = Executors.newFixedThreadPool(16);
        var ok = new AtomicInteger();
        var busy = new AtomicInteger();
        try {
            var tasks = new java.util.ArrayList<Future<?>>();
            for (int i = 0; i < 400; i++) {
                tasks.add(pool.submit(() -> {
                    try { verifier.matches("x", "h"); ok.incrementAndGet(); }
                    catch (BusinessException e) { busy.incrementAndGet(); }
                }));
            }
            for (var t : tasks) t.get(30, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
        assertThat(peak.get()).isLessThanOrEqualTo(3);
        assertThat(ok.get() + busy.get()).isEqualTo(400);
        assertThat(busy.get()).isEqualTo((int) verifier.rejectedCount());
        assertThat(verifier.inFlight()).isZero();
    }

    @Test
    void zeroConcurrencyMeansCpuCount() {
        assertThat(BulkheadPasswordVerifier.resolveConcurrency(0)).isEqualTo(Runtime.getRuntime().availableProcessors());
        assertThat(BulkheadPasswordVerifier.resolveConcurrency(6)).isEqualTo(6);
        assertThatThrownBy(() -> new BulkheadPasswordVerifier((r, h) -> true, 0, 0, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BulkheadPasswordVerifier((r, h) -> true, 1, 0, -1, 1)).isInstanceOf(IllegalArgumentException.class);
    }

    /** Giữ lượt bcrypt cho tới khi test cho phép chạy tiếp. */
    private static final class BlockingDelegate implements PasswordVerifier {
        final CountDownLatch entered;
        final CountDownLatch release = new CountDownLatch(1);
        final AtomicInteger calls = new AtomicInteger();

        BlockingDelegate() { this(2); }
        BlockingDelegate(int expected) { this.entered = new CountDownLatch(expected); }

        @Override
        public boolean matches(String raw, String hash) {
            calls.incrementAndGet();
            entered.countDown();
            try { release.await(10, TimeUnit.SECONDS); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            return true;
        }
    }

    @Test
    void interruptedWaiterIsRejectedAndInterruptStatusIsRestored() throws Exception {
      var gate = new BlockingDelegate(1);
      var verifier = new BulkheadPasswordVerifier(gate, 1, 5_000, 2);
      var pool = Executors.newSingleThreadExecutor();

      var waiterFinished = new CountDownLatch(1);
      var interruptRestored = new AtomicBoolean(false);
      var rejectedCorrectly = new AtomicBoolean(false);

      try {
        var holder = pool.submit(() -> verifier.matches("x", "h"));
        assertThat(gate.entered.await(5, TimeUnit.SECONDS)).isTrue();

        Thread waiter = new Thread(() -> {
          try {
            verifier.matches("x", "h");
          } catch (BusinessException e) {
            interruptRestored.set(Thread.currentThread().isInterrupted());
            rejectedCorrectly.set(
                e.status() == 503
                    && e.body().code().equals("LOGIN_BUSY")
            );
          } finally {
            waiterFinished.countDown();
          }
        });

        waiter.start();

        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (verifier.waiting() == 0 && System.nanoTime() < deadline) {
          Thread.sleep(5);
        }

        assertThat(verifier.waiting()).isEqualTo(1);

        waiter.interrupt();

        assertThat(waiterFinished.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(rejectedCorrectly).isTrue();
        assertThat(interruptRestored).isTrue();
        assertThat(verifier.waiting()).isZero();

        gate.release.countDown();
        assertThat(holder.get(5, TimeUnit.SECONDS)).isTrue();
        assertThat(verifier.inFlight()).isZero();

      } finally {
        gate.release.countDown();
        pool.shutdownNow();
      }
    }
}
